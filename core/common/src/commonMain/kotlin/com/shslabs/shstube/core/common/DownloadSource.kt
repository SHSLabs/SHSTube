package com.shslabs.shstube.core.common

import com.shslabs.shstube.core.model.DownloadTask

/** Reads provenance saved with the download, never the file name or current browser page. */
fun DownloadTask.sourcePlatformLabel(): String {
    val host = Urls.host(pageUrl)
        ?: sourceHost?.takeIf { it.isNotBlank() }?.let { Urls.host(Urls.normalize(it)) }
        ?: url.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }?.let(Urls::host)
    if (host == null) return if (url.startsWith("file:", true) || url.startsWith("content:", true)) {
        "Local file"
    } else {
        "Unknown source"
    }
    val platform = Urls.platformOf("https://$host")
    return if (platform == Platform.OTHER) host else platform.title
}
