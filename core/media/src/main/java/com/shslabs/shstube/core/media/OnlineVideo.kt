package com.shslabs.shstube.core.media

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.Allocator
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.model.FormatKind
import com.shslabs.shstube.core.model.MediaItem as VideoItem
import com.shslabs.shstube.core.model.StreamProtocol
import com.shslabs.shstube.core.model.VideoDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

/** Page-address queue entries; streams are extracted by the service only as Media3 prepares an item. */
object OnlineVideo {
    private const val SCHEME = "qtvideo"

    fun pageUrl(uri: Uri): String? = if (uri.scheme == SCHEME) uri.getQueryParameter("url") else null

    fun item(video: VideoItem) = PlayItem(
        id = "web:${video.url}",
        uri = "$SCHEME://stream?url=${Uri.encode(video.url)}",
        title = video.title,
        artist = video.uploader,
        artwork = video.thumbnail,
        historyKey = video.url,
    )

    /** Shared by the watch page's explicit quality selection and service-side queued videos. */
    fun resolvedItem(
        details: VideoDetails,
        quality: Int? = null,
        audioOnly: Boolean = false,
        at: Long = 0,
        subtitleUri: String? = null,
    ): PlayItem? {
        val chosen = quality?.let { height ->
            details.options.filter { it.kind == FormatKind.VIDEO && it.height == height && it.protocol == StreamProtocol.HTTP }
                .maxByOrNull { if (it.audioUrl == null) 1 else 0 }
        }
        val hd = chosen ?: details.options.filter {
            it.kind == FormatKind.VIDEO && it.audioUrl != null && it.height in 361..720
        }.maxByOrNull { it.height }
        val (uri, audio) = when {
            audioOnly && details.audioPlaybackUrl != null -> details.audioPlaybackUrl to null
            details.item.isLive && details.hlsUrl != null -> details.hlsUrl to null
            hd != null -> hd.url to hd.audioUrl
            details.playbackUrl != null -> details.playbackUrl to null
            details.hlsUrl != null -> details.hlsUrl to null
            else -> return null
        }
        return PlayItem(
            id = "web:${details.item.url}", uri = uri ?: return null,
            title = details.item.title, artist = details.item.uploader, artwork = details.item.thumbnail,
            isVideo = !audioOnly, audioUri = audio, startPositionMs = at,
            historyKey = details.item.url, subtitleUri = subtitleUri.takeUnless { audioOnly },
        )
    }
}

/**
 * Publishes a real timeline only after extraction. Media3's outer masking source holds the pending period until then.
 * Lookup runs off the playback looper; child sources still use the existing split-stream/HLS/local source factory.
 */
@UnstableApi
internal class OnlineVideoSource(
    private val item: MediaItem,
    private val pageUrl: String,
    private val sources: MediaSource.Factory,
    private val media: () -> MediaRepository,
) : CompositeMediaSource<Unit>() {
    private var lookup: CoroutineScope? = null
    private var child: MediaSource? = null
    private var failure: IOException? = null

    override fun getMediaItem() = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        val handler = Handler(Looper.myLooper()!!)
        val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        lookup = work
        work.launch {
            try {
                val details = media().details(pageUrl)
                val resolved = OnlineVideo.resolvedItem(details) ?: throw IOException("No playable stream for this video")
                val sourceItem = item.buildUpon().setUri(resolved.uri)
                    .setRequestMetadata(item.requestMetadata.buildUpon()
                        .setExtras(PlaybackService.extras(item.mediaId, true, resolved.audioUri)).build())
                    .build()
                handler.post {
                    if (work.isActive) {
                        try {
                            val source = sources.createMediaSource(sourceItem)
                            child = source
                            prepareChildSource(Unit, source)
                        } catch (error: Exception) {
                            failure = IOException("Couldn't prepare this video", error)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                handler.post { if (work.isActive) failure = IOException("Couldn't load this video", error) }
            }
        }
    }

    override fun maybeThrowSourceInfoRefreshError() {
        failure?.let { throw it }
        super.maybeThrowSourceInfoRefreshError()
    }

    override fun onChildSourceInfoRefreshed(id: Unit, mediaSource: MediaSource, timeline: Timeline) {
        // Keep the page-address item and metadata stable in the session while its CDN URLs change underneath it.
        refreshSourceInfo(object : ForwardingTimeline(timeline) {
            override fun getWindow(windowIndex: Int, window: Timeline.Window, defaultPositionProjectionUs: Long): Timeline.Window =
                super.getWindow(windowIndex, window, defaultPositionProjectionUs).also { it.mediaItem = item }
        })
    }

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        checkNotNull(child).createPeriod(id, allocator, startPositionUs)

    override fun releasePeriod(mediaPeriod: MediaPeriod) = checkNotNull(child).releasePeriod(mediaPeriod)

    override fun releaseSourceInternal() {
        lookup?.cancel()
        lookup = null
        super.releaseSourceInternal()
        child = null
        failure = null
    }
}
