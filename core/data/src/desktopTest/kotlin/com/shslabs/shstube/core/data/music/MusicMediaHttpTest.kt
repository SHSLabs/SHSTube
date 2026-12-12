package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.MusicSource
import java.io.IOException
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

/** In-memory exchanges exercise the same interceptor used by playback and downloads; no network. */
class MusicMediaHttpTest {
    @Test fun playbackClientsAreReusedWithoutSharingProviderPolicy() {
        val transport = MusicMediaHttp(ProviderRequestScheduler())
        val archive = transport.client(MusicSource.ARCHIVE)
        assertSame(archive, transport.client(MusicSource.ARCHIVE))
        val audius = transport.client(MusicSource.AUDIUS)
        assertNotSame(archive, audius)
        assertSame(archive.connectionPool, audius.connectionPool)
        assertSame(archive.dispatcher, audius.dispatcher)
        assertSame(CookieJar.NO_COOKIES, archive.cookieJar)
    }

    @Test fun redirectsKeepByteSelectionButStripCredentialsAndInternalMarkers() {
        val seen = mutableListOf<Request>()
        val policy = MusicMediaHttp(ProviderRequestScheduler())
        val client = OkHttpClient.Builder().addInterceptor(policy.policy(MusicSource.ARCHIVE)).addInterceptor { chain ->
            val request = chain.request().also { seen += it }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (seen.size == 1) 302 else 206).message("Fixture")
                .apply { if (seen.size == 1) header("Location", "https://cdn.example.org/track.mp3") }
                .body("audio".toResponseBody()).build()
        }.build()
        client.newCall(Request.Builder().url("https://archive.org/download/item/a.mp3")
            .header("Authorization", "private").header("Cookie", "private").header("Referer", "private")
            .header("X-SHS-Music-Intent", "1").header("Range", "bytes=10-20").header("If-Range", "etag").build())
            .execute().close()
        assertEquals(2, seen.size)
        seen.forEach {
            assertNull(it.header("Authorization")); assertNull(it.header("Cookie"))
            assertNull(it.header("Referer")); assertNull(it.header("X-SHS-Music-Intent"))
            assertEquals("bytes=10-20", it.header("Range")); assertEquals("etag", it.header("If-Range"))
        }
    }

    @Test fun unsafeRedirectAndHtmlAudioAreRejected() {
        for ((code, location, type) in listOf(Triple(302, "http://example.org/audio", "audio/mpeg"),
            Triple(302, "https://127.0.0.1/audio", "audio/mpeg"), Triple(200, "", "text/html"))) {
            val client = OkHttpClient.Builder().addInterceptor(MusicMediaHttp(ProviderRequestScheduler()).policy(MusicSource.ARCHIVE))
                .addInterceptor { chain -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(code).message("Fixture").header("Location", location).header("Content-Type", type)
                    .body("not audio".toResponseBody()).build() }.build()
            try {
                client.newCall(Request.Builder().url("https://archive.org/download/item/a.mp3").build()).execute().close()
                fail("Unsafe response must fail")
            } catch (_: IOException) { }
        }
    }

    @Test fun isolatedClientRemovesInheritedAuthenticationAndDnsRejectsPrivateHosts() {
        val base = OkHttpClient.Builder().addInterceptor { error("Inherited interceptor must never run") }
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
                override fun loadForRequest(url: HttpUrl): List<Cookie> = error("Cookies must never load")
            }).build()
        val isolated = MusicMediaHttp(ProviderRequestScheduler()).client(base, MusicSource.AUDIUS)
        assertEquals(1, isolated.interceptors.size)
        assertTrue(isolated.networkInterceptors.isEmpty())
        assertSame(CookieJar.NO_COOKIES, isolated.cookieJar)
        assertFalse(isolated.followRedirects)
        for (ip in listOf("127.0.0.1", "10.0.0.1", "169.254.1.1", "100.64.0.1", "::1", "fc00::1"))
            assertFalse(publicMusicAddress(InetAddress.getByName(ip)))
    }

    @Test fun mediaThrottleIsVisibleAndDelaysTheNextMetadataRequest() = runBlocking {
        val clock = FakeClock()
        val scheduler = ProviderRequestScheduler(clock, clock::sleep) { 0 }
        val client = OkHttpClient.Builder().addInterceptor(MusicMediaHttp(scheduler).policy(MusicSource.ARCHIVE))
            .addInterceptor { chain -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Throttled").header("Retry-After", "4").body("".toResponseBody()).build() }.build()
        client.newCall(Request.Builder().url("https://archive.org/download/item/a.mp3").build()).execute().use {
            assertEquals(429, it.code)
        }
        scheduler.execute(MusicSource.ARCHIVE) { MusicHttpResponse(200, "{}") }
        assertTrue(clock.time >= 4000)
    }
}
