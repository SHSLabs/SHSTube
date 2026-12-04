package com.shslabs.shstube.core.download

import kotlinx.coroutines.flow.StateFlow

/** Torrent transfers are separate from the HTTP queue; only published files enter the library. */
interface TorrentManager {
    val state: StateFlow<TorrentSession>
    suspend fun start()
    suspend fun addMagnet(link: String)
    suspend fun addTorrent(bytes: ByteArray)
    suspend fun pause(id: String)
    suspend fun resume(id: String)
    /** Stops the transfer and forgets resume data. Files already saved in Downloads are kept. */
    suspend fun remove(id: String)
    suspend fun pauseAll()
}

data class TorrentSession(
    val torrents: List<TorrentTransfer> = emptyList(),
    val starting: Boolean = true,
    val offline: Boolean = false,
    val error: String? = null,
)

data class TorrentTransfer(
    val id: String,
    val name: String,
    val progress: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val downloadBytesPerSecond: Long,
    val uploadBytesPerSecond: Long,
    val phase: TorrentPhase,
    val error: String? = null,
)

enum class TorrentPhase { METADATA, CHECKING, DOWNLOADING, PAUSED, WAITING_NETWORK, SAVING, COMPLETED, ERROR }

/** Bound to Android storage/network/service APIs and desktop filesystem APIs, never to a screen. */
internal interface TorrentPlatform {
    val stateDirectory: java.io.File
    val stagingDirectory: java.io.File
    fun loadNativeLibrary()
    fun connected(): Boolean
    fun mobile(): Boolean
    fun downloadDirectory(requested: String): java.io.File
    fun scan(file: java.io.File, mime: String)
    fun keepAlive(active: Boolean)
}
