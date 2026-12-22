package com.shslabs.shstube.core.media

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.data.music.MusicLocalFile
import com.shslabs.shstube.core.data.music.MusicLocalFiles
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Songs played straight from YouTube: a queue item's address names the song's page, and its audio stream is looked
 * up only when the player gets to it (like Flow's music player), so a whole shelf can be queued at once without
 * fetching every stream first, and an expired stream is simply looked up again.
 */
object OnlineAudio {
    const val SCHEME = "qtaudio"

    fun uri(pageUrl: String): String = "$SCHEME://stream?url=" + Uri.encode(pageUrl)

    fun pageUrl(uri: Uri): String? = if (uri.scheme == SCHEME) uri.getQueryParameter("url") else null

    /** A queue item for the song at [pageUrl] (played as audio, remembered in the history by its page). */
    fun item(pageUrl: String, title: String, artist: String, artwork: String?) = PlayItem(
        id = "music:$pageUrl", uri = uri(pageUrl), title = title, artist = artist, artwork = artwork, isVideo = false, historyKey = pageUrl,
    )

    fun isMusic(item: PlayItem?) = item?.id?.startsWith("music:") == true
}

/** Turns [OnlineAudio] addresses into the song's current audio stream (on the player's loading thread). */
@UnstableApi
internal class OnlineAudioResolver(
    files: () -> MusicLocalFiles,
    settings: () -> SettingsRepository,
    private val media: () -> MediaRepository,
) : ResolvingDataSource.Resolver {
    private val files by lazy(files)
    private val settings by lazy(settings)
    private data class Stream(val url: String, val headers: Map<String, String>)
    private val streams = ConcurrentHashMap<String, Pair<Long, Stream>>()

    /** Retain an expired marker so Retry also bypasses the repository's shorter details cache. */
    fun invalidate(uri: Uri?) {
        val page = uri?.let(OnlineAudio::pageUrl) ?: return
        for (saver in listOf(true, false)) streams.replace("$saver:$page", 0L to Stream("", emptyMap()))
    }

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val page = OnlineAudio.pageUrl(dataSpec.uri) ?: return dataSpec
        return try { resolve(dataSpec, page) }
        catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw java.io.InterruptedIOException("Song lookup interrupted")
        } catch (failure: IOException) { throw failure }
        catch (failure: Exception) { throw IOException("Could not resolve song", failure) }
    }

    private fun resolve(dataSpec: DataSpec, page: String): DataSpec {
        val id = com.shslabs.shstube.core.common.Urls.youtubeVideoId(page)
        val local = id?.let { runBlocking { files.lookup(MusicKey(MusicSource.YOUTUBE, it)) } }
        if (local is MusicLocalFile.Available) return dataSpec.withUri(Uri.parse(local.uri))
        val saver = runBlocking { settings.current().musicDataSaver }
        val key = "$saver:$page"
        val now = System.currentTimeMillis()
        // Stream links last about six hours; a cached one is reused only well within that.
        val cached = streams[key]?.takeIf { it.second.url.isNotBlank() && now - it.first in 0L until STREAM_TTL_MS }?.second
        val stream = cached ?: runBlocking { lookUp(page, refresh = streams.containsKey(key)) ?: run { delay(1500); lookUp(page, refresh = true) } }
            ?.let { d ->
                val audio = d.options.filter { it.kind == FormatKind.AUDIO && !it.extractAudio && it.protocol == StreamProtocol.HTTP && it.bitrate > 0 }
                val selected = if (saver) audio.minByOrNull { it.bitrate } else audio.maxByOrNull { it.bitrate }
                val url = selected?.url ?: d.audioPlaybackUrl ?: d.playbackUrl ?: return@let null
                Stream(url, d.options.firstOrNull { it.url == url }?.headers.orEmpty())
            }
            ?.also { if (streams.size >= 64) streams.clear(); streams[key] = now to it }
            ?: throw IOException("Couldn't load this song")
        return dataSpec.withUri(Uri.parse(stream.url)).withAdditionalHeaders(stream.headers)
    }

    /** One try (a phone's network often fails a single lookup, so the caller tries twice). */
    private suspend fun lookUp(page: String, refresh: Boolean) = try { media().details(page, forceRefresh = refresh) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { null }

    private companion object {
        const val STREAM_TTL_MS = 3 * 60 * 60 * 1000L
    }
}
