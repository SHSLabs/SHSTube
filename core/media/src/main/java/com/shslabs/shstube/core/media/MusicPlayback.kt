package com.shslabs.shstube.core.media

import android.net.Uri
import com.shslabs.shstube.core.data.music.MusicRepository
import com.shslabs.shstube.core.model.*
import java.io.IOException
import java.util.UUID

/** Stable logical identity; stream routes are resolved only by the service's loading thread. */
object MusicPlayback {
    private const val SCHEME = "shsmusic"
    fun uri(key: MusicKey) = "$SCHEME://track?key=${Uri.encode(key.encoded())}"
    fun key(uri: Uri): MusicKey? = if (uri.scheme != SCHEME) null else runCatching {
        require(uri.host == "track" && uri.port == -1 && uri.path.orEmpty().isEmpty() &&
            uri.queryParameterNames == setOf("key") && uri.getQueryParameters("key").size == 1 &&
            uri.fragment == null && uri.userInfo == null)
        MusicKey.decode(requireNotNull(uri.getQueryParameter("key")))
    }.getOrNull()
    fun item(track: MusicTrack, occurrence: String = UUID.randomUUID().toString()) = PlayItem(
        id = "music:${track.key.encoded()}",
        uri = if (track.key.source == MusicSource.YOUTUBE) OnlineAudio.uri("https://www.youtube.com/watch?v=${Uri.encode(track.key.id)}") else uri(track.key),
        title = track.title,
        artist = track.credits.joinToString { it.name }, artwork = track.artwork.firstOrNull()?.url,
        isVideo = false, historyKey = track.key.encoded(), musicTrack = track,
        occurrenceId = occurrence, sourcePage = track.sourcePage,
    )

    suspend fun prepare(repository: MusicRepository, key: MusicKey): MusicTrack {
        val track = when (val result = repository.track(key, refresh = true)) {
            is MusicResult.Success -> if (!result.stale && result.value.key == key) result.value else throw IOException("Current metadata for this recording is unavailable")
            is MusicResult.Failure -> throw IOException(result.error.message)
        }
        requirePlayable(track)
        return track
    }

    fun requirePlayable(track: MusicTrack) {
        com.shslabs.shstube.core.data.music.musicPlaybackUnavailable(track)?.let { throw IOException(it) }
    }
}
