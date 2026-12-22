package com.shslabs.shstube.core.database

import androidx.room.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MusicMigrationTest {
    private val baseline get() = requireNotNull(javaClass.getResourceAsStream("/baseline-v10.sql")).bufferedReader().use { it.readText() }
    private fun createV10(path: String) {
        BundledSQLiteDriver().open(path).use { db ->
            baseline.lineSequence().filterNot { it.startsWith("--") }.joinToString("\n").split(';').filter { it.isNotBlank() }.forEach { db.execSQL(it) }
            db.execSQL("INSERT INTO local_playlists VALUES(7, 'Existing music', 1, 123, NULL)")
            db.execSQL("INSERT INTO local_playlist_items VALUES(9, 7, 0, 'https://example.org/legacy', 'Legacy', NULL, NULL, 60, 123)")
            db.execSQL("INSERT INTO subscriptions VALUES('https://example.org/channel', 'Channel', NULL, 123, NULL)")
            db.execSQL("INSERT INTO play_history VALUES('legacy-key', 'Legacy', 5000, 60000, 123, NULL, NULL)")
            db.execSQL("INSERT INTO search_history VALUES('legacy query', 123)")
            db.execSQL("INSERT INTO deleted_history VALUES(8, 'Deleted', NULL, 'https://example.org/audio', NULL, 'audio/mpeg', NULL, 100, 60, 123)")
            db.execSQL("INSERT INTO downloads(id,title,url,filePath,mimeType,type,totalBytes,downloadedBytes,audioTotalBytes,audioDownloadedBytes,status,durationSec,createdAt,completedAt,inVault,deletedAt,lastPlayedPositionMs) VALUES(5,'Task','https://example.org/audio','/tmp/audio','audio/mpeg','AUDIO',100,10,0,0,'PAUSED',60,123,0,0,123,0)")
        }
    }
    @Test fun roomValidatesMigrationAndPreservesLegacyRows() = runBlocking {
        val file = File.createTempFile("music-v10-", ".db").also { it.delete() }
        createV10(file.absolutePath)
        val room = Room.databaseBuilder<SHSTubeDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).addMigrations(MIGRATION_10_11, MIGRATION_11_12).build()
        try {
            // Opening through generated Room code validates every column, index and foreign key.
            assertEquals("Existing music", room.localPlaylistDao().getPlaylist(7)?.name)
            assertEquals(9L, room.localPlaylistDao().items(7).single().id)
            assertEquals(5000L, room.playHistoryDao().get("legacy-key")?.positionMs)
            assertEquals("Channel", room.subscriptionDao().all().single().name)
            val task = checkNotNull(room.downloadDao().get(5))
            assertEquals(123L, task.deletedAt)
            assertNull(task.captionSelection)
            room.downloadDao().update(task.copy(captionSelection = "en:false,bn:true"))
            assertEquals("en:false,bn:true", room.downloadDao().get(5)?.captionSelection)
            assertEquals("legacy query", room.searchHistoryDao().observe().first().single().query)
            assertEquals("Deleted", room.deletedHistoryDao().observe().first().single().title)
            assertTrue(room.musicDao().tracks().isEmpty())
        } finally { room.close(); file.delete() }
    }
    @Test fun taskDeletionKeepsEvidenceAndEntryDeletionCascades() {
        BundledSQLiteDriver().open(":memory:").use { db ->
            db.execSQL("PRAGMA foreign_keys = ON")
            baseline.lineSequence().filterNot { it.startsWith("--") }.joinToString("\n").split(';').filter { it.isNotBlank() }.forEach { db.execSQL(it) }
            MIGRATION_10_11.migrate(db)
            db.execSQL("INSERT INTO music_tracks VALUES('audius:a','AUDIUS','audius:a','A',NULL,'https://audius.co/a',NULL,'{}',1,0)")
            db.execSQL("INSERT INTO local_playlists VALUES(1,'Music',1,0,NULL)")
            db.execSQL("INSERT INTO local_playlist_items VALUES(1,1,0,'https://audius.co/a','A',NULL,NULL,-1,0)")
            db.execSQL("INSERT INTO music_playlist_bindings VALUES(1,'audius:a')")
            db.execSQL("INSERT INTO deleted_history VALUES(1,'A',NULL,'https://example.org/a',NULL,'audio/mpeg',NULL,0,0,0)")
            db.execSQL("INSERT INTO downloads(id,title,url,filePath,mimeType,type,totalBytes,downloadedBytes,audioTotalBytes,audioDownloadedBytes,status,durationSec,createdAt,completedAt,inVault,deletedAt,lastPlayedPositionMs) VALUES(1,'A','https://example.org/a','/tmp/a','audio/mpeg','AUDIO',1,0,0,0,'PAUSED',1,0,0,0,0,0)")
            db.execSQL("INSERT INTO music_download_links VALUES(1,'intent','audius:a',1,1,'a',0,1,'https://audius.co/a','evidence',0)")
            db.execSQL("DELETE FROM downloads WHERE id=1")
            db.prepare("SELECT downloadId,evidencePayload FROM music_download_links").use { s -> assertTrue(s.step()); assertTrue(s.isNull(0)); assertEquals("evidence", s.getText(1)) }
            db.execSQL("DELETE FROM deleted_history WHERE id=1")
            db.prepare("SELECT deletedHistoryId,evidencePayload FROM music_download_links").use { s -> assertTrue(s.step()); assertTrue(s.isNull(0)); assertEquals("evidence", s.getText(1)) }
            db.execSQL("DELETE FROM local_playlist_items WHERE id=1")
            db.prepare("SELECT COUNT(*) FROM music_playlist_bindings").use { s -> assertTrue(s.step()); assertEquals(0L, s.getLong(0)) }
            db.prepare("PRAGMA foreign_key_check").use { assertFalse(it.step()) }
        }
    }
}
