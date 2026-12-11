package com.shslabs.shstube.core.extractor

import com.shslabs.shstube.core.model.StreamProtocol
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramReaderTest {
    @Test
    fun validatesTheEntirePermalinkAndHost() {
        val post = "https://www.instagram.com/natgeo/reel/DfAWxdIFmVB/?igsh=x#clip"
        assertTrue(InstagramReader.isSupportedUrl(post))
        assertTrue(InstagramReader.isSupportedUrl("HTTP://M.INSTAGRAM.COM/p/Abc_12345"))
        assertEquals(InstagramReader.apiUrl("DfAWxdIFmVB"), InstagramReader.requestApiUrl(post))
        assertEquals(InstagramReader.embedUrl("DfAWxdIFmVB"), InstagramReader.requestEmbedUrl(post))
        assertTrue(InstagramReader.isVideoPermalink(post))
        assertTrue(InstagramReader.isVideoPermalink("https://instagram.com/tv/Abc_12345/"))
        assertFalse(InstagramReader.isVideoPermalink("https://instagram.com/reel/p/Abc_12345/"))
        listOf(
            "https://instagram.com.evil.test/p/Abc_12345/",
            "https://evilinstagram.com/p/Abc_12345/",
            "https://instagram.com@evil.test/p/Abc_12345/",
            "https://evil.test/?next=https://instagram.com/p/Abc_12345/",
            "https://evil.test/instagram.com/p/Abc_12345/",
            "https://user@instagram.com/p/Abc_12345/",
            "https://instagram.com:8000/p/Abc_12345/",
            "ftp://instagram.com/p/Abc_12345/",
            "instagram.com/p/Abc_12345/",
            "https://instagram.com/p/Abc_12345/extra/",
            "https://instagram.com/p/Abc_12345/embed/captioned/",
            "https://instagram.com/p/Abc_12345.invalid",
            "https://instagram.com/other/path/reel/Abc_12345/",
            "https://instagram.com/natgeo/",
        ).forEach { url ->
            assertFalse(url, InstagramReader.isSupportedUrl(url))
            assertNull(url, InstagramReader.shortcode(url))
            assertNull(url, InstagramReader.requestApiUrl(url))
            assertNull(url, InstagramReader.requestEmbedUrl(url))
        }
    }

    @Test
    fun recognisesOnlyNumericStoryPermalinks() {
        val story = "https://www.instagram.com/stories/nat.geo/3123456789012345678/?igsh=x"
        assertTrue(InstagramReader.isSupportedUrl(story))
        assertEquals("3123456789012345678", InstagramReader.storyId(story))
        assertNull(InstagramReader.shortcode(story))
        assertNull(InstagramReader.requestEmbedUrl(story))
        assertEquals("https://www.instagram.com/api/v1/media/3123456789012345678/info/", InstagramReader.requestApiUrl(story))
        listOf(
            "https://instagram.com/stories/natgeo/",
            "https://instagram.com/stories/natgeo/not-an-id/",
            "https://instagram.com/stories/natgeo/123/extra/",
            "https://instagram.com/stories/highlights/ABC/",
            "https://instagram.com/stories/highlights/123456789/",
            "https://instagram.com.evil.test/stories/natgeo/123/",
        ).forEach { assertFalse(it, InstagramReader.isSupportedUrl(it)) }
    }

    @Test
    fun existingItemConstructorBuildsItsCompatibilityVariant() {
        val item = InstagramItem(true, "https://cdn/video.mp4", null, 720, 1280)
        assertEquals(listOf(InstagramVariant("https://cdn/video.mp4", 720, 1280)), item.variants)
        assertTrue(item.audioVariants.isEmpty())
        assertNull(item.durationSec)
        assertNull(item.id)
    }

    /** The embed page carries the post as a JSON string inside a script, like Instagram's. */
    private fun page(media: JSONObject): String {
        val ctx = JSONObject().put("gql_data", JSONObject().put("shortcode_media", media)).toString()
        return """<script>{"require":[["X",{"contextJSON":${JSONObject.quote(ctx)}}]]}</script>"""
    }

    private fun res(vararg widths: Int) = org.json.JSONArray().apply {
        widths.forEach { w -> put(JSONObject().put("src", "https://cdn/$w.jpg").put("config_width", w)) }
    }

    @Test
    fun recognisesPostReelAndIgtvLinks() {
        assertEquals("DfAWxdIFmVB", InstagramReader.shortcode("https://www.instagram.com/natgeo/reel/DfAWxdIFmVB/?igsh=x"))
        assertEquals("DeuOR-CjKE9", InstagramReader.shortcode("https://instagram.com/p/DeuOR-CjKE9/"))
        assertEquals("Abc_12345", InstagramReader.shortcode("https://www.instagram.com/tv/Abc_12345"))
        assertNull(InstagramReader.shortcode("https://www.instagram.com/natgeo/"))
    }

    @Test
    fun readsAVideo() {
        val media = JSONObject().put("__typename", "GraphVideo").put("is_video", true).put("video_url", "https://cdn/v.mp4")
            .put("display_url", "https://cdn/poster.jpg").put("owner", JSONObject().put("username", "natgeo"))
        val post = InstagramReader.parseEmbed(page(media))!!
        assertEquals(1, post.items.size)
        assertTrue(post.items[0].isVideo)
        assertEquals("https://cdn/v.mp4", post.items[0].url)
        assertEquals("Video by natgeo", post.title)
    }

    @Test
    fun readsEveryCarouselItemAtTheBiggestSize() {
        val kids = org.json.JSONArray()
            .put(JSONObject().put("node", JSONObject().put("is_video", false).put("display_resources", res(640, 1080, 750))))
            .put(JSONObject().put("node", JSONObject().put("is_video", true).put("video_url", "https://cdn/k.mp4").put("display_url", "https://cdn/k.jpg")))
        val media = JSONObject().put("__typename", "GraphSidecar").put("edge_sidecar_to_children", JSONObject().put("edges", kids))
        val post = InstagramReader.parseEmbed(page(media))!!
        assertEquals(listOf("https://cdn/1080.jpg", "https://cdn/k.mp4"), post.items.map { it.url })
        assertEquals(listOf(false, true), post.items.map { it.isVideo })
    }

    @Test
    fun readsASinglePhotoFromItsImage() {
        val html = """<script>{"contextJSON":null}</script><img class="EmbeddedMediaImage" alt="Instagram post shared by &#064;natgeo" """ +
            """src="https://cdn/s.jpg?a=1&amp;b=2" srcset="https://cdn/640.jpg?x=1&amp;y=2 640w,https://cdn/1080.jpg?x=1&amp;y=2 1080w,https://cdn/750.jpg 750w">"""
        val post = InstagramReader.parseEmbed(html)!!
        assertEquals("https://cdn/1080.jpg?x=1&y=2", post.items.single().url)
        assertEquals(1, post.items.single().variants.size)
        assertEquals("Photo by natgeo", post.title)
    }

    @Test
    fun videoSizeComesFromItsEncodingNotTheUpload() {
        val url = "https://cdn/v.mp4?efg=eyJ2ZW5jb2RlX3RhZyI6Inhwdl9wcm9ncmVzc2l2ZS5JTlNUQUdSQU0uQ0xJUFMuQzMuNzIwLmRhc2hfYmFzZWxpbmVfMV92MSIsImR1cmF0aW9uX3MiOjY4fQ&_nc_ht=x"
        assertEquals(720, InstagramReader.encodedShortSide(url))
        val media = JSONObject().put("is_video", true).put("video_url", url)
            .put("dimensions", JSONObject().put("width", 1080).put("height", 1920))
        val item = InstagramReader.parseEmbed(page(media))!!.items.single()
        assertEquals(720 to 1280, item.width to item.height)
    }

    @Test
    fun keepsEmbedVersionsManifestAndSingularVideoUrl() {
        val manifest = """<MPD><Period>
            <AdaptationSet mimeType="video/mp4" codecs="avc1.640028"><Representation width="1080" height="1920" bandwidth="2200000">
                <BaseURL>https://cdn/manifest.mp4?x=1&amp;y=2</BaseURL><SegmentBase indexRange="0-900"/>
            </Representation></AdaptationSet>
            <AdaptationSet mimeType="audio/mp4" codecs="mp4a.40.2"><Representation bandwidth="128000"><BaseURL>https://cdn/full-audio.m4a</BaseURL></Representation></AdaptationSet>
            </Period></MPD>"""
        val media = JSONObject().put("is_video", true).put("id", "embed-child").put("video_duration", 12.5)
            .put("video_url", "https://cdn/singular.mp4").put("dimensions", JSONObject().put("width", 480).put("height", 854))
            .put("video_versions", JSONArray().put(JSONObject().put("url", "https://cdn/version.mp4").put("width", 720).put("height", 1280)))
            .put("video_dashmpd", manifest)
        val item = InstagramReader.parseEmbed(page(media))!!.items.single()
        assertEquals(listOf("https://cdn/manifest.mp4?x=1&y=2", "https://cdn/version.mp4", "https://cdn/singular.mp4"), item.variants.map { it.url })
        assertEquals("https://cdn/full-audio.m4a", item.variants.first().audioUrl)
        assertEquals(listOf("https://cdn/full-audio.m4a"), item.audioVariants.map { it.url })
        assertEquals("embed-child", item.id)
        assertEquals(12.5, item.durationSec!!, 0.0)
    }

    @Test
    fun singularEmbedUploadDimensionsDoNotOverrideTheSameVersionEncoding() {
        val media = JSONObject().put("is_video", true).put("video_url", "https://cdn/same.mp4")
            .put("dimensions", JSONObject().put("width", 1080).put("height", 1920))
            .put("video_versions", JSONArray().put(JSONObject().put("url", "https://cdn/same.mp4").put("width", 720).put("height", 1280)))
        val item = InstagramReader.parseEmbed(page(media))!!.items.single()
        assertEquals(1, item.variants.size)
        assertEquals(720 to 1280, item.width to item.height)
    }

    @Test
    fun embedCarouselKeepsChildIdentityAndOnlyTheLargestImage() {
        val first = JSONObject().put("id", "photo-child").put("is_video", false).put("display_resources", res(640, 1080, 750))
        val second = JSONObject().put("id", "video-child").put("is_video", true).put("video_url", "https://cdn/clip.mp4")
        val media = JSONObject().put("id", "parent").put("edge_sidecar_to_children", JSONObject().put("edges", JSONArray()
            .put(JSONObject().put("node", first)).put(JSONObject().put("node", second))))
        val items = InstagramReader.parseEmbed(page(media))!!.items
        assertEquals(listOf("photo-child", "video-child"), items.map { it.id })
        assertEquals(listOf("https://cdn/1080.jpg"), items.first().variants.map { it.url })
        assertEquals(2, items.size)
    }

    @Test
    fun unsupportedEmbedVideoDoesNotBecomeItsPoster() {
        val media = JSONObject().put("is_video", true).put("video_dash_manifest", """<MPD><Period><AdaptationSet mimeType="video/mp4">
            <SegmentTemplate media="clip-${'$'}Number${'$'}.m4s"/><Representation><BaseURL>https://cdn/clip.mp4</BaseURL></Representation>
            </AdaptationSet></Period></MPD>""")
        assertNull(InstagramReader.parseEmbed(page(media) + """<img class="EmbeddedMediaImage" src="https://cdn/poster.jpg">"""))
    }

    @Test
    fun readsCurrentGraphqlApiAndEmbeddedScriptContainers() {
        val media = JSONObject().put("__typename", "XDTGraphVideo").put("is_video", true)
            .put("video_url", "https://cdn/reel.mp4")
        val payload = JSONObject().put("data", JSONObject().put("xdt_shortcode_media", media))
        assertTrue(InstagramReader.parseApi(payload.toString())!!.items.single().isVideo)
        assertEquals("https://cdn/reel.mp4", InstagramReader.parseEmbed(
            """<script type="application/json">$payload</script>""",
        )!!.items.single().url)
        val context = JSONObject().put("gql_data", JSONObject().put("xdt_shortcode_media", media)).toString()
        assertTrue(InstagramReader.parseEmbed("""<script>{"contextJSON":${JSONObject.quote(context)}}</script>""")!!.items.single().isVideo)
        val webInfo = JSONObject().put("data", JSONObject().put("xdt_api__v1__media__shortcode__web_info",
            JSONObject().put("items", JSONArray().put(media))))
        assertTrue(InstagramReader.parseApi(webInfo.toString())!!.items.single().isVideo)
        assertTrue(InstagramReader.parseEmbed("""<script type="application/json">$webInfo</script>""")!!.items.single().isVideo)
    }

    @Test
    fun incompleteMixedCarouselDoesNotSilentlyBecomeAPhotoOnlyPost() {
        val photo = JSONObject().put("display_resources", res(640, 1080))
        val unavailableVideo = JSONObject().put("is_video", true).put("display_url", "https://cdn/poster.jpg")
        val media = JSONObject().put("edge_sidecar_to_children", JSONObject().put("edges", JSONArray()
            .put(JSONObject().put("node", photo)).put(JSONObject().put("node", unavailableVideo))))
        assertNull(InstagramReader.parseEmbed(page(media) + """<img class="EmbeddedMediaImage" src="https://cdn/poster.jpg">"""))
        val unavailableCarousel = JSONObject().put("__typename", "XDTGraphSidecar").put("display_url", "https://cdn/poster.jpg")
        assertNull(InstagramReader.parseEmbed(page(unavailableCarousel)))
        val unavailableReel = JSONObject().put("__typename", "XDTGraphVideo").put("display_url", "https://cdn/poster.jpg")
        assertNull(InstagramReader.parseEmbed(page(unavailableReel)))
    }

    @Test
    fun nothingOnOtherPages() {
        assertNull(InstagramReader.parseEmbed("<html><body>Log in</body></html>"))
    }
}

