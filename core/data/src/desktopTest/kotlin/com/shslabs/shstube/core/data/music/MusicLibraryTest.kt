package com.shslabs.shstube.core.data.music

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.shslabs.shstube.core.data.LocalPlaylistRepository
import com.shslabs.shstube.core.database.SHSTubeDatabase
import com.shslabs.shstube.core.model.*
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MusicLibraryTest {
    private fun unusedPlaylists() = Proxy.newProxyInstance(LocalPlaylistRepository::class.java.classLoader,
        arrayOf(LocalPlaylistRepository::class.java)) { _, _, _ -> error("No second playlist store") } as LocalPlaylistRepository

    @Test fun queueRoundTripsOccurrencesAndRejectsEphemeralUrls() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val library = MusicLibraryRepositoryImpl(db.musicDao(), unusedPlaylists())
            val key = MusicKey(MusicSource.AUDIUS, "track")
            val snapshot = MusicQueueSnapshot(entries = listOf(MusicQueueEntry("one", key), MusicQueueEntry("two", key)),
                currentOccurrenceId = "two", currentIndex = 1, positionMs = 123, shuffle = true, repeatMode = 2, speed = 1.25f, updatedAt = 1)
            library.saveQueue(snapshot)
            assertEquals(snapshot, library.queue())
            val bad = snapshot.copy(entries = listOf(MusicQueueEntry("one", legacyUri = "https://example.org/stream?token=secret")),
                currentOccurrenceId = "one", currentIndex = 0)
            try { library.saveQueue(bad); fail("Signed remote URLs must not be persisted") } catch (_: IllegalArgumentException) { }
        } finally { db.close() }
    }
    @Test fun youtubeQueueKeepsCreditsArtworkAndRepeatedOccurrencesAcrossCacheClear() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val dao = db.musicDao()
            val catalog = TubeCatalog(dao)
            val key = MusicKey(MusicSource.YOUTUBE, "dQw4w9WgXcQ")
            val url = "https://www.youtube.com/watch?v=${key.id}"
            val track = MusicTrack(key, "Song", credits = listOf(MusicCredit("Artist")), durationMs = 123000,
                sourcePage = url, artwork = listOf(MusicArtwork("https://example.org/cover.jpg", url, key.source)),
                playable = MusicPlayable.AVAILABLE, access = MusicAccess(public = true, streamable = true))
            catalog.saveQueueMetadata(listOf(track, track))
            val snapshot = MusicQueueSnapshot(entries = listOf(MusicQueueEntry("a", key), MusicQueueEntry("b", key)),
                currentOccurrenceId = "b", currentIndex = 1, positionMs = 5000, shuffle = false, repeatMode = 1, speed = 1f, updatedAt = 2)
            MusicLibraryRepositoryImpl(dao, unusedPlaylists()).saveQueue(snapshot)
            catalog.clearMetadataCache()
            val restored = MusicLibraryRepositoryImpl(dao, unusedPlaylists()).queue()
            assertEquals(snapshot, restored)
            assertEquals(track, dao.tracks().single().asMusicTrack())
            assertNull(musicPlaybackUnavailable(track))
            assertNull(dao.providerFileKey(url))
        } finally { db.close() }
    }

    @Test fun corruptBoundSnapshotFailsClosedInsteadOfBecomingALegacyEntry() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val lists = db.localPlaylistDao()
            val music = db.musicDao()
            val id = lists.insertPlaylist(com.shslabs.shstube.core.database.LocalPlaylistEntity(name = "Music", isMusic = true, createdAt = 0))
            val track = MusicTrack(MusicKey(MusicSource.ARCHIVE, "item", "a.mp3"), "A", sourcePage = "https://archive.org/download/item/a.mp3")
            lists.addMusicAtomic(com.shslabs.shstube.core.database.LocalPlaylistItemEntity(playlistId = id, position = 0,
                url = track.sourcePage, title = track.title, thumbnail = null, uploader = null, durationSec = -1, addedAt = 0), track.asMusicEntity())
            val media = Proxy.newProxyInstance(com.shslabs.shstube.core.data.MediaRepository::class.java.classLoader,
                arrayOf(com.shslabs.shstube.core.data.MediaRepository::class.java)) { _, _, _ -> error("No extractor fallback") } as com.shslabs.shstube.core.data.MediaRepository
            val repository = com.shslabs.shstube.core.data.LocalPlaylistRepositoryImpl(lists, media, music)
            assertEquals(track, repository.musicEntries(id).first().single().track)
            music.upsertTrack(track.asMusicEntity().copy(payload = "{}"))
            try { repository.musicEntries(id).first(); fail("Corrupt provider metadata must not disappear") }
            catch (_: IllegalArgumentException) { }
        } finally { db.close() }
    }

    @Test fun listeningThresholdAndPrivacyScopedRecentSearches() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val clock = FakeClock(100)
            val library = MusicLibraryRepositoryImpl(db.musicDao(), unusedPlaylists(), clock)
            val track = MusicTrack(MusicKey(MusicSource.AUDIUS, "track"), "Track", sourcePage = "https://audius.co/track")
            library.recordListening(track, "session", 0, 6000, 4999, false)
            assertTrue(library.recentPlays.first().isEmpty())
            library.recordListening(track, "session", 0, 6000, 5000, false)
            library.recordListening(track, "session", 0, 7000, 6000, true)
            // A delayed pause/ticker flush must not erase final-track completion or reduce totals.
            library.recordListening(track, "session", 0, 6500, 5500, false)
            assertTrue(library.recentPlays.first().single().completed)
            assertEquals(6000L, library.recentPlays.first().single().listenedMs)
            library.rememberSearch("private", MusicFilters(), false)
            assertTrue(library.recentSearches.first().isEmpty())
            repeat(32) { clock.time++; library.rememberSearch("query $it", MusicFilters(), true) }
            assertEquals(30, library.recentSearches.first().size)
            library.setFavorite(track, true)
            library.clearHistory()
            assertTrue(library.recentPlays.first().isEmpty())
            assertEquals(track, library.favorites.first().single())
        } finally { db.close() }
    }
}
