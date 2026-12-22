package com.shslabs.shstube.core.downloadsheet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.download.DownloadManager
import com.shslabs.shstube.core.extractor.StreamCandidate
import com.shslabs.shstube.core.extractor.StreamResolver
import com.shslabs.shstube.core.extractor.UniversalExtractor
import com.shslabs.shstube.core.extractor.WebMediaFinder
import com.shslabs.shstube.core.model.DownloadOption
import com.shslabs.shstube.core.model.DownloadRequest
import com.shslabs.shstube.core.model.FormatKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async

data class SheetUi(
    val loading: Boolean = true,
    val error: String? = null,
    val title: String = "",
    val thumbnail: String? = null,
    val durationSec: Long = -1,
    val pageUrl: String? = null,
    val options: List<DownloadOption> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    val isLive: Boolean = false,
    /** Diagnostics shown under "Technical details" when nothing could be found. */
    val report: List<String> = emptyList(),
    /** [options] are a post's photos and videos (each one downloadable), not formats of one video. */
    val items: Boolean = false,
    /** A part of the video can be downloaded instead of all of it (YouTube videos). */
    val cuttable: Boolean = false,
    /** The site says the video was removed or is private: no point looking further. */
    val gone: Boolean = false,
    val captions: List<com.shslabs.shstube.core.model.SubtitleTrack> = emptyList(),
    val captionSelection: Set<String>? = null,
)

