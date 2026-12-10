package com.shslabs.shstube.core.extractor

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
    fun mixedOriginsNeverShareAnInstagramLoginCookie() {
        val fetcher = InstagramFetcher(OkHttpClient(), session)
        val headers = fetcher.mediaHeaders(listOf(url, "https://cdn.example/audio.m4a"), url)
        assertNull(headers["Cookie"])
        assertEquals("test-browser", headers["User-Agent"])
    }
}
