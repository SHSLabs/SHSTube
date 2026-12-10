package com.shslabs.shstube.core.common

import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadTask
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadSourceTest {
    private fun task(page: String? = null, host: String? = null, url: String = "file:///downloads/file.mp4") = DownloadTask(
        title = "File", pageUrl = page, sourceHost = host, thumbnail = null,
        url = url, audioUrl = null, filePath = "/downloads/file.mp4", mimeType = "video/mp4",
        type = ContentType.VIDEO, quality = null,
    )

    @Test
    fun savedPageTakesPriorityOverCdn() {
        assertEquals("YouTube", task("https://youtu.be/video", "cdn.example.org", "https://cdn.example.org/file.mp4").sourcePlatformLabel())
        assertEquals("TikTok", task("https://www.tiktok.com/@account/video/1").sourcePlatformLabel())
        assertEquals("Instagram", task("https://www.instagram.com/reel/1").sourcePlatformLabel())
    }

    @Test
    fun explicitSourceMarkersWorkForLocalPayloads() {
        assertEquals("Torrent", task(host = "torrent").sourcePlatformLabel())
        assertEquals("Torrent", task(page = "quicktube:torrent:0123456789abcdef", url = "magnet:?xt=urn:btih:0123456789abcdef").sourcePlatformLabel())
        assertEquals("Torrent", task(url = "magnet:?xt=urn:btih:0123456789abcdef").sourcePlatformLabel())
        assertEquals("Browser", task(host = "Browser").sourcePlatformLabel())
        assertEquals("Camera", task(host = "camera").sourcePlatformLabel())
        assertEquals("WhatsApp Status", task(host = "WhatsApp").sourcePlatformLabel())
    }

    @Test
    fun webSourcesIgnoreCaseAndNonWebAuthorities() {
        assertEquals("YouTube", task(page = "HTTPS://WWW.YOUTUBE.COM/watch?v=video").sourcePlatformLabel())
        assertEquals("Instagram", task(page = "content://media/external/1", host = "instagram.com").sourcePlatformLabel())
        assertEquals("Local file", task(host = "unrecognized marker").sourcePlatformLabel())
        assertEquals("Unknown source", task(url = "", host = "").sourcePlatformLabel())
    }

    @Test
    fun savedHostAndUrlFallbacks() {
        assertEquals("Facebook", task(host = "m.facebook.com").sourcePlatformLabel())
        assertEquals("SoundCloud", task(page = "not a URL", host = "soundcloud.com").sourcePlatformLabel())
        assertEquals("example.org", task(host = "example.org").sourcePlatformLabel())
        assertEquals("Vimeo", task(url = "https://vimeo.com/video").sourcePlatformLabel())
        assertEquals("Local file", task().sourcePlatformLabel())
        assertEquals("Local file", task(url = "content://media/external/video/1").sourcePlatformLabel())
        assertEquals("Unknown source", task(url = "not a URL").sourcePlatformLabel())
    }
}