class InstagramApiTest {
    private fun api(vararg media: JSONObject): String = JSONObject().put("items", JSONArray(media.toList())).toString()

    private fun version(name: String, width: Int, height: Int, bitrate: Int = 0): JSONObject = JSONObject()
        .put("url", "https://cdn/$name.mp4").put("width", width).put("height", height).put("bitrate", bitrate)

    private fun video(id: String): JSONObject = JSONObject().put("id", id).put("media_type", 2)
        .put("video_versions", JSONArray().put(version(id, 720, 1280)))

    private fun representation(name: String, bandwidth: Int, width: Int = 0, height: Int = 0, extra: String = ""): String =
        """<Representation id="$name" bandwidth="$bandwidth" width="$width" height="$height">
            <BaseURL>https://cdn/$name.mp4</BaseURL>$extra</Representation>"""

    private fun manifest(videos: String, audios: String, videoExtra: String = "", audioExtra: String = ""): String =
        """<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static"><Period>
            <AdaptationSet mimeType="video/mp4" codecs="avc1.640028">$videoExtra$videos</AdaptationSet>
            <AdaptationSet mimeType="audio/mp4" codecs="mp4a.40.2">$audioExtra$audios</AdaptationSet>
            </Period></MPD>"""

    @Test
    fun acceptsSingleVideoWithoutOptionalMetadata() {
        val json = """{"items":[{"video_versions":[{"url":"https://cdn/only.mp4","width":720,"height":1280,"bitrate":1234567}]}]}"""
        val post = InstagramReader.parseApi(json)!!
        assertEquals("Instagram video", post.title)
        assertNull(post.owner)
        assertNull(post.thumbnail)
        assertEquals("https://cdn/only.mp4", post.items.single().url)
        assertEquals(1_234_567, post.items.single().variants.single().bitrate)
        assertNull(post.items.single().id)
        assertNull(post.items.single().durationSec)
    }

