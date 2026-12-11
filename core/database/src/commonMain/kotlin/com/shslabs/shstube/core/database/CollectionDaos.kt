package com.shslabs.shstube.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BulkDao {
    @Query("SELECT * FROM bulk_jobs ORDER BY createdAt DESC")
    fun observeJobs(): Flow<List<BulkJobEntity>>

    @Query("SELECT * FROM bulk_jobs WHERE id = :id")
    fun observeJob(id: Long): Flow<BulkJobEntity?>

    @Query("SELECT * FROM bulk_items WHERE jobId = :jobId ORDER BY position")
    fun observeItems(jobId: Long): Flow<List<BulkItemEntity>>

    @Query("SELECT * FROM bulk_items ORDER BY jobId, position")
    fun observeAllItems(): Flow<List<BulkItemEntity>>

    @Query("SELECT * FROM bulk_items WHERE jobId = :jobId ORDER BY position")
    suspend fun items(jobId: Long): List<BulkItemEntity>

    @Query("SELECT * FROM bulk_jobs WHERE id = :id")
    suspend fun job(id: Long): BulkJobEntity?

    /** Links not finished when the app was closed (they are checked again). */
    @Query("SELECT * FROM bulk_items WHERE status IN ('PENDING', 'CHECKING') ORDER BY jobId, position")
    suspend fun unfinished(): List<BulkItemEntity>

    @Insert
    suspend fun insertJob(job: BulkJobEntity): Long

    @Insert
    suspend fun insertItems(items: List<BulkItemEntity>)

    @Update
    suspend fun updateItem(item: BulkItemEntity)

    @Query("SELECT * FROM bulk_items WHERE id = :id")
    suspend fun item(id: Long): BulkItemEntity?

    @Query("DELETE FROM bulk_items WHERE jobId = :jobId")
    suspend fun deleteItems(jobId: Long)

    @Query("DELETE FROM bulk_jobs WHERE id = :jobId")
    suspend fun deleteJob(jobId: Long)
}