class DownloadSheetViewModel(
    private val media: MediaRepository,
    private val downloads: DownloadManager,
    private val web: WebMediaFinder,
    private val resolver: StreamResolver,
    private val universal: UniversalExtractor,
    private val analytics: com.shslabs.shstube.core.analytics.Analytics,
    private val http: okhttp3.OkHttpClient,
    private val links: LinkResolver,
) : ViewModel() {
    private val _ui = MutableStateFlow(SheetUi())

    init {
        // Every format shows its size: ask the server for any the site didn't report (one tiny request each).
        viewModelScope.launch {
            _ui.collect { s ->
                // Instagram supplies size metadata where available. Do not probe every quality (or the same video
                // again for audio extraction); the existing transfer probe obtains missing sizes when queued.
                val missing = s.options.filter { it.itemId == null && it.protocol == com.shslabs.shstube.core.model.StreamProtocol.HTTP &&
                    (it.sizeBytes <= 0 || it.audioUrl != null && it.audioSizeBytes <= 0) && it.id !in sizeChecked }
                if (missing.isEmpty()) return@collect
                sizeChecked += missing.map { it.id }
                val sized = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    missing.map { o ->
                        async {
                            o.copy(
                                sizeBytes = o.sizeBytes.takeIf { it > 0 } ?: remoteSize(o.url, s.headers + o.headers),
                                audioSizeBytes = o.audioUrl?.let { u -> o.audioSizeBytes.takeIf { it > 0 } ?: remoteSize(u, s.headers + o.headers) }
                                    ?: o.audioSizeBytes,
                            )
                        }
                    }.awaitAll().associateBy { it.id }
                }
                _ui.update { cur -> cur.copy(options = cur.options.map { sized[it.id] ?: it }) }
            }
        }
    }

    private val sizeChecked = mutableSetOf<String>()

    /** The target whose "no video here" was already counted (each link once). */
    private var reportedFor: SheetTarget? = null

    init {
        // Links that gave no video, by site and reason, so the sites that fail most can be fixed first.
        viewModelScope.launch {
            _ui.collect { s ->
                val t = loadedFor ?: return@collect
                if (s.loading || s.error == null || s.options.isNotEmpty() || s.isLive || reportedFor == t) return@collect
                reportedFor = t
                analytics.event(com.shslabs.shstube.core.analytics.Events.DOWNLOAD_FAILED, mapOf(
                    "stage" to "find",
                    "reason" to com.shslabs.shstube.core.common.DownloadStats.findReason(s.error),
                    "site" to (com.shslabs.shstube.core.common.DownloadStats.site(s.pageUrl) ?: "unknown"),
                    "platform" to com.shslabs.shstube.core.common.Urls.platformOf(s.pageUrl).name.lowercase(),
                ))
            }
        }
    }

    private fun remoteSize(url: String, headers: Map<String, String>): Long = runCatching {
        val req = okhttp3.Request.Builder().url(url).header("Range", "bytes=0-0")
            .apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        http.newBuilder().callTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build().newCall(req).execute().use { r ->
            r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.body.contentLength().takeIf { r.code == 200 }
        } ?: -1L
    }.getOrDefault(-1L)
    val ui: StateFlow<SheetUi> = _ui
    private var job: Job? = null
    private var loadedFor: SheetTarget? = null

    fun load(target: SheetTarget) {
        if (loadedFor == target && _ui.value.error == null) return
        loadedFor = target
        job?.cancel()
        when (target) {
            is SheetTarget.Direct -> _ui.value = SheetUi(
                loading = false, title = target.title, thumbnail = target.thumbnail,
                pageUrl = target.pageUrl, options = target.options, headers = target.headers, items = target.items,
                durationSec = target.durationSec?.toLong() ?: -1, report = target.report,
            )
            is SheetTarget.Sniffed -> {
                _ui.value = SheetUi(loading = true, title = target.title, thumbnail = target.thumbnail, pageUrl = target.pageUrl,
                    durationSec = target.durationSec?.toLong() ?: -1)
                job = viewModelScope.launch {
                    // A Facebook reel/video address names the one being watched: read that post itself. The page's
                    // own data and the files it loaded belong to every reel scrolled past.
                    val fbId = com.shslabs.shstube.core.extractor.FacebookReader.videoId(target.pageUrl)
                    if (fbId != null) {
                        // Both at once: the public page has the title and thumbnail (the signed-in one doesn't); the
                        // signed-in one also works for posts only friends can see.
                        val public = async { runCatching { universal.extract(target.pageUrl, emptyMap()) }.getOrNull()?.takeIf { it.options.isNotEmpty() } }
                        val signedIn = async { runCatching { universal.extract(target.pageUrl, target.headers) }.getOrNull()?.takeIf { it.options.isNotEmpty() } }
                        val mine = signedIn.await()
                        // The public read usually finishes first; don't wait long for it once the signed-in one is in.
                        val open = if (mine == null) public.await() else kotlinx.coroutines.withTimeoutOrNull(4000) { public.await() }
                        public.cancel()
                        val fb = open ?: mine
                        if (fb != null) {
                            val title = (open?.title ?: fb.title).takeUnless(com.shslabs.shstube.core.common.Urls::isGenericTitle)
                                // Never a pile of "Facebook video (1)", "(2)"…: the reel's own number tells them apart.
                                ?: "Facebook reel ${fbId.takeLast(8)}"
                            _ui.value = _ui.value.copy(
                                loading = false, options = fb.options, headers = if (fb === open) fb.headers else target.headers + fb.headers,
                                title = title, thumbnail = open?.thumbnail ?: fb.thumbnail ?: _ui.value.thumbnail,
                                durationSec = fb.durationSec?.toLong() ?: _ui.value.durationSec,
                                report = listOf("facebook post $fbId → ${fb.options.size} formats (${if (fb === open) "public" else "signed in"})"),
                            )
                            return@launch
                        }
                    }
                    val r = runCatching { resolver.resolveWithReport(target.candidates, target.headers, target.durationSec, target.pageFetch) }
                        .getOrElse { StreamResolver.Result(emptyList(), listOf("resolver: ${it.message}")) }
                    var options = r.options
                    var headers = target.headers
                    var report = r.report
                    var title = _ui.value.title
                    var thumb = _ui.value.thumbnail
                    if (options.isEmpty()) {
                        // Site-specific engine (1800+ sites) with the page's session.
                        val page = universal.extract(target.pageUrl, target.headers)
                        report = report + "yt-dlp → " + (page?.let { "${it.options.size} formats" } ?: "no result")
                        if (page != null && page.options.isNotEmpty()) {
                            options = page.options
                            headers = target.headers + page.headers
                            if (title.isBlank() || title == "video") title = page.title
                            thumb = thumb ?: page.thumbnail
                        }
                    }
                    _ui.value = _ui.value.copy(
                        loading = false, options = options, headers = headers, report = report, title = title, thumbnail = thumb,
                        error = if (options.isEmpty()) "Couldn't get this video. It may be protected (DRM) or still loading — let it play a few seconds and try again." else null,
                    )
                }
            }
            is SheetTarget.Page -> if (target.browserFirst) {
                // Nothing to look up here: the sheet's host opens the page in its browser at once (see DownloadSheetHost).
                _ui.value = SheetUi(loading = false, pageUrl = target.url, error = "Couldn't read this post. Open it in the SHS Tube browser.")
            } else {
                _ui.value = SheetUi(loading = true, title = target.preview?.title.orEmpty(), thumbnail = target.preview?.thumbnail, pageUrl = target.url)
                job = viewModelScope.launch {
                    // A failed look-up keeps the preview's title and picture.
                    val r = target.song?.let { song ->
                        val page = try { universal.extract(target.url) }
                            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (_: Exception) { null }
                        val formats = page?.options.orEmpty().filter { it.kind == FormatKind.AUDIO }
                        val result = if (formats.isNotEmpty()) SheetUi(loading = false, options = formats, headers = page?.headers.orEmpty())
                            else links.resolve(target.url).let { it.copy(options = it.options.filter { option -> option.kind == FormatKind.AUDIO }) }
                        val artist = song.credits.joinToString { it.name }
                        result.copy(pageUrl = target.url, title = if (artist.isBlank()) song.title else "$artist - ${song.title}",
                            thumbnail = song.artwork.firstOrNull()?.url ?: page?.thumbnail ?: result.thumbnail,
                            durationSec = song.durationMs?.div(1000) ?: result.durationSec,
                            error = if (result.options.isEmpty()) "No downloadable audio found" else null)
                    } ?: links.resolve(target.url)
                    _ui.value = if (r.error != null && r.title.isBlank()) r.copy(title = _ui.value.title, thumbnail = r.thumbnail ?: _ui.value.thumbnail) else r
                }
            }
        }
    }

    fun selectCaptions(values: Set<String>?) = _ui.update { it.copy(captionSelection = values) }

    fun retry() {
        val t = loadedFor ?: return
        loadedFor = null
        load(t)
    }

    /** The same video in this quality already downloaded or downloading (for the "download again?" question). */
    suspend fun existing(option: DownloadOption): com.shslabs.shstube.core.model.DownloadTask? {
        val s = _ui.value
        return runCatching { downloads.findExisting(option.toRequest(s.title, s.pageUrl, s.thumbnail, s.durationSec, s.headers)) }.getOrNull()
    }

    /** A post's chosen photos and videos, each its own download (numbered when there are several). */
    fun downloadItems(chosen: List<DownloadOption>) {
        val s = _ui.value
        chosen.forEach { o ->
            val itemIndex = s.options.map { it.itemId ?: it.id }.distinct().indexOf(o.itemId ?: o.id) + 1
            val title = if (chosen.size > 1) "${s.title} ($itemIndex)" else s.title
            analytics.event(com.shslabs.shstube.core.analytics.Events.DOWNLOAD_STARTED,
                mapOf("kind" to o.kind.name.lowercase(), "protocol" to o.protocol.name.lowercase(), "audio_only" to (o.kind == FormatKind.AUDIO)))
            downloads.submit(o.toRequest(title, s.pageUrl, o.thumbnail ?: s.thumbnail, s.durationSec, s.headers))
        }
    }

    /** [clip]: only this part of the video (ms), or null for all of it. */
    /** [startAfter] / [wifiOnly]: "Download later" (0 / false = now). */
    fun download(option: DownloadOption, clip: LongRange? = null, startAfter: Long = 0, wifiOnly: Boolean = false) {
        val s = _ui.value
        analytics.event(
            com.shslabs.shstube.core.analytics.Events.DOWNLOAD_STARTED,
            mapOf("kind" to option.kind.name.lowercase(), "protocol" to option.protocol.name.lowercase(), "audio_only" to option.extractAudio),
        )
        // Not viewModelScope: the share sheet's activity finishes the moment a format is tapped, which would
        // cancel the request before it's saved.
        val request = option.toRequest(s.title, s.pageUrl, s.thumbnail, s.durationSec, s.headers).copy(
            startAfter = startAfter, wifiOnly = wifiOnly, captionSelection = s.captionSelection?.joinToString(","))
        downloads.submit(if (clip == null) request else clipRequest(request, option, clip, s.durationSec))
    }
}

