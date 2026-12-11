package com.shslabs.shstube.core.downloadsheet

import com.shslabs.shstube.core.extractor.InstagramFetcher
import com.shslabs.shstube.core.extractor.InstagramPost
import com.shslabs.shstube.core.extractor.InstagramVariant
import com.shslabs.shstube.core.model.DownloadOption
import com.shslabs.shstube.core.model.FormatKind

/** Each post item owns its quality ladder; variants must never become additional carousel items. */
fun InstagramPost.sheetTarget(pageUrl: String, fetcher: InstagramFetcher): SheetTarget.Direct {
    val options = buildList {
        val photos = items.filter { !it.isVideo }.map { it.url }
        music?.takeIf { photos.isNotEmpty() }?.let { song ->
            add(photoPostOptions(photos, song).first().copy(
                itemId = "ig-slideshow", itemTitle = "Video with sound", headers = fetcher.mediaHeaders(photos + song, pageUrl),
            ))
        }
        items.forEachIndexed { index, item ->
            val key = "ig-$index-${item.id.orEmpty()}"
            val name = (if (item.isVideo) "Video" else "Photo") + if (items.size > 1) " ${index + 1}" else ""
            val duration = item.durationSec?.toLong()
            fun dimensions(w: Int, h: Int) = if (w > 0 && h > 0) "$w × $h" else name
            val variants = if (item.isVideo) item.variants else item.variants.sortedWith(
                compareByDescending<InstagramVariant> { it.width.toLong() * it.height }
                    .thenByDescending { maxOf(it.width, it.height) }.thenByDescending { it.sizeBytes },
            ).take(1)
            variants.forEachIndexed { variantIndex, variant ->
                val shortSide = minOf(variant.width, variant.height).coerceAtLeast(0)
                add(DownloadOption(
                    id = "$key-v$variantIndex", kind = if (item.isVideo) FormatKind.VIDEO else FormatKind.IMAGE,
                    title = if (shortSide > 0 && item.isVideo) "${shortSide}p" else if (!item.isVideo) "Photo" else "Original",
                    info = dimensions(variant.width, variant.height) + if (item.isVideo && variant.bitrate > 0) " · ${variant.bitrate / 1000} kbps" else "",
                    ext = if (item.isVideo) "mp4" else "jpg", mimeType = if (item.isVideo) "video/mp4" else "image/jpeg",
                    url = variant.url, audioUrl = variant.audioUrl, protocol = variant.protocol,
                    sizeBytes = variant.sizeBytes, bitrate = variant.bitrate / 1000, height = shortSide,
                    thumbnail = item.thumbnail, itemId = key, itemTitle = name, durationSec = duration,
                    label = if (item.isVideo && shortSide > 0) "${shortSide}p" else if (!item.isVideo) "Original" else null,
                    headers = fetcher.mediaHeaders(listOfNotNull(variant.url, variant.audioUrl), pageUrl),
                ))
            }
            if (item.isVideo) {
                item.audioVariants.forEachIndexed { audioIndex, audio ->
                    add(DownloadOption(
                        id = "$key-a$audioIndex", kind = FormatKind.AUDIO, title = "Audio only (M4A)",
                        info = "Standalone audio" + if (audio.bitrate > 0) " · ${audio.bitrate / 1000} kbps" else "",
                        ext = "m4a", mimeType = "audio/mp4", url = audio.url, protocol = audio.protocol,
                        sizeBytes = audio.sizeBytes, bitrate = audio.bitrate / 1000, thumbnail = item.thumbnail,
                        itemId = key, itemTitle = name, durationSec = duration, headers = fetcher.mediaHeaders(audio.url, pageUrl),
                    ))
                }
                if (item.audioVariants.isEmpty()) {
                    // Progressive sources are muxed. Prefer the smallest for audio extraction, not the largest video.
                    val source = item.variants.lastOrNull { it.hasAudio && it.audioUrl == null }
                    if (source != null) add(DownloadOption(
                        id = "$key-extract", kind = FormatKind.AUDIO, title = "Extract audio (M4A)",
                        info = "Downloads the video, then keeps its audio", ext = "m4a", mimeType = "audio/mp4",
                        url = source.url, protocol = source.protocol, sizeBytes = source.sizeBytes, extractAudio = true,
                        thumbnail = item.thumbnail, itemId = key, itemTitle = name, durationSec = duration,
                        headers = fetcher.mediaHeaders(source.url, pageUrl),
                    ))
                }
            }
        }
    }
    return SheetTarget.Direct(title, pageUrl, thumbnail, options, items = true, durationSec = durationSec)
}

/** A single quality (highest first) per item is selected initially; choosing audio replaces its video. */
internal fun initialPostChoices(options: List<DownloadOption>): Set<String> =
    options.groupBy { it.itemId ?: it.id }.values.mapNotNull { it.firstOrNull()?.id }.toSet()

internal fun selectPostChoice(options: List<DownloadOption>, picked: Set<String>, option: DownloadOption): Set<String> {
    val siblings = options.filter { (it.itemId ?: it.id) == (option.itemId ?: option.id) }.map { it.id }.toSet()
    return (picked - siblings) + option.id
}
