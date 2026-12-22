package com.shslabs.shstube.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.download.DownloadManager
import com.shslabs.shstube.core.download.MediaMerger
import com.shslabs.shstube.core.media.PlayItem
import com.shslabs.shstube.core.media.PlayerController
import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadStatus
import com.shslabs.shstube.core.model.DownloadTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class LibraryUi(
    val active: List<DownloadTask> = emptyList(),
    val done: List<DownloadTask> = emptyList(),
    val filter: LibraryFilter = LibraryFilter.ALL,
    val query: String = "",
    val loaded: Boolean = false,
    val error: String? = null,
    /** How far each file was watched (0..1), by file path, from the playback history. */
    val watched: Map<String, Float> = emptyMap(),
    /** Counts use the same visible, completed records as the file list, before type and search filters. */
    val counts: Map<LibraryFilter, Int> = emptyMap(),
)

class LibraryViewModel(
    private val library: LibraryRepository,
    private val settings: com.shslabs.shstube.core.data.SettingsRepository,
    private val downloads: DownloadManager,
    private val player: PlayerController,
    private val gallery: com.shslabs.shstube.core.data.GalleryRepository,
    history: com.shslabs.shstube.core.data.PlaybackHistoryRepository,
    private val musicFiles: com.shslabs.shstube.core.data.music.MusicLocalFiles,
) : ViewModel() {
    val filter = MutableStateFlow(LibraryFilter.ALL)
    val query = MutableStateFlow("")
    /** Bumped to look at the disk again (files deleted by another app while QuickTube was in the background). */
    private val diskCheck = MutableStateFlow(0)
    private val reload = MutableStateFlow(0)

    /** Finished downloads whose file is still on the device; gone ones are listed under Settings → Deleted downloads. */
    private val present = combine(library.downloads, diskCheck) { all, _ ->
        all.filter { it.status != DownloadStatus.COMPLETED || File(it.filePath).exists() }
    }.flowOn(Dispatchers.IO)

    private val watched = history.entries.map { list ->
        list.filter { it.durationMs > 0 && it.positionMs > 0 }.associate { it.key to (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }
    }
    val speeds: StateFlow<Map<Long, Long>> = downloads.speeds
    val chunks = downloads.chunks

    val ui: StateFlow<LibraryUi> = combine(present, filter, query, watched) { all, f, q, w ->
        val visible = all.filter { !it.inVault && it.deletedAt == 0L }
        val completed = visible.filter { it.status == DownloadStatus.COMPLETED }
        val done = completed.filter(f::matches)
            .filter { q.isBlank() || it.title.contains(q, ignoreCase = true) }
        LibraryUi(
            active = visible.unfinishedDownloads(),
            done = done, filter = f, query = q, loaded = true, watched = w,
            counts = LibraryFilter.entries.associateWith { section -> completed.count(section::matches) },
        )
    }.retryWhen { cause, _ ->
        if (cause is CancellationException) return@retryWhen false
        val attempt = reload.value
        emit(LibraryUi(loaded = true, error = "Couldn't load downloads"))
        reload.first { it != attempt }
        true
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUi())

    init {
        player.onPositionSave = { id, pos ->
            id.removePrefix("dl:").toLongOrNull()?.let { viewModelScope.launch { library.savePosition(it, pos) } }
        }
    }

    fun recheckFiles() = diskCheck.update { it + 1 }
    fun reloadDownloads() = reload.update { it + 1 }

    /** An explicit Downloads tap always opens the selected file, even for provider recordings. */
    private suspend fun playNow(task: DownloadTask, audioOnly: Boolean = false) {
        val list = withContext(Dispatchers.IO) {
            fun playable(item: DownloadTask) = File(item.filePath).run { isFile && canRead() && length() > 0 }
            if (!playable(task)) throw java.io.IOException("The selected file is unavailable")
            ui.value.done.filter { it.type == task.type && playable(it) }
                .let { if (it.any { item -> item.id == task.id }) it else listOf(task) }
        }
        val items = withContext(Dispatchers.IO) {
            list.map { download ->
                val item = download.toPlayItem()
                if (download.type != ContentType.AUDIO) return@map item
                val track = if (download.pageUrl == null) null else try { musicFiles.trackForDownload(download.id) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                val tags = if (task.id == download.id) localTags(File(download.filePath)) else null
                item.copy(musicTrack = track, title = tags?.title ?: track?.title ?: item.title,
                    artist = tags?.artist ?: track?.credits?.joinToString { it.name } ?: item.artist,
                    artwork = track?.artwork?.firstOrNull()?.url ?: item.artwork)
            }
        }
        player.play(items, list.indexOfFirst { it.id == task.id }.coerceAtLeast(0), audioOnly)
    }

    /** Opens images in the gallery viewer; downloaded video/audio play from their file. */
    fun open(
        task: DownloadTask,
        onMedia: (Long) -> Unit,
        onFallback: () -> Unit,
        onUnavailable: () -> Unit = {},
        audioOnly: Boolean = false,
    ) = viewModelScope.launch {
        try {
            if (!withContext(Dispatchers.IO) { File(task.filePath).isFile }) {
                recheckFiles()
                onUnavailable()
                return@launch
            }
            if (task.type != ContentType.IMAGE) {
                playNow(task, audioOnly)
                onFallback()
                return@launch
            }

            gallery.mediaIdFor(task.filePath)
            gallery.load(force = true)
            // The path also matches the Room-backed fallback when MediaStore cannot index app-private files.
            val loaded = withTimeoutOrNull(8_000) {
                gallery.library.filterNotNull().first { lib ->
                    lib.complete && lib.items.any { it.path == task.filePath }
                }
            }
            val image = loaded?.items?.firstOrNull { it.path == task.filePath }
            if (image != null) onMedia(image.id) else onUnavailable()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            onUnavailable()
        }
    }

    /** Re-adds files already sitting in the download folder (after a reinstall or when copied in). */
    fun importExisting(done: (Int) -> Unit) = viewModelScope.launch {
        val count = try {
            library.importFolder(settings.current().downloadDir)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            -1
        }
        done(count)
    }

    fun delete(ids: List<Long>) = viewModelScope.launch { downloads.remove(ids) }
    fun toVault(ids: List<Long>) = viewModelScope.launch { library.setVault(ids, true) }
    fun rename(id: Long, title: String, done: (Boolean) -> Unit) = viewModelScope.launch { done(library.rename(id, title)) }
    fun pause(id: Long) = downloads.pause(id)
    fun resume(id: Long) = downloads.resume(id)
    fun pauseAll() = downloads.pauseAll()
    fun resumeAll() = downloads.resumeAll()

    fun convertToAudio(task: DownloadTask, done: (Boolean) -> Unit) = viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val src = File(task.filePath)
                var out = File(src.parentFile, src.nameWithoutExtension + ".m4a")
                var n = 1
                while (out.exists() || File(out.parentFile, out.nameWithoutExtension + ".webm").exists()) {
                    out = File(src.parentFile, src.nameWithoutExtension + " ($n).m4a").also { n++ }
                }
                val audio = MediaMerger.extractAudio(src, out)
                val webm = audio.extension.equals("webm", ignoreCase = true)
                library.addLocalFile(
                    task.copy(
                        id = 0, filePath = audio.absolutePath, mimeType = if (webm) "audio/webm" else "audio/mp4", type = ContentType.AUDIO,
                        quality = if (webm) "WebM audio" else "M4A",
                        totalBytes = audio.length(), downloadedBytes = audio.length(), createdAt = System.currentTimeMillis(),
                        completedAt = System.currentTimeMillis(), audioUrl = null, lastPlayedPositionMs = 0,
                    ),
                )
            }.isSuccess
        }
        done(ok)
    }
}

internal data class LocalTags(val title: String?, val artist: String?, val picture: ByteArray?)

internal fun localTags(file: File, cover: Boolean = false): LocalTags? = try {
    val reader = android.media.MediaMetadataRetriever()
    try {
        reader.setDataSource(file.absolutePath)
        LocalTags(reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
            reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() },
            if (cover) reader.embeddedPicture?.takeIf { it.size <= 2 * 1024 * 1024 } else null)
    } finally { reader.release() }
} catch (_: Exception) { null }

fun DownloadTask.toPlayItem() = PlayItem(
    id = "dl:$id",
    uri = File(filePath).toURI().toString(),
    title = title,
    artist = sourceHost.orEmpty(),
    artwork = thumbnail,
    isVideo = type == ContentType.VIDEO,
    startPositionMs = lastPlayedPositionMs,
    historyKey = filePath,
)