    @Test
    fun suppliedPlaylistsAreNotMislabelledAsHttpMp4() {
        val media = video("full-file").put("video_url", "https://cdn/master.m3u8").put("video_versions", JSONArray()
            .put(version("full-file", 720, 1280))
            .put(JSONObject().put("url", "https://cdn/other.m3u8"))
            .put(JSONObject().put("url", "https://cdn/dash.mpd")))
        val item = InstagramReader.parseApi(api(media))!!.items.single()
        assertEquals(listOf("https://cdn/full-file.mp4"), item.variants.map { it.url })
        assertTrue(item.variants.all { it.protocol == StreamProtocol.HTTP })
    }

    @Test
    fun keepsEveryHttpVersionRanksAndDeduplicatesByUrlNotResolution() {
        val media = video("ranked").put("video_versions", JSONArray()
            .put(version("480", 480, 854, 200_000))
            .put(version("720-low", 720, 1280, 800_000))
            .put(version("tall-low-short-side", 600, 2000, 5_000_000))
            .put(version("1080", 1080, 1920, 2_000_000).put("file_size", 4_321_000L))
            .put(version("720-high", 720, 1280, 1_600_000))
            .put(version("720-wide", 1280, 800, 100_000))
            .put(version("720-high", 720, 1280, 1_600_000))
            .put(version("480", 0, 0))
            .put(JSONObject().put("url", "file:///local.mp4"))
            .put(JSONObject().put("url", "javascript:alert(1)"))
            .put(JSONObject().put("url", "https://"))
            .put(JSONObject().put("url", JSONObject.NULL)))
        val item = InstagramReader.parseApi(api(media))!!.items.single()
        assertEquals(listOf("1080", "720-wide", "720-high", "720-low", "tall-low-short-side", "480")
            .map { "https://cdn/$it.mp4" }, item.variants.map { it.url })
        assertEquals(item.variants.first().url, item.url)
        assertEquals(1080 to 1920, item.width to item.height)
        assertEquals(4_321_000L, item.variants.first().sizeBytes)
        assertEquals(2_000_000, item.variants.first().bitrate)
        assertTrue(item.variants.all { it.protocol == StreamProtocol.HTTP })
    }

