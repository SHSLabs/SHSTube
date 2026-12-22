package com.shslabs.shstube.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One query keeps entry bindings and their snapshots in the same database read. */
data class MusicPlaylistTrackRow(val entryId: Long, @androidx.room.Embedded val track: MusicTrackEntity)

@Dao
interface MusicDao {
    @Query("SELECT * FROM music_tracks WHERE trackKey = :key")
    suspend fun track(key: String): MusicTrackEntity?
    @Query("SELECT * FROM music_tracks WHERE trackKey IN (SELECT trackKey FROM music_favorites) OR trackKey IN (SELECT trackKey FROM music_playlist_bindings)")
    suspend fun portableTracks(): List<MusicTrackEntity>
    @Query("SELECT t.*, b.entryId FROM music_tracks t JOIN music_playlist_bindings b ON t.trackKey = b.trackKey JOIN local_playlist_items i ON i.id = b.entryId WHERE i.playlistId = :playlistId ORDER BY i.position")
    fun playlistTracks(playlistId: Long): Flow<List<MusicPlaylistTrackRow>>
    @Query("SELECT * FROM music_tracks WHERE trackKey IN (SELECT trackKey FROM music_recent_plays)")
    fun observeRecentTracks(): Flow<List<MusicTrackEntity>>
    @Query("SELECT EXISTS(SELECT 1 FROM music_favorites WHERE trackKey = :key)")
    fun observeFavorite(key: String): Flow<Boolean>
    @Query("SELECT * FROM music_tracks")
    suspend fun tracks(): List<MusicTrackEntity>
    @Upsert suspend fun upsertTrack(track: MusicTrackEntity)
    @Upsert suspend fun upsertTracks(tracks: List<MusicTrackEntity>)
    @Query("SELECT t.* FROM music_tracks t JOIN music_favorites f ON t.trackKey = f.trackKey ORDER BY f.favoritedAt DESC")
    fun favorites(): Flow<List<MusicTrackEntity>>
    @Query("SELECT * FROM music_favorites")
    suspend fun favoriteRows(): List<MusicFavoriteEntity>
    @Query("SELECT EXISTS(SELECT 1 FROM music_favorites WHERE trackKey = :key)")
    suspend fun isFavorite(key: String): Boolean
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertFavorite(row: MusicFavoriteEntity)
    @Query("DELETE FROM music_favorites WHERE trackKey = :key")
    suspend fun deleteFavorite(key: String)
    @Transaction suspend fun setFavorite(track: MusicTrackEntity, favorite: Boolean, now: Long) {
        upsertTrack(track)
        if (favorite) insertFavorite(MusicFavoriteEntity(track.trackKey, now)) else deleteFavorite(track.trackKey)
    }
    @Transaction suspend fun toggleFavorite(track: MusicTrackEntity, now: Long): Boolean {
        val next = !isFavorite(track.trackKey)
        setFavorite(track, next, now)
        return next
    }
    @Query("SELECT * FROM music_recent_plays ORDER BY lastPlayedAt DESC, id DESC")
    fun recentPlays(): Flow<List<MusicRecentPlayEntity>>
    @Query("SELECT * FROM music_recent_plays WHERE sessionToken = :token")
    suspend fun play(token: String): MusicRecentPlayEntity?
    @Upsert suspend fun upsertPlay(row: MusicRecentPlayEntity)
    @Query("DELETE FROM music_recent_plays WHERE lastPlayedAt < :before OR id NOT IN (SELECT id FROM music_recent_plays ORDER BY lastPlayedAt DESC, id DESC LIMIT :keep)")
    suspend fun trimPlays(before: Long, keep: Int)
    @Transaction suspend fun recordPlay(track: MusicTrackEntity, event: MusicRecentPlayEntity, before: Long) {
        require(event.listenedMs >= 5_000 && event.lastPlayedAt >= event.startedAt)
        upsertTrack(track)
        val old = play(event.sessionToken)
        require(old == null || old.trackKey == event.trackKey) { "Playback occurrence token belongs to another track" }
        upsertPlay(event.copy(id = old?.id ?: 0, startedAt = old?.startedAt ?: event.startedAt,
            listenedMs = maxOf(old?.listenedMs ?: 0, event.listenedMs), lastPlayedAt = maxOf(old?.lastPlayedAt ?: 0, event.lastPlayedAt),
            completed = old?.completed == true || event.completed))
        trimPlays(before, 500)
    }
    @Query("DELETE FROM music_recent_plays") suspend fun clearPlays()
    @Query("DELETE FROM play_history WHERE itemKey IN (SELECT trackKey FROM music_tracks)") suspend fun clearMusicResume()
    @Transaction suspend fun clearMusicHistory() { clearPlays(); clearMusicResume() }
    @Query("SELECT * FROM music_recent_searches ORDER BY lastUsedAt DESC")
    fun recentSearches(): Flow<List<MusicRecentSearchEntity>>
    @Upsert suspend fun upsertSearch(row: MusicRecentSearchEntity)
    @Query("DELETE FROM music_recent_searches WHERE scopeKey NOT IN (SELECT scopeKey FROM music_recent_searches ORDER BY lastUsedAt DESC, scopeKey LIMIT 30)")
    suspend fun trimSearches()
    @Transaction suspend fun rememberSearch(row: MusicRecentSearchEntity) { upsertSearch(row); trimSearches() }
    @Query("DELETE FROM music_recent_searches") suspend fun clearSearches()
    @Upsert suspend fun saveQueue(row: PlaybackQueueSnapshotEntity)
    @Query("SELECT * FROM playback_queue_snapshot WHERE id = 1") suspend fun queue(): PlaybackQueueSnapshotEntity?
    // YouTube pages use the regular video/audio extractor and have no provider file intent.
    @Query("SELECT trackKey FROM music_tracks WHERE sourcePage = :url AND provider != 'YOUTUBE' LIMIT 1")
    suspend fun providerFileKey(url: String): String?
    @Query("SELECT * FROM music_download_links WHERE id = :id") suspend fun intentById(id: Long): MusicDownloadLinkEntity?
    @Query("SELECT * FROM music_download_links WHERE downloadId = :id") suspend fun downloadLink(id: Long): MusicDownloadLinkEntity?
    @Query("SELECT d.* FROM downloads d JOIN music_download_links l ON d.id = l.downloadId WHERE l.trackKey = :key AND d.deletedAt = 0 AND d.inVault = 0 ORDER BY l.requestedAt DESC")
    fun downloadTasks(key: String): Flow<List<DownloadEntity>>
    @Query("SELECT * FROM music_download_links WHERE trackKey = :key ORDER BY requestedAt DESC") suspend fun linksForTrack(key: String): List<MusicDownloadLinkEntity>
    @Query("SELECT * FROM music_download_links WHERE deletedHistoryId = :id") suspend fun deletedDownloadLink(id: Long): MusicDownloadLinkEntity?
    @Query("UPDATE music_download_links SET evidencePayload = :evidence WHERE id = :id") suspend fun updateDownloadEvidence(id: Long, evidence: String)
    @Query("SELECT * FROM music_download_links WHERE intentKey = :key") suspend fun intent(key: String): MusicDownloadLinkEntity?
    @Insert suspend fun insertIntent(row: MusicDownloadLinkEntity): Long
    @Transaction suspend fun beginIntent(row: MusicDownloadLinkEntity): MusicDownloadLinkEntity {
        val old = intent(row.intentKey)
        require(old == null || old.trackKey == row.trackKey && old.providerFileId == row.providerFileId)
        return old ?: row.copy(id = insertIntent(row))
    }
    @Query("UPDATE music_download_links SET downloadId = :downloadId, enqueuedAt = COALESCE(enqueuedAt, :enqueuedAt) WHERE id = :id AND (downloadId IS NULL OR downloadId = :downloadId) AND (enqueuedAt IS NULL OR downloadId = :downloadId)")
    suspend fun attachDownload(id: Long, downloadId: Long, enqueuedAt: Long): Int
    @Query("UPDATE music_download_links SET completedAt = :at WHERE id = :id") suspend fun completeDownload(id: Long, at: Long)
    @Query("UPDATE music_download_links SET deletedHistoryId = :historyId WHERE downloadId = :downloadId")
    suspend fun linkDeletedHistory(downloadId: Long, historyId: Long)
    @Query("SELECT * FROM music_download_links WHERE downloadId IS NOT NULL AND completedAt IS NULL")
    suspend fun enqueuedLinks(): List<MusicDownloadLinkEntity>
    @Query("SELECT * FROM music_download_links WHERE downloadId IS NULL AND completedAt IS NULL AND enqueuedAt IS NULL AND deletedHistoryId IS NULL")
    suspend fun pendingIntents(): List<MusicDownloadLinkEntity>
    @Query("SELECT * FROM music_catalog_cache WHERE provider = :provider AND cacheKey = :key")
    suspend fun cached(provider: String, key: String): MusicCatalogCacheEntity?
    @Upsert suspend fun putCache(row: MusicCatalogCacheEntity)
    @Query("DELETE FROM music_catalog_cache WHERE provider = :provider AND cacheKey = :key")
    suspend fun deleteCache(provider: String, key: String)
    @Query("DELETE FROM music_catalog_cache WHERE rowid NOT IN (SELECT rowid FROM music_catalog_cache ORDER BY fetchedAt DESC, provider, cacheKey LIMIT :keep)")
    suspend fun trimCache(keep: Int)
    @Transaction suspend fun cache(row: MusicCatalogCacheEntity, keep: Int = 200) { putCache(row); trimCache(keep) }
}
