package com.shslabs.shstube.feature.browser

import com.shslabs.shstube.core.data.BrowserAdBlockRepository
import com.shslabs.shstube.core.data.BrowserRequestPolicy
import com.shslabs.shstube.core.data.BrowserResourceType

/** WebView request metadata adapter; network-rule matching stays in the shared repository. */
internal class BrowserRequestFilter(private val adBlock: BrowserAdBlockRepository) {
    fun shouldBlock(
        url: String,
        pageUrl: String,
        headers: Map<String, String>,
        isMainFrame: Boolean,
        mediaCandidate: Boolean,
    ): Boolean {
        if (isMainFrame || mediaCandidate) return false
        val type = BrowserRequestPolicy.type(url, headers)
        if (type == BrowserResourceType.MEDIA || BrowserRequestPolicy.isDownload(url, headers) ||
            headers.keys.any { it.equals("Range", ignoreCase = true) }
        ) return false
        val initiator = headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value ?: pageUrl
        return adBlock.shouldBlock(url, pageUrl, type, initiator)
    }
}
