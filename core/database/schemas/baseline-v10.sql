-- Captured before B1 entity edits from the existing Room-generated v10 createAllTables.
-- Source: build/generated/ksp/android/androidMain/kotlin/com/shslabs/shstube/core/database/SHSTubeDatabase_Impl.kt
-- Cross-checked against current Entities.kt. This is DDL, not a Room JSON schema export.
CREATE TABLE IF NOT EXISTS `downloads` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `pageUrl` TEXT, `sourceHost` TEXT, `thumbnail` TEXT, `url` TEXT NOT NULL, `audioUrl` TEXT, `filePath` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `type` TEXT NOT NULL, `quality` TEXT, `totalBytes` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `audioTotalBytes` INTEGER NOT NULL, `audioDownloadedBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `error` TEXT, `durationSec` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL, `inVault` INTEGER NOT NULL, `deletedAt` INTEGER NOT NULL, `lastPlayedPositionMs` INTEGER NOT NULL, `headers` TEXT, `protocol` TEXT NOT NULL DEFAULT 'HTTP', `extractAudio` INTEGER NOT NULL DEFAULT 0, `clipStartMs` INTEGER NOT NULL DEFAULT 0, `clipEndMs` INTEGER NOT NULL DEFAULT 0, `slideImages` TEXT, `startAfter` INTEGER NOT NULL DEFAULT 0, `wifiOnly` INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS `index_downloads_status` ON `downloads` (`status`);
CREATE INDEX IF NOT EXISTS `index_downloads_deletedAt` ON `downloads` (`deletedAt`);
CREATE TABLE IF NOT EXISTS `sites` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `url` TEXT NOT NULL, `builtIn` INTEGER NOT NULL, `position` INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS `browser_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `url` TEXT NOT NULL, `visitedAt` INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS `index_browser_history_url` ON `browser_history` (`url`);
CREATE TABLE IF NOT EXISTS `bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `url` TEXT NOT NULL, `createdAt` INTEGER NOT NULL);
CREATE UNIQUE INDEX IF NOT EXISTS `index_bookmarks_url` ON `bookmarks` (`url`);
CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL, `searchedAt` INTEGER NOT NULL, PRIMARY KEY(`query`));
CREATE TABLE IF NOT EXISTS `deleted_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `pageUrl` TEXT, `url` TEXT NOT NULL, `thumbnail` TEXT, `mimeType` TEXT NOT NULL, `quality` TEXT, `sizeBytes` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `deletedAt` INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS `index_deleted_history_deletedAt` ON `deleted_history` (`deletedAt`);
CREATE TABLE IF NOT EXISTS `play_history` (`itemKey` TEXT NOT NULL, `title` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `openedAt` INTEGER NOT NULL, `thumbnail` TEXT, `uploader` TEXT, PRIMARY KEY(`itemKey`));
CREATE INDEX IF NOT EXISTS `index_play_history_openedAt` ON `play_history` (`openedAt`);
CREATE TABLE IF NOT EXISTS `saved_videos` (`url` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnail` TEXT, `uploader` TEXT NOT NULL, `durationSec` INTEGER NOT NULL, `savedAt` INTEGER NOT NULL, PRIMARY KEY(`url`));
CREATE INDEX IF NOT EXISTS `index_saved_videos_savedAt` ON `saved_videos` (`savedAt`);
CREATE TABLE IF NOT EXISTS `bulk_jobs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `folder` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `quality` TEXT NOT NULL DEFAULT 'P720');
CREATE TABLE IF NOT EXISTS `bulk_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `jobId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `link` TEXT NOT NULL, `title` TEXT, `status` TEXT NOT NULL, `message` TEXT, `downloadId` INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS `index_bulk_items_jobId` ON `bulk_items` (`jobId`);
CREATE TABLE IF NOT EXISTS `local_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isMusic` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `source` TEXT);
CREATE TABLE IF NOT EXISTS `local_playlist_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `url` TEXT NOT NULL, `title` TEXT NOT NULL, `thumbnail` TEXT, `uploader` TEXT, `durationSec` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS `index_local_playlist_items_playlistId` ON `local_playlist_items` (`playlistId`);
CREATE TABLE IF NOT EXISTS `subscriptions` (`url` TEXT NOT NULL, `name` TEXT NOT NULL, `avatar` TEXT, `subscribedAt` INTEGER NOT NULL, `lastVideo` TEXT, PRIMARY KEY(`url`));
CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '43d0918f3916328c8e310cf5e0947e24');
PRAGMA user_version = 10;
