package com.shslabs.shstube.core.download

import android.content.Context
import android.media.MediaScannerConnection
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.shslabs.shstube.core.common.Branding
import com.shslabs.shstube.core.model.DownloadLater
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.database.DownloadDao
import com.shslabs.shstube.core.database.DownloadEntity
import com.shslabs.shstube.core.database.asModel
import com.shslabs.shstube.core.extractor.HlsClient
import com.shslabs.shstube.core.model.StreamProtocol
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadRequest
import com.shslabs.shstube.core.model.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.shslabs.shstube.core.extractor.UniversalExtractor
import kotlinx.coroutines.coroutineScope
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong


/**
 * Queue + worker pool. Each task downloads its video and audio streams at once, each split into ranged
 * chunks over several connections (resumable, avoids per-connection throttling), then merges them.
 */
internal class DownloadEngine(
    private val context: Context,
    private val dao: DownloadDao,
    private val settings: SettingsRepository,
    private val media: MediaRepository,
    private val network: NetworkMonitor,
    client: OkHttpClient,
    private val notifier: DownloadNotifier,
    private val hls: HlsClient,
    private val analytics: com.shslabs.shstube.core.analytics.Analytics,
    /** Site extractor used to refresh expired or unsavable links of non-YouTube pages; null where unavailable. */
    private val universal: UniversalExtractor?,
    private val torrents: TorrentManager,
    private val musicGate: MusicDownloadGate,
    musicScheduler: com.shslabs.shstube.core.data.music.ProviderRequestScheduler,
    musicHttp: com.shslabs.shstube.core.data.music.MusicMediaHttp,
) : DownloadManager {

    init { configureTransferBudget(context) }

    // HTTP/1.1 only: each ranged chunk gets its own TCP connection instead of sharing one HTTP/2 connection,
    // which is what makes parallel chunks faster on CDNs that cap per-connection throughput.
    private val http = client.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    private val limiter = RateLimiter { settings.current().speedLimitKbps * 1024L }
    private val audio = AudioFinisher(context, client)

    /*
     * App-wide limits, however many downloads are queued or running:
     * - at most TRANSFERS network transfers (chunks / HLS segments) in flight, shared by all running tasks;
     * - their own small thread pool, so the database, merging and the UI never wait behind blocking sockets;
     * - one merge at a time (CPU- and memory-heavy); other tasks keep downloading meanwhile.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val netDispatcher = Dispatchers.IO.limitedParallelism(TRANSFERS + 4)
    private val transfers = kotlinx.coroutines.sync.Semaphore(TransferBudget.transfers())
    private val mergeLock = Mutex()
    private val transport = ParallelHttpDownloader(http, transfers, mergeLock, consume = { limiter.consume(it) }, musicScheduler = musicScheduler, musicHttp = musicHttp)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val scheduleLock = Mutex()
    private val torrentRouting = TorrentDownloadRouting(dao, torrents)
    private val _speeds = MutableStateFlow<Map<Long, Long>>(emptyMap())
    override val speeds: StateFlow<Map<Long, Long>> = torrentAwareSpeeds(_speeds, dao, torrents, scope)
    private val _chunks = MutableStateFlow<Map<Long, List<DownloadChunk>>>(emptyMap())
    override val chunks: StateFlow<Map<Long, List<DownloadChunk>>> = _chunks
    @Volatile private var started = false

    override fun start() {
        if (started) return
        started = true
        scope.launch { torrents.start() }
        scope.launch {
            musicGate.reconcile()
            // Anything "running" when the process died is resumed.
            dao.byStatus(listOf(DownloadStatus.RUNNING, DownloadStatus.MERGING))
                .filter { TorrentDownloadStore.torrentId(it.pageUrl) == null }.forEach {
                dao.updateStatus(it.id, DownloadStatus.QUEUED)
            }
            reschedule()
        }
        scope.launch { network.type.drop(1).collect { reschedule() } }
        // Safety net: a task parked as "waiting for network" after a brief drop, or queued while all slots were
        // busy, would otherwise wait for the next network/settings event, which may never come.
        scope.launch {
            while (true) {
                delay(15_000)
                val waiting = dao.byStatus(listOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_NETWORK))
                if (waiting.any { !jobs.containsKey(it.id) }) reschedule()
            }
        }
        scope.launch {
            settings.settings.map { Triple(it.maxTasksWifi, it.maxTasksMobile, it.allowMobileData) }
                .distinctUntilChanged().drop(1).collect { reschedule() }
        }
    }

    /** Names are picked one at a time, so two downloads of the same title can't get the same file. */
    private val nameLock = Mutex()

    override suspend fun enqueue(request: DownloadRequest): Long = nameLock.withLock { enqueueLocked(request) }

    override fun submit(request: DownloadRequest) {
        scope.launch { enqueue(request) }
    }

    override suspend fun findExisting(request: DownloadRequest): com.shslabs.shstube.core.model.DownloadTask? {
        // A feed, profile or home page isn't one video: every video downloaded from it shares that address and title
        // (a TikTok profile's "Name (@user) | TikTok"), so only the file itself can tell them apart.
        val onePage = Urls.namesOneMedia(request.pageUrl)
        val page = request.pageUrl?.takeIf { onePage }
        val title = request.title.takeUnless { Urls.isGenericTitle(it) || request.pageUrl != null && !onePage }
        val e = dao.findSame(page, title, Urls.host(request.pageUrl ?: request.url), request.quality, Urls.mediaFileKey(request.url)) ?: return null
        return when (e.status) {
            DownloadStatus.COMPLETED -> e.takeIf { File(it.filePath).exists() }
            DownloadStatus.FAILED -> null
            else -> e // queued, running, paused, merging, waiting for network
        }?.asModel()
    }

    private suspend fun enqueueLocked(request: DownloadRequest): Long {
        val musicIntent = musicGate.validate(request)
        val s = settings.current()
        // Public Downloads is the default; fall back to app storage if this device/OS version won't let us write there.
        val root = File(s.downloadDir).apply { mkdirs() }.takeIf { it.canWrite() }
            ?: File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "SHSTube").apply { mkdirs() }
        // A bulk download keeps its files together in a folder of its own name.
        val dir = request.folder?.let { Urls.safeFileName(it) }?.takeIf { it.isNotBlank() }?.let { File(root, it).apply { mkdirs() } } ?: root
        val base = Urls.safeFileName(request.title)
        val suffix = request.quality?.let { "($it)" }.orEmpty()
        // Every file ends with the app's name and site ("Song(720p) - QuickTube edureminder.com.mp4").
        var file = File(dir, Branding.fileName("$base$suffix") + ".${request.ext}")
        var n = 1
        // Merged downloads only appear on disk when they finish, so names already given to tasks count too.
        while (file.exists() || File(file.path + ".part").exists() || dao.countWithPath(file.absolutePath) > 0) {
            file = File(dir, Branding.fileName("$base$suffix ($n)") + ".${request.ext}"); n++
        }
        val headers = if (request.headers.isEmpty()) null
        else JsonObject(request.headers.mapValues { JsonPrimitive(it.value) }).toString()
        val id = dao.insert(
            DownloadEntity(
                title = request.title,
                pageUrl = request.pageUrl,
                sourceHost = Urls.host(request.pageUrl ?: request.url),
                thumbnail = request.thumbnail,
                url = request.url,
                audioUrl = request.audioUrl,
                filePath = file.absolutePath,
                mimeType = request.mimeType,
                type = ContentType.fromMime(request.mimeType),
                quality = request.quality,
                totalBytes = request.sizeBytes,
                downloadedBytes = 0,
                audioTotalBytes = if (request.audioUrl != null) request.audioSizeBytes else -1,
                audioDownloadedBytes = 0,
                status = DownloadStatus.QUEUED,
                error = null,
                durationSec = request.durationSec,
                createdAt = System.currentTimeMillis(),
                completedAt = 0,
                inVault = false,
                deletedAt = 0,
                lastPlayedPositionMs = 0,
                headers = headers,
                protocol = request.protocol,
                extractAudio = request.extractAudio,
                clipStartMs = request.clipStartMs,
                clipEndMs = request.clipEndMs,
                slideImages = request.images.takeIf { it.isNotEmpty() }?.let { l -> kotlinx.serialization.json.JsonArray(l.map { JsonPrimitive(it) }).toString() },
                startAfter = request.startAfter,
                wifiOnly = request.wifiOnly,
                captionSelection = request.captionSelection,
            ),
        )
        musicIntent?.let { musicGate.attach(it, id) }
        reschedule()
        return id
    }

    override fun pause(id: Long) {
        scope.launch {
            if (torrentRouting.pause(id)) return@launch
            scheduleLock.withLock {
                jobs[id]?.cancelAndJoin()
                dao.updateStatus(id, DownloadStatus.PAUSED)
            }
            reschedule()
        }
    }

    override fun resume(id: Long) {
        scope.launch {
            if (torrentRouting.resume(id)) return@launch
            scheduleLock.withLock {
                dao.updateStatus(id, DownloadStatus.QUEUED)
            }
            reschedule()
        }
    }

    override fun pauseAll() {
        scope.launch {
            torrents.start()
            torrents.pauseAll()
            scheduleLock.withLock {
                dao.byStatus(listOf(DownloadStatus.QUEUED, DownloadStatus.RUNNING, DownloadStatus.MERGING, DownloadStatus.WAITING_NETWORK))
                    .filter { TorrentDownloadStore.torrentId(it.pageUrl) == null }.forEach {
                    jobs[it.id]?.cancelAndJoin()
                    dao.updateStatus(it.id, DownloadStatus.PAUSED)
                }
            }
            reschedule()
        }
    }

    override fun resumeAll() {
        scope.launch {
            scheduleLock.withLock {
                dao.byStatus(listOf(DownloadStatus.PAUSED, DownloadStatus.FAILED)).forEach {
                    if (!torrentRouting.resume(it.id)) dao.updateStatus(it.id, DownloadStatus.QUEUED)
                }
            }
            reschedule()
        }
    }

    override suspend fun remove(ids: List<Long>) {
        ids.forEach { id ->
            if (torrentRouting.remove(id)) return@forEach
            scheduleLock.withLock {
                jobs[id]?.cancelAndJoin()
                val e = dao.get(id) ?: return@withLock
                if (e.status != DownloadStatus.COMPLETED) {
                    deleteParts(e)
                    dao.delete(listOf(id))
                } else {
                    dao.update(e.copy(deletedAt = System.currentTimeMillis()))
                }
            }
        }
        reschedule()
    }

    override fun reschedule() {
        scope.launch {
            scheduleLock.withLock {
                val s = settings.current()
                val net = network.currentType()
                val active = dao.byStatus(listOf(DownloadStatus.RUNNING, DownloadStatus.MERGING))
                    .filter { TorrentDownloadStore.torrentId(it.pageUrl) == null }
                val queued = dao.byStatus(listOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_NETWORK))
                    .filter { TorrentDownloadStore.torrentId(it.pageUrl) == null }
                val blocked = net == NetworkType.NONE || (net == NetworkType.CELLULAR && !s.allowMobileData)
                if (blocked) {
                    queued.filter { it.status == DownloadStatus.QUEUED }
                        .forEach { dao.updateStatus(it.id, DownloadStatus.WAITING_NETWORK) }
                } else {
                    val max = if (net == NetworkType.WIFI) s.maxTasksWifi else s.maxTasksMobile
                    var slots = max - active.count { jobs.containsKey(it.id) }
                    for (task in queued) {
                        // "Download later": not yet (its time, or Wi-Fi); a job wakes the app when it's due.
                        if (DownloadLater.waiting(task.startAfter, task.wifiOnly, net == NetworkType.WIFI)) continue
                        if (slots <= 0) {
                            if (task.status == DownloadStatus.WAITING_NETWORK) dao.updateStatus(task.id, DownloadStatus.QUEUED)
                            continue
                        }
                        if (jobs.containsKey(task.id)) continue
                        slots--
                        dao.updateStatus(task.id, DownloadStatus.RUNNING)
                        val job = scope.launch(start = CoroutineStart.LAZY) { runTask(task.id) }
                        jobs[task.id] = job
                        job.start()
                    }
                }
                val due = queued.filter { !DownloadLater.waiting(it.startAfter, it.wifiOnly, net == NetworkType.WIFI) }
                notifier.refresh(hasWork = jobs.isNotEmpty() || due.isNotEmpty() && !blocked)
                // Wake up for the next scheduled one even if the app is closed by then.
                val later = queued.filter { DownloadLater.waiting(it.startAfter, it.wifiOnly, net == NetworkType.WIFI) }
                DownloadLaterJob.schedule(context, later.minOfOrNull { it.startAfter }?.takeIf { it > 0 }, later.any { it.wifiOnly })
                if (later.any { it.startAfter > System.currentTimeMillis() }) {
                    // While the app runs, a timer covers it too (jobs may run a little late).
                    val wait = later.filter { it.startAfter > 0 }.minOf { it.startAfter } - System.currentTimeMillis()
                    laterTimer?.cancel()
                    laterTimer = scope.launch { kotlinx.coroutines.delay(wait.coerceAtLeast(1000)); reschedule() }
                }
            }
        }
    }

    private var laterTimer: kotlinx.coroutines.Job? = null

    /** Something is downloading or being processed right now. */
    fun busy() = jobs.isNotEmpty()

    private suspend fun runTask(id: Long) {
        var entity = dao.get(id) ?: return
        if (TorrentDownloadStore.torrentId(entity.pageUrl) != null) return
        // Tasks saved by older versions may have names over Android's 255-byte limit, or share a name with another
        // task: give them a short, unique one before (re)trying.
        File(entity.filePath).let { f ->
            val shared = entity.status != DownloadStatus.COMPLETED && dao.countWithPath(entity.filePath) > 1
            if (f.name.toByteArray(Charsets.UTF_8).size > 180 || shared) {
                deleteParts(entity)
                val base = Urls.safeFileName(f.nameWithoutExtension)
                var short = File(f.parentFile, "$base.${f.extension}")
                var n = 1
                // Two old tasks of one video shorten to the same name: keep them apart.
                while (short.exists() || dao.countWithPath(short.absolutePath) > 0) short = File(f.parentFile, "$base (${n++}).${f.extension}")
                entity = entity.copy(filePath = short.absolutePath, downloadedBytes = 0, audioDownloadedBytes = 0)
                dao.update(entity)
            }
        }
        try {
            entity = musicGate.prepareTask(entity)
            val target = File(entity.filePath)
            target.parentFile?.mkdirs()
            val saved = if (entity.slideImages != null) slideshow(entity, target)
            else if (entity.clipEndMs > entity.clipStartMs && entity.protocol == StreamProtocol.HTTP) clip(id, target) else try {
                val base = partBase(entity)
                entity = download(id, File("$base.part"), File("$base.audio.part"))
                finish(entity, File(entity.filePath), base)
            } catch (ex: UnsupportedCodecException) {
                // The site served a codec this phone can't store (AV1 before Android 14, VP9 with AAC…):
                // re-extract, take a compatible format of the same quality, download again.
                refreshUrls(dao.get(id) ?: return, compatibleOnly = true) ?: throw ex
                deleteParts(entity)
                val base = partBase(dao.get(id) ?: return)
                entity = download(id, File("$base.part"), File("$base.audio.part"))
                finish(entity, File(entity.filePath), base)
            }
            // Songs get their cover, title and artist; the cover is kept so the Library shows it offline too.
            val providerMusic = headersOf(entity).containsKey(MUSIC_INTENT_HEADER)
            val cover = if (!providerMusic && (entity.extractAudio || entity.mimeType.startsWith("audio/") || saved.extension == "mp3")) {
                withContext(Dispatchers.IO) { audio.tag(id, saved, entity.title, entity.thumbnail, headersOf(entity)) }
            } else null
            // Videos and photos carry QuickTube's description, site and tags too (songs got them with their cover above).
            if (cover == null && !providerMusic) withContext(Dispatchers.IO) { brand(saved, entity.title) }
            // YouTube videos get their captions beside them ("Title(720p).en.srt"), which any player can show. Not for cuts.
            if (!entity.extractAudio && entity.mimeType.startsWith("video/") && saved.extension in setOf("mp4", "webm", "mkv") && entity.clipEndMs <= entity.clipStartMs && settings.current().saveSubtitles) {
                entity.pageUrl?.takeIf { Urls.youtubeVideoId(it) != null }?.let { page -> withContext(Dispatchers.IO) { saveCaptions(page, saved, entity.captionSelection) } }
            }
            // The saved file's own length: the page's figure can belong to another video (and then hides a wrong file).
            val probedDuration = probeDurationSec(saved).takeIf { it > 0 } ?: entity.durationSec
            val done = (dao.get(id) ?: return).copy(
                durationSec = probedDuration,
                thumbnail = cover ?: entity.thumbnail,
                status = DownloadStatus.COMPLETED,
                completedAt = System.currentTimeMillis(),
                totalBytes = saved.length(),
                downloadedBytes = saved.length(),
                audioTotalBytes = -1, audioDownloadedBytes = 0,
                error = null,
            )
            musicGate.completeTask(done)
            deleteParts(entity)
            scanSavedFile(saved, done.mimeType)
            notifier.completed(done.asModel())
            // Which sites people download from most, by country (the site's domain only, never the address or title).
            analytics.event(com.shslabs.shstube.core.analytics.Events.DOWNLOAD_COMPLETED, mapOf(
                "kind" to done.type.name.lowercase(), "protocol" to done.protocol.name.lowercase(),
                "site" to (com.shslabs.shstube.core.common.DownloadStats.site(done.pageUrl ?: done.url) ?: "unknown"),
                "platform" to com.shslabs.shstube.core.common.Urls.platformOf(done.pageUrl ?: done.url).name.lowercase(),
                "country" to com.shslabs.shstube.core.analytics.DeviceCountry.code(context),
            ))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "Task $id failed", e)
            val net = network.currentType()
            val status = if (net == NetworkType.NONE) DownloadStatus.WAITING_NETWORK else DownloadStatus.FAILED
            dao.updateStatus(id, status, friendlyError(e))
            if (status == DownloadStatus.FAILED) {
                dao.get(id)?.let { notifier.failed(it) }
                // A short reason code, never the message (it can contain URLs); an event, not a crash report.
                val failed = dao.get(id)
                analytics.event(com.shslabs.shstube.core.analytics.Events.DOWNLOAD_FAILED, mapOf(
                    "stage" to "download",
                    "reason" to (if (e is HttpStatusException) "http_${e.code}" else com.shslabs.shstube.core.common.DownloadStats.reason(e)),
                    "site" to (com.shslabs.shstube.core.common.DownloadStats.site(failed?.pageUrl ?: failed?.url) ?: "unknown"),
                    "platform" to com.shslabs.shstube.core.common.Urls.platformOf(failed?.pageUrl ?: failed?.url).name.lowercase(),
                    "country" to com.shslabs.shstube.core.analytics.DeviceCountry.code(context),
                ))
            }
        } finally {
            currentCoroutineContext()[Job]?.let { jobs.remove(id, it) }
            _speeds.update { it - id }
            _chunks.update { it - id }
            reschedule()
        }
    }

    /** Index the final image using its saved extension, then refresh any open gallery after indexing finishes. */
    private fun scanSavedFile(saved: File, mimeType: String) {
        val extension = saved.extension.lowercase(Locale.ROOT)
        val imageMime = when (extension) {
            "jpg", "jpeg", "jpe", "jfif" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "avif" -> "image/avif"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)?.takeIf { it.startsWith("image/") }
        }
        val scanMime = imageMime ?: mimeType
        MediaScannerConnection.scanFile(context, arrayOf(saved.absolutePath), arrayOf(scanMime)) { _, uri ->
            if (uri != null && scanMime.startsWith("image/")) {
                runCatching { context.contentResolver.notifyChange(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null) }
            }
        }
    }

    /**
     * A cut of the video ([ClipDownload]): fetches only that part of the streams and writes the clip straight away.
     * Expired links are refreshed once; a format that can't be stored is swapped for a compatible one once.
     */
    private suspend fun clip(id: Long, target: File): File {
        var refreshed = false
        var swapped = false
        while (true) {
            val e = dao.get(id) ?: throw CancellationException("Removed")
            val audioOnly = e.mimeType.startsWith("audio/")
            val work = File(partsDir(), "task-$id.clip.${if (audioOnly) "m4a" else "mp4"}")
            val progress = TaskProgress(0, 0, e.totalBytes, e.audioTotalBytes)
            val headers = headersOf(e)
            val ticker = scope.launch { while (isActive) { delay(500); publish(id, progress) } }
            try {
                withContext(netDispatcher) {
                    ClipDownload(http, { url, range -> request(url, headers, range) }, e.clipStartMs * 1000, e.clipEndMs * 1000)
                        .run(e.url, e.audioUrl, audioOnly, work, progress.video, progress.audio) { n -> progress.meter.add(n) }
                }
                if (!currentCoroutineContext().isActive) { work.delete(); throw CancellationException("Stopped") }
                val out = publishFile(work, target)
                dao.get(id)?.let {
                    val mime = if (out.extension == "m4a") "audio/mp4" else "video/mp4"
                    dao.update(it.copy(filePath = out.absolutePath, mimeType = mime, type = ContentType.fromMime(mime)))
                }
                return out
            } catch (ex: HttpStatusException) {
                work.delete()
                if (ex.code != 403 && ex.code != 410 || refreshed) throw ex
                refreshed = true
                refreshUrls(e, compatibleOnly = false) ?: throw ex
            } catch (ex: UnsupportedCodecException) {
                work.delete()
                if (swapped) throw ex
                swapped = true
                refreshUrls(e, compatibleOnly = true) ?: throw ex
            } finally {
                withContext(NonCancellable) {
                    ticker.cancelAndJoin()
                    publish(id, progress)
                }
            }
        }
    }

    /** Fetches the video and (if separate) the audio stream at the same time, publishing progress twice a second. */
    private suspend fun download(id: Long, videoPart: File, audioPart: File): DownloadEntity = coroutineScope {
        val start = dao.get(id) ?: throw CancellationException("Removed")
        val progress = TaskProgress(start.downloadedBytes, start.audioDownloadedBytes.coerceAtLeast(0), start.totalBytes, start.audioTotalBytes)
        val ticker = launch { while (isActive) { delay(500); publish(id, progress) } }
        var refreshed = false
        try {
            while (true) {
                val current = dao.get(id) ?: throw CancellationException("Removed")
                try {
                    // Cancel and join both streams before refreshing or resetting either layout.
                    coroutineScope {
                        suspend fun stream(url: String, isAudio: Boolean, part: File) {
                            if (current.protocol == StreamProtocol.HLS) fetchHls(url, isAudio, part, headersOf(current), progress)
                            else fetch(url, isAudio, part, headersOf(current), progress)
                        }
                        listOfNotNull(
                            async { stream(current.url, false, videoPart) },
                            current.audioUrl?.let { async { stream(it, true, audioPart) } },
                        ).awaitAll()
                    }
                    break
                } catch (ex: HttpStatusException) {
                    if (refreshed || ex.code !in setOf(403, 410)) throw ex
                    refreshed = true
                    refreshUrls(current, compatibleOnly = false) ?: throw ex
                    progress.videoChunks = emptyList()
                    progress.audioChunks = emptyList()
                    progress.audio.set(0)
                    progress.audioTotal.set(-1)
                }
            }
        } finally {
            withContext(NonCancellable) {
                ticker.cancelAndJoin()
                publish(id, progress)
            }
        }
        dao.get(id) ?: throw CancellationException("Removed")
    }

    private suspend fun publish(id: Long, p: TaskProgress) {
        dao.updateTransfer(id, p.video.get(), p.audio.get(), p.videoTotal.get(), p.audioTotal.get())
        _speeds.update { it + (id to p.meter.bytesPerSecond()) }
        _chunks.update { it + (id to p.chunks()) }
        notifier.refresh(true)
    }

    /**
     * Where a task's partial files live (without the ".part" suffix). Streams that get merged or remuxed are
     * downloaded to app-private storage: the muxer is ~3x slower on shared storage, which goes through FUSE.
     * Plain single files are written straight next to their final name. Parts from older versions stay put.
     */
    private fun partBase(e: DownloadEntity): String {
        val legacy = e.filePath
        if (listOf("$legacy.part", "$legacy.audio.part").any { File(it).exists() || MultipartState.directory(File(it)).exists() }) return legacy
        val private = File(partsDir(), "task-${e.id}").path
        if (listOf("$private.part", "$private.audio.part").any { File(it).exists() || MultipartState.directory(File(it)).exists() }) return private
        val needsProcessing = e.audioUrl != null || e.protocol == StreamProtocol.HLS || e.extractAudio
        if (!needsProcessing) return legacy
        // Numbered parts, assembled streams, and the media muxer's output can coexist.
        val need = (e.totalBytes.coerceAtLeast(0) + e.audioTotalBytes.coerceAtLeast(0)) * 3 + 64L * 1024 * 1024
        return if (partsDir().usableSpace > need) private else legacy
    }

    private fun partsDir() = File(context.noBackupFilesDir, "parts").apply { mkdirs() }

    /** A photo post with music: its pictures and song fetched, then made into a video (see [SlideshowMaker]). */
    private suspend fun slideshow(e: DownloadEntity, target: File): File = withContext(Dispatchers.IO) {
        val headers = headersOf(e)
        val urls = Json.parseToJsonElement(e.slideImages!!).jsonArray.map { it.jsonPrimitive.content }
        val work = File(partsDir(), "task-${e.id}").apply { mkdirs() }
        try {
            val progress = TaskProgress(0, 0, e.totalBytes, -1)
            val photoCounters = ConcurrentHashMap<Int, AtomicLong>()
            val ticker = launch {
                while (isActive) {
                    delay(500)
                    progress.video.set(photoCounters.values.sumOf { it.get() })
                    publish(e.id, progress)
                }
            }
            val pictures: List<File>
            val music = File(work, "music")
            try {
                pictures = coroutineScope {
                    val pictureFiles = urls.mapIndexed { i, url -> async {
                        val file = File(work, "pic$i")
                        val counter = AtomicLong().also { photoCounters[i] = it }
                        transport.fetch(url, headers, file, settings.current().downloadParts, counter, AtomicLong(-1), progress.meter)
                        file
                    } }
                    val song = async { transport.fetch(e.url, headers, music, settings.current().downloadParts, progress.audio, progress.audioTotal, progress.meter) }
                    val result = pictureFiles.awaitAll()
                    song.await()
                    result
                }
            } finally { ticker.cancelAndJoin() }
            dao.updateStatus(e.id, DownloadStatus.MERGING)
            notifier.refresh(true)
            val out = mergeLock.withLock { SlideshowMaker.make(context, pictures, music, File(work, "out.mp4")) }
            publishFile(out, target).also {
                dao.get(e.id)?.let { cur -> dao.update(cur.copy(filePath = it.absolutePath, mimeType = "video/mp4", type = ContentType.VIDEO)) }
            }
        } finally {
            // Numbered ranges remain resumable when the slideshow is paused.
            if (currentCoroutineContext().isActive) work.deleteRecursively()
        }
    }

    /** Keep every successful sidecar even when a different language or the optional MP4 pass fails. */
    private suspend fun saveCaptions(page: String, video: File, selection: String?) {
        runCatching {
            val tracks = SubtitleFiles.selected(media.details(page).subtitles, selection, settings.current().subtitleLanguages)
            val files = mutableListOf<Pair<String, File>>()
            for (track in tracks) runCatching {
                val vtt = http.newCall(okhttp3.Request.Builder().url(track.url).build()).execute().use { r -> if (r.isSuccessful) r.body.string() else null }
                    ?: return@runCatching
                val srt = SubtitleFiles.vttToSrt(vtt).takeIf { it.isNotBlank() } ?: return@runCatching
                val suffix = if (track.autoGenerated && tracks.any { !it.autoGenerated && it.language == track.language }) "-auto" else ""
                val file = File(video.parentFile, SubtitleFiles.nameFor(video.name, track.language + suffix))
                file.writeText(srt, Charsets.UTF_8)
                files += track.language to file
            }.onFailure { android.util.Log.w(TAG, "Caption ${track.language} not saved: $it") }
            if (settings.current().embedSubtitles) Mp4Subtitles.embed(video, files)
        }.onFailure { android.util.Log.w(TAG, "Captions not saved: $it") }
    }

    /** Merges / remuxes / renames the finished parts into the final file, which is returned (its extension may change). */
    private suspend fun finish(e: DownloadEntity, target: File, base: String): File {
        val videoPart = File("$base.part")
        val audioPart = File("$base.audio.part")
        if (headersOf(e).containsKey(MUSIC_INTENT_HEADER)) return moveFile(videoPart, target)
        val isPrivate = base != e.filePath
        val isHls = e.protocol == StreamProtocol.HLS
        // Intermediate results stay next to the parts; only the finished file is moved to the download folder.
        val work = if (isPrivate) File("$base.out.${target.extension}") else target
        val videoOut = if (e.extractAudio) File("$base.video.mp4") else work
        val wantMp3 = target.extension.equals("mp3", ignoreCase = true)
        // FLAC, WAV, AAC or Opus chosen: made from the site's audio once it's here.
        val wantOther = target.extension.lowercase() in AudioConverter.TYPES
        if (e.audioUrl != null || isHls || e.extractAudio || wantMp3 || wantOther) {
            dao.updateStatus(e.id, DownloadStatus.MERGING)
            notifier.refresh(true)
        }
        val started = System.currentTimeMillis()
        var out = mergeLock.withLock { when {
            e.audioUrl != null -> MediaMerger.merge(videoPart, audioPart, videoOut).also { videoPart.delete(); audioPart.delete() }
            isHls -> try {
                // HLS arrives as MPEG-TS / fragmented MP4 pieces; package it as a regular MP4.
                MediaMerger.remux(videoPart, videoOut).also { videoPart.delete() }
            } catch (ex: Exception) {
                if (ex is CancellationException || e.extractAudio) throw ex
                moveFile(videoPart, if (isPrivate) File("$base.ts") else uniqueSibling(target, "ts"))
            }
            else -> moveFile(videoPart, videoOut)
        } }
        if (e.extractAudio) {
            // "Audio only" from a website video: keep just the sound track.
            val src = out
            try { out = mergeLock.withLock { MediaMerger.extractAudio(src, work) } } finally { if (src != out) src.delete() }
        }
        // MP3 chosen: the site's audio (AAC, Opus…) is converted on the phone.
        if (wantMp3) {
            // "MP3 320K" → 320 kbps (192 when the label has no number).
            val kbps = e.quality?.let { Regex("""(\d{2,3})K""").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 192
            out = mergeLock.withLock { audio.toMp3(out, work, kbps) }
            if (!isPrivate && out != target) out = moveFile(out, target)
        }
        if (wantOther) {
            val made = File(work.parentFile, work.nameWithoutExtension + ".converting." + target.extension)
            val src = out
            mergeLock.withLock { AudioConverter.convert(src, made) }
            src.delete()
            out = moveFile(made, work)
        }
        // Removed or paused while processing: don't drop an untracked file into the download folder.
        if (!currentCoroutineContext().isActive) { out.delete(); throw CancellationException("Stopped") }
        if (isPrivate) out = publishFile(out, target)
        android.util.Log.i(TAG, "Post-processing took ${System.currentTimeMillis() - started} ms")
        val mime = when (out.extension.lowercase()) {
            "webm" -> if (e.extractAudio || e.mimeType.startsWith("audio/")) "audio/webm" else "video/webm"
            "m4a" -> "audio/mp4"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "aac" -> "audio/aac"
            "opus" -> "audio/ogg"
            "ts" -> "video/mp2t"
            "mp4" -> if (e.mimeType.startsWith("audio/")) e.mimeType else "video/mp4"
            else -> e.mimeType
        }
        dao.get(e.id)?.let {
            dao.update(it.copy(filePath = out.absolutePath, mimeType = mime, type = if (e.extractAudio) ContentType.AUDIO else ContentType.fromMime(mime)))
        }
        return out
    }

    /** Moves a finished file from private storage to the download folder under [target]'s name (its own extension). */
    /** QuickTube's description, address and tags in a finished video (MP4) or photo (JPEG); other files are left as they are. */
    private fun brand(file: File, title: String) {
        val started = System.currentTimeMillis()
        val ok = runCatching {
            when (file.extension.lowercase()) {
                "mp4", "m4v", "mov", "m4a", "mp3" -> AudioTags.write(file, AudioTags.Tags(title, null, null))
                "jpg", "jpeg" -> {
                    android.media.ExifInterface(file.path).apply {
                        setAttribute(android.media.ExifInterface.TAG_IMAGE_DESCRIPTION, Branding.DESCRIPTION)
                        setAttribute(android.media.ExifInterface.TAG_SOFTWARE, Branding.ENCODER)
                        if (Branding.URL.isNotBlank()) setAttribute(android.media.ExifInterface.TAG_COPYRIGHT, Branding.URL)
                        setAttribute(android.media.ExifInterface.TAG_USER_COMMENT, Branding.KEYWORDS.joinToString(", "))
                    }.saveAttributes()
                    true
                }
                else -> false
            }
        }.onFailure { android.util.Log.w("DownloadEngine", "Branding failed: $it") }.getOrDefault(false)
        android.util.Log.i("DownloadEngine", "Branded ${file.name}: $ok in ${System.currentTimeMillis() - started} ms")
    }

    private fun publishFile(src: File, target: File): File {
        val dest = if (src.extension == target.extension) target else uniqueSibling(target, src.extension)
        return moveFile(src, dest)
    }

    /** Rename, or copy + delete across file systems. */
    private fun moveFile(src: File, dest: File): File {
        if (dest.exists()) dest.delete()
        if (src.renameTo(dest)) return dest
        try {
            src.inputStream().use { i -> dest.outputStream().use { o -> i.copyTo(o, 1 shl 20) } }
        } catch (e: IOException) {
            dest.delete()
            throw IOException("Could not save file: ${e.message}")
        }
        src.delete()
        return dest
    }

    private fun uniqueSibling(target: File, ext: String): File {
        val base = target.nameWithoutExtension
        var f = File(target.parentFile, "$base.$ext")
        var n = 1
        while (f.exists()) f = File(target.parentFile, "$base (${n++}).$ext")
        return f
    }

    /** Removes every partial and intermediate file of a task, wherever it was downloading. */
    private fun deleteParts(e: DownloadEntity) = com.shslabs.shstube.core.common.PartFiles.delete(e.filePath, e.id, partsDir())

    private fun probeDurationSec(file: File): Long = runCatching {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            (r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: -1000) / 1000
        } finally { r.release() }
    }.getOrDefault(-1)

    private fun friendlyError(e: Throwable) = when {
        e is HttpStatusException && (e.code == 401 || e.code == 403) -> "Link expired or login required"
        e is HttpStatusException && e.code == 404 -> "File not found"
        e is UnsupportedCodecException -> e.message
        e is java.net.UnknownHostException -> "No internet connection"
        e is java.net.SocketTimeoutException -> "Connection timed out"
        e.message?.contains("ENOSPC") == true -> "Not enough storage"
        e is OutOfMemoryError -> "Not enough memory to process this video"
        else -> com.shslabs.shstube.core.common.DownloadErrors.friendly(e.message)
    }

    private fun headersOf(e: DownloadEntity): Map<String, String> = e.headers?.let { h ->
        Json.parseToJsonElement(h).jsonObject.mapValues { it.value.jsonPrimitive.content }
    }.orEmpty()

    /**
     * Re-extracts the page and stores fresh links for the closest matching format. With [compatibleOnly] the
     * current format is skipped (it couldn't be saved) and the partial files are discarded.
     */
    private suspend fun refreshUrls(e: DownloadEntity, compatibleOnly: Boolean): DownloadEntity? {
        musicGate.refresh(e)?.let { updated ->
            if (compatibleOnly) return null // No conversion or representation substitution for provider music.
            dao.update(updated)
            return updated
        }
        val page = e.pageUrl ?: return null
        val headers = headersOf(e)
        var pageHeaders = emptyMap<String, String>()
        val rawOptions = if (media.canExtract(page)) {
            runCatching { media.details(page, forceRefresh = true).options }.getOrNull()
        } else {
            universal?.takeIf { it.isReady }?.let { u ->
                runCatching { u.extractFresh(page, headers) }.getOrNull()?.also { pageHeaders = it.headers }?.options
            }
        } ?: return null
        val groups = rawOptions.mapNotNull { it.itemId }.distinct()
        val selectedItem = rawOptions.firstOrNull { it.url == e.url || it.audioUrl == e.audioUrl && e.audioUrl != null }?.itemId
        // Without a persisted carousel item id, a changed signed URL cannot identify the requested child.
        if (groups.size > 1 && selectedItem == null) return null
        val options = if (selectedItem != null) rawOptions.filter { it.itemId == selectedItem } else rawOptions
        val height = e.quality?.substringBefore('p')?.trim()?.toIntOrNull()
        val sameKind = when {
            e.extractAudio -> options.filter { it.extractAudio }.ifEmpty { options.filter { it.mimeType.startsWith("video/") } }
            e.mimeType.startsWith("audio/") -> options.filter { it.mimeType.startsWith("audio/") && !it.extractAudio }
            else -> options.filter { it.mimeType.startsWith("video/") && !it.extractAudio }
        }
        // Fresh links always differ, so the format that couldn't be saved is recognised by what it is.
        val failed = { o: com.shslabs.shstube.core.model.DownloadOption ->
            o.ext == e.filePath.substringAfterLast('.') && o.protocol == e.protocol && (o.audioUrl != null) == (e.audioUrl != null) &&
                (height == null || o.height == height)
        }
        val candidates = if (compatibleOnly) sameKind.filterNot(failed).ifEmpty { sameKind.filter { it.url != e.url && !failed(it) } } else sameKind
        // Options are listed worst to best, so a tie (e.g. sizes unknown) goes to the better one.
        val option = (if (height != null) candidates.withIndex().minByOrNull { (i, o) -> kotlin.math.abs(o.height - height) * 1000L - i }?.value else null)
            ?: candidates.firstOrNull { o -> e.quality?.let { q -> o.title.contains(q) } == true }
            ?: candidates.firstOrNull()
            ?: return null
        val merged = linkedMapOf<String, String>()
        for (source in listOf(headers, pageHeaders, option.headers)) source.forEach { (name, value) ->
            merged.keys.firstOrNull { it.equals(name, true) }?.let(merged::remove)
            merged[name] = value
        }
        val mergedHeaders = merged.takeIf { it.isNotEmpty() }
            ?.let { h -> JsonObject(h.mapValues { JsonPrimitive(it.value) }).toString() }
        val cur = dao.get(e.id) ?: e
        val sameFormat = !compatibleOnly && option.protocol == cur.protocol && (option.audioUrl != null) == (cur.audioUrl != null)
        val quality = if (height != null && option.height > 0) "${option.height}p" else cur.quality
        // Another quality is saved under its own name: "Title(1080p).mp4", never the "(2160p)" first asked for.
        val path = cur.quality?.takeIf { compatibleOnly && !sameFormat && quality != it && cur.filePath.contains("($it)") }
            ?.let { cur.filePath.replace("($it)", "($quality)") }
            ?.takeIf { !File(it).exists() && dao.countWithPath(it) == 0 } ?: cur.filePath
        val updated = cur.copy(
            url = option.url, audioUrl = option.audioUrl, protocol = option.protocol, headers = mergedHeaders ?: cur.headers,
            quality = quality, filePath = path,
            totalBytes = if (sameFormat) cur.totalBytes else option.sizeBytes,
            audioTotalBytes = if (option.audioUrl == null) -1 else if (sameFormat) cur.audioTotalBytes else option.audioSizeBytes,
            downloadedBytes = if (sameFormat) cur.downloadedBytes else 0,
            audioDownloadedBytes = if (sameFormat) cur.audioDownloadedBytes else 0,
        )
        if (!sameFormat) deleteParts(cur)
        dao.update(updated)
        return updated
    }

    private fun request(url: String, headers: Map<String, String>, range: String?) =
        ParallelHttpDownloader.request(url, headers, range)

    private suspend fun fetch(url: String, isAudio: Boolean, part: File, headers: Map<String, String>, p: TaskProgress) {
        transport.fetch(url, headers, part, settings.current().downloadParts, p.counter(isAudio), p.totalOf(isAudio), p.meter) {
            if (isAudio) p.audioChunks = it else p.videoChunks = it
        }
    }

    private suspend fun fetchHls(url: String, isAudio: Boolean, part: File, headers: Map<String, String>, p: TaskProgress) {
        DiskHlsDownloader(hls, transport, transfers) { limiter.consume(it) }.fetch(url, headers, part, isAudio, p, settings.current().downloadParts)
    }

    /** Keeps total throughput of all downloads under the configured limit (0 = unlimited). Shared by every connection. */
    private class RateLimiter(private val limit: suspend () -> Long) {
        private val lock = Any()
        private var windowStart = System.currentTimeMillis()
        private var bytes = 0L
        @Volatile private var cached = 0L
        @Volatile private var cachedAt = 0L

        suspend fun consume(n: Int) {
            val now = System.currentTimeMillis()
            if (now - cachedAt > 1000) { cachedAt = now; cached = limit() }
            val l = cached
            if (l <= 0) return
            val wait = synchronized(lock) {
                bytes += n
                val elapsed = System.currentTimeMillis() - windowStart
                val expected = bytes * 1000 / l
                if (elapsed > 1000 && expected <= elapsed) { windowStart = System.currentTimeMillis(); bytes = 0 }
                expected - elapsed
            }
            if (wait > 0) delay(wait)
        }
    }

    companion object {
        private const val TAG = "DownloadEngine"
        /** Network transfers in flight across all downloads. */
        private const val TRANSFERS = 12
    }
}
