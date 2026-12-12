package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface MusicLibraryRepository {
    val favorites: Flow<List<MusicTrack>>
    fun isFavorite(key: MusicKey): Flow<Boolean> = favorites.map { tracks -> tracks.any { it.key == key } }
    val recentPlays: Flow<List<MusicRecentPlay>>
    val recentSearches: Flow<List<MusicRecentSearch>>
    fun playlistEntries(playlistId: Long): Flow<List<MusicPlaylistEntry>>
    suspend fun setFavorite(track: MusicTrack, favorite: Boolean)
    suspend fun toggleFavorite(track: MusicTrack): Boolean
    suspend fun addToPlaylist(playlistId: Long, track: MusicTrack): Boolean
    /** Confirmed playing-time totals supplied by the existing player lifecycle, not wall time or seeks. */
    suspend fun recordListening(track: MusicTrack, sessionToken: String, startedAt: Long, lastPlayedAt: Long, listenedMs: Long, completed: Boolean)
    suspend fun clearHistory()
    suspend fun rememberSearch(query: String, filters: MusicFilters, historyAllowed: Boolean)
    suspend fun clearSearches()
    suspend fun saveQueue(snapshot: MusicQueueSnapshot)
    suspend fun queue(): MusicQueueSnapshot?
    suspend fun beginDownload(intent: MusicDownloadIntent): MusicDownloadIntent
    suspend fun attachDownload(intentId: Long, downloadId: Long)
    suspend fun pendingDownloads(): List<MusicDownloadIntent>
    suspend fun completeDownload(intentId: Long, completedAt: Long)
}
