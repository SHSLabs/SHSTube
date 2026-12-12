package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.data.music.MusicMediaHttp
import com.shslabs.shstube.core.data.music.ProviderRequestScheduler
import com.shslabs.shstube.core.model.MusicSource
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/** Real shared downloader and provider permits; only the terminal HTTP exchange is faked. */
class MusicDownloadTransportTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun providerFileUsesOneLayoutAndTheIsolatedClientRatherThanInheritedCredentials() = runBlocking {
        val bytes = ByteArray(1024) { (it % 251).toByte() }
        val seen = mutableListOf<Request>()
        val exchange = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request().also { seen += it }
            val range = req.header("Range")!!.removePrefix("bytes=").split('-').map(String::toInt)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(206).message("Fixture")
                .header("Content-Range", "bytes ${range[0]}-${range[1]}/${bytes.size}")
                .body(bytes.copyOfRange(range[0], range[1] + 1).toResponseBody()).build()
        }.build()
        val scheduler = ProviderRequestScheduler()
        val inherited = OkHttpClient.Builder().addInterceptor { error("Inherited credentials must not run") }.build()
        val transport = ParallelHttpDownloader(inherited, Semaphore(4), Mutex(), musicScheduler = scheduler,
            musicHttp = MusicMediaHttp(scheduler), calls = { isolated ->
                assertEquals(1, isolated.interceptors.size)
                assertSame(CookieJar.NO_COOKIES, isolated.cookieJar)
                assertTrue(isolated.networkInterceptors.isEmpty())
                assertFalse(isolated.followRedirects)
                // Retain the production isolation/redirect interceptor; replace only the socket exchange.
                isolated.newBuilder().addInterceptor(exchange.interceptors.single()).build()
            })
        val part = tmp.newFile("music.part")
        var layout = emptyList<DownloadChunk>()
        transport.fetch("https://archive.org/download/item/a.mp3", mapOf(MUSIC_INTENT_HEADER to "1", "Cookie" to "private"),
            part, 8, AtomicLong(), AtomicLong(), SpeedMeter()) { layout = it }
        assertArrayEquals(bytes, part.readBytes())
        assertEquals(1, layout.size)
        assertTrue(seen.isNotEmpty())
        seen.forEach { assertNull(it.header(MUSIC_INTENT_HEADER)); assertNull(it.header("Cookie")) }
        // Both provider slots can be reacquired: probe and transfer released theirs.
        val one = withTimeout(2000) { scheduler.acquireMedia(MusicSource.ARCHIVE) }
        val two = withTimeout(2000) { scheduler.acquireMedia(MusicSource.ARCHIVE) }
        one(); two()
    }

    @Test fun cancellationWhileOwningAResponseReleasesTheProviderPermit() = runBlocking {
        val scheduler = ProviderRequestScheduler()
        val entered = CompletableDeferred<Unit>()
        val request = Request.Builder().url("https://archive.org/download/item/a.mp3").header(MUSIC_INTENT_HEADER, "1").build()
        val job = launch(Dispatchers.IO) {
            val holding = ParallelHttpDownloader(OkHttpClient(), Semaphore(1), Mutex(), musicScheduler = scheduler,
                musicHttp = MusicMediaHttp(scheduler), calls = { isolated ->
                    isolated.newBuilder().addInterceptor { chain -> Response.Builder().request(chain.request())
                        .protocol(Protocol.HTTP_1_1).code(200).message("Fixture").body("audio".toResponseBody()).build() }.build()
                })
            holding.execute(request) { entered.complete(Unit); awaitCancellation() }
        }
        withTimeout(2000) { entered.await() }
        job.cancelAndJoin()
        val one = withTimeout(2000) { scheduler.acquireMedia(MusicSource.ARCHIVE) }
        val two = withTimeout(2000) { scheduler.acquireMedia(MusicSource.ARCHIVE) }
        one(); two()
    }

    @Test fun failedMusicExchangeReleasesPermitAndMissingPolicyFailsClosed() = runBlocking {
        val scheduler = ProviderRequestScheduler()
        val transport = ParallelHttpDownloader(OkHttpClient(), Semaphore(2), Mutex(), musicScheduler = scheduler,
            musicHttp = MusicMediaHttp(scheduler), calls = { isolated ->
                isolated.newBuilder().addInterceptor { throw IOException("Fixture socket failure") }.build()
            })
        val request = Request.Builder().url("https://archive.org/download/item/a.mp3").header(MUSIC_INTENT_HEADER, "1").build()
        try { transport.execute(request) { fail("No response") }; fail("Expected failure") } catch (_: IOException) { }
        val one = withTimeout(2000) { scheduler.acquireMedia(MusicSource.ARCHIVE) }
        val two = withTimeout(2000) { scheduler.acquireMedia(MusicSource.ARCHIVE) }
        one(); two()
        val constructionFailure = ParallelHttpDownloader(OkHttpClient(), Semaphore(1), Mutex(), musicScheduler = scheduler,
            musicHttp = MusicMediaHttp(scheduler), calls = { throw IOException("Call factory failure") })
        try { constructionFailure.execute(request) { fail("No response") }; fail("Expected factory failure") } catch (_: IOException) { }
        val afterOne = withTimeout(2000) { scheduler.acquireMedia(MusicSource.ARCHIVE) }
        val afterTwo = withTimeout(2000) { scheduler.acquireMedia(MusicSource.ARCHIVE) }
        afterOne(); afterTwo()
        val unconfigured = ParallelHttpDownloader(OkHttpClient(), Semaphore(1), Mutex(), calls = { error("No transport without policy") })
        try { unconfigured.execute(request) { fail("No response") }; fail("Missing policy") } catch (_: IOException) { }
    }
}
