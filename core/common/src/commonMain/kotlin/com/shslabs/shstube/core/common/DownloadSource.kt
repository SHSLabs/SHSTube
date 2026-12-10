package com.shslabs.shstube.core.common

import com.shslabs.shstube.core.model.DownloadTask

/** Reads provenance saved with the download, never the file name or current browser page. */
fun DownloadTask.sourcePlatformLabel(): String {
    // Torrent aggregate rows and completed payloads keep different URLs but the same saved source marker.
    if (sourceHost.equals("torrent", ignoreCase = true) || pageUrl?.startsWith("quicktube:torrent:", true) == true ||
        url.startsWith("magnet:", true)
    ) return "Torrent"

    val recordedSource = when (sourceHost?.trim()?.lowercase()) {
        "browser" -> "Browser"
        "camera" -> "Camera"
        "whatsapp" -> "WhatsApp Status"
        else -> null
    }
    if (recordedSource != null) return recordedSource

    val host = webHost(pageUrl)
        ?: sourceHost?.takeIf { Urls.looksLikeUrl(it) }?.let { webHost(Urls.normalize(it)) }
        ?: webHost(url)
    if (host == null) return if (url.startsWith("file:", true) || url.startsWith("content:", true)) {
        "Local file"
    } else {
        "Unknown source"
    }
    val platform = Urls.platformOf("https://$host")
    return if (platform == Platform.OTHER) host else platform.title
}

private fun webHost(value: String?): String? = value?.trim()
    ?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
    ?.let(Urls::host)?.lowercase()?.removePrefix("www.")?.removePrefix("m.")
