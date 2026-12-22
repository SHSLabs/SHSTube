package com.shslabs.shstube.core.downloadsheet

import com.shslabs.shstube.core.extractor.InstagramFetcher
import com.shslabs.shstube.core.extractor.InstagramItem
import com.shslabs.shstube.core.extractor.InstagramPost
import com.shslabs.shstube.core.extractor.InstagramSession
import com.shslabs.shstube.core.extractor.InstagramVariant
import com.shslabs.shstube.core.model.FormatKind
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class InstagramOptionsTest {
    @Test fun silentCarouselHasNoUnusableAudioAction() = kotlinx.coroutines.runBlocking {
        org.junit.Assume.assumeTrue(System.getenv("SHSTUBE_LIVE") == "1")
        val url = "https://www.instagram.com/p/BQ0eAlwhDrw/"
        val reader = InstagramFetcher(OkHttpClient(), object : InstagramSession {
            override fun headersFor(url: String) = emptyMap<String, String>()
        })
        val post = checkNotNull(reader.read(url))
        val target = post.sheetTarget(url, reader)
        assertEquals(3, initialPostChoices(target.options).size)
        assertTrue(target.options.all { it.kind == FormatKind.VIDEO })
    }

    @Test fun downloadedPublicCarouselHasTenIndependentChoices() {
        val file = System.getenv("SHSTUBE_IG_EMBED")
        org.junit.Assume.assumeTrue(file != null)
        val post = checkNotNull(com.shslabs.shstube.core.extractor.InstagramReader.parseEmbed(java.io.File(file).readText()))
        val target = post.sheetTarget("https://www.instagram.com/p/CG0UU3ylXnv/", fetcher)
        val choices = initialPostChoices(target.options)
        assertEquals(10, choices.size)
        assertEquals(10, target.options.count { it.kind == FormatKind.IMAGE && it.id in choices && it.height >= 1080 })
    }

    private val page = "https://www.instagram.com/reel/ABCDE/"
    private val fetcher = InstagramFetcher(OkHttpClient(), object : InstagramSession {
        override fun headersFor(url: String): Map<String, String> = buildMap {
            put("User-Agent", "test-browser")
            // The origin's login cookie must not become a media-download cookie.
            if (java.net.URI(url).host == "www.instagram.com") put("Cookie", "sessionid=private")
        }
    })
    private fun video(id: String, standalone: Boolean = false) = InstagramItem(
        true, "https://cdn.example/$id-high.mp4", null, 1080, 1920,
        variants = listOf(
            InstagramVariant("https://cdn.example/$id-high.mp4", 1080, 1920, sizeBytes = 8_000_000),
            InstagramVariant("https://cdn.example/$id-low.mp4", 360, 640, sizeBytes = 1_000_000),
        ),
        audioVariants = if (standalone) listOf(InstagramVariant("https://cdn.example/$id.m4a", bitrate = 128000)) else emptyList(),
        durationSec = 12.0, id = id,
    )

    @Test
    fun carouselKeepsItemIdentityAndAllQualitiesInDescendingOrder() {
        val target = InstagramPost("Post", null, null, listOf(video("one"), video("two"))).sheetTarget(page, fetcher)
        assertEquals(listOf(1080, 360, 1080, 360), target.options.filter { it.kind == FormatKind.VIDEO }.map { it.height })
        assertEquals(listOf("1080p", "360p", "1080p", "360p"), target.options.filter { it.kind == FormatKind.VIDEO }.map { it.label })
        val picked = initialPostChoices(target.options)
        assertEquals(2, picked.size)
        assertTrue(target.options.filter { it.id in picked }.all { it.height == 1080 })
        val extraction = target.options.first { it.extractAudio }
        val changed = selectPostChoice(target.options, picked, extraction)
        assertEquals(2, changed.size)
        assertEquals(listOf(extraction.id), target.options.filter { it.itemId == extraction.itemId && it.id in changed }.map { it.id })
    }

    @Test
    fun extractionUsesSmallestMuxedVideoAndPreservesRequestMetadata() {
        val target = InstagramPost("Reel", null, null, listOf(video("one")), durationSec = 12.0).sheetTarget(page, fetcher)
        val audio = target.options.single { it.kind == FormatKind.AUDIO }
        assertTrue(audio.extractAudio)
        assertTrue(audio.url.endsWith("-low.mp4"))
        assertTrue(audio.info.contains("Downloads the video"))
        val request = audio.toRequest(target.title, target.pageUrl, target.thumbnail, -1)
        assertEquals(page, request.pageUrl)
        assertEquals(12L, request.durationSec)
        assertEquals("m4a", request.ext)
        assertTrue(request.extractAudio)
        assertEquals(page, request.headers["Referer"])
        assertEquals("test-browser", request.headers["User-Agent"])
        assertNull(request.headers["Cookie"])
    }

    @Test
    fun realAudioIsOfferedWithoutSynthesizedVideoExtraction() {
        val target = InstagramPost("Reel", null, null, listOf(video("one", true))).sheetTarget(page, fetcher)
        val audio = target.options.single { it.kind == FormatKind.AUDIO }
        assertFalse(audio.extractAudio)
        assertEquals(128, audio.bitrate)
        assertTrue(audio.url.endsWith(".m4a"))
    }

    @Test
    fun silentVideoDoesNotOfferAudioExtraction() {
        val item = video("silent").let { it.copy(variants = it.variants.map { variant -> variant.copy(hasAudio = false) }) }
        val target = InstagramPost("Silent reel", null, null, listOf(item)).sheetTarget(page, fetcher)
        assertEquals(2, target.options.size)
        assertTrue(target.options.all { it.kind == FormatKind.VIDEO })
    }

    @Test
    fun photoOptionsDiscardLowerResolutionsEvenForUnsortedInput() {
        val photo = InstagramItem(false, "https://cdn.example/photo.jpg", null, 1080, 1080,
            variants = listOf(InstagramVariant("https://cdn.example/small.jpg", 640, 640),
                InstagramVariant("https://cdn.example/photo.jpg", 1080, 1080)))
        val target = InstagramPost("Photo", null, null, listOf(photo)).sheetTarget(page, fetcher)
        assertEquals("https://cdn.example/photo.jpg", target.options.single().url)
        assertEquals(1, initialPostChoices(target.options).size)
        assertEquals(0, target.options.count { it.extractAudio })
    }
}
