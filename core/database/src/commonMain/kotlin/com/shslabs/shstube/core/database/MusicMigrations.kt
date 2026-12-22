package com.shslabs.shstube.core.database

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

internal const val CAPTION_SQL = "ALTER TABLE downloads ADD COLUMN captionSelection TEXT"
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(connection: SQLiteConnection) { connection.execSQL(CAPTION_SQL) }
}

/** Identical additive SQL on Android (compat mode) and desktop (SQLiteDriver mode). */
val MUSIC_V11_SQL: List<String> = listOf(
    "CREATE TABLE IF NOT EXISTS music_tracks (trackKey TEXT NOT NULL PRIMARY KEY, provider TEXT NOT NULL, providerTrackId TEXT NOT NULL, title TEXT NOT NULL, durationMs INTEGER, sourcePage TEXT NOT NULL, artwork TEXT, payload TEXT NOT NULL, schemaVersion INTEGER NOT NULL, refreshedAt INTEGER NOT NULL)",
    "CREATE UNIQUE INDEX IF NOT EXISTS index_music_tracks_provider_providerTrackId ON music_tracks(provider, providerTrackId)",
    "CREATE TABLE IF NOT EXISTS music_playlist_bindings (entryId INTEGER NOT NULL PRIMARY KEY, trackKey TEXT NOT NULL, FOREIGN KEY(entryId) REFERENCES local_playlist_items(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(trackKey) REFERENCES music_tracks(trackKey) ON UPDATE NO ACTION ON DELETE RESTRICT)",
    "CREATE INDEX IF NOT EXISTS index_music_playlist_bindings_trackKey ON music_playlist_bindings(trackKey)",
    "CREATE TABLE IF NOT EXISTS music_favorites (trackKey TEXT NOT NULL PRIMARY KEY, favoritedAt INTEGER NOT NULL, FOREIGN KEY(trackKey) REFERENCES music_tracks(trackKey) ON UPDATE NO ACTION ON DELETE RESTRICT)",
    "CREATE INDEX IF NOT EXISTS index_music_favorites_favoritedAt ON music_favorites(favoritedAt)",
    "CREATE TABLE IF NOT EXISTS music_recent_plays (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, trackKey TEXT NOT NULL, sessionToken TEXT NOT NULL, startedAt INTEGER NOT NULL, lastPlayedAt INTEGER NOT NULL, listenedMs INTEGER NOT NULL, completed INTEGER NOT NULL, FOREIGN KEY(trackKey) REFERENCES music_tracks(trackKey) ON UPDATE NO ACTION ON DELETE RESTRICT)",
    "CREATE INDEX IF NOT EXISTS index_music_recent_plays_trackKey ON music_recent_plays(trackKey)",
    "CREATE INDEX IF NOT EXISTS index_music_recent_plays_lastPlayedAt ON music_recent_plays(lastPlayedAt)",
    "CREATE UNIQUE INDEX IF NOT EXISTS index_music_recent_plays_sessionToken ON music_recent_plays(sessionToken)",
    "CREATE TABLE IF NOT EXISTS music_download_links (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, intentKey TEXT NOT NULL, trackKey TEXT NOT NULL, downloadId INTEGER, deletedHistoryId INTEGER, providerFileId TEXT NOT NULL, requestedAt INTEGER NOT NULL, completedAt INTEGER, sourcePage TEXT NOT NULL, evidencePayload TEXT NOT NULL, enqueuedAt INTEGER, FOREIGN KEY(trackKey) REFERENCES music_tracks(trackKey) ON UPDATE NO ACTION ON DELETE RESTRICT, FOREIGN KEY(downloadId) REFERENCES downloads(id) ON UPDATE NO ACTION ON DELETE SET NULL, FOREIGN KEY(deletedHistoryId) REFERENCES deleted_history(id) ON UPDATE NO ACTION ON DELETE SET NULL)",
    "CREATE INDEX IF NOT EXISTS index_music_download_links_trackKey ON music_download_links(trackKey)",
    "CREATE UNIQUE INDEX IF NOT EXISTS index_music_download_links_downloadId ON music_download_links(downloadId)",
    "CREATE INDEX IF NOT EXISTS index_music_download_links_deletedHistoryId ON music_download_links(deletedHistoryId)",
    "CREATE UNIQUE INDEX IF NOT EXISTS index_music_download_links_intentKey ON music_download_links(intentKey)",
    "CREATE TABLE IF NOT EXISTS music_recent_searches (scopeKey TEXT NOT NULL PRIMARY KEY, `query` TEXT NOT NULL, filtersPayload TEXT NOT NULL, lastUsedAt INTEGER NOT NULL)",
    "CREATE INDEX IF NOT EXISTS index_music_recent_searches_lastUsedAt ON music_recent_searches(lastUsedAt)",
    "CREATE TABLE IF NOT EXISTS music_catalog_cache (provider TEXT NOT NULL, cacheKey TEXT NOT NULL, payload TEXT NOT NULL, schemaVersion INTEGER NOT NULL, fetchedAt INTEGER NOT NULL, expiresAt INTEGER NOT NULL, etag TEXT, lastModified TEXT, PRIMARY KEY(provider, cacheKey))",
    "CREATE INDEX IF NOT EXISTS index_music_catalog_cache_fetchedAt ON music_catalog_cache(fetchedAt)",
    "CREATE TABLE IF NOT EXISTS playback_queue_snapshot (id INTEGER NOT NULL PRIMARY KEY, schemaVersion INTEGER NOT NULL, payload TEXT NOT NULL, updatedAt INTEGER NOT NULL)",
)

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(connection: SQLiteConnection) { MUSIC_V11_SQL.forEach { connection.execSQL(it) } }
}
