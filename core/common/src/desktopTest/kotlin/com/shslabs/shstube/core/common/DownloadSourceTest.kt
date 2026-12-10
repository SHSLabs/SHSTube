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