    @Test
    fun ranksImagesAndKeepsCarouselIdentitySeparateFromVariants() {
        val images = JSONArray().put(JSONObject().put("url", "https://cdn/small.jpg").put("width", 640).put("height", 800))
            .put(JSONObject().put("url", "https://cdn/large.jpg").put("width", 1080).put("height", 1350))
            .put(JSONObject().put("url", "https://cdn/large.jpg").put("width", 1080).put("height", 1350))
        val photo = JSONObject().put("pk", "photo-id").put("media_type", 1)
            .put("image_versions2", JSONObject().put("candidates", images))
        val clip = video("clip-id").put("video_duration", 7.25).put("video_versions", JSONArray()
            .put(version("clip-480", 480, 854)).put(version("clip-1080", 1080, 1920)))
        val post = InstagramReader.parseApi(api(JSONObject().put("id", "carousel-id").put("media_type", 8)
            .put("carousel_media", JSONArray().put(photo).put(clip))))!!
        assertEquals(listOf("photo-id", "clip-id"), post.items.map { it.id })
        assertEquals(listOf(false, true), post.items.map { it.isVideo })
        assertEquals(listOf(1, 2), post.items.map { it.variants.size })
        assertEquals("https://cdn/large.jpg", post.items.first().url)
        assertEquals(1080 to 1350, post.items.first().width to post.items.first().height)
        assertEquals(7.25, post.items[1].durationSec!!, 0.0)
        assertNull(post.durationSec)
    }