/** "1:23" / "1:02:03". */
internal fun clipTime(ms: Long): String {
    val t = ms.coerceAtLeast(0) / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** "83", "1:23", "1:02:03" → milliseconds; null when it isn't a time. */
internal fun parseClipTime(text: String): Long? {
    val parts = text.trim().split(':', '.').map { it.trim() }
    if (parts.isEmpty() || parts.size > 3 || parts.any { it.isEmpty() || it.any { c -> !c.isDigit() } || it.length > 4 }) return null
    return parts.fold(0L) { acc, p -> acc * 60 + p.toLong() } * 1000
}

/**
 * The request for a cut: its own file name ("Title (cut 1m23s-4m56s)"), the clip's duration, and sizes scaled to the
 * part being downloaded (the download progress uses them).
 */
internal fun clipRequest(request: DownloadRequest, option: DownloadOption, clip: LongRange, durationSec: Long): DownloadRequest {
    fun label(ms: Long): String {
        val t = ms / 1000
        val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
        return (if (h > 0) "${h}h" else "") + (if (h > 0 || m > 0) "${m}m" else "") + "${sec}s"
    }
    val share = if (durationSec > 0) ((clip.last - clip.first) / 1000.0 / durationSec).coerceIn(0.0, 1.0) else 1.0
    fun scaled(n: Long) = if (n > 0) (n * share).toLong().coerceAtLeast(1) else n
    return request.copy(
        title = "${request.title} (cut ${label(clip.first)}-${label(clip.last)})",
        clipStartMs = clip.first, clipEndMs = clip.last,
        durationSec = ((clip.last - clip.first) / 1000).coerceAtLeast(1),
        sizeBytes = scaled(option.sizeBytes), audioSizeBytes = scaled(option.audioSizeBytes),
    )
}

/**
 * A photo post's choices: "Video with sound" (the photos over the post's music, when it has some) and each photo.
 * Shown as the post's items, all ticked.
 */
fun photoPostOptions(photos: List<String>, music: String?): List<DownloadOption> = buildList {
    if (music != null) add(DownloadOption(
        id = "slides", kind = FormatKind.VIDEO, title = "Video with sound", info = "Photos with the post's music · MP4",
        ext = "mp4", mimeType = "video/mp4", url = music, images = photos, thumbnail = photos.first(),
    ))
    photos.forEachIndexed { i, p ->
        add(DownloadOption(
            id = "photo$i", kind = FormatKind.IMAGE, title = "Photo ${i + 1}", info = "JPG",
            ext = "jpg", mimeType = "image/jpeg", url = p, thumbnail = p,
        ))
    }
}
