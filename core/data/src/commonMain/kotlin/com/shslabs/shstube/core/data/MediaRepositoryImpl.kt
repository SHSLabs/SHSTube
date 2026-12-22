package com.shslabs.shstube.core.data

import com.shslabs.shstube.core.extractor.MediaExtractor
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.model.Page
import com.shslabs.shstube.core.model.SearchFilter
import com.shslabs.shstube.core.model.VideoDetails

internal class MediaRepositoryImpl(
    private val extractor: MediaExtractor,
    /** Site engine that updates itself without an app release (yt-dlp), used when [extractor] fails on a video. */
    private val fallback: () -> com.shslabs.shstube.core.extractor.UniversalExtractor? = { null },
) : MediaRepository {
    // Stream URLs expire after a few hours; keep details briefly so back/forward navigation is instant.
    private val detailsCache = com.shslabs.shstube.core.common.RequestCache<String, VideoDetails>(30)


    override suspend fun suggestions(query: String) = extractor.suggestions(query)
    // YouTube sometimes lists the same video twice in one page; the lists key items by URL, so duplicates go here.
    override suspend fun search(query: String, filter: SearchFilter, page: Any?) = extractor.search(query, filter, page).distinct()
    override suspend fun trending(page: Any?) = extractor.trending(page).distinct()
    override suspend fun musicHome() = extractor.musicHome().map { it.copy(items = it.items.distinctBy { i -> i.url }) }
    override suspend fun comments(url: String, page: Any?) = extractor.comments(url, page)
    override suspend fun channel(url: String, page: Any?) = extractor.channel(url, page).let { it.copy(videos = it.videos.distinct()) }
    override suspend fun channelTab(url: String, tab: com.shslabs.shstube.core.model.ChannelTab, page: Any?) =
        extractor.channelTab(url, tab, page).distinct()
    override suspend fun playlist(url: String, page: Any?) = extractor.playlist(url, page).let { it.copy(videos = it.videos.distinct()) }
    override fun canExtract(url: String) = extractor.canHandle(url)
    override fun linkKind(url: String) = extractor.linkKind(url)

    override suspend fun details(url: String, forceRefresh: Boolean): VideoDetails {
        val key = com.shslabs.shstube.core.common.Urls.youtubeVideoId(url)?.let { "https://www.youtube.com/watch?v=$it" } ?: url
        return detailsCache.get(key, forceRefresh, { if (it.item.isLive) 15_000 else CACHE_MS }) {
            try {
                // One extraction already supplies metadata, formats, thumbnails and caption URLs.
                extractor.details(key).let { it.copy(related = it.related.distinctBy { item -> item.url }) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                return@get fromUniversal(key, forceRefresh) ?: throw e
            }.let { details ->
                if (details.videoStream() != null || details.item.isLive || com.shslabs.shstube.core.common.Urls.youtubeVideoId(key) == null) details
                else {
                    // StreamInfo may succeed with audio/metadata alone. Keep its metadata and
                    // captions if the site engine can fill in the missing playback formats.
                    val alternate = try { fromUniversal(key, forceRefresh) }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                    if (alternate?.videoStream() == null) details else details.copy(
                        playbackUrl = alternate.playbackUrl, playbackMime = alternate.playbackMime,
                        audioPlaybackUrl = alternate.audioPlaybackUrl ?: details.audioPlaybackUrl,
                        options = (alternate.options + details.options).distinctBy { it.url },
                        subtitles = details.subtitles.ifEmpty { alternate.subtitles })
                }
            }
        }
    }

    private suspend fun fromUniversal(url: String, fresh: Boolean): VideoDetails? {
        val page = (if (fresh) fallback()?.extractFresh(url) else fallback()?.extract(url))?.takeIf { it.options.isNotEmpty() } ?: return null
        // Something playable without merging: a file with its own sound, best quality first; audio for the music player.
        val muxed = page.options.filter { it.kind == com.shslabs.shstube.core.model.FormatKind.VIDEO && it.audioUrl == null }.maxByOrNull { it.height }
        val audio = page.options.filter { it.kind == com.shslabs.shstube.core.model.FormatKind.AUDIO && !it.extractAudio }.maxByOrNull { it.bitrate }
        return VideoDetails(
            item = MediaItem(url = url, title = page.title, thumbnail = page.thumbnail, durationSec = page.durationSec?.toLong() ?: -1),
            description = "", likeCount = -1, subscriberCount = -1, uploadDate = null,
            playbackUrl = muxed?.url, playbackMime = muxed?.mimeType, hlsUrl = null, dashUrl = null,
            audioPlaybackUrl = audio?.url, options = page.options.map { option ->
                option.copy(headers = (page.headers + option.headers).filterKeys {
                    it.lowercase() in setOf("user-agent", "referer", "origin", "accept", "accept-language")
                })
            }, related = emptyList(), commentsUrl = null,
            subtitles = page.subtitles,
        )
    }

    private fun Page<MediaItem>.distinct() = copy(items = items.distinctBy { it.url })

    private companion object {
        const val CACHE_MS = 5 * 60 * 1000L
    }
}