    @Test
    fun maximumPhotoUsesPixelAreaRatherThanVideoShortSideRanking() {
        val candidates = JSONArray()
            .put(JSONObject().put("url", "https://cdn/square.jpg").put("width", 1080).put("height", 1080))
            .put(JSONObject().put("url", "https://cdn/full.jpg").put("width", 1000).put("height", 2000))
        val item = InstagramReader.parseApi(api(JSONObject().put("media_type", 1)
            .put("image_versions2", JSONObject().put("candidates", candidates))))!!.items.single()
        assertEquals(listOf("https://cdn/full.jpg"), item.variants.map { it.url })
    }

    @Test
    fun silentDirectAndManifestVideosRemainDownloadableWithoutAudio() {
        val direct = InstagramReader.parseApi(api(video("silent").put("has_audio", false)))!!.items.single()
        assertFalse(direct.variants.single().hasAudio)
        val xml = """<MPD><Period><AdaptationSet mimeType="video/mp4" codecs="avc1.640028">
            ${representation("silent-dash", 1_000_000, 720, 1280)}
            </AdaptationSet></Period></MPD>"""
        val item = InstagramReader.parseApi(api(JSONObject().put("media_type", 2).put("video_dash_manifest", xml)))!!.items.single()
        assertEquals("https://cdn/silent-dash.mp4", item.url)
        assertFalse(item.variants.single().hasAudio)
        assertTrue(item.audioVariants.isEmpty())
    }

