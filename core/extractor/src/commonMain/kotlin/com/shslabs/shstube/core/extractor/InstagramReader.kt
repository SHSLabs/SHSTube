package com.shslabs.shstube.core.extractor

import com.shslabs.shstube.core.model.StreamProtocol
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/** A complete HTTP resource, optionally paired with a separate complete audio resource. Bitrate is in bits/second. */
data class InstagramVariant(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val bitrate: Int = 0,
    val sizeBytes: Long = -1,
    val audioUrl: String? = null,
    val protocol: StreamProtocol = StreamProtocol.HTTP,
    val hasAudio: Boolean = true,
    /** Embed video_url may be a silent MP4 even when has_audio is absent. */
    val checkAudio: Boolean = false,
)

/** One photo or video of an Instagram post (a carousel has several). */
data class InstagramItem(
    val isVideo: Boolean,
    val url: String,
    val thumbnail: String?,
    /** Size of the file at [url]: the photo's, or the video stream's (scaled from the original to its encoding). */
    val width: Int,
    val height: Int,
    val variants: List<InstagramVariant> = listOf(InstagramVariant(url, width, height)),
    val audioVariants: List<InstagramVariant> = emptyList(),
    val durationSec: Double? = null,
    val id: String? = null,
)

data class InstagramPost(
    val title: String,
    val owner: String?,
    val thumbnail: String?,
    val items: List<InstagramItem>,
    val durationSec: Double? = null,
    /** The song added to a photo post (Instagram plays it over the photos); null when it has none. */
    val music: String? = null,
)

