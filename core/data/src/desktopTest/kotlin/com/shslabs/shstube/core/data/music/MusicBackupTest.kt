package com.shslabs.shstube.core.data.music

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.shslabs.shstube.core.data.*
import com.shslabs.shstube.core.database.*
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MusicBackupTest {
    @Test fun oldBackupsDecodeWithoutMusicFields() {
        val backup = BackupFile.decode("""{"app":"QuickTube","playlists":[{"name":"Old","isMusic":true,"createdAt":1,"items":[{"url":"https://example.org/a","title":"A"}]}]}""")
        assertEquals(1, backup.musicVersion)
        assertTrue(backup.musicTracks.isEmpty())
        assertNull(backup.playlists.single().items.single().musicTrackKey)
    }
    @Test fun backupRestoreRebindsEntriesAndPreservesFavoritesIdempotently() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val settings = object : SettingsRepository {
                override val settings = MutableStateFlow(AppSettings())
                override val defaultDownloadDir = ""
                override suspend fun current() = settings.value
                override suspend fun update(transform: (AppSettings) -> AppSettings) { settings.value = transform(settings.value) }
            }
            val manager = BackupManager(db.playHistoryDao(), db.savedVideoDao(), db.localPlaylistDao(), db.subscriptionDao(),
                db.bookmarkDao(), db.siteDao(), db.searchHistoryDao(), settings, db.musicDao())
            val track = MusicTrack(MusicKey(MusicSource.ARCHIVE, "item", "track.mp3"), "Track", sourcePage = "https://archive.org/download/item/track.mp3")
            val backup = BackupFile(musicTracks = listOf(track), musicFavorites = listOf(BackupFile.MusicFavoriteRow(track.key.encoded(), 42)),
                playlists = listOf(BackupFile.PlaylistRow("Music", true, 1, items = listOf(
                    BackupFile.PlaylistItemRow(track.sourcePage, track.title, entryId = 900, musicTrackKey = track.key.encoded()),
                    BackupFile.PlaylistItemRow("https://example.org/legacy", "Legacy", entryId = 901)))))
            repeat(2) { manager.import(BackupFile.encode(backup)) }
            val playlist = db.localPlaylistDao().observePlaylists().first().single()
            val entries = db.localPlaylistDao().items(playlist.id)
            assertEquals(2, entries.size)
            val binding = db.localPlaylistDao().allMusicBindings().single()
            assertEquals(entries.first { it.url == track.sourcePage }.id, binding.entryId)
            assertNotEquals(900L, binding.entryId)
            assertEquals(track.key.encoded(), binding.trackKey)
            assertEquals(42L, db.musicDao().favoriteRows().single().favoritedAt)
            val exported = BackupFile.decode(manager.export())
            assertEquals(listOf(track), exported.musicTracks)
            assertEquals(track.key.encoded(), exported.playlists.single().items.first().musicTrackKey)
        } finally { db.close() }
    }
    @Test fun bindingsRemainPortableWithoutTaskIds() {
        val text = BackupFile.encode(BackupFile(playlists = listOf(BackupFile.PlaylistRow("Music", true, 1,
            items = listOf(BackupFile.PlaylistItemRow("https://example.org/a", "A", entryId = 9, musicTrackKey = "archive:a:b"))))))
        assertEquals("archive:a:b", BackupFile.decode(text).playlists.single().items.single().musicTrackKey)
        assertFalse(text.contains("downloadId"))
    }
}
