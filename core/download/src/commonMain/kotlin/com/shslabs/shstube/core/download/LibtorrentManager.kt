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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.BDecodeNode
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.CacheFlushedAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent

/** All native controls and filesystem publication are serialized off the main thread. */
internal class LibtorrentManager(
    private val platform: TorrentPlatform,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val downloads: DownloadDao,
) : TorrentManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val mutableState = MutableStateFlow(TorrentSession())
    override val state: StateFlow<TorrentSession> = mutableState
    private var session: SessionManager? = null
    private var polling = false
    private var ticks = 0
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
    }

    override suspend fun start() = control {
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
        refresh()
    }

    override suspend fun resume(id: String) = control {
        entry(id).let { transfer ->
            transfer.error = null
            transfer.paused = false
            saveProperties(transfer)
            transfer.handle.unsetFlags(TorrentFlags.UPLOAD_MODE)
            transfer.handle.resume()
        }
        refresh()
    }

    override suspend fun remove(id: String) = control {
        val transfer = entry(id)
        // Removing never deletes published files or lets a delayed resume alert recreate this entry.
        session?.remove(transfer.handle)
        entries.remove(id)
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
        refresh()
    }

    private fun ensureStarted() {
        if (session?.isRunning == true) return
        platform.loadNativeLibrary()
        check(platform.stateDirectory.mkdirs() || platform.stateDirectory.isDirectory) { "Torrent storage is unavailable." }
        check(platform.stagingDirectory.mkdirs() || platform.stagingDirectory.isDirectory) { "Torrent storage is unavailable." }
        val engine = SessionManager()
        engine.addListener(object : AlertListener {
            override fun types() = intArrayOf(AlertType.SAVE_RESUME_DATA.swig(), AlertType.CACHE_FLUSHED.swig())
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
                    }
                } catch (_: Exception) {
                    mutableState.update { it.copy(error = "Couldn't save torrent state. Pause and retry.") }
                }
            }
        })
        try {
            engine.start()
            session = engine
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
        params.flags = params.flags.and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv())
        if (properties.getProperty("paused").toBoolean() || properties.getProperty("published").toBoolean()) {
            params.flags = params.flags.or_(TorrentFlags.PAUSED)
        }
        val error = error_code()
        val handle = TorrentHandle(checkNotNull(session).swig().add_torrent(params.swig(), error))
        check(error.value() == 0 && handle.isValid) { "The torrent engine couldn't add this transfer." }
        return Transfer(id, handle, directory, properties).also { entries[id] = it }
    }

    private suspend fun refresh() {
        val engine = session ?: return
        val config = settings.current()
        val offline = !platform.connected()
        val blocked = offline || (!config.allowMobileData && platform.mobile())
        if (blocked && !engine.isPaused) engine.pause()
        if (!blocked && engine.isPaused) { engine.resume(); engine.reopenNetworkSockets() }
        engine.downloadRateLimit((config.speedLimitKbps.toLong() * 1024).coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
        val items = entries.values.map { transfer ->
            val status = transfer.handle.status(true)
            val nativeError = status.errorCode().takeIf { it.isError }?.message
            if (status.hasMetadata() && !transfer.published && transfer.error == null && nativeError == null) {
                try {
                    val info = transfer.handle.torrentFile()
                    validateFiles(info, File(platform.stagingDirectory, transfer.id))
                    if (status.isFinished) {
                        if (!transfer.flushing) {
                            transfer.flushing = true
                            transfer.handle.pause()
                            transfer.handle.flushCache()
                        }
                        if (transfer.flushed) publish(transfer, info)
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
                !status.hasMetadata() -> TorrentPhase.METADATA
                status.state() == TorrentStatus.State.CHECKING_FILES || status.state() == TorrentStatus.State.CHECKING_RESUME_DATA -> TorrentPhase.CHECKING
                else -> TorrentPhase.DOWNLOADING
            }
            TorrentTransfer(
                id = transfer.id, name = status.name().ifBlank { "Magnet ${transfer.id.take(12)}" },
                progress = status.progress().coerceIn(0f, 1f), downloadedBytes = status.totalWantedDone(),
                totalBytes = if (status.hasMetadata()) status.totalWanted() else -1,
                downloadBytesPerSecond = if (blocked || transfer.paused) 0 else status.downloadRate().toLong(),
                uploadBytesPerSecond = if (blocked || transfer.paused) 0 else status.uploadRate().toLong(),
                phase = phase, error = problem,
            )
        }
        val active = entries.values.any { !it.paused && !it.published && it.error == null }
        platform.keepAlive(active)
        mutableState.update { it.copy(torrents = items, starting = false, offline = offline) }
        if (++ticks % 15 == 0) entries.values.filterNot { it.published }.forEach {
            it.handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT.or_(TorrentHandle.FLUSH_DISK_CACHE))
        }
    }

    private suspend fun publish(transfer: Transfer, info: TorrentInfo) {
        val root = File(platform.stagingDirectory, transfer.id)
        val target = File(transfer.properties.getProperty("destination")
            ?: File(platform.downloadDirectory(settings.current().downloadDir), "Torrents/${transfer.id}").absolutePath)
        val files = info.files()
        for (index in 0 until files.numFiles()) {
            if (files.padFileAt(index)) continue
            val source = safeFile(root, files.filePath(index))
            check(source.isFile && source.length() == files.fileSize(index)) { "Incomplete torrent file." }
            val output = safeFile(target, files.filePath(index))
            check(output.parentFile?.mkdirs() == true || output.parentFile?.isDirectory == true)
            // Atomic rename hides partially copied files from startup folder import and gallery scans.
            val key = "file.$index"
            if (transfer.properties.getProperty(key) == null) {
                check(!output.exists()) { "A different file already exists at the destination." }
                val temporary = File(output.parentFile, ".${output.name}.torrent-part")
                source.inputStream().use { input -> FileOutputStream(temporary).use { out -> input.copyTo(out); out.fd.sync() } }
                check(temporary.renameTo(output)) { "Couldn't publish torrent file." }
                transfer.properties.setProperty(key, output.absolutePath)
                saveProperties(transfer)
            }
            val mime = URLConnection.guessContentTypeFromName(output.name) ?: when (output.extension.lowercase()) {
                "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"; "flac" -> "audio/flac"; "opus" -> "audio/ogg"
                else -> "application/octet-stream"
            }
            // Existing library import may have registered the same completed file after a process restart.
            if (downloads.countWithPath(output.absolutePath) == 0) {
                library.addLocalFile(DownloadTask(
                    title = output.nameWithoutExtension, pageUrl = null, sourceHost = null, thumbnail = null,
                    url = output.toURI().toString(), audioUrl = null, filePath = output.absolutePath,
                    mimeType = mime, type = ContentType.fromMime(mime), quality = null,
                    totalBytes = output.length(), downloadedBytes = output.length(), status = DownloadStatus.COMPLETED,
                    completedAt = System.currentTimeMillis(),
                ))
            }
            platform.scan(output, mime)
        }
        transfer.published = true
        saveProperties(transfer)
        transfer.handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT.or_(TorrentHandle.FLUSH_DISK_CACHE))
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
