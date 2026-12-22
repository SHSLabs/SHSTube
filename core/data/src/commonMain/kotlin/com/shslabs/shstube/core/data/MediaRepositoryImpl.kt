package com.shslabs.shstube.core.data

import com.shslabs.shstube.core.extractor.MediaExtractor
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.model.Page
import com.shslabs.shstube.core.model.SearchFilter
import com.shslabs.shstube.core.model.FormatKind
import com.shslabs.shstube.core.model.StreamProtocol
import com.shslabs.shstube.core.model.VideoDetails
import kotlinx.coroutines.*
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class MediaRepositoryImpl(
    private val extractor: MediaExtractor,
    /** Site engine that updates itself without an app release (yt-dlp), used when [extractor] fails on a video. */
    private val fallback: () -> com.shslabs.shstube.core.extractor.UniversalExtractor? = { null },
) : MediaRepository {
    // Stream URLs expire after a few hours; keep details briefly so back/forward navigation is instant.
    private val detailsCache = com.shslabs.shstube.core.common.RequestCache<String, VideoDetails>(30)
    // NewPipe and the platform's Python runner both make blocking calls. Keep the losing
    // call off the requesting coroutine's completion path, and bound work across rapid taps.
    private val lookups = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nativeSlots = Semaphore(4)
    private val alternateSlots = Semaphore(2)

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

    override suspend fun songDetails(url: String): VideoDetails {
        require(com.shslabs.shstube.core.common.Urls.youtubeVideoId(url) != null)
        val site = alternateSlots.withPermit { attempt { fromUniversal(url, fresh = false) }.getOrNull() }
        if (site != null && site.options.any { it.kind == FormatKind.AUDIO }) return site
        // details() can run the site engine again after a long NewPipe request outlives the miss cache.
        return nativeSlots.withPermit { extractor.details(url) }
    }

    override suspend fun details(url: String, forceRefresh: Boolean): VideoDetails {
        val youtube = com.shslabs.shstube.core.common.Urls.youtubeVideoId(url)
        val key = youtube?.let { "https://www.youtube.com/watch?v=$it" } ?: url
        return detailsCache.get(key, forceRefresh, {
            when { it.videoStream() == null -> 0L; it.item.isLive -> 15_000L; else -> CACHE_MS }
        }) {
            val primary = lookups.async {
                nativeSlots.withPermit { attempt { extractor.details(key).let { it.copy(related = it.related.distinctBy { item -> item.url }) } } }
            }
            val alternate = lookups.async(start = CoroutineStart.LAZY) {
                alternateSlots.withPermit { attempt { fromUniversal(key, forceRefresh) }.getOrNull() }
            }
            try {
                // Give NewPipe a head start so a normal watch never starts Python. When it stalls,
                // take a playable result without waiting through every network retry first.
                if (youtube != null && withTimeoutOrNull(3_500) { primary.await() } == null) {
                    val early = select<VideoDetails?> {
                        primary.onAwait { it.getOrNull() }
                        alternate.onAwait { it }
                    }
                    if (early?.videoStream() != null) return@get early
                }
                val native = primary.await()
                val details = native.getOrElse { return@get alternate.await() ?: throw it }
                if (youtube == null || details.videoStream() != null) return@get details
                val other = alternate.await()
                if (other?.videoStream() == null) details else details.copy(
                    playbackUrl = other.playbackUrl, playbackMime = other.playbackMime,
                    hlsUrl = other.hlsUrl ?: details.hlsUrl, dashUrl = other.dashUrl ?: details.dashUrl,
                    audioPlaybackUrl = other.audioPlaybackUrl ?: details.audioPlaybackUrl,
                    options = (other.options + details.options).distinctBy { it.url },
                    subtitles = details.subtitles.ifEmpty { other.subtitles })
            } finally {
                primary.cancel()
                alternate.cancel()
            }
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try { Result.success(block()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { Result.failure(failure) }

    private suspend fun fromUniversal(url: String, fresh: Boolean): VideoDetails? {
        val page = (if (fresh) fallback()?.extractFresh(url) else fallback()?.extract(url))?.takeIf { it.options.isNotEmpty() } ?: return null
        // Something playable without merging: a file with its own sound, best quality first; audio for the music player.
        val muxed = page.options.filter { it.kind == FormatKind.VIDEO && it.audioUrl == null && it.protocol == StreamProtocol.HTTP }.maxByOrNull { it.height }
        val audio = page.options.filter { it.kind == FormatKind.AUDIO && !it.extractAudio && it.protocol == StreamProtocol.HTTP }.maxByOrNull { it.bitrate }
        val hls = page.options.firstOrNull { it.kind == FormatKind.VIDEO && it.audioUrl == null && it.protocol == StreamProtocol.HLS }
        return VideoDetails(
            item = MediaItem(url = url, title = page.title, thumbnail = page.thumbnail, durationSec = page.durationSec?.toLong() ?: -1),
            description = "", likeCount = -1, subscriberCount = -1, uploadDate = null,
            playbackUrl = muxed?.url, playbackMime = muxed?.mimeType, hlsUrl = hls?.url, dashUrl = null,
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
