package com.shslabs.shstube.core.extractor

import com.shslabs.shstube.core.model.DownloadOption
import com.shslabs.shstube.core.model.FormatKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class InstagramFetcherTest {
    private val url = "https://www.instagram.com/reel/ABCDE/"
    private val session = object : InstagramSession {
        override fun headersFor(url: String) = if (java.net.URI(url).host == "www.instagram.com")
            mapOf("User-Agent" to "test-browser", "Cookie" to "sessionid=private")
        else mapOf("User-Agent" to "test-browser")
    }

    @Test
    fun concurrentAndRepeatedReadsShareOneSuccessfulApiRequest() = runBlocking {
        val requests = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            assertEquals("936619743392459", chain.request().header("X-IG-App-ID"))
            assertEquals("sessionid=private", chain.request().header("Cookie"))
            assertEquals(url, chain.request().header("Referer"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"items":[{"id":"1","video_versions":[{"url":"https://cdn.example/video.mp4","width":720,"height":1280}]}]}""".toResponseBody()).build()
        }.build()
        val fetcher = InstagramFetcher(http, session)
        val posts = List(4) { async { fetcher.read(url) } }.awaitAll()
        assertTrue(posts.all { it != null })
        assertNotNull(fetcher.read(url))
        assertEquals(1, requests.get())
        assertNull(fetcher.mediaHeaders("https://cdn.example/video.mp4", url)["Cookie"])
    }

    @Test
    fun aMissDoesNotRepeatApiAndEmbedOnEveryPageCallback() = runBlocking {
        val requests = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden")
                .body("".toResponseBody()).build()
        }.build()
        val fetcher = InstagramFetcher(http, session)
        assertNull(fetcher.read(url))
        assertNull(fetcher.read(url))
        assertEquals(2, requests.get())
    }

    @Test
    fun reelPosterDoesNotShortCircuitTheVideoEngineFallback() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val api = chain.request().url.encodedPath.startsWith("/api/")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (api) 403 else 200).message(if (api) "Forbidden" else "OK")
                .body((if (api) "" else """<img class="EmbeddedMediaImage" src="https://cdn.example/poster.jpg">""").toResponseBody()).build()
        }.build()
        val fetcher = InstagramFetcher(http, session)
        assertNull(fetcher.read(url))
        // The same HTML remains a valid fallback for a photo permalink.
        assertFalse(fetcher.read("https://www.instagram.com/p/PHOTO/")!!.items.single().isVideo)
        assertNull(fetcher.read("https://www.instagram.com/reel/PHOTO/"))
    }

    @Test
    fun videoFallbackUsesPageSessionButScopesDownloadCookiesToTheMediaOrigin() = runBlocking {
        var calls = 0
        val engine = object : UniversalExtractor {
            override val isReady = true
            override suspend fun update(): String? = null
            override suspend fun extract(url: String, headers: Map<String, String>): ExtractedPage {
                calls++
                assertEquals("sessionid=private", headers["Cookie"])
                return ExtractedPage("Reel", null, 12.0, listOf(DownloadOption(
                    "video", FormatKind.VIDEO, "720p", "MP4", "mp4", "video/mp4", "https://cdn.example/video.mp4",
                    headers = mapOf("Cookie" to "sessionid=private"),
                )), mapOf("Cookie" to "sessionid=private"))
            }
        }
        val fetcher = InstagramFetcher(OkHttpClient(), session, engine)
        assertNull(fetcher.readVideoFallback("https://example.com/video"))
        val result = fetcher.readVideoFallback(url)!!
        assertEquals(1, calls)
        assertNull(result.headers["Cookie"])
        assertNull(result.options.single().headers["Cookie"])
        assertEquals(url, result.options.single().headers["Referer"])
    }

    @Test
    fun mixedOriginsNeverShareAnInstagramLoginCookie() {
        val fetcher = InstagramFetcher(OkHttpClient(), session)
        val headers = fetcher.mediaHeaders(listOf(url, "https://cdn.example/audio.m4a"), url)
        assertNull(headers["Cookie"])
        assertEquals("test-browser", headers["User-Agent"])
    }
}
