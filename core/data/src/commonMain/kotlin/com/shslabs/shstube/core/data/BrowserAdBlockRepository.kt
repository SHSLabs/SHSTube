package com.shslabs.shstube.core.data

import kotlinx.coroutines.flow.StateFlow
import java.net.URI

/** Browser-only network filtering; no requests from extractors, downloads or players pass through here. */
interface BrowserAdBlockRepository {
    val state: StateFlow<BrowserAdBlockState>
    suspend fun refreshIfDue(force: Boolean = false)
    suspend fun configure(change: (BrowserOptions) -> BrowserOptions)
    suspend fun setAllowed(siteUrl: String, allowed: Boolean)
    /** JSON containing CSS selectors and locally bundled scriptlets. No page content leaves the device. */
    fun pageRules(url: String, tokens: String): String? = null
    fun shouldBlock(url: String, pageUrl: String, type: BrowserResourceType, initiatorUrl: String = pageUrl): Boolean
}

data class BrowserOptions(val custom: String = "", val youtube: Boolean = true, val background: Boolean = true, val enabled: Boolean = true)

data class BrowserAdBlockState(
    val options: BrowserOptions = BrowserOptions(),
    val allowedHosts: Set<String> = emptySet(),
    val ruleCount: Int = 0,
    val loading: Boolean = true,
    val updating: Boolean = false,
    val updateFailed: Boolean = false,
    val lastUpdated: Long? = null,
    val native: Boolean = false,
) {
    fun enabledFor(url: String): Boolean = options.enabled && browserHost(url)?.let { it !in allowedHosts } == true
    fun filterPage(url: String) = enabledFor(url) && (options.youtube || browserHost(url) != "m.youtube.com")
}

enum class BrowserResourceType {
    DOCUMENT, SUBDOCUMENT, SCRIPT, IMAGE, STYLESHEET, FONT, MEDIA, XMLHTTPREQUEST, PING, OBJECT, OTHER,
}

internal fun browserHost(url: String): String? = runCatching {
    val uri = URI(url)
    if (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) uri.host?.lowercase()?.trimEnd('.') else null
}.getOrNull()

/** Preserve media manifests, segments and direct files even when a list targets their CDN. */
object BrowserRequestPolicy {
    private val mediaExtensions = setOf(
        "mp4", "m4v", "m4a", "mp3", "webm", "mov", "flv", "m3u8", "mpd", "ts", "m4s", "aac", "ogg", "oga", "opus", "wav", "flac", "mkv", "avi", "vtt", "srt",
    )
    private val downloadExtensions = setOf("zip", "rar", "7z", "gz", "tar", "pdf", "apk", "aab", "exe", "dmg", "iso", "epub", "doc", "docx", "xls", "xlsx", "ppt", "pptx")

    fun type(url: String, headers: Map<String, String>): BrowserResourceType {
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value.orEmpty().lowercase()
        val destination = header("Sec-Fetch-Dest")
        val accept = header("Accept")
        val extension = runCatching { URI(url).path.orEmpty().substringAfterLast('.').lowercase() }.getOrDefault("")
        return when {
            destination in setOf("audio", "video", "track") || extension in mediaExtensions || accept.startsWith("video/") || accept.startsWith("audio/") ||
                "mpegurl" in accept || "dash+xml" in accept -> BrowserResourceType.MEDIA
            destination == "iframe" || destination == "frame" -> BrowserResourceType.SUBDOCUMENT
            destination in setOf("script", "worker", "sharedworker", "serviceworker") || extension in setOf("js", "mjs") -> BrowserResourceType.SCRIPT
            destination == "style" || extension == "css" -> BrowserResourceType.STYLESHEET
            destination == "image" || extension in setOf("jpg", "jpeg", "gif", "png", "webp", "avif", "svg", "ico") -> BrowserResourceType.IMAGE
            destination == "font" || extension in setOf("woff", "woff2", "ttf", "otf", "eot") -> BrowserResourceType.FONT
            destination == "object" || destination == "embed" -> BrowserResourceType.OBJECT
            "ping-to" in headers.keys.map { it.lowercase() } -> BrowserResourceType.PING
            header("X-Requested-With") == "xmlhttprequest" || header("Sec-Fetch-Mode") == "cors" || "json" in accept -> BrowserResourceType.XMLHTTPREQUEST
            else -> BrowserResourceType.OTHER
        }
    }

    fun isDownload(url: String, headers: Map<String, String>): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val path = uri.path.orEmpty().lowercase()
        val query = uri.rawQuery.orEmpty().lowercase()
        return path.substringAfterLast('.') in downloadExtensions ||
            "mime_type=video_mp4" in query || "mime=video" in query || "mime=audio" in query ||
            headers.entries.any { (name, value) -> name.equals("Accept", true) && ("application/octet-stream" in value || "application/pdf" in value) }
    }
}
