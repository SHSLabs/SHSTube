package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.database.MusicCatalogCacheEntity
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

internal class MemoryMusicCacheStore : MusicCacheStore {
    val rows = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, MusicCatalogCacheEntity>()
    override suspend fun read(source: MusicSource, key: String) = rows[source.name to key]
    override suspend fun write(row: MusicCatalogCacheEntity) { rows[row.provider to row.cacheKey] = row }
    override suspend fun remove(source: MusicSource, key: String) { rows.remove(source.name to key) }
}
class MusicCacheTest {
    @Test fun cacheCoalescesAndServesStaleOfflineButNotAfterDenial() = runBlocking {
        val store = MemoryMusicCacheStore()
        val clock = FakeClock()
        var count = 0
        val cache = MusicCatalogCache(store, clock)
        (1..8).map { async { cache.get(MusicSource.ARCHIVE, "page", 100) { _, _ -> count++; MusicResult.Success(MusicCachedPayload("payload", clock.time, false)) } } }.awaitAll()
        assertEquals(1, count)
        clock.time = 101
        val offline = MusicCatalogCache(store, clock).get(MusicSource.ARCHIVE, "page", 100) { _, _ -> MusicResult.Failure(MusicError(MusicErrorKind.OFFLINE, "Offline")) }
        assertTrue((offline as MusicResult.Success).value.stale)
        assertEquals("payload", offline.value.body)
        val denial = cache.get(MusicSource.ARCHIVE, "page", 100, refresh = true) { _, _ -> MusicResult.Failure(MusicError(MusicErrorKind.RESTRICTED, "Restricted")) }
        assertTrue(denial is MusicResult.Failure)
    }
    @Test fun validatorsAreSentAnd304ReusesMetadata() = runBlocking {
        val store = MemoryMusicCacheStore()
        val clock = FakeClock()
        var calls = 0
        val http = FakeTransport { _, headers ->
            calls++
            if (calls == 1) MusicHttpResponse(200, "{}", mapOf("ETag" to "v1")) else {
                assertEquals("v1", headers["If-None-Match"])
                MusicHttpResponse(304, "")
            }
        }
        val url = "https://musicbrainz.org/ws/2/recording/example?fmt=json"
        CachedMusicHttpTransport(http, store, clock).get(url)
        clock.time = 13 * 3_600_000L
        assertEquals("{}", CachedMusicHttpTransport(http, store, clock).get(url).body)
        assertEquals(2, calls)
    }
    @Test fun denialInvalidatesDurableMetadataAndForcedRightsChecksIgnoreTtl() = runBlocking {
        val store = MemoryMusicCacheStore()
        val clock = FakeClock()
        var calls = 0
        val http = FakeTransport { _, _ -> calls++; MusicHttpResponse(if (calls == 1) 200 else 403, "{}") }
        val cache = CachedMusicHttpTransport(http, store, clock)
        val url = "https://archive.org/metadata/fixture"
        assertEquals(200, cache.get(url).code)
        assertEquals(403, cache.get(url, mapOf("Cache-Control" to "no-cache")).code)
        assertTrue(store.rows.isEmpty())
        assertEquals(403, cache.get(url).code)
        assertEquals(3, calls)
    }
    @Test fun negativeMusicBrainzHttpEntriesExpireOnThePolicyClock() = runBlocking {
        val clock = FakeClock()
        val store = MemoryMusicCacheStore()
        val http = FakeTransport { _, _ -> MusicHttpResponse(200, "{\"count\":0,\"recordings\":[]}") }
        val cache = CachedMusicHttpTransport(http, store, clock)
        val url = "https://musicbrainz.org/ws/2/recording?query=missing&fmt=json"
        repeat(2) { cache.get(url) }
        assertEquals(1, http.urls.size)
        clock.time = 300_001
        cache.get(url)
        assertEquals(2, http.urls.size)
    }
    @Test fun cacheKeysScopeQueriesFiltersAndProviderPages() {
        val filters = MusicFilters()
        assertEquals(searchCacheKey(" a   b ", filters, null), searchCacheKey("a b", filters, null))
        assertNotEquals(searchCacheKey("q", filters, MusicCursor(MusicSource.ARCHIVE, "1")), searchCacheKey("q", filters, MusicCursor(MusicSource.ARCHIVE, "2")))
        assertNotEquals(searchCacheKey("q", filters, null), searchCacheKey("q", filters.copy(collections = setOf("etree")), null))
    }
    @Test fun fusionRetainsVariantsAndRequiresStrongIdentity() {
        assertEquals(listOf("a", "x", "b", "y", "c"), fairInterleave(listOf(listOf("a", "b", "c"), listOf("x", "y"))))
        val a = MusicTrack(MusicKey(MusicSource.AUDIUS, "a"), "Same title", sourcePage = "https://audius.co/a")
        val b = a.copy(key = MusicKey(MusicSource.ARCHIVE, "b", "file.mp3"))
        assertFalse(strongRecordingMatch(a, b))
        val credit = MusicCredit("Artist", MusicKey(MusicSource.MUSICBRAINZ, "22222222-2222-4222-8222-222222222222"))
        val ids = MusicExternalIds(recordingMbid = "11111111-1111-4111-8111-111111111111")
        val matchedA = a.copy(credits = listOf(credit), durationMs = 123000, externalIds = ids)
        val matchedB = b.copy(credits = listOf(credit), durationMs = 124000, externalIds = ids)
        assertTrue(strongRecordingMatch(matchedA, matchedB))
        assertFalse(strongRecordingMatch(matchedA, matchedB.copy(recordingVersion = "live")))
        val invalid = MusicExternalIds(recordingMbid = "not-an-mbid", isrcs = listOf("not-an-isrc"))
        assertFalse(strongRecordingMatch(matchedA.copy(externalIds = invalid), matchedB.copy(externalIds = invalid)))
        assertTrue(matchedB.rights.isEmpty())
    }
}
