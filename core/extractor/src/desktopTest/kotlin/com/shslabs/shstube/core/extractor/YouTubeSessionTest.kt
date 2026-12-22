package com.shslabs.shstube.core.extractor

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeSessionTest {
    @Test fun streamClientContextIsLimitedToHttpsVideoHosts() {
        fun headers(host: String, client: String) = youtubeStreamHeaders("$host/videoplayback?id=1&c=$client&itag=140")
        val cdn = "https://media.googlevideo.com"
        assertEquals("https://www.youtube.com", headers(cdn, "WEB")["Origin"])
        assertEquals(setOf("User-Agent"), headers(cdn, "VISIONOS").keys)
        assertEquals(emptyMap<String, String>(), headers(cdn, "UNKNOWN"))
        assertEquals(emptyMap<String, String>(), headers("https://othergooglevideo.com", "WEB"))
        assertEquals(emptyMap<String, String>(), headers("http://media.googlevideo.com", "VISIONOS"))
    }

    @Test
    fun mergesBrowserAndExtractorCookiesWithoutDuplicatingNames() {
        val bridge = YouTubeSessionInterceptor { "SID=browser-test; CONSENT=browser-consent" }
        val request = Request.Builder().url("https://www.youtube.com/watch?v=test")
            .header("Cookie", "CONSENT=extractor-consent; OTHER=kept").build()
        val cookie = bridge.withSession(request).header("Cookie").orEmpty()
        assertEquals("CONSENT=browser-consent; OTHER=kept; SID=browser-test", cookie)
        assertFalse(cookie.contains("extractor-consent"))
    }

    @Test
    fun cookiesAreLookedUpPerOriginAndRemovedOnRedirectsOutsideYouTube() {
        val lookedUp = mutableListOf<String>()
        val bridge = YouTubeSessionInterceptor { url -> lookedUp += url; "SID=browser-test" }
        val signed = bridge.withSession(Request.Builder().url("https://www.youtube.com/watch?v=test").build())
        for (url in listOf(
            "https://video.googlevideo.com/videoplayback", "https://accounts.google.com/",
            "https://youtube.com.evil.example/", "http://www.youtube.com/",
            "https://www.youtube.com/youtubei/v1/player", "https://www.youtube.com/api/stats/playback",
        )) {
            val redirected = bridge.withSession(signed.newBuilder().url(url).build())
            assertNull(redirected.header("Cookie"))
        }
        assertEquals(listOf("https://www.youtube.com/watch?v=test"), lookedUp)
    }

    @Test
    fun loggingOutRemovesThePreviousInjectionOnFollowUpRequests() {
        var cookies: String? = "SID=browser-test"
        val bridge = YouTubeSessionInterceptor { cookies }
        val original = Request.Builder().url("https://www.youtube.com/watch?v=test")
            .header("Cookie", "CONSENT=extractor-consent").build()
        val signed = bridge.withSession(original)
        cookies = null
        assertEquals("CONSENT=extractor-consent", bridge.withSession(signed).header("Cookie"))
        assertEquals(original, YouTubeSessionInterceptor { error("unavailable cookie store") }.withSession(original))
    }
}
