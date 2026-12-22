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
        assertEquals(3, requests.get()) // API, canonical page, embed
        assertNull(fetcher.read(url, refresh = true))
        assertEquals(6, requests.get())
    }

    @Test fun publicPageMatchesRequestedProductBeforeBuildingCarousel() = runBlocking {
        val id = InstagramReader.mediaId("ABCDE")
        val html = """<script type="application/json" data-sjs>{"require":[{"pk":"1","video_versions":[{"url":"https://cdn.example/other.mp4"}]},
            {"pk":"$id","carousel_media":[{"media_type":1,"image_versions2":{"candidates":[{"url":"https://cdn.example/small.jpg","width":64,"height":64},{"url":"https://cdn.example/photo.jpg","width":800,"height":800}]}},
            {"media_type":2,"video_versions":[{"url":"https://cdn.example/video.mp4","width":720,"height":1280}]}]}]}</script>"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals("/reel/ABCDE/", chain.request().url.encodedPath)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(html.toResponseBody()).build()
        }.build()
        val fetcher = InstagramFetcher(http, object : InstagramSession { override fun headersFor(url: String) = emptyMap<String, String>() })
        assertEquals(listOf("https://cdn.example/photo.jpg", "https://cdn.example/video.mp4"), fetcher.read(url)?.items?.map { it.url })
        assertNull(InstagramReader.parsePostPage(url, html.replace(id, "99")))
        assertNull(InstagramReader.parseEmbed("""{"contextJSON":"${"x".repeat(150000)}"}"""))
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
