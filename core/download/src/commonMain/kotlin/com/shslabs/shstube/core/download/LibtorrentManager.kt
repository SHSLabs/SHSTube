package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.database.DownloadDao
import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadStatus
import com.shslabs.shstube.core.model.DownloadTask
import java.io.File
import java.io.FileOutputStream
import java.net.URLConnection
import java.util.Properties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.BDecodeNode
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.CacheFlushedAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.TrackerErrorAlert
import org.libtorrent4j.alerts.TrackerReplyAlert
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.settings_pack

/** All native controls and filesystem publication are serialized off the main thread. */
internal class LibtorrentManager(
    private val platform: TorrentPlatform,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val downloads: DownloadDao,
) : TorrentManager {
    private val lock = Mutex()
    private val mutableState = MutableStateFlow(TorrentSession())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, _ ->
        mutableState.update { it.copy(error = "Couldn't save torrent state. Pause and retry.") }
    })
    override val state: StateFlow<TorrentSession> = mutableState
    private var session: SessionManager? = null
    private var polling = false
    private var discoveryEnabled = false
    private var lastMobile: Boolean? = null
    private var lastCheckpoint = System.nanoTime()
    private var lastSessionCheckpoint = System.nanoTime()
    private val publicationSlots = kotlinx.coroutines.sync.Semaphore(1)
    private val downloadStore = TorrentDownloadStore(downloads)
    private val entries = linkedMapOf<String, Transfer>()

    private class Transfer(val id: String, val handle: TorrentHandle, val directory: File, val properties: Properties) {
        var paused: Boolean
            get() = properties.getProperty("paused", "false").toBoolean()
            set(value) { properties.setProperty("paused", value.toString()) }
        var published: Boolean
            get() = properties.getProperty("published", "false").toBoolean()
            set(value) { properties.setProperty("published", value.toString()) }
        var flushing = false
        var flushed = false
        var error: String? = null
        var admitted = false
        var nativeFailure = false
        var metadataValidated = false
        var fallbackConsidered = false
        var trackerError: String? = null
        var lastAnnounce = 0L
        var publication: Job? = null
    }

    override suspend fun start() = control {
        // DownloadEngine starts with the Application. Avoid loading JNI, opening sockets and
        // polling Room on every launch when there is nothing to restore. Both add paths call
        // ensureStarted themselves, under this same lock.
        if (session == null && platform.stateDirectory.listFiles()?.none { it.isDirectory && HASH.matches(it.name) } != false) {
            mutableState.update { it.copy(starting = false, offline = !platform.connected()) }
            return@control
        }
        ensureStarted()
        refresh()
    }

    override suspend fun addMagnet(link: String) = control {
        val input = link.trim()
        require(input.startsWith("magnet:?", ignoreCase = true)) { "Paste a magnet link beginning with magnet:?." }
        ensureStarted()
        val params = try {
            AddTorrentParams.parseMagnetUri(input)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("That magnet link has no valid torrent hash.")
        }
        add(params)
    }

    override suspend fun addTorrent(bytes: ByteArray) = control {
        require(bytes.isNotEmpty() && bytes.size <= MAX_TORRENT_BYTES) { "Choose a .torrent file smaller than 16 MB." }
        ensureStarted()
        val params = try {
            val node = BDecodeNode.bdecode(bytes)
            val error = error_code()
            val loaded = AddTorrentParams(libtorrent.load_torrent_parsed(node.swig(), error, org.libtorrent4j.swig.load_torrent_limits()))
            require(error.value() == 0)
            // Keep the bencoded buffer alive until native parsing is finished.
            node.buffer()
            loaded
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("That file is not a valid .torrent file.")
        }
        val info = params.torrentInfo
        require(info != null && info.isValid) { "That file is not a valid .torrent file." }
        validateFiles(info, platform.stagingDirectory)
        add(params)
    }

    override suspend fun pause(id: String) = control {
        entry(id).let { transfer ->
            transfer.paused = true
            transfer.handle.pause()
            saveProperties(transfer)
            transfer.handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT.or_(TorrentHandle.FLUSH_DISK_CACHE))
        }
        session?.let { saveSession(it) }
        refresh()
    }

    override suspend fun resume(id: String) = control {
        entry(id).let { transfer ->
            if (transfer.publication?.isActive == true) return@let
            transfer.error = null
            transfer.nativeFailure = false
            transfer.admitted = false
            transfer.flushing = false
            transfer.flushed = false
            transfer.metadataValidated = false
            transfer.paused = false
            saveProperties(transfer)
            transfer.handle.unsetFlags(TorrentFlags.UPLOAD_MODE)
            // Admission in refresh owns resume, including the device/network torrent budget.
        }
        refresh()
    }

    override suspend fun remove(id: String) = control {
        val transfer = entry(id)
        // Removing never deletes published files or lets a delayed resume alert recreate this entry.
        transfer.publication?.cancel()
        session?.remove(transfer.handle)
        entries.remove(id)
        downloadStore.remove(id)
        transfer.directory.deleteRecursively()
        File(platform.stagingDirectory, id).deleteRecursively()
        refresh()
    }

    override suspend fun pauseAll() = control {
        entries.values.filterNot { it.published }.forEach { transfer ->
            transfer.paused = true
            transfer.handle.pause()
            saveProperties(transfer)
            transfer.handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT.or_(TorrentHandle.FLUSH_DISK_CACHE))
        }
        session?.let { saveSession(it) }
        refresh()
    }

    private suspend fun ensureStarted() {
        if (session?.isRunning == true) return
        platform.loadNativeLibrary()
        check(platform.stateDirectory.mkdirs() || platform.stateDirectory.isDirectory) { "Torrent storage is unavailable." }
        check(platform.stagingDirectory.mkdirs() || platform.stagingDirectory.isDirectory) { "Torrent storage is unavailable." }
        val engine = SessionManager()
        engine.addListener(object : AlertListener {
            override fun types() = intArrayOf(
                AlertType.SAVE_RESUME_DATA.swig(), AlertType.CACHE_FLUSHED.swig(),
                AlertType.TRACKER_ERROR.swig(), AlertType.TRACKER_REPLY.swig(),
            )
            override fun alert(alert: Alert<*>) {
                // Alert-backed JNI objects are only valid during this callback. Copy data before returning.
                try {
                    when (alert) {
                        is SaveResumeDataAlert -> {
                            val id = alert.handle().infoHash().toHex()
                            val bytes = AddTorrentParams.writeResumeDataBuf(alert.params())
                            scope.launch { lock.withLock {
                                entries[id]?.let { atomicWrite(File(it.directory, "resume"), bytes) }
                            } }
                        }
                        is CacheFlushedAlert -> {
                            val id = alert.handle().infoHash().toHex()
                            scope.launch { lock.withLock { entries[id]?.flushed = true } }
                        }
                        is TrackerErrorAlert -> {
                            val id = alert.handle().infoHash().toHex()
                            // Do not expose the URL: private tracker addresses can contain passkeys.
                            val problem = "Tracker announce failed (${alert.error().value}). Native retry is scheduled."
                            scope.launch { lock.withLock { entries[id]?.trackerError = problem } }
                        }
                        is TrackerReplyAlert -> {
                            val id = alert.handle().infoHash().toHex()
                            scope.launch { lock.withLock { entries[id]?.trackerError = null } }
                        }
                    }
                } catch (_: Exception) {
                    mutableState.update { it.copy(error = "Couldn't save torrent state. Pause and retry.") }
                }
            }
        })
        try {
            val saved = File(platform.stateDirectory, "session")
            val params = try {
                if (saved.isFile && saved.length() in 1..MAX_TORRENT_BYTES.toLong()) SessionParams(saved) else SessionParams()
            } catch (_: Exception) { SessionParams() }
            // Restore DHT nodes, but never let saved settings restore old throughput/discovery limits.
            params.settings = TorrentPolicy.settings().apply {
                setBoolean(settings_pack.bool_types.enable_dht.swigValue(), false)
                setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), false)
                setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
                setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
            }
            // libtorrent 2.x removed the old cache_size setting. Use POSIX I/O (no mmap piece cache),
            // bounded queued writes/peer buffers, and the OS-reclaimable page cache, not a fake 1.x knob.
            params.setPosixDiskIO()
            params.swig().flags = org.libtorrent4j.SessionHandle.PAUSED // start paused; refresh applies network policy.
            engine.start(params)
            session = engine
            discoveryEnabled = false
            lastMobile = platform.mobile()
            platform.stateDirectory.listFiles()?.filter { it.isDirectory && HASH.matches(it.name) }?.forEach { directory ->
                try {
                    val error = error_code()
                    val native = libtorrent.read_resume_data_ex(Vectors.bytes2byte_vector(File(directory, "resume").readBytes()), error)
                    check(error.value() == 0)
                    val properties = Properties().apply {
                        File(directory, "transfer.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
                    }
                    attach(AddTorrentParams(native), directory, properties)
                } catch (_: Exception) {
                    mutableState.update { it.copy(error = "A saved torrent couldn't be restored. Other torrents are still available.") }
                }
            }
            mutableState.update { it.copy(starting = false) }
            if (!polling) {
                polling = true
                scope.launch {
                    while (isActive) {
                        delay(1_000)
                        control(clearError = false) { refresh() }
                    }
                }
            }
        } catch (error: Throwable) {
            session = null
            platform.setDiscoveryActive(false)
            engine.stop()
            throw error
        }
    }

    private suspend fun add(params: AddTorrentParams) {
        val id = params.infoHashes.best.toHex()
        require(HASH.matches(id)) { "That torrent has no valid hash." }
        require(id !in entries) { "This torrent is already in the list." }
        val directory = File(platform.stateDirectory, id)
        check(directory.mkdirs() || directory.isDirectory) { "Couldn't save this torrent." }
        val properties = Properties()
        val destination = platform.downloadDirectory(settings.current().downloadDir)
        properties.setProperty("destination", File(destination, "Torrents/$id").absolutePath)
        params.savePath = File(platform.stagingDirectory, id).absolutePath
        atomicWrite(File(directory, "resume"), AddTorrentParams.writeResumeDataBuf(params))
        val transfer = attach(params, directory, properties)
        saveProperties(transfer)
        refresh()
    }

    private fun attach(params: AddTorrentParams, directory: File, properties: Properties): Transfer {
        val id = params.infoHashes.best.toHex()
        require(HASH.matches(id) && id == directory.name) { "Invalid saved torrent." }
        val stage = File(platform.stagingDirectory, id)
        check(stage.mkdirs() || stage.isDirectory) { "Torrent storage is unavailable." }
        params.savePath = stage.absolutePath
        // Attach paused to avoid opening peers before network policy and admission are checked.
        // Native private-torrent restrictions still take precedence over discovery flags.
        params.flags = params.flags.and_(TorrentFlags.AUTO_MANAGED.inv())
            .and_(TorrentFlags.DISABLE_DHT.inv()).and_(TorrentFlags.DISABLE_LSD.inv())
            .and_(TorrentFlags.DISABLE_PEX.inv()).and_(TorrentFlags.SEQUENTIAL_DOWNLOAD.inv())
            .or_(TorrentFlags.PAUSED)
        // Most connected peers may be choked. HTTP range count must not limit swarm discovery.
        params.maxConnections = TorrentPolicy.torrentConnections()
        params.maxUploads = TorrentPolicy.uploadSlots()
        params.downloadLimit = 0
        params.uploadLimit = 0
        val error = error_code()
        val handle = TorrentHandle(checkNotNull(session).swig().add_torrent(params.swig(), error))
        check(error.value() == 0 && handle.isValid) { "The torrent engine couldn't add this transfer." }
        return Transfer(id, handle, directory, properties).also { entries[id] = it }
    }

    private suspend fun refresh() {
        val engine = session ?: return
        val config = settings.current()
        val offline = !platform.connected()
        val mobile = platform.mobile()
        val blocked = offline || (!config.allowMobileData && mobile)
        val now = System.nanoTime() / 1_000_000
        val admitted = entries.values.filter {
            !it.paused && !it.published && !it.flushing && !it.nativeFailure && it.error == null
        }.take(if (blocked) 0 else TorrentPolicy.activeLimit()).map { it.id }.toSet()
        val wasPaused = engine.isPaused
        val networkChanged = lastMobile != null && lastMobile != mobile
        lastMobile = mobile
        if (blocked && !wasPaused) engine.pause()
        val running = admitted.isNotEmpty()
        platform.setDiscoveryActive(running)
        // An idle session must not keep doing DHT/LSD/NAT discovery after all jobs finish or pause.
        if (running != discoveryEnabled) {
            if (discoveryEnabled) saveSession(engine) // Preserve routing nodes before stopping DHT.
            engine.applySettings(org.libtorrent4j.SettingsPack().apply {
                setBoolean(settings_pack.bool_types.enable_dht.swigValue(), running)
                setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), running)
                setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), running)
                setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), running)
            })
            discoveryEnabled = running
        }
        if (!blocked && wasPaused) engine.resume()
        if (!blocked && (wasPaused || networkChanged)) engine.reopenNetworkSockets()
        val items = entries.values.map { transfer ->
            val shouldRun = transfer.id in admitted
            if (shouldRun && (!transfer.admitted || wasPaused || networkChanged)) {
                transfer.handle.resume()
                announce(transfer, now)
            } else if (!shouldRun && transfer.admitted) {
                transfer.handle.pause()
            }
            transfer.admitted = shouldRun
            val status = transfer.handle.status(
                TorrentHandle.QUERY_NAME.or_(TorrentHandle.QUERY_DISTRIBUTED_COPIES)
                    .or_(TorrentHandle.QUERY_ACCURATE_DOWNLOAD_COUNTERS),
            )
            val nativeError = status.errorCode().takeIf { it.isError }?.message
            transfer.nativeFailure = nativeError != null
            if (status.hasMetadata() && !transfer.published && transfer.error == null && nativeError == null) {
                try {
                    val info = transfer.handle.torrentFile()
                    if (!transfer.metadataValidated) {
                        validateFiles(info, File(platform.stagingDirectory, transfer.id))
                        transfer.metadataValidated = true
                    }
                    if (!transfer.fallbackConsidered) {
                        transfer.fallbackConsidered = true
                        if (TorrentPolicy.mayAddFallback(true, info.isPrivate, transfer.handle.trackers().isNotEmpty())) {
                            TorrentPolicy.fallbackTrackers.forEachIndexed { index, url ->
                                transfer.handle.addTracker(AnnounceEntry(url).apply { tier(index.toShort()) })
                            }
                            if (shouldRun) announce(transfer, now)
                        }
                    }
                    if (status.isFinished) {
                        if (!transfer.flushing) {
                            transfer.flushing = true
                            transfer.handle.pause()
                            transfer.handle.flushCache()
                        }
                        if (transfer.flushed && transfer.publication == null) {
                            transfer.publication = scope.launch {
                                try {
                                    publicationSlots.withPermit { publish(transfer, info) }
                                } catch (error: Exception) {
                                    if (error is CancellationException) throw error
                                    lock.withLock {
                                        if (entries[transfer.id] === transfer) {
                                            transfer.error = "Couldn't save torrent files. Check free space and tap Resume to retry."
                                            transfer.flushing = false
                                            transfer.flushed = false
                                        }
                                    }
                                } finally {
                                    withContext(NonCancellable) {
                                        lock.withLock {
                                            if (entries[transfer.id] === transfer) transfer.publication = null
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    transfer.error = "Couldn't save torrent files. Check free space and tap Resume to retry."
                    transfer.handle.pause()
                }
            }
            val problem = transfer.error ?: nativeError?.let { "Torrent engine: $it" }
            val phase = when {
                problem != null -> TorrentPhase.ERROR
                transfer.published -> TorrentPhase.COMPLETED
                transfer.flushing -> TorrentPhase.SAVING
                transfer.paused -> TorrentPhase.PAUSED
                blocked -> TorrentPhase.WAITING_NETWORK
                !shouldRun -> TorrentPhase.QUEUED
                !status.hasMetadata() -> TorrentPhase.METADATA
                status.state() == TorrentStatus.State.CHECKING_FILES || status.state() == TorrentStatus.State.CHECKING_RESUME_DATA -> TorrentPhase.CHECKING
                else -> TorrentPhase.DOWNLOADING
            }
            TorrentTransfer(
                id = transfer.id, name = status.name().ifBlank { "Magnet ${transfer.id.take(12)}" },
                progress = status.progress().coerceIn(0f, 1f), downloadedBytes = status.totalWantedDone(),
                totalBytes = if (status.hasMetadata()) status.totalWanted() else -1,
                downloadBytesPerSecond = if (!shouldRun || transfer.flushing || transfer.published) 0 else status.downloadRate().toLong(),
                uploadBytesPerSecond = if (!shouldRun || transfer.flushing || transfer.published) 0 else status.uploadRate().toLong(),
                phase = phase, error = problem, peers = status.numPeers(), seeds = status.numSeeds(),
                availability = status.distributedCopies(), trackerError = transfer.trackerError,
            )
        }
        val active = entries.values.any { !it.paused && !it.published && !it.nativeFailure && it.error == null }
        platform.keepAlive(active)
        downloadStore.sync(items)
        engine.postSessionStats()
        mutableState.update { it.copy(
            torrents = items, starting = false, offline = offline,
            dhtNodes = engine.dhtNodes(), listenEndpoints = engine.listenEndpoints().toList(),
        ) }
        if (now - lastCheckpoint / 1_000_000 >= TorrentPolicy.CHECKPOINT_MILLIS) {
            entries.values.filter { it.admitted && !it.published && it.handle.needSaveResumeData() }.forEach {
                it.handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT.or_(TorrentHandle.ONLY_IF_MODIFIED))
            }
            lastCheckpoint = System.nanoTime()
        }
        if (discoveryEnabled && now - lastSessionCheckpoint / 1_000_000 >= TorrentPolicy.SESSION_CHECKPOINT_MILLIS) {
            saveSession(engine)
        }
    }

    private fun announce(transfer: Transfer, now: Long) {
        // Only on admission/reconnect/resume. Do not ignore tracker minimum intervals or poll announces.
        if (transfer.lastAnnounce != 0L && now - transfer.lastAnnounce < TorrentPolicy.REANNOUNCE_MILLIS) return
        transfer.handle.forceReannounce()
        transfer.handle.forceDHTAnnounce()
        transfer.handle.forceLSDAnnounce()
        transfer.lastAnnounce = now
    }

    private fun saveSession(engine: SessionManager) {
        if (!discoveryEnabled) return // Never replace a saved routing table with an idle/empty DHT.
        engine.saveState()?.let { atomicWrite(File(platform.stateDirectory, "session"), it) }
        lastSessionCheckpoint = System.nanoTime()
    }

    /** Copy I/O runs outside the control mutex; only publication commits take the mutex. */
    private suspend fun publish(transfer: Transfer, info: TorrentInfo) {
        val root = File(platform.stagingDirectory, transfer.id)
        val target = File(transfer.properties.getProperty("destination")
            ?: File(platform.downloadDirectory(settings.current().downloadDir), "Torrents/${transfer.id}").absolutePath)
        val files = info.files()
        for (index in 0 until files.numFiles()) {
            currentCoroutineContext().ensureActive()
            if (files.padFileAt(index)) continue
            val source = safeFile(root, files.filePath(index))
            check(source.isFile && source.length() == files.fileSize(index)) { "Incomplete torrent file." }
            val output = safeFile(target, files.filePath(index))
            check(output.parentFile?.mkdirs() == true || output.parentFile?.isDirectory == true)
            val key = "file.$index"
            val committed = lock.withLock { transfer.properties.getProperty(key) != null }
            if (!committed) {
                // A unique hidden temporary prevents remove/re-add from racing an old copy worker.
                val temporary = File.createTempFile(".${output.name.take(40)}.", ".torrent-part", output.parentFile)
                try {
                    source.inputStream().use { input -> FileOutputStream(temporary).use { out ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                        }
                        out.fd.sync()
                    } }
                    lock.withLock {
                        check(entries[transfer.id] === transfer) { "Torrent removed." }
                        currentCoroutineContext().ensureActive()
                        check(!output.exists()) { "A different file already exists at the destination." }
                        check(temporary.renameTo(output)) { "Couldn't publish torrent file." }
                        transfer.properties.setProperty(key, output.absolutePath)
                        saveProperties(transfer)
                    }
                } finally { temporary.delete() }
            }
            val mime = URLConnection.guessContentTypeFromName(output.name) ?: when (output.extension.lowercase()) {
                "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"; "flac" -> "audio/flac"; "opus" -> "audio/ogg"
                else -> "application/octet-stream"
            }
            lock.withLock {
                check(entries[transfer.id] === transfer) { "Torrent removed." }
                // Restart/import may have already registered this completed file.
                if (downloads.countWithPath(output.absolutePath) == 0) {
                    library.addLocalFile(DownloadTask(
                        title = output.nameWithoutExtension, pageUrl = null, sourceHost = "torrent", thumbnail = null,
                        url = output.toURI().toString(), audioUrl = null, filePath = output.absolutePath,
                        mimeType = mime, type = ContentType.fromMime(mime), quality = null,
                        totalBytes = output.length(), downloadedBytes = output.length(), status = DownloadStatus.COMPLETED,
                        completedAt = System.currentTimeMillis(),
                    ))
                }
            }
            platform.scan(output, mime)
        }
        lock.withLock {
            check(entries[transfer.id] === transfer) { "Torrent removed." }
            transfer.published = true
            saveProperties(transfer)
            transfer.handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT.or_(TorrentHandle.FLUSH_DISK_CACHE))
        }
    }

    private fun validateFiles(info: TorrentInfo, root: File) {
        val files = info.files()
        for (index in 0 until files.numFiles()) {
            safeFile(root, files.filePath(index))
            require(files.fileFlags(index).and_(org.libtorrent4j.FileStorage.FLAG_SYMLINK).to_int() == 0) {
                "Torrents containing symbolic links aren't supported."
            }
        }
    }

    private fun entry(id: String) = entries[id] ?: error("This torrent is no longer in the list.")
    private fun saveProperties(transfer: Transfer) {
        val buffer = java.io.ByteArrayOutputStream()
        transfer.properties.store(buffer, null)
        atomicWrite(File(transfer.directory, "transfer.properties"), buffer.toByteArray())
    }

    private suspend fun control(clearError: Boolean = true, action: suspend () -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (clearError) mutableState.update { it.copy(error = null) }
            try { action() } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (error !is Exception && error !is LinkageError) throw error
                mutableState.update { it.copy(starting = false, error = when (error) {
                    is LinkageError -> "The torrent engine couldn't load on this device."
                    is IllegalArgumentException -> error.message ?: "Invalid torrent."
                    else -> "The torrent engine couldn't complete the operation. Check storage and retry."
                }) }
            }
        }
    }

    companion object {
        const val MAX_TORRENT_BYTES = 16 * 1024 * 1024
        private val HASH = Regex("[0-9a-f]{40}")

        internal fun safeFile(root: File, path: String): File {
            require(!File(path).isAbsolute && path.isNotBlank() && !path.contains('\\')) { "Unsafe torrent file path." }
            val base = root.canonicalFile
            val file = File(base, path).canonicalFile
            require(file.path.startsWith(base.path + File.separator)) { "Unsafe torrent file path." }
            return file
        }

        private fun atomicWrite(file: File, bytes: ByteArray) {
            val temporary = File(file.parentFile, "${file.name}.tmp")
            FileOutputStream(temporary).use { it.write(bytes); it.fd.sync() }
            check(temporary.renameTo(file)) { "Couldn't save torrent state." }
        }
    }
}