    @Test
    fun selectsOnlyTheRequestedStoryIncludingOwnerSuffixedIds() {
        val first = video("111_99").put("pk", "111")
        val second = video("222_99").put("pk", "222").put("video_duration", 8.5)
        val response = api(first, second)
        assertEquals("111_99", InstagramReader.parseApi(response)!!.items.single().id)
        val requested = InstagramReader.parseApi(response, expectedMediaId = "222")!!
        assertEquals("222_99", requested.items.single().id)
        assertEquals("https://cdn/222_99.mp4", requested.items.single().url)
        assertEquals(8.5, requested.durationSec!!, 0.0)
        assertNull(InstagramReader.parseApi(response, expectedMediaId = "333"))
        assertNull(InstagramReader.parseApi(api(video("2222")), expectedMediaId = "222"))
        val unidentified = video("unknown").apply { remove("id") }
        assertNull(InstagramReader.parseApi(api(unidentified), expectedMediaId = "222"))
    }

    @Test
    fun selectsRequestedStoryFromReelContainersWithoutUsingTheReelOwnerId() {
        val contents = JSONArray().put(video("111")).put(video("222"))
        val reel = JSONObject().put("id", "owner-id").put("items", contents)
        listOf(
            JSONObject().put("reel", reel),
            JSONObject().put("reels_media", JSONArray().put(reel)),
            JSONObject().put("reels", JSONObject().put("owner-id", reel)),
        ).forEach { response ->
            assertEquals("222", InstagramReader.parseApi(response.toString(), "222")!!.items.single().id)
            assertNull(InstagramReader.parseApi(response.toString(), "owner-id"))
            assertNull(InstagramReader.parseApi(response.toString(), "absent"))
        }
    }

