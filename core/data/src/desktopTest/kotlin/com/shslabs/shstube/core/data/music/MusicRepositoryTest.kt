package com.shslabs.shstube.core.data.music

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.shslabs.shstube.core.database.SHSTubeDatabase
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MusicRepositoryTest {
    private class Source(override val source: MusicSource, var fail: Boolean = false) : MusicProvider {
        override val capabilities = setOf(MusicCapability.SEARCH)
        var calls = 0
        override suspend fun search(query: String, filters: MusicFilters, cursor: MusicCursor?): MusicResult<MusicPage> {
            calls++
            return if (fail) MusicResult.Failure(MusicError(MusicErrorKind.OFFLINE, "Offline")) else MusicResult.Success(MusicPage(source,
                tracks = listOf(MusicTrack(MusicKey(source, "a", if (source == MusicSource.ARCHIVE) "a.mp3" else null), "A", sourcePage = "https://example.org/a")), next = MusicCursor(source, "next")))
        }
        override suspend fun track(id: MusicKey): MusicResult<MusicTrack> = MusicResult.Failure(MusicError(MusicErrorKind.OFFLINE, "Offline"))
        override suspend fun resolveStreams(trackId: MusicKey): MusicResult<List<MusicStream>> = unsupported()
        override suspend fun downloadAvailability(trackId: MusicKey): MusicDownloadAvailability = MusicDownloadAvailability.Unsupported("Not available")
    }
    private val noMetadata = object : MusicMetadataEnricher {
        override suspend fun recording(mbid: String): MusicResult<MusicTrack> = error("Search must not await enrichment")
        override suspend fun artist(mbid: String): MusicResult<MusicArtist> = unsupported()
        override suspend fun release(mbid: String): MusicResult<MusicAlbum> = unsupported()
        override suspend fun search(entity: MusicMetadataEntity, query: String, offset: Int): MusicResult<MusicPage> = unsupported()
    }
    private val noArt = object : MusicArtworkEnricher { override suspend fun releaseArtwork(releaseMbid: String): MusicResult<List<MusicArtwork>> = error("Search must not await art") }
    @Test fun partialSearchAndRoomBackedOfflineReopen() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val clock = FakeClock()
            val audius = Source(MusicSource.AUDIUS)
            val archive = Source(MusicSource.ARCHIVE, fail = true)
            val dao = db.musicDao()
            val store = RoomMusicCacheStore(dao)
            val repository = MusicRepositoryImpl(listOf(audius, archive), MusicCatalogCache(store, clock), dao, noMetadata, noArt, clock)
            val first = repository.search("q", MusicFilters()).toList().last()
            assertEquals(1, first.tracks.size)
            assertEquals(MusicErrorKind.OFFLINE, first.providers.single { it.source == MusicSource.ARCHIVE }.error?.kind)
            clock.time = 700_000
            audius.fail = true
            val reopened = MusicRepositoryImpl(listOf(audius, archive), MusicCatalogCache(store, clock), dao, noMetadata, noArt, clock)
            val offline = reopened.search("q", MusicFilters()).toList().last()
            assertEquals(first.tracks, offline.tracks)
            assertTrue(offline.providers.single { it.source == MusicSource.AUDIUS }.stale)
            val saved = reopened.track(first.tracks.single().key, refresh = true) as MusicResult.Success
            assertTrue(saved.stale)
            assertEquals(first.tracks.single(), saved.value)
        } finally { db.close() }
    }
    @Test fun metadataOnlyTrackAndArtistSurviveOfflineReopenWithoutAudioRights() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val id = "11111111-1111-4111-8111-111111111111"
            val key = MusicKey(MusicSource.MUSICBRAINZ, id)
            var offline = false
            val metadata = object : MusicMetadataEnricher {
                override suspend fun recording(mbid: String): MusicResult<MusicTrack> = if (offline) MusicResult.Failure(MusicError(MusicErrorKind.OFFLINE, "Offline"))
                    else MusicResult.Success(MusicTrack(key, "Recording", sourcePage = "https://musicbrainz.org/recording/$id", playable = MusicPlayable.METADATA_ONLY))
                override suspend fun artist(mbid: String): MusicResult<MusicArtist> = if (offline) MusicResult.Failure(MusicError(MusicErrorKind.OFFLINE, "Offline"))
                    else MusicResult.Success(MusicArtist(key, "Artist"))
                override suspend fun release(mbid: String): MusicResult<MusicAlbum> = unsupported()
                override suspend fun search(entity: MusicMetadataEntity, query: String, offset: Int): MusicResult<MusicPage> = unsupported()
            }
            val clock = FakeClock()
            fun repository() = MusicRepositoryImpl(emptyList(), MusicCatalogCache(RoomMusicCacheStore(db.musicDao()), clock), db.musicDao(), metadata, noArt, clock)
            assertEquals(MusicPlayable.METADATA_ONLY, (repository().track(key) as MusicResult.Success).value.playable)
            assertEquals("Artist", (repository().artist(key) as MusicResult.Success).value.name)
            offline = true
            clock.time = 2 * 86_400_000L
            val reopened = repository()
            assertTrue((reopened.track(key, true) as MusicResult.Success).stale)
            assertTrue((reopened.artist(key) as MusicResult.Success).stale)
            assertTrue(reopened.resolveStreams(key) is MusicResult.Failure)
            assertTrue(reopened.downloadAvailability(key) is MusicDownloadAvailability.Unsupported)
        } finally { db.close() }
    }
    @Test fun pageContinuationDoesNotRefetchOtherProviders() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        try {
            val a = Source(MusicSource.AUDIUS)
            val b = Source(MusicSource.ARCHIVE)
            val clock = FakeClock()
            val repository = MusicRepositoryImpl(listOf(a, b), MusicCatalogCache(RoomMusicCacheStore(db.musicDao()), clock), db.musicDao(), noMetadata, noArt, clock)
            repository.search("q", MusicFilters(), mapOf(MusicSource.AUDIUS to MusicCursor(MusicSource.AUDIUS, "next"))).toList()
            assertEquals(1, a.calls)
            assertEquals(0, b.calls)
        } finally { db.close() }
    }
}
