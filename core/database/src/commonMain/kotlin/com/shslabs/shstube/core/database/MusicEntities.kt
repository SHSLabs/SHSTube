package com.shslabs.shstube.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Versioned domain payload contains credits, scoped facets, IDs and rights, never stream URLs. */
@Entity(tableName = "music_tracks", indices = [Index(value = ["provider", "providerTrackId"], unique = true)])
data class MusicTrackEntity(
    @PrimaryKey val trackKey: String, val provider: String, val providerTrackId: String,
    val title: String, val durationMs: Long?, val sourcePage: String, val artwork: String?,
    val payload: String, val schemaVersion: Int, val refreshedAt: Long,
)

@Entity(tableName = "music_playlist_bindings", foreignKeys = [
    ForeignKey(entity = LocalPlaylistItemEntity::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(entity = MusicTrackEntity::class, parentColumns = ["trackKey"], childColumns = ["trackKey"], onDelete = ForeignKey.RESTRICT),
], indices = [Index("trackKey")])
data class MusicPlaylistBindingEntity(@PrimaryKey val entryId: Long, val trackKey: String)

@Entity(tableName = "music_favorites", foreignKeys = [
    ForeignKey(entity = MusicTrackEntity::class, parentColumns = ["trackKey"], childColumns = ["trackKey"], onDelete = ForeignKey.RESTRICT),
], indices = [Index("favoritedAt")])
data class MusicFavoriteEntity(@PrimaryKey val trackKey: String, val favoritedAt: Long)

@Entity(tableName = "music_recent_plays", foreignKeys = [
    ForeignKey(entity = MusicTrackEntity::class, parentColumns = ["trackKey"], childColumns = ["trackKey"], onDelete = ForeignKey.RESTRICT),
], indices = [Index("trackKey"), Index("lastPlayedAt"), Index(value = ["sessionToken"], unique = true)])
data class MusicRecentPlayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val trackKey: String, val sessionToken: String,
    val startedAt: Long, val lastPlayedAt: Long, val listenedMs: Long, val completed: Boolean,
)

/** Task deletion clears only the link: rights and the source snapshot survive. */
@Entity(tableName = "music_download_links", foreignKeys = [
    ForeignKey(entity = MusicTrackEntity::class, parentColumns = ["trackKey"], childColumns = ["trackKey"], onDelete = ForeignKey.RESTRICT),
    ForeignKey(entity = DownloadEntity::class, parentColumns = ["id"], childColumns = ["downloadId"], onDelete = ForeignKey.SET_NULL),
    ForeignKey(entity = DeletedHistoryEntity::class, parentColumns = ["id"], childColumns = ["deletedHistoryId"], onDelete = ForeignKey.SET_NULL),
], indices = [Index("trackKey"), Index(value = ["downloadId"], unique = true), Index("deletedHistoryId"), Index(value = ["intentKey"], unique = true)])
data class MusicDownloadLinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val intentKey: String, val trackKey: String,
    val downloadId: Long?, val deletedHistoryId: Long?, val providerFileId: String,
    val requestedAt: Long, val completedAt: Long?, val sourcePage: String, val evidencePayload: String,
    val enqueuedAt: Long? = null,
)

@Entity(tableName = "music_recent_searches", indices = [Index("lastUsedAt")])
data class MusicRecentSearchEntity(@PrimaryKey val scopeKey: String, val query: String, val filtersPayload: String, val lastUsedAt: Long)

@Entity(tableName = "music_catalog_cache", primaryKeys = ["provider", "cacheKey"], indices = [Index("fetchedAt")])
data class MusicCatalogCacheEntity(
    val provider: String, val cacheKey: String, val payload: String, val schemaVersion: Int,
    val fetchedAt: Long, val expiresAt: Long, val etag: String?, val lastModified: String?,
)

@Entity(tableName = "playback_queue_snapshot")
data class PlaybackQueueSnapshotEntity(@PrimaryKey val id: Int = 1, val schemaVersion: Int, val payload: String, val updatedAt: Long)
