package com.shslabs.shstube.core.database

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class MusicDaoTest {
    @Test fun listeningTotalsAndCompletionRemainMonotonicAndTokensCannotChangeTrack() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val dao = db.musicDao()
            val track = MusicTrackEntity("archive:item:a.mp3", "ARCHIVE", "archive:item:a.mp3", "A", null,
                "https://archive.org/download/item/a.mp3", null, "{}", 1, 0)
            val event = MusicRecentPlayEntity(trackKey = track.trackKey, sessionToken = "one", startedAt = 1,
                lastPlayedAt = 20, listenedMs = 10_000, completed = true)
            dao.recordPlay(track, event, -1)
            dao.recordPlay(track, event.copy(startedAt = 2, lastPlayedAt = 10, listenedMs = 5_000, completed = false), -1)
            val saved = dao.play("one")!!
            assertEquals(1L, saved.startedAt)
            assertEquals(20L, saved.lastPlayedAt)
            assertEquals(10_000L, saved.listenedMs)
            assertTrue(saved.completed)
            val other = track.copy(trackKey = "archive:item:b.mp3", providerTrackId = "archive:item:b.mp3")
            try { dao.recordPlay(other, event.copy(trackKey = other.trackKey), -1); fail("Occurrence must retain track identity") }
            catch (_: IllegalArgumentException) { }
            assertNull(dao.track(other.trackKey)) // The failed transaction rolls its snapshot back too.
        } finally { db.close() }
    }

    @Test fun playlistTrackQueryDoesNotLoadUnrelatedCatalogRows() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val lists = db.localPlaylistDao()
            val music = db.musicDao()
            val id = lists.insertPlaylist(LocalPlaylistEntity(name = "Music", isMusic = true, createdAt = 0))
            val track = MusicTrackEntity("archive:item:a.mp3", "ARCHIVE", "archive:item:a.mp3", "A", null,
                "https://archive.org/download/item/a.mp3", null, "{}", 1, 0)
            music.upsertTrack(track.copy(trackKey = "archive:item:other.mp3", providerTrackId = "archive:item:other.mp3"))
            lists.addMusicAtomic(LocalPlaylistItemEntity(playlistId = id, position = 0, url = track.sourcePage, title = "A",
                thumbnail = null, uploader = null, durationSec = -1, addedAt = 0), track)
            assertEquals(listOf(track), music.playlistTracks(id).first().map { it.track })
            assertEquals(lists.items(id).single().id, music.playlistTracks(id).first().single().entryId)
            lists.deleteAtomic(id)
            assertTrue(music.playlistTracks(id).first().isEmpty())
        } finally { db.close() }
    }

    @Test fun concurrentSavesFavoritesReorderAndRetention() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val lists = db.localPlaylistDao()
            val music = db.musicDao()
            val id = lists.insertPlaylist(LocalPlaylistEntity(name = "Music", isMusic = true, createdAt = 0))
            val track = MusicTrackEntity("archive:item:a.mp3", "ARCHIVE", "archive:item:a.mp3", "A", null, "https://archive.org/download/item/a.mp3", null, "{}", 1, 0)
            val item = LocalPlaylistItemEntity(playlistId = id, position = 0, url = track.sourcePage, title = "A", thumbnail = null, uploader = null, durationSec = -1, addedAt = 0)
            val saves = (1..12).map { async { lists.addMusicAtomic(item, track) } }.awaitAll()
            assertEquals(1, saves.count { it })
            assertEquals(1, lists.items(id).size)
            assertEquals(1, lists.allMusicBindings().size)
            assertTrue(music.toggleFavorite(track, 1))
            assertFalse(music.toggleFavorite(track, 2))
            val entry = lists.items(id).single().id
            lists.reorderAtomic(id, listOf(entry))
            repeat(502) { n -> music.recordPlay(track, MusicRecentPlayEntity(trackKey = track.trackKey, sessionToken = "$n", startedAt = n.toLong(), lastPlayedAt = n.toLong(), listenedMs = 5000, completed = false), -1) }
            music.recordPlay(track, MusicRecentPlayEntity(trackKey = track.trackKey, sessionToken = "501", startedAt = 501, lastPlayedAt = 502, listenedMs = 6000, completed = true), -1)
            assertEquals(6000L, music.play("501")?.listenedMs)
            assertNull(music.play("0"))
            lists.deleteItem(entry)
            assertTrue(lists.allMusicBindings().isEmpty())
            assertNotNull(music.track(track.trackKey))
        } finally { db.close() }
    }
}