    @Test
    fun directManifestRepresentationsUseBestAudioAndKeepEveryRealAudioChoice() {
        val xml = manifest(
            representation("dash480", 450_000, 480, 854, "<SegmentBase indexRange=\"0-1200\"><Initialization range=\"0-999\"/></SegmentBase>") +
                representation("dash1080", 2_500_000, 1080, 1920),
            representation("audio64", 64_000) + representation("audio128", 128_000) + representation("audio128", 128_000),
        )
        val media = video("progressive720").put("video_dash_manifest", xml).put("video_duration", 10.0)
        val item = InstagramReader.parseApi(api(media))!!.items.single()
        assertEquals(listOf("dash1080", "progressive720", "dash480").map { "https://cdn/$it.mp4" }, item.variants.map { it.url })
        assertEquals("https://cdn/audio128.mp4", item.variants[0].audioUrl)
        assertNull(item.variants[1].audioUrl)
        assertEquals("https://cdn/audio128.mp4", item.variants[2].audioUrl)
        assertEquals(listOf("audio128", "audio64").map { "https://cdn/$it.mp4" }, item.audioVariants.map { it.url })
        assertEquals(listOf(128_000, 64_000), item.audioVariants.map { it.bitrate })
        assertTrue(item.audioVariants.all { it.audioUrl == null && it.protocol == StreamProtocol.HTTP })
    }

    @Test
    fun duplicateProgressiveManifestUrlStillRequiresItsPairedAudio() {
        val xml = manifest(representation("same", 2_000_000, 1080, 1920), representation("audio", 128_000))
        val item = InstagramReader.parseApi(api(video("same").put("video_dash_manifest", xml)))!!.items.single()
        assertEquals(1, item.variants.size)
        assertEquals("https://cdn/audio.mp4", item.variants.single().audioUrl)
    }

    @Test
    fun videoOnlyManifestWithUnsupportedAudioDoesNotOfferSilentVideo() {
        val xml = manifest(representation("silent", 2_000_000, 1080, 1920), representation("segmented-audio", 128_000),
            audioExtra = """<SegmentTemplate media="audio-${'$'}Number${'$'}.m4s"/>""")
        val item = InstagramReader.parseApi(api(video("muxed").put("video_dash_manifest", xml)))!!.items.single()
        assertEquals(listOf("https://cdn/muxed.mp4"), item.variants.map { it.url })
        assertTrue(item.audioVariants.isEmpty())
        assertNull(InstagramReader.parseApi(api(video("silent").put("video_dash_manifest", xml))))
    }

    @Test
    fun rejectsSegmentTemplatesListsAndDrmAtInheritedAndRepresentationScopes() {
        listOf("<SegmentTemplate/>", "<SegmentList/>", "<ContentProtection schemeIdUri=\"urn:uuid:example\"/>").forEach { unsupported ->
            val xml = manifest(representation("blocked", 2_000_000, 1080, 1920), representation("audio", 128_000), videoExtra = unsupported)
            val item = InstagramReader.parseApi(api(video("fallback").put("video_dash_manifest", xml)))!!.items.single()
            assertEquals(listOf("https://cdn/fallback.mp4"), item.variants.map { it.url })
            assertNull(InstagramReader.parseApi(api(video("blocked").put("video_dash_manifest", xml))))
            val atRep = manifest(representation("blocked", 2_000_000, 1080, 1920, unsupported), representation("audio", 128_000))
            assertNull(InstagramReader.parseApi(api(video("blocked").put("video_dash_manifest", atRep))))
            val atPeriod = manifest(representation("blocked", 2_000_000, 1080, 1920), representation("audio", 128_000))
                .replace("<Period>", "<Period>$unsupported")
            assertNull(InstagramReader.parseApi(api(video("blocked").put("video_dash_manifest", atPeriod))))
        }
    }

    @Test
    fun onlyExplicitHttpFullFileRepresentationBaseUrlsAreSupported() {
        listOf("relative.mp4", "//cdn/full.mp4", "file:///full.mp4", "https://cdn/", "https://cdn/segment.m4s").forEach { url ->
            val xml = manifest(representation("invalid", 2_000_000, 1080, 1920).replace("https://cdn/invalid.mp4", url), representation("audio", 128_000))
            val item = InstagramReader.parseApi(api(video("fallback").put("video_dashmpd", xml)))!!.items.single()
            assertEquals(listOf("https://cdn/fallback.mp4"), item.variants.map { it.url })
        }
        val inheritedBase = """<MPD><Period><AdaptationSet mimeType="video/mp4"><BaseURL>https://cdn/directory/</BaseURL>
            <Representation width="1080" height="1920"/></AdaptationSet></Period></MPD>"""
        val item = InstagramReader.parseApi(api(video("fallback").put("video_dashmpd", inheritedBase)))!!.items.single()
        assertEquals(1, item.variants.size)
    }

