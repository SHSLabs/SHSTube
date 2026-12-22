package com.shslabs.shstube.core.data

import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.core.model.Bookmark
import com.shslabs.shstube.core.model.ChannelDetails
import com.shslabs.shstube.core.model.Comment
import com.shslabs.shstube.core.model.DownloadTask
import com.shslabs.shstube.core.model.GalleryLibrary
import com.shslabs.shstube.core.model.HistoryEntry
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.model.MediaSection
import com.shslabs.shstube.core.model.Page
import com.shslabs.shstube.core.model.PlaylistDetails
import com.shslabs.shstube.core.model.SearchFilter
import com.shslabs.shstube.core.model.Site
import com.shslabs.shstube.core.model.VideoDetails
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface MediaRepository {
    suspend fun suggestions(query: String): List<String>
    suspend fun search(query: String, filter: SearchFilter, page: Any? = null): Page<MediaItem>
    suspend fun trending(page: Any? = null): Page<MediaItem>
    suspend fun musicHome(): List<MediaSection>
    suspend fun details(url: String, forceRefresh: Boolean = false): VideoDetails
    /** Prefer the site's complete audio ladder; a miss must only try each engine once. */
    suspend fun songDetails(url: String): VideoDetails
    suspend fun comments(url: String, page: Any? = null): Page<Comment>
    suspend fun channel(url: String, page: Any? = null): ChannelDetails
    suspend fun channelTab(url: String, tab: com.shslabs.shstube.core.model.ChannelTab, page: Any? = null): Page<MediaItem>
    suspend fun playlist(url: String, page: Any? = null): PlaylistDetails
    fun canExtract(url: String): Boolean
    /** VIDEO/CHANNEL/PLAYLIST when the URL is a supported page, null otherwise. */
    fun linkKind(url: String): com.shslabs.shstube.core.model.ItemKind?
}

interface LibraryRepository {
    val downloads: Flow<List<DownloadTask>>
    val trash: Flow<List<DownloadTask>>
    fun observe(id: Long): Flow<DownloadTask?>
    suspend fun get(id: Long): DownloadTask?
    suspend fun moveToTrash(ids: List<Long>)
    suspend fun restore(ids: List<Long>)
    suspend fun deleteForever(ids: List<Long>)
    suspend fun purgeExpiredTrash()
    suspend fun setVault(ids: List<Long>, inVault: Boolean)
    suspend fun rename(id: Long, newTitle: String): Boolean
    suspend fun savePosition(id: Long, positionMs: Long)
    suspend fun addLocalFile(task: DownloadTask): Long
    val deletedHistory: Flow<List<com.shslabs.shstube.core.model.DeletedDownload>>
    /** Adds media files found in the download folder that aren't in the library yet (e.g. after reinstalling). Returns how many. */
    suspend fun importFolder(dir: String): Int
    /**
     * Moves finished downloads whose file is gone from the device (deleted in another app, a file manager…) into the
     * deleted history, so they can be downloaded again. Returns how many.
     */
    suspend fun archiveMissing(): Int
    suspend fun removeDeletedHistory(ids: List<Long>)
    suspend fun clearDeletedHistory()
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings
    suspend fun update(transform: (AppSettings) -> AppSettings)
    val defaultDownloadDir: String
}

interface BrowserRepository {
    val sites: Flow<List<Site>>
    val history: Flow<List<HistoryEntry>>
    val bookmarks: Flow<List<Bookmark>>
    fun isBookmarked(url: String): Flow<Boolean>
    suspend fun addSite(name: String, url: String)
    suspend fun deleteSites(ids: List<Long>)
    suspend fun recordVisit(title: String, url: String)
    suspend fun deleteHistory(id: Long)
    suspend fun clearHistory()
    suspend fun toggleBookmark(title: String, url: String)
    suspend fun removeBookmark(url: String)
}

interface SearchHistoryRepository {
    val recent: Flow<List<String>>
    suspend fun add(query: String)
    suspend fun remove(query: String)
    suspend fun clear()
}

/** Where played videos were left, for resuming. Holds at most [MAX_ENTRIES]; the least recently opened go first. */
interface PlaybackHistoryRepository {
    /** Most recently opened first. */
    val entries: Flow<List<com.shslabs.shstube.core.model.PlayHistoryEntry>>
    suspend fun all(): List<com.shslabs.shstube.core.model.PlayHistoryEntry>
    /** Remembers [positionMs] for [key]; [opened] also marks it as just opened (for eviction order). */
    suspend fun save(
        key: String, title: String, positionMs: Long, durationMs: Long, opened: Boolean = false,
        thumbnail: String? = null, uploader: String? = null,
    )
    suspend fun clear()
    suspend fun remove(keys: List<String>)

    companion object {
        const val MAX_ENTRIES = 300
    }
}

/** "Watch later": online videos saved to open later. */
interface SavedVideosRepository {
    val saved: Flow<List<com.shslabs.shstube.core.model.SavedVideo>>
    fun isSaved(url: String): Flow<Boolean>
    suspend fun save(video: com.shslabs.shstube.core.model.SavedVideo)
    suspend fun remove(urls: List<String>)
}

/** Photos and videos on the device (MediaStore). Loaded in pages, kept fresh by a content observer. */
interface GalleryRepository {
    /** Null until the first page has loaded; afterwards grows page by page until [GalleryLibrary.complete]. */
    val library: StateFlow<GalleryLibrary?>
    /** Starts loading (if not yet) and watching for changes. Call again after permissions change. */
    fun load(force: Boolean = false)
    /**
     * MediaStore id of the file at [path], scanning it into MediaStore first when it isn't there yet (a download that
     * finished moments ago). Null when the file is outside MediaStore's reach (app-private storage) or unreadable.
     */
    suspend fun mediaIdFor(path: String): Long?
}
