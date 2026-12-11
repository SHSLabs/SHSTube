package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.model.DownloadRequest
import com.shslabs.shstube.core.model.DownloadTask
import kotlinx.coroutines.flow.StateFlow

/** Entry point features use to start and control downloads. */
interface DownloadManager {
    /** Live bytes/sec per running task id. */
    val speeds: StateFlow<Map<Long, Long>>
    /** Ephemeral chunk activity; resume offsets remain on disk, not in the database schema. */
    val chunks: StateFlow<Map<Long, List<DownloadChunk>>> get() = noChunkActivity

    suspend fun enqueue(request: DownloadRequest): Long

    /**
     * Fire-and-forget [enqueue] that runs in the download engine's own scope, so it completes even when the
     * screen that asked for it closes right away (the share sheet does, as soon as a format is tapped).
     */
    fun submit(request: DownloadRequest)

    /** The same video in the same quality, already downloaded (file still there) or still downloading; else null. */
    suspend fun findExisting(request: DownloadRequest): DownloadTask?
    fun pause(id: Long)
    fun resume(id: Long)
    fun pauseAll()
    fun resumeAll()
    /** Stops a task and moves it (and any partial file) to the recycle bin. */
    suspend fun remove(ids: List<Long>)
    /** Re-schedules after settings or network changes. */
    fun reschedule()
    fun start()
}

/** A stream's numbered range; [active] excludes queued and backing-off connections. */
data class DownloadChunk(val index: Int, val downloadedBytes: Long, val totalBytes: Long, val active: Boolean)

private val noChunkActivity: StateFlow<Map<Long, List<DownloadChunk>>> = kotlinx.coroutines.flow.MutableStateFlow(emptyMap())

/** A download request the server refused ([code] 403/410: the link expired). */
class HttpStatusException(val code: Int) : java.io.IOException("HTTP $code")

/** Binds [DownloadManager]: the Android engine (foreground service, Media3 merging) or the desktop one (ffmpeg). */
expect val downloadModule: org.koin.core.module.Module
