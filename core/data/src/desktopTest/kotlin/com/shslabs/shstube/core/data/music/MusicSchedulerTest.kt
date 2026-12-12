package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.data.music.provider.*
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MusicSchedulerTest {
    @Test fun busyAnd429RetriesAreSerializedAndHonorRetryAfter() = runBlocking {
        val clock = FakeClock()
        val starts = mutableListOf<Long>()
        val codes = ArrayDeque(listOf(503, 429, 200, 200))
        val scheduler = ProviderRequestScheduler(clock, clock::sleep) { 0 }
        (1..2).map { async { scheduler.execute(MusicSource.MUSICBRAINZ) {
            starts += clock.time
            MusicHttpResponse(codes.removeFirst(), "{}", mapOf("Retry-After" to "2"))
        } } }.awaitAll()
        assertEquals(4, starts.size)
        assertTrue(starts.zipWithNext().all { (a, b) -> b - a >= 1000 })
        assertTrue(starts[1] - starts[0] >= 2000)
        assertTrue(starts[2] - starts[1] >= 2000)
    }
    @Test fun mediaConcurrencyIsBoundedAndCooldownSharedWithMetadata() = runBlocking {
        val clock = FakeClock()
        val scheduler = ProviderRequestScheduler(clock, clock::sleep) { 0 }
        val release1 = scheduler.acquireMedia(MusicSource.ARCHIVE)
        val release2 = scheduler.acquireMedia(MusicSource.ARCHIVE)
        var thirdStarted = false
        val third = async { scheduler.acquireMedia(MusicSource.ARCHIVE).also { thirdStarted = true } }
        kotlinx.coroutines.yield()
        assertFalse(thirdStarted)
        scheduler.mediaResponse(MusicSource.ARCHIVE, 429, "3")
        release1(); release2()
        val release3 = third.await()
        assertTrue(clock.time >= 3_000)
        release3()
    }

    @Test fun cancellationIsNotConvertedIntoEmptyResults() = runBlocking {
        val http = FakeTransport { _, _ -> throw CancellationException("cancelled") }
        val client = MusicBrainzClient(http, ProviderRequestScheduler())
        try { client.recording("11111111-1111-4111-8111-111111111111"); fail("Expected cancellation") } catch (_: CancellationException) { }
    }
    @Test fun musicBrainzUsesUaAndNegativeCaches404() = runBlocking {
        var requests = 0
        val http = FakeTransport { _, headers ->
            requests++
            assertEquals(MusicBrainzClient.USER_AGENT, headers["User-Agent"])
            MusicHttpResponse(404, "")
        }
        val clock = FakeClock()
        val client = MusicBrainzClient(http, ProviderRequestScheduler(clock, clock::sleep) { 0 })
        repeat(2) { assertEquals(MusicErrorKind.NOT_FOUND, (client.recording("11111111-1111-4111-8111-111111111111") as MusicResult.Failure).error.kind) }
        assertEquals(1, requests)
    }
    @Test fun audiusHealthyPoolFailsOverOnlyForRetryableErrors() = runBlocking {
        val clock = FakeClock()
        val http = FakeTransport { url, _ -> when {
            url.contains("api.audius.co") -> MusicHttpResponse(200, "{\"data\":[\"https://one.example.org\",\"https://two.example.org\"]}")
            url.contains("one.example.org") -> MusicHttpResponse(503, "")
            else -> MusicHttpResponse(200, "{\"data\":[]}")
        } }
        val hosts = AudiusDiscoveryHosts(http, ProviderRequestScheduler(clock, clock::sleep) { 0 }, clock)
        assertEquals(200, hosts.get("/tracks/trending").code)
        assertEquals(3, http.urls.size)
        assertTrue(http.urls.all { it.contains("app_name=SHSTube") })
        assertTrue(http.urls.last().contains("two.example.org"))
    }
    @Test fun cancellationWhileWaitingReleasesTheGlobalLane() = runBlocking {
        val starts = mutableListOf<Long>()
        val clock = FakeClock()
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        var suspendSleep = true
        val scheduler = ProviderRequestScheduler(clock, { ms ->
            if (suspendSleep) { entered.complete(Unit); kotlinx.coroutines.awaitCancellation() } else clock.sleep(ms)
        }) { 0 }
        scheduler.execute(MusicSource.MUSICBRAINZ) { starts += clock.time; MusicHttpResponse(200, "{}") }
        val waiting = async { scheduler.execute(MusicSource.MUSICBRAINZ) { fail("Cancelled request must not start"); MusicHttpResponse(200, "{}") } }
        entered.await()
        waiting.cancel()
        waiting.join()
        suspendSleep = false
        scheduler.execute(MusicSource.MUSICBRAINZ) { starts += clock.time; MusicHttpResponse(200, "{}") }
        assertEquals(listOf(0L, 1000L), starts)
    }
    @Test fun audiusBootstrapThrottleDoesNotFallBackToDefaultHost() = runBlocking {
        val clock = FakeClock()
        val http = FakeTransport { _, _ -> MusicHttpResponse(429, "", mapOf("Retry-After" to "60")) }
        val hosts = AudiusDiscoveryHosts(http, ProviderRequestScheduler(clock, clock::sleep) { 0 }, clock)
        try { hosts.get("/tracks/trending"); fail("Expected throttle") } catch (e: MusicHttpException) { assertEquals(429, e.response.code) }
        assertEquals(1, http.urls.size)
    }
    @Test fun audiusThrottleAndDenialsNeverRotateHosts() = runBlocking {
        for (code in listOf(429, 403, 404, 451)) {
            val clock = FakeClock()
            val http = FakeTransport { url, _ -> if (url.contains("api.audius.co")) MusicHttpResponse(200, "{\"data\":[\"https://one.example.org\",\"https://two.example.org\"]}") else MusicHttpResponse(code, "", mapOf("Retry-After" to "10")) }
            val hosts = AudiusDiscoveryHosts(http, ProviderRequestScheduler(clock, clock::sleep) { 0 }, clock)
            assertEquals(code, hosts.get("/tracks/trending").code)
            assertEquals(2, http.urls.size)
            if (code == 429) {
                hosts.get("/tracks/trending")
                assertTrue(clock.time >= 10_000)
                assertTrue(http.urls.none { it.contains("two.example.org") })
            }
        }
    }
}
