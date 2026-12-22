package com.shslabs.shstube.core.data

import com.shslabs.shstube.core.extractor.*
import com.shslabs.shstube.core.model.*
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlaybackStreamsTest {
    private val watch = "https://www.youtube.com/watch?v=aqz-KE-bpKQ"
    private val details = VideoDetails(MediaItem(watch, "Video"), "", -1, -1, null, null, null, null, null, null,
        emptyList(), emptyList(), null)
    private fun split(height: Int) = DownloadOption("$height", FormatKind.VIDEO, "Video", "", "mp4", "video/mp4",
        "https://media.example/$height", audioUrl = "https://media.example/audio", height = height)

    @Test fun autoAndQualityKeepAudioOnSplitOnlySources() {
        for (h in listOf(240, 360, 720, 1080, 2160)) {
            val video = split(h)
            assertEquals(VideoStream(video.url, video.audioUrl), details.copy(options = listOf(video)).videoStream())
        }
        val choices = details.copy(options = listOf(split(720), split(1080), split(720).copy(url = "muxed", audioUrl = null)))
        assertEquals("muxed", choices.videoStream()?.url)
        assertEquals(split(1080).audioUrl, choices.videoStream(1080)?.audio)
        assertNull(details.videoStream())
    }

    @Test fun audioOnlyExtractorResultUsesSiteEngineAndCachesSafeHeaders() = runBlocking {
        val native = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaExtractor::class.java)) { _, method, _ ->
            check(method.name == "details")
            details.copy(audioPlaybackUrl = "audio")
        } as MediaExtractor
        var requests = 0
        val repo = MediaRepositoryImpl(native) {
            object : UniversalExtractor {
                override val isReady = true
                override suspend fun update(): String? = null
                override suspend fun extract(url: String, headers: Map<String, String>): ExtractedPage {
                    requests++
                    return ExtractedPage("fallback", null, null, listOf(split(1080).copy(headers = mapOf("Origin" to "site"))),
                        mapOf("User-Agent" to "test", "Cookie" to "private"))
                }
            }
        }
        val result = repo.details(watch)
        assertEquals("Video", result.item.title)
        assertEquals("audio", result.videoStream(audioOnly = true)?.url)
        assertEquals(mapOf("Origin" to "site", "User-Agent" to "test"), result.videoStream()?.headers)
        assertEquals(result, repo.details("https://youtu.be/aqz-KE-bpKQ"))
        assertEquals(1, requests)
    }
}
