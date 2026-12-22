package com.shslabs.shstube.core.data

import com.shslabs.shstube.core.model.FormatKind
import com.shslabs.shstube.core.model.StreamProtocol
import com.shslabs.shstube.core.model.VideoDetails

/** Keep the audio partner of a video-only rendition. Prefer one connection for the same height. */
data class VideoStream(val url: String, val audio: String? = null, val headers: Map<String, String> = emptyMap())

fun VideoDetails.videoStream(height: Int? = null, audioOnly: Boolean = false): VideoStream? {
    fun single(url: String?) = url?.takeIf(String::isNotBlank)?.let { address ->
        VideoStream(address, headers = options.firstOrNull { it.url == address }?.headers.orEmpty())
    }
    if (audioOnly) single(audioPlaybackUrl)?.let { return it }
    if (item.isLive) (single(hlsUrl) ?: single(dashUrl))?.let { return it }
    val choices = options.filter { it.kind == FormatKind.VIDEO && it.url.isNotBlank() && it.protocol == StreamProtocol.HTTP }
    val ranked = choices.sortedWith(compareByDescending<com.shslabs.shstube.core.model.DownloadOption> { it.height }.thenBy { it.audioUrl != null })
    val selected = ranked.firstOrNull { it.height == height }
        ?: ranked.firstOrNull { it.height in 361..720 }
        ?: single(playbackUrl)?.let { return it }
        ?: ranked.firstOrNull { it.height in 1..360 }
        ?: ranked.lastOrNull()
    if (selected != null) return VideoStream(selected.url, selected.audioUrl, selected.headers)
    return single(hlsUrl) ?: single(dashUrl)
}
