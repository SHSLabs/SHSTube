package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class MusicStreamSessionTest {
    private val key = MusicKey(MusicSource.ARCHIVE, "item", "a.mp3")
    private fun stream(url: String = "https://archive.org/download/item/a.mp3") = MusicStream(key, "a.mp3", url)
    private fun client(code: Int = 200, range: String? = null, payload: String = "audio", knownLength: Boolean = true, seen: (Request) -> Unit = {}) =
        OkHttpClient.Builder().addInterceptor { chain ->
            seen(chain.request())
            val body = payload.toResponseBody()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("Fixture")
                .apply { range?.let { header("Content-Range", it) } }
                .body(if (knownLength) body else object : ResponseBody() {
                    override fun contentType() = body.contentType()
                    override fun contentLength() = -1L
                    override fun source() = body.source()
                }).build()
        }.build()

    @Test fun reopenResolvesFreshUrlsAndCloseReleasesEachPermitOnce() {
        var resolves = 0
        var permits = 0
        var releases = 0
        val urls = mutableListOf<String>()
        val http = client { urls += it.url.toString() }
        val session = MusicStreamSession({ resolves++; stream("https://archive.org/a.mp3?fresh=$resolves") },
            { permits++; { releases++ } }, { http })
        assertEquals(5L, session.open(key, 0, -1))
        val bytes = ByteArray(8)
        assertEquals(5, session.read(bytes, 0, bytes.size))
        assertEquals(-1, session.read(bytes, 0, bytes.size))
        session.open(key, 0, -1) // Reopen closes the previous body/permit first.
        session.close(); session.close()
        assertEquals(2, resolves); assertEquals(2, permits); assertEquals(2, releases)
        assertNotEquals(urls[0], urls[1]); assertNull(session.uri)
    }

    @Test fun seekingUsesTheExactRangeAndRejectsAnIgnoredResume() {
        var releases = 0
        val seen = mutableListOf<String?>()
        val session = MusicStreamSession({ stream() }, { { releases++ } },
            { client(206, "bytes 10-12/100", payload = "aud") { seen += it.header("Range") } })
        assertEquals(3L, session.open(key, 10, 3))
        assertEquals(3, session.read(ByteArray(8), 0, 8))
        assertEquals(-1, session.read(ByteArray(8), 0, 8))
        session.close()
        assertEquals(listOf("bytes=10-12"), seen)
        val rejected = MusicStreamSession({ stream() }, { { releases++ } }, { client() })
        try { rejected.open(key, 10, -1); fail("Ignored range must fail") } catch (_: IOException) { }
        rejected.close()
        assertEquals(2, releases)
    }

    @Test fun failedOpenAndWrongVariantCannotLeakOrAcquireAnUnneededPermit() {
        var releases = 0
        var acquires = 0
        val failed = MusicStreamSession({ stream() }, { acquires++; { releases++ } }, { client(403) })
        try { failed.open(key, 0, -1); fail("Expired response") } catch (_: IOException) { }
        failed.close()
        val wrong = MusicStreamSession({ stream().copy(fileId = "b.mp3") }, { acquires++; {} }, { error("No HTTP") })
        try { wrong.open(key, 0, -1); fail("Wrong variant") } catch (_: IOException) { }
        assertEquals(1, acquires); assertEquals(1, releases)
    }

    @Test fun malformedAndMismatchedContentRangesAreRejectedAndPermitsReleased() {
        var releases = 0
        val badRanges = listOf("bytes 9-12/100", "bytes 10-9/100", "bytes 10-100/100", "bytes 10-12/999999999999999999999999", "not-a-range")
        for (range in badRanges) {
            val session = MusicStreamSession({ stream() }, { { releases++ } }, { client(206, range) })
            try { session.open(key, 10, 3); fail("Invalid Content-Range: $range") } catch (_: IOException) { }
            session.close()
        }
        assertEquals(badRanges.size, releases)
    }

    @Test fun rejectsInvalidLengthsAndChecksStreamFreshness() {
        val session = MusicStreamSession({ stream() }, { { } }, { client() })
        for (length in listOf(0L, -2L)) {
            try { session.open(key, 0, length); fail("Invalid requested length") } catch (_: IllegalArgumentException) { }
        }
        session.close()
        runBlocking {
            val audius = MusicKey(MusicSource.AUDIUS, "track")
            val track = MusicTrack(audius, "Track", sourcePage = "https://audius.co/track",
                playable = MusicPlayable.AVAILABLE, access = MusicAccess(public = true, streamable = true))
            val repository = object : MusicRepository {
                override fun search(query: String, filters: MusicFilters, cursors: Map<MusicSource, MusicCursor>) = kotlinx.coroutines.flow.emptyFlow<MusicSearchState>()
                override suspend fun home(context: MusicContext) = emptyList<MusicResult<List<MusicSection>>>()
                override suspend fun track(key: MusicKey, refresh: Boolean) = MusicResult.Success(track)
                override suspend fun artist(key: MusicKey): MusicResult<MusicArtist> = error("unused")
                override suspend fun album(key: MusicKey): MusicResult<MusicAlbum> = error("unused")
                override suspend fun resolveStreams(key: MusicKey) = MusicResult.Success(listOf(MusicStream(audius, audius.id, "https://cdn.example.org/a.mp3")), stale = true)
                override suspend fun downloadAvailability(key: MusicKey): MusicDownloadAvailability = error("unused")
                override suspend fun enrich(track: MusicTrack) = MusicResult.Success(track)
            }
            try { resolveMusicPlaybackStream(repository, audius); fail("Stale route must not be played") } catch (_: IOException) { }
        }
    }


    @Test fun truncatedRequestedRangeFailsInsteadOfReportingSuccessfulEof() {
        var released = 0
        val session = MusicStreamSession({ stream() }, { { released++ } }, { client(206, "bytes 10-19/100", knownLength = false) })
        session.open(key, 10, 10)
        assertEquals(5, session.read(ByteArray(10), 0, 10))
        try { session.read(ByteArray(10), 0, 10); fail("Truncated range") } catch (_: java.io.EOFException) { }
        session.close()
        assertEquals(1, released)
    }

    @Test fun closeCancelsInFlightResolutionWithoutOpeningHttpOrAcquiringAPermit() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val session = MusicStreamSession({ entered.complete(Unit); awaitCancellation() },
            { error("No permit after cancellation") }, { error("No HTTP after cancellation") })
        val loading = async(Dispatchers.IO) { runCatching { session.open(key, 0, -1) } }
        withTimeout(2000) { entered.await() }
        session.close()
        assertTrue(withTimeout(2000) { loading.await() }.exceptionOrNull() is java.io.InterruptedIOException)
        session.close()
    }

    @Test fun permitAcquiredJustAsCloseWinsIsReleasedWithoutHttp() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val proceed = CountDownLatch(1)
        val releases = AtomicInteger()
        val session = MusicStreamSession({ stream() }, {
            entered.complete(Unit)
            check(proceed.await(2, TimeUnit.SECONDS))
            val permit: () -> Unit = { releases.incrementAndGet(); Unit }
            permit
        }, { error("No HTTP after close") })
        val loading = async(Dispatchers.IO) { runCatching { session.open(key, 0, -1) } }
        withTimeout(2000) { entered.await() }
        session.close()
        proceed.countDown()
        assertTrue(withTimeout(2000) { loading.await() }.isFailure)
        assertEquals(1, releases.get())
    }

    @Test fun closeCancelsAWaitForTheProviderPermit() = runBlocking {
        val waiting = CompletableDeferred<Unit>()
        val session = MusicStreamSession({ stream() }, { waiting.complete(Unit); awaitCancellation() }, { error("No HTTP") })
        val loading = async(Dispatchers.IO) { runCatching { session.open(key, 0, -1) } }
        withTimeout(2000) { waiting.await() }
        session.close()
        assertTrue(withTimeout(2000) { loading.await() }.exceptionOrNull() is java.io.InterruptedIOException)
    }

    @Test fun productionResolutionRejectsStaleWrongIdentityMetadataAndUnavailableExactFiles() = runBlocking {
        val audius = MusicKey(MusicSource.AUDIUS, "track")
        val track = MusicTrack(audius, "Track", sourcePage = "https://audius.co/track",
            playable = MusicPlayable.AVAILABLE, access = MusicAccess(public = true, streamable = true))
        var metadata: MusicResult<MusicTrack> = MusicResult.Success(track)
        var streams = listOf(MusicStream(audius, audius.id, "https://cdn.example.org/a.mp3"))
        var streamCalls = 0
        val repository = object : MusicRepository {
            override fun search(query: String, filters: MusicFilters, cursors: Map<MusicSource, MusicCursor>): kotlinx.coroutines.flow.Flow<MusicSearchState> = kotlinx.coroutines.flow.emptyFlow()
            override suspend fun home(context: MusicContext): List<MusicResult<List<MusicSection>>> = emptyList()
            override suspend fun track(key: MusicKey, refresh: Boolean): MusicResult<MusicTrack> { assertTrue(refresh); return metadata }
            override suspend fun artist(key: MusicKey): MusicResult<MusicArtist> = error("unused")
            override suspend fun album(key: MusicKey): MusicResult<MusicAlbum> = error("unused")
            override suspend fun resolveStreams(key: MusicKey): MusicResult<List<MusicStream>> { streamCalls++; return MusicResult.Success(streams) }
            override suspend fun downloadAvailability(key: MusicKey): MusicDownloadAvailability = error("Streaming is not download permission")
            override suspend fun enrich(track: MusicTrack): MusicResult<MusicTrack> = error("unused")
        }
        assertEquals(streams.single(), resolveMusicPlaybackStream(repository, audius))
        for (invalid in listOf(MusicResult.Success(track, stale = true), MusicResult.Success(track.copy(key = key)),
            MusicResult.Success(track.copy(playable = MusicPlayable.METADATA_ONLY)),
            MusicResult.Success(track.copy(access = MusicAccess(public = true, restricted = true))))) {
            metadata = invalid
            try { resolveMusicPlaybackStream(repository, audius); fail("Invalid current access") } catch (_: IOException) { }
        }
        assertEquals(1, streamCalls)
        metadata = MusicResult.Success(track)
        streams = listOf(MusicStream(audius, audius.id, "https://cdn.example.org/a.mp3", expiresAt = 1))
        try { resolveMusicPlaybackStream(repository, audius); fail("Expired route must not be played") } catch (_: IOException) { }
        streams = listOf(MusicStream(audius.copy(id = "other"), "other", "https://cdn.example.org/other.mp3"))
        try { resolveMusicPlaybackStream(repository, audius); fail("No recording substitution") } catch (_: IOException) { }
    }

    @Test fun unknownTotalsAndShortFinalRangesRemainPlayable() {
        val unknown = MusicStreamSession({ stream() }, { {} }, { client(206, "bytes 10-12/*", payload = "aud") })
        assertEquals(3L, unknown.open(key, 10, 3))
        unknown.close()
        val final = MusicStreamSession({ stream() }, { {} }, { client(206, "bytes 10-12/13", payload = "aud") })
        assertEquals(3L, final.open(key, 10, 20))
        assertEquals(3, final.read(ByteArray(20), 0, 20))
        assertEquals(-1, final.read(ByteArray(20), 0, 20))
        final.close()
    }

    @Test fun inconsistentPartialLengthsAndInvalidReadBoundsAreRejected() {
        for ((range, payload) in listOf("bytes 10-12/100" to "audio", "bytes 10-11/100" to "au")) {
            val session = MusicStreamSession({ stream() }, { {} }, { client(206, range, payload) })
            try { session.open(key, 10, 3); fail("Invalid partial response") } catch (_: IOException) { }
            session.close()
        }
        val session = MusicStreamSession({ stream() }, { {} }, { client() })
        session.open(key, 0, -1)
        try { session.read(ByteArray(2), 1, 2); fail("Invalid buffer bounds") } catch (_: IllegalArgumentException) { }
        session.close()
    }

    @Test fun closeCancelsAnActiveCallAndReleasesItsPermit() = runBlocking {
        val entered = CountDownLatch(1)
        val releases = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            entered.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.yield()
            throw IOException("Cancelled")
        }.build()
        val session = MusicStreamSession({ stream() }, { { releases.incrementAndGet(); Unit } }, { http })
        val loading = async(Dispatchers.IO) { runCatching { session.open(key, 0, -1) } }
        assertTrue(withContext(Dispatchers.IO) { entered.await(2, TimeUnit.SECONDS) })
        session.close()
        assertTrue(withTimeout(2000) { loading.await() }.isFailure)
        session.close()
        assertEquals(1, releases.get())
    }
}