    @Test
    fun pairingNeverCrossesManifestPeriodsOrBorrowsMusicMetadata() {
        val splitPeriods = """<MPD><Period><AdaptationSet mimeType="video/mp4">${representation("silent", 1_000_000, 1080, 1920)}</AdaptationSet></Period>
            <Period><AdaptationSet mimeType="audio/mp4">${representation("unrelated-audio", 128_000)}</AdaptationSet></Period></MPD>"""
        val song = JSONObject().put("music_info", JSONObject().put("music_asset_info", JSONObject().put("progressive_download_url", "https://cdn/song.m4a")))
        val media = video("muxed").put("video_dash_manifest", splitPeriods).put("music_metadata", song)
        val post = InstagramReader.parseApi(api(media))!!
        assertEquals(listOf("https://cdn/muxed.mp4"), post.items.single().variants.map { it.url })
        assertNull(post.music)
        assertTrue(post.items.single().audioVariants.isEmpty())
        val normalReel = InstagramReader.parseApi(api(video("reel").put("music_metadata", song)))!!
        assertTrue(normalReel.items.single().audioVariants.isEmpty())
        assertNull(normalReel.music)
    }

    @Test
    fun rejectsXmlDeclarationsWithExternalEntitiesAndKeepsMuxedFallback() {
        val xml = """<!DOCTYPE MPD [<!ENTITY remote SYSTEM "file:///not-read">]><MPD><Period><AdaptationSet mimeType="video/mp4">
            <Representation><BaseURL>&remote;</BaseURL></Representation></AdaptationSet></Period></MPD>"""
        val item = InstagramReader.parseApi(api(video("fallback").put("video_dash_manifest", xml)))!!.items.single()
        assertEquals(listOf("https://cdn/fallback.mp4"), item.variants.map { it.url })
    }

    @org.junit.Test
    fun shortcodeToMediaId() {
        // A well-known pair: the shortcode is the id in Instagram's base 64.
        org.junit.Assert.assertEquals("2582239940044490041", InstagramReader.mediaId("CPV9YtPLYU5"))
    }

    @org.junit.Test
    fun photoCarouselWithSong() {
        val json = """{"items":[{"media_type":8,"user":{"username":"nat"},"caption":{"text":"Sunset walk\nmore"},
            "carousel_media":[
              {"media_type":1,"image_versions2":{"candidates":[{"url":"https://cdn/p1.jpg","width":1080,"height":1350}]}},
              {"media_type":2,"image_versions2":{"candidates":[{"url":"https://cdn/v.jpg"}]},"video_versions":[{"url":"https://cdn/v.mp4","width":720,"height":1280}]}
            ],
            "music_metadata":{"music_info":{"music_asset_info":{"progressive_download_url":"https://cdn/song.m4a"}}}}]}"""
        val post = InstagramReader.parseApi(json)!!
        org.junit.Assert.assertEquals("Sunset walk", post.title)
        org.junit.Assert.assertEquals(listOf(false, true), post.items.map { it.isVideo })
        org.junit.Assert.assertEquals("https://cdn/song.m4a", post.music)
    }

    @org.junit.Test
    fun signedOutAnswerIsNotAPost() {
        org.junit.Assert.assertNull(InstagramReader.parseApi("""{"message":"login_required","status":"fail"}"""))
        org.junit.Assert.assertNull(InstagramReader.parseApi("<html>Login</html>"))
    }
}