/** Reads supplied post/story API data and public post embed pages; it does not fetch or expand segmented streams. */
object InstagramReader {
    private val POST = Regex("""/(?:[A-Za-z0-9_.]+/)?(?:p|reel|reels|tv)/([A-Za-z0-9_-]{5,})/?""")
    private val STORY = Regex("""/stories/[A-Za-z0-9_.]+/([0-9]+)/?""")
    // Possessive matching avoids a Java regex stack frame for every byte of a large post.
    private val CONTEXT = Regex(""""contextJSON"\s*:\s*"((?:[^"\\]++|\\.)*+)"""")
    private val IMG = Regex("""<img[^>]*class="EmbeddedMediaImage"[^>]*>""")
    private val SRCSET = Regex("""srcset="([^"]+)"""")
    private val SRC = Regex("""\ssrc="([^"]+)"""")
    private val ALT = Regex("""alt="([^"]*)"""")
    private val JSON_SCRIPT = Regex("""<script\b[^>]*\btype=["']application/json["'][^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private fun permalinkPath(url: String): String? = runCatching {
        val uri = URI(url)
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.rawUserInfo != null ||
            uri.host?.lowercase() !in setOf("instagram.com", "www.instagram.com", "m.instagram.com") ||
            uri.port !in setOf(-1, 80, 443)
        ) return null
        uri.rawPath
    }.getOrNull()

    /** The post's shortcode, or null when [url] isn't a host-validated post, reel or IGTV permalink. */
    fun shortcode(url: String): String? = permalinkPath(url)?.let { POST.matchEntire(it)?.groupValues?.get(1) }

    fun storyId(url: String): String? = permalinkPath(url)?.takeUnless { it.startsWith("/stories/highlights/") }
        ?.let { STORY.matchEntire(it)?.groupValues?.get(1) }

    fun isSupportedUrl(url: String): Boolean = shortcode(url) != null || storyId(url) != null

    /** True only for a host-validated reel or IGTV path, not a username containing those words. */
    fun isVideoPermalink(url: String): Boolean = permalinkPath(url)?.let {
        POST.matchEntire(it) != null && it.trimEnd('/').substringBeforeLast('/').substringAfterLast('/') in setOf("reel", "reels", "tv")
    } == true

    fun embedUrl(shortcode: String) = "https://www.instagram.com/p/$shortcode/embed/captioned/"

    /** The app's media API (needs the signed-in session, and [API_HEADERS]): every item, and a photo post's song. */
    fun apiUrl(shortcode: String) = "https://www.instagram.com/api/v1/media/${mediaId(shortcode)}/info/"

    fun requestApiUrl(url: String): String? = shortcode(url)?.let(::apiUrl)
        ?: storyId(url)?.let { "https://www.instagram.com/api/v1/media/$it/info/" }

    /** Stories have no supported embed endpoint. */
    fun requestEmbedUrl(url: String): String? = shortcode(url)?.let(::embedUrl)

    fun postPageUrl(url: String): String? = shortcode(url)?.let { code ->
        val path = permalinkPath(url)!!.trimEnd('/').substringBeforeLast('/').substringAfterLast('/')
        "https://www.instagram.com/${if (path == "reels") "reel" else path}/$code/"
    }

    /** As in InstaDownload's tryPostPage: match the requested product before reading children.
     * A page may contain unrelated recommendations, avatars and an Open Graph poster. */
    fun parsePostPage(url: String, html: String): InstagramPost? {
        val code = shortcode(url) ?: return null
        val expected = mediaId(code)
        fun find(value: Any?, depth: Int): InstagramPost? {
            if (depth > 40) return null
            when (value) {
                is JSONObject -> {
                    val id = value.text("pk") ?: value.text("id")?.substringBefore('_')
                    val short = value.text("shortcode") ?: value.text("code")
                    if ((id == expected && (short == null || short == code)) || (id == null && short == code)) {
                        fromMedia(value)?.let { post ->
                            if (!isVideoPermalink(url) || post.items.any { it.isVideo }) return post
                        }
                    }
                    value.keys().forEach { key -> find(value.opt(key), depth + 1)?.let { return it } }
                }
                is JSONArray -> for (index in 0 until value.length()) find(value.opt(index), depth + 1)?.let { return it }
            }
            return null
        }
        for (match in JSON_SCRIPT.findAll(html)) {
            val json = match.groupValues[1]
            if (expected !in json && code !in json) continue
            val payload = runCatching { JSONObject(json) }.getOrNull() ?: continue
            find(payload, 0)?.let { return it }
        }
        return null
    }

    /** Instagram's public web app id; the API answers only requests that name it. */
    val API_HEADERS = mapOf("X-IG-App-ID" to "936619743392459", "X-Requested-With" to "XMLHttpRequest")

    /** A shortcode is the media id in base 64 (A–Z a–z 0–9 - _); longer private codes add a suffix after 11 characters. */
    internal fun mediaId(shortcode: String): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        return shortcode.take(11).fold(java.math.BigInteger.ZERO) { acc, c ->
            acc.shiftLeft(6).add(java.math.BigInteger.valueOf(alphabet.indexOf(c).coerceAtLeast(0).toLong()))
        }.toString()
    }

    /** When an ID is requested, a missing story never falls back to another item in the response. */
    fun parseApi(json: String, expectedMediaId: String? = null): InstagramPost? = runCatching {
        val root = JSONObject(json)
        val candidates = buildList {
            addAll(objects(root.optJSONArray("items")))
            addAll(objects(root.optJSONObject("reel")?.optJSONArray("items")))
            objects(root.optJSONArray("reels_media")).forEach { addAll(objects(it.optJSONArray("items"))) }
            root.optJSONObject("reels")?.let { reels ->
                reels.keys().forEach { key -> addAll(objects(reels.optJSONObject(key)?.optJSONArray("items"))) }
            }
        }
        if (candidates.isEmpty() && expectedMediaId == null) {
            return mediaNodes(root).firstNotNullOfOrNull { fromMedia(it) }
        }
        val media = if (expectedMediaId == null) candidates.firstOrNull() else candidates.firstOrNull { candidate ->
            listOfNotNull(candidate.text("id"), candidate.text("pk")).any {
                it == expectedMediaId || it.substringBefore('_') == expectedMediaId
            }
        }
        media ?: return null
        fromMedia(media)
    }.getOrNull()

    /** Null when the page holds no media (removed, private, or not an embed page). */
    fun parseEmbed(html: String): InstagramPost? {
        val payloads = CONTEXT.findAll(html).mapNotNull { match ->
            runCatching { JSONObject(unescape(match.groupValues[1])) }.getOrNull()
        } + JSON_SCRIPT.findAll(html).mapNotNull { match ->
            runCatching { JSONObject(match.groupValues[1]) }.getOrNull()
        }
        var declaredMedia = false
        payloads.forEach { payload ->
            mediaNodes(payload).forEach { media ->
                declaredMedia = true
                fromMedia(media)?.let { return it }
            }
        }
        // Never turn an unsupported reel or carousel into a downloadable poster image.
        if (declaredMedia) return null
        // A single photo may only be supplied as the embed's image.
        val tag = IMG.find(html)?.value ?: return null
        val variants = ranked(
            SRCSET.find(tag)?.groupValues?.get(1)?.let(::fromSrcset).orEmpty() +
                listOfNotNull(SRC.find(tag)?.groupValues?.get(1)?.let { httpUrl(html(it)) }?.let { InstagramVariant(it) }),
            photo = true,
        )
        val best = variants.firstOrNull() ?: return null
        val owner = ALT.find(tag)?.groupValues?.get(1)?.let(::html)?.substringAfter("@", "")?.trim()?.takeIf { it.isNotBlank() }
        val item = InstagramItem(false, best.url, best.url, best.width, best.height, listOf(best))
        return InstagramPost(owner?.let { "Photo by $it" } ?: "Instagram photo", owner, best.url, listOf(item))
    }

    /** Known post containers only: do not mistake suggested/feed videos for the requested post. */
    private fun mediaNodes(value: Any?, depth: Int = 0): List<JSONObject> {
        if (depth > 32) return emptyList()
        return when (value) {
            is JSONObject -> {
                val nodes = listOf("shortcode_media", "xdt_shortcode_media").mapNotNull(value::optJSONObject) +
                    objects(value.optJSONObject("xdt_api__v1__media__shortcode__web_info")?.optJSONArray("items"))
                if (nodes.isNotEmpty()) nodes else value.keys().asSequence()
                    .flatMap { mediaNodes(value.opt(it), depth + 1).asSequence() }.toList()
            }
            is JSONArray -> (0 until value.length()).flatMap { mediaNodes(value.opt(it), depth + 1) }
            else -> emptyList()
        }
    }

    private fun fromMedia(media: JSONObject): InstagramPost? {
        val owner = (media.optJSONObject("user") ?: media.optJSONObject("owner"))?.text("username")
        val caption = (media.optJSONObject("caption")?.text("text") ?: media.optJSONObject("edge_media_to_caption")
            ?.optJSONArray("edges")?.optJSONObject(0)?.optJSONObject("node")?.text("text"))
            ?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(80)
        val carousel = media.optJSONArray("carousel_media")
        val edges = media.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
        val children = if (carousel != null) {
            objects(carousel).also { if (it.size != carousel.length()) return null }
        } else {
            objects(edges).mapNotNull { it.optJSONObject("node") }
                .also { if (edges != null && it.size != edges.length()) return null }
        }
        if (children.isEmpty() && (media.optInt("media_type") == 8 ||
                media.text("__typename") in setOf("GraphSidecar", "XDTGraphSidecar"))) return null
        val nodes = children.ifEmpty { listOf(media) }
        val items = nodes.mapNotNull(::item)
        // A partial carousel must not silently hide a video child and present a photo-only result.
        if (items.size != nodes.size) return null
        if (items.isEmpty()) return null
        val kind = when { items.size > 1 -> "Post"; items[0].isVideo -> "Video"; else -> "Photo" }
        val asset = media.optJSONObject("music_metadata")?.optJSONObject("music_info")?.optJSONObject("music_asset_info")
        val music = (asset?.text("progressive_download_url") ?: asset?.text("fast_start_progressive_download_url"))?.let(::httpUrl)
        return InstagramPost(
            caption ?: owner?.let { "$kind by $it" } ?: "Instagram ${kind.lowercase()}", owner,
            media.text("display_url")?.let(::httpUrl) ?: items[0].thumbnail, items,
            duration(media) ?: items.singleOrNull()?.durationSec,
            music = music.takeIf { items.any { !it.isVideo } },
        )
    }

    private fun item(node: JSONObject): InstagramItem? {
        val dims = node.optJSONObject("dimensions")
        val width = (dims?.optInt("width") ?: node.optInt("original_width")).coerceAtLeast(0)
        val height = (dims?.optInt("height") ?: node.optInt("original_height")).coerceAtLeast(0)
        val images = ranked(
            objects(node.optJSONObject("image_versions2")?.optJSONArray("candidates")).mapNotNull { variant(it, "url") } +
                objects(node.optJSONArray("display_resources")).mapNotNull { variant(it, "src", "config_width", "config_height") } +
                listOfNotNull(node.text("display_url")?.let(::httpUrl)?.let { InstagramVariant(it, width, height) }),
            photo = true,
        )
        val manifests = listOf("video_dash_manifest", "video_dashmpd").mapNotNull { node.text(it)?.let(::manifest) }
        val manifestVideos = ranked(manifests.flatMap { it.videos })
        val manifestVideoUrls = manifests.flatMap { it.manifestVideoUrls }.toSet()
        val versions = objects(node.optJSONArray("video_versions")).mapNotNull { variant(it, "url") }
            .filter { fullResourceUrl(it.url) != null }
        val direct = versions +
            listOfNotNull(node.text("video_url")?.let(::fullResourceUrl)?.takeUnless { url -> versions.any { it.url == url } }?.let { url ->
                // Post dimensions describe the upload; a singular URL may name a smaller encoding.
                val short = encodedShortSide(url)
                val (w, h) = if (short != null && width > 0 && height > 0 && short < minOf(width, height)) {
                    val scale = short.toDouble() / minOf(width, height)
                    (width * scale).toInt().roundEven() to (height * scale).toInt().roundEven()
                } else width to height
                InstagramVariant(url, w, h, checkAudio = !node.has("has_audio"))
            })
        val videos = ranked(direct.mapNotNull { version ->
            // An explicit manifest URL must pass its segment/DRM and audio checks, even if repeated in video_versions.
            if (version.url !in manifestVideoUrls) version else manifestVideos.firstOrNull { it.url == version.url }?.let {
                version.copy(
                    width = version.width.takeIf { w -> w > 0 } ?: it.width,
                    height = version.height.takeIf { h -> h > 0 } ?: it.height,
                    bitrate = maxOf(version.bitrate, it.bitrate),
                    sizeBytes = version.sizeBytes.takeIf { size -> size > 0 } ?: it.sizeBytes,
                    audioUrl = it.audioUrl,
                    hasAudio = it.hasAudio,
                    checkAudio = false,
                )
            }
        } + manifestVideos)
        val hasAudio = !node.has("has_audio") || node.optBoolean("has_audio", true)
        val variants = if (isVideo(node)) videos.map {
            it.copy(hasAudio = it.hasAudio && (hasAudio || it.audioUrl != null))
        } else images.take(1)
        val best = variants.firstOrNull() ?: return null
        return InstagramItem(
            isVideo(node), best.url, images.firstOrNull()?.url, best.width, best.height, variants,
            audioVariants = if (isVideo(node)) ranked(manifests.flatMap { it.audios }) else emptyList(),
            durationSec = duration(node), id = node.text("id") ?: node.text("pk"),
        )
    }

    private fun isVideo(node: JSONObject): Boolean = node.optBoolean("is_video") || node.optInt("media_type") == 2 ||
        node.text("__typename") in setOf("GraphVideo", "XDTGraphVideo") || node.text("video_url") != null ||
        objects(node.optJSONArray("video_versions")).isNotEmpty() || node.text("video_dash_manifest") != null ||
        node.text("video_dashmpd") != null

    private data class ManifestMedia(
        val videos: List<InstagramVariant>,
        val audios: List<InstagramVariant>,
        val manifestVideoUrls: Set<String>,
    )

    /** Only explicit representation-level full-file MP4 BaseURLs are executable by the existing HTTP downloader. */
    private fun manifest(xml: String): ManifestMedia? = runCatching {
        // No DTD/entity resolution, including on Android XML providers without the optional security features.
        if (Regex("""<!\s*(?:DOCTYPE|ENTITY)""", RegexOption.IGNORE_CASE).containsMatchIn(xml)) return null
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        val mpd = builder.parse(InputSource(StringReader(xml))).documentElement
        if (mpd.name() != "MPD" || mpd.getAttribute("type") == "dynamic") return null
        val videos = mutableListOf<InstagramVariant>()
        val audios = mutableListOf<InstagramVariant>()
        val manifestVideoUrls = mutableSetOf<String>()
        mpd.children("Period").forEach { period ->
            val periodVideos = mutableListOf<Pair<InstagramVariant, Boolean>>()
            val periodAudios = mutableListOf<InstagramVariant>()
            var hasAudioRepresentation = false
            period.children("AdaptationSet").forEach { adaptation ->
                adaptation.children("Representation").forEach representation@ { rep ->
                    val scopes = listOf(mpd, period, adaptation, rep)
                    fun attribute(name: String): String = scopes.asReversed().firstNotNullOfOrNull {
                        it.getAttribute(name).takeIf { value -> value.isNotBlank() }
                    }.orEmpty()
                    val mime = attribute("mimeType").lowercase()
                    val type = attribute("contentType").ifBlank { mime.substringBefore('/') }.lowercase()
                    val codecs = attribute("codecs").lowercase().split(',').map { it.trim() }
                    val muxed = type == "video" && codecs.any { it.startsWith("mp4a") }
                    if (type == "audio") hasAudioRepresentation = true
                    val urls = rep.children("BaseURL").mapNotNull { httpUrl(it.textContent.trim()) }
                    if (type == "video") manifestVideoUrls += urls
                    if (scopes.any { scope -> scope.children().any { it.name() in setOf("SegmentTemplate", "SegmentList", "ContentProtection") } }) return@representation
                    if (mime !in setOf("video/mp4", "audio/mp4") || type !in setOf("video", "audio")) return@representation
                    if ((type == "audio") != (mime == "audio/mp4")) return@representation
                    if (codecs.any { it.startsWith("encv") || it.startsWith("enca") }) return@representation
                    urls.forEach resource@ { url ->
                        if (fullResourceUrl(url) == null) return@resource
                        val variant = InstagramVariant(
                            url, attribute("width").toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            attribute("height").toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            attribute("bandwidth").toLongOrNull()?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0,
                        )
                        if (type == "audio") periodAudios += variant else periodVideos += variant to muxed
                    }
                }
            }
            val audio = ranked(periodAudios).firstOrNull()
            audios += periodAudios
            videos += periodVideos.mapNotNull { (video, muxed) ->
                when {
                    muxed -> video
                    audio != null -> video.copy(audioUrl = audio.url)
                    !hasAudioRepresentation -> video.copy(hasAudio = false)
                    else -> null // An advertised but unsupported audio track must not silently disappear.
                }
            }
        }
        // Separate periods need concatenation; a resource from one is not the complete reel or its full audio.
        if (mpd.children("Period").size != 1) ManifestMedia(emptyList(), emptyList(), manifestVideoUrls)
        else ManifestMedia(videos, audios, manifestVideoUrls)
    }.getOrNull()

    private fun Element.name(): String = localName ?: tagName.substringAfter(':')

    private fun Element.children(name: String? = null): List<Element> = (0 until childNodes.length).mapNotNull {
        (childNodes.item(it) as? Element)?.takeIf { child -> name == null || child.name() == name }
    }

    private fun variant(node: JSONObject, key: String, width: String = "width", height: String = "height"): InstagramVariant? {
        val url = node.text(key)?.let(::httpUrl) ?: return null
        val size = listOf("size_bytes", "file_size", "sizeBytes", "content_length").firstNotNullOfOrNull {
            node.optLong(it, -1).takeIf { size -> size > 0 }
        } ?: -1
        return InstagramVariant(
            url, node.optInt(width).coerceAtLeast(0), node.optInt(height).coerceAtLeast(0),
            maxOf(node.optLong("bitrate"), node.optLong("bandwidth")).coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), size,
        )
    }

    private val QUALITY = compareByDescending<InstagramVariant> {
        if (it.width > 0 && it.height > 0) minOf(it.width, it.height) else maxOf(it.width, it.height)
    }.thenByDescending { it.width.toLong() * it.height }.thenByDescending { maxOf(it.width, it.height) }
        .thenByDescending { it.bitrate }.thenByDescending { it.sizeBytes }

    private val PHOTO_QUALITY = compareByDescending<InstagramVariant> { it.width.toLong() * it.height }
        .thenByDescending { maxOf(it.width, it.height) }.thenByDescending { it.sizeBytes }

    private fun ranked(variants: List<InstagramVariant>, photo: Boolean = false): List<InstagramVariant> =
        variants.sortedWith(if (photo) PHOTO_QUALITY else QUALITY).distinctBy { it.url }

    private fun objects(array: JSONArray?): List<JSONObject> = if (array == null) emptyList() else
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }

    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun duration(node: JSONObject): Double? = node.optDouble("video_duration").takeIf { it.isFinite() && it > 0 }

    private fun httpUrl(value: String): String? = runCatching {
        val uri = URI(value)
        value.takeIf { uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.rawUserInfo == null }
    }.getOrNull()

    /** Playlists and named fragments must not be offered as HTTP MP4 files. */
    private fun fullResourceUrl(value: String): String? = httpUrl(value)?.takeIf {
        val path = URI(it).path.orEmpty().lowercase()
        !path.endsWith('/') && listOf(".m3u8", ".m3u", ".mpd", ".m4s", ".cmfv", ".cmfa", ".ts").none { suffix -> path.endsWith(suffix) }
    }

    private fun Int.roundEven() = this + (this and 1)

    private val EFG = Regex("""[?&]efg=([^&]+)""")
    private val ENCODED_SIZE = Regex("""\.(\d{3,4})\.""")

    /** An efg encoding tag names the file's short side, not the original upload's dimensions. */
    internal fun encodedShortSide(url: String): Int? = runCatching {
        val efg = EFG.find(url)?.groupValues?.get(1) ?: return null
        val raw = java.net.URLDecoder.decode(efg, "UTF-8").replace('-', '+').replace('_', '/')
        val json = String(java.util.Base64.getDecoder().decode(raw + "=".repeat((4 - raw.length % 4) % 4)))
        ENCODED_SIZE.find(JSONObject(json).optString("vencode_tag"))?.groupValues?.get(1)?.toInt()
    }.getOrNull()

    private fun fromSrcset(srcset: String): List<InstagramVariant> = html(srcset).split(',').mapNotNull { part ->
        val bits = part.trim().split(Regex("\\s+"))
        val url = bits.firstOrNull()?.let(::httpUrl) ?: return@mapNotNull null
        InstagramVariant(url, width = bits.getOrNull(1)?.removeSuffix("w")?.toIntOrNull()?.coerceAtLeast(0) ?: 0)
    }

    internal fun largestFromSrcset(srcset: String): String? = ranked(fromSrcset(srcset)).firstOrNull()?.url

    private fun html(s: String) = s.replace("&amp;", "&").replace("&#064;", "@").replace("&quot;", "\"").replace("&#039;", "'")

    /** The JSON string literal's contents → the JSON text it holds. */
    private fun unescape(s: String): String = JSONArray("[\"$s\"]").getString(0)
}