@Dao
interface LocalPlaylistDao {
    @Query("SELECT * FROM local_playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<LocalPlaylistEntity>>

    @Query("SELECT * FROM local_playlists WHERE id = :id")
    fun observePlaylist(id: Long): Flow<LocalPlaylistEntity?>

    @Query("SELECT * FROM local_playlist_items WHERE playlistId = :id ORDER BY position")
    fun observeItems(id: Long): Flow<List<LocalPlaylistItemEntity>>

    @Query("SELECT * FROM local_playlist_items ORDER BY playlistId, position")
    fun observeAllItems(): Flow<List<LocalPlaylistItemEntity>>

    @Query("SELECT * FROM local_playlist_items WHERE playlistId = :id ORDER BY position")
    suspend fun items(id: Long): List<LocalPlaylistItemEntity>

    @Insert
    suspend fun insertPlaylist(p: LocalPlaylistEntity): Long

    @Query("UPDATE local_playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM local_playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("DELETE FROM local_playlist_items WHERE playlistId = :id")
    suspend fun deleteItemsOf(id: Long)

    @Insert
    suspend fun insertItem(item: LocalPlaylistItemEntity): Long

    @Query("DELETE FROM local_playlist_items WHERE id = :itemId")
    suspend fun deleteItem(itemId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM local_playlist_items WHERE playlistId = :id")
    suspend fun nextPosition(id: Long): Int

    @Query("SELECT COUNT(*) FROM local_playlist_items WHERE playlistId = :id AND url = :url")
    suspend fun contains(id: Long, url: String): Int

    @Query("SELECT * FROM local_playlists WHERE id = :id")
    suspend fun getPlaylist(id: Long): LocalPlaylistEntity?

    @Query("SELECT b.* FROM music_playlist_bindings b JOIN local_playlist_items i ON i.id = b.entryId WHERE i.playlistId = :id ORDER BY i.position")
    fun musicBindings(id: Long): Flow<List<MusicPlaylistBindingEntity>>

    @Query("SELECT * FROM music_playlist_bindings")
    suspend fun allMusicBindings(): List<MusicPlaylistBindingEntity>

    @Query("SELECT i.id FROM local_playlist_items i LEFT JOIN music_playlist_bindings b ON b.entryId = i.id WHERE i.playlistId = :id AND (i.url = :url OR b.trackKey = :key) LIMIT 1")
    suspend fun existingMusicEntry(id: Long, url: String, key: String): Long?

    @Query("SELECT trackKey FROM music_playlist_bindings WHERE entryId = :entryId")
    suspend fun boundKey(entryId: Long): String?

    @androidx.room.Upsert suspend fun saveMusicTrack(track: MusicTrackEntity)
    @Insert suspend fun bindMusic(binding: MusicPlaylistBindingEntity)

    /** All callers, including backup and legacy saves, use the same database transaction boundary. */
    @androidx.room.Transaction
    suspend fun addAtomic(item: LocalPlaylistItemEntity): Long? {
        requireNotNull(getPlaylist(item.playlistId)) { "Playlist no longer exists" }
        if (contains(item.playlistId, item.url) > 0) return null
        return insertItem(item.copy(position = nextPosition(item.playlistId)))
    }

    @androidx.room.Transaction
    suspend fun addMusicAtomic(item: LocalPlaylistItemEntity, track: MusicTrackEntity): Boolean {
        val playlist = requireNotNull(getPlaylist(item.playlistId)) { "Playlist no longer exists" }
        require(playlist.isMusic) { "Provider music requires a music playlist" }
        val existing = existingMusicEntry(item.playlistId, item.url, track.trackKey)
        if (existing != null) return false
        saveMusicTrack(track)
        val entry = insertItem(item.copy(position = nextPosition(item.playlistId)))
        bindMusic(MusicPlaylistBindingEntity(entry, track.trackKey))
        return true
    }

    /** The portable entry ID is mapped explicitly to the newly inserted/existing local entry. */
    @androidx.room.Transaction
    suspend fun restoreMusicAtomic(item: LocalPlaylistItemEntity, track: MusicTrackEntity): Long {
        require(requireNotNull(getPlaylist(item.playlistId)).isMusic)
        saveMusicTrack(track)
        val existing = existingMusicEntry(item.playlistId, item.url, track.trackKey)
        if (existing != null) {
            val bound = boundKey(existing)
            require(bound == null || bound == track.trackKey) { "Conflicting provider binding" }
            if (bound == null) bindMusic(MusicPlaylistBindingEntity(existing, track.trackKey))
            return existing
        }
        val entry = insertItem(item.copy(position = nextPosition(item.playlistId)))
        bindMusic(MusicPlaylistBindingEntity(entry, track.trackKey))
        return entry
    }

    @Query("UPDATE local_playlist_items SET position = :position WHERE id = :entryId AND playlistId = :playlistId")
    suspend fun setPosition(playlistId: Long, entryId: Long, position: Int)

    @androidx.room.Transaction
    suspend fun reorderAtomic(playlistId: Long, entryIds: List<Long>) {
        val current = items(playlistId).map { it.id }
        require(entryIds.size == entryIds.toSet().size && entryIds.toSet() == current.toSet())
        entryIds.forEachIndexed { position, entryId -> setPosition(playlistId, entryId, position) }
    }

    @androidx.room.Transaction
    suspend fun deleteAtomic(id: Long) { deleteItemsOf(id); deletePlaylist(id) }
}

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY name COLLATE NOCASE")
    fun observe(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions")
    suspend fun all(): List<SubscriptionEntity>

    @Query("SELECT COUNT(*) FROM subscriptions WHERE url = :url")
    fun observeIs(url: String): Flow<Int>

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun upsert(s: SubscriptionEntity)

    @Query("DELETE FROM subscriptions WHERE url = :url")
    suspend fun delete(url: String)

    @Query("UPDATE subscriptions SET lastVideo = :video WHERE url = :url")
    suspend fun setLastVideo(url: String, video: String?)
}
