package com.shslabs.shstube.feature.browser

import com.shslabs.shstube.core.data.BrowserAdBlockRepository
import com.shslabs.shstube.core.data.BrowserAdBlockState
import com.shslabs.shstube.core.data.BrowserOptions
import com.shslabs.shstube.core.data.BrowserResourceType
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserRequestFilterTest {
    private val repository = RecordingAdBlockRepository()
    private val filter = BrowserRequestFilter(repository)
    private val pageUrl = "https://news.example/article"

    @Test
    fun matchingRequestsReachTheExistingRepositoryWithTheirTypeAndInitiator() {
        val url = "https://ads.example/banner.js"
        val initiator = "https://embed.example/player"

        assertTrue(filter.shouldBlock(url, pageUrl, mapOf("rEfErEr" to initiator), false, false))
        assertEquals(listOf(Request(url, pageUrl, BrowserResourceType.SCRIPT, initiator)), repository.requests)
    }

    @Test
    fun unmatchedRequestsPassThroughAndMissingRefererUsesThePage() {
        repository.block = false
        val url = "https://news.example/styles.css"

        assertFalse(filter.shouldBlock(url, pageUrl, emptyMap(), false, false))
        assertEquals(listOf(Request(url, pageUrl, BrowserResourceType.STYLESHEET, pageUrl)), repository.requests)
    }

    @Test
    fun iframeAndApiRequestsKeepTheirResourceTypes() {
        val url = "https://ads.example/resource"

        assertTrue(filter.shouldBlock(url, pageUrl, mapOf("Sec-Fetch-Dest" to "iframe"), false, false))
        assertTrue(filter.shouldBlock(url, pageUrl, mapOf("X-Requested-With" to "XMLHttpRequest"), false, false))
        assertEquals(listOf(BrowserResourceType.SUBDOCUMENT, BrowserResourceType.XMLHTTPREQUEST), repository.requests.map { it.type })
    }

    @Test
    fun googleConsentRequestsBypassFilteringWithoutAllowingLookalikeDomains() {
        assertFalse(filter.shouldBlock("https://accounts.google.com/gsi/client", pageUrl, emptyMap(), false, false))
        assertFalse(filter.shouldBlock("https://www.gstatic.com/login.js", "https://accounts.google.com/signin", emptyMap(), false, false))
        assertTrue(filter.shouldBlock("https://accounts.google.com.evil.example/ads.js", pageUrl, emptyMap(), false, false))
        assertEquals(1, repository.requests.size)
    }

    @Test
    fun mainFrameNavigationIsNeverFiltered() {
        assertFalse(filter.shouldBlock("https://ads.example/landing", pageUrl, emptyMap(), true, false))
        assertTrue(repository.requests.isEmpty())
    }

    @Test
    fun observedCandidatesAreNeverFilteredEvenWhenTheyLookLikeScripts() {
        assertFalse(filter.shouldBlock("https://ads.example/stream.js", pageUrl, emptyMap(), false, true))
        assertTrue(repository.requests.isEmpty())
    }

    @Test
    fun mediaFilesManifestsSegmentsAndSubtitlesBypassEvenMatchingRules() {
        listOf("mp4", "m4v", "m4a", "mp3", "webm", "mov", "flv", "m3u8", "mpd", "ts", "m4s", "aac", "ogg", "opus", "wav", "flac", "mkv", "avi", "vtt", "srt").forEach { ext ->
            assertFalse(ext, filter.shouldBlock("https://ads.example/stream.$ext?token=1", pageUrl, emptyMap(), false, false))
        }
        assertTrue(repository.requests.isEmpty())
    }

    @Test
    fun extensionlessMediaAndRangeRequestsBypassEvenMatchingRules() {
        listOf(
            mapOf("Sec-Fetch-Dest" to "video"),
            mapOf("Sec-Fetch-Dest" to "audio"),
            mapOf("Sec-Fetch-Dest" to "track"),
            mapOf("Accept" to "video/mp4"),
            mapOf("Accept" to "audio/mpeg"),
            mapOf("Accept" to "application/vnd.apple.mpegurl"),
            mapOf("Accept" to "application/dash+xml"),
            mapOf("rAnGe" to "bytes=0-1023"),
        ).forEach { headers ->
            assertFalse(headers.toString(), filter.shouldBlock("https://ads.example/stream", pageUrl, headers, false, false))
        }
        assertTrue(repository.requests.isEmpty())
    }

    @Test
    fun fileDownloadsAndMediaQueryParametersBypassEvenMatchingRules() {
        listOf("zip", "rar", "7z", "gz", "tar", "pdf", "apk", "aab", "exe", "dmg", "iso", "epub", "doc", "docx", "xls", "xlsx", "ppt", "pptx").forEach { ext ->
            assertFalse(ext, filter.shouldBlock("https://ads.example/file.$ext?token=1", pageUrl, emptyMap(), false, false))
        }
        listOf("mime_type=video_mp4", "mime=video%2Fmp4", "mime=audio%2Fmpeg").forEach { query ->
            assertFalse(query, filter.shouldBlock("https://ads.example/stream?$query", pageUrl, emptyMap(), false, false))
        }
        listOf("application/octet-stream", "application/pdf").forEach { accept ->
            assertFalse(accept, filter.shouldBlock("https://ads.example/download", pageUrl, mapOf("Accept" to accept), false, false))
        }
        assertTrue(repository.requests.isEmpty())
    }

    private data class Request(val url: String, val pageUrl: String, val type: BrowserResourceType, val initiatorUrl: String)

    private class RecordingAdBlockRepository : BrowserAdBlockRepository {
        override val state = MutableStateFlow(BrowserAdBlockState())
        var block = true
        val requests = mutableListOf<Request>()
        override suspend fun refreshIfDue(force: Boolean) = Unit
        override suspend fun configure(change: (BrowserOptions) -> BrowserOptions) { state.value = state.value.copy(options = change(state.value.options)) }
        override suspend fun setAllowed(siteUrl: String, allowed: Boolean) = Unit
        override fun shouldBlock(url: String, pageUrl: String, type: BrowserResourceType, initiatorUrl: String): Boolean {
            requests += Request(url, pageUrl, type, initiatorUrl)
            return block
        }
    }
}
