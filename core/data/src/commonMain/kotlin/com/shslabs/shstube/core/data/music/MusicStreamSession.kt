package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

/** Blocking loader boundary, with cancellable resolution and exactly-once response/permit ownership. */
class MusicStreamSession(
    private val resolve: suspend (MusicKey) -> MusicStream,
    private val acquire: suspend (MusicSource) -> (() -> Unit),
    private val calls: (MusicSource) -> Call.Factory,
) {
    private val lock = Any()
    private var job: Job? = null
    private var call: Call? = null
    private var response: Response? = null
    private var release: (() -> Unit)? = null
    private var remaining = -1L
    val uri: String? get() = synchronized(lock) { response?.request?.url?.toString() }
    val headers: Map<String, List<String>> get() = synchronized(lock) { response?.headers?.toMultimap().orEmpty() }

    fun open(key: MusicKey, position: Long, length: Long): Long {
        require(position >= 0 && length >= -1)
        close()
        val owner = Job()
        synchronized(lock) { job = owner }
        try {
            val stream = runBlocking(owner) { resolve(key) }
            if (stream.key != key || stream.fileId != (key.file ?: key.id)) throw IOException("The selected audio file is unavailable")
            runBlocking(owner) {
                val permit = acquire(key.source)
                synchronized(lock) {
                    if (job !== owner) { permit(); throw IOException("Music loading stopped") }
                    release = permit
                }
            }
            val request = Request.Builder().url(stream.url).header("Accept-Encoding", "identity").apply {
                if (position > 0 || length >= 0) {
                    val end = if (length > 0) {
                        if (length - 1 > Long.MAX_VALUE - position) throw IOException("Invalid music byte range")
                        (position + length - 1).toString()
                    } else ""
                    header("Range", "bytes=$position-$end")
                }
            }.build()
            val activeCall = calls(key.source).newCall(request)
            synchronized(lock) {
                if (job !== owner) { activeCall.cancel(); throw IOException("Music loading stopped") }
                call = activeCall
            }
            val opened = activeCall.execute()
            synchronized(lock) {
                if (job !== owner) { opened.close(); throw IOException("Music loading stopped") }
                response = opened
            }
            if (!opened.isSuccessful) throw IOException("Music source HTTP ${opened.code}")
            if (position > 0 && (opened.code != 206 || opened.header("Content-Range")
                    ?.substringAfter("bytes ")?.substringBefore('-')?.toLongOrNull() != position))
                throw IOException("This source cannot resume the selected byte range")
            if (opened.header("Content-Type")?.let { it.startsWith("text/", true) || it.contains("json", true) } == true)
                throw IOException("The source did not return audio")
            return synchronized(lock) {
                if (job !== owner) throw IOException("Music loading stopped")
                remaining = if (length >= 0) length else opened.body.contentLength()
                remaining
            }
        } catch (error: Throwable) {
            close(owner)
            throw error
        }
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val (opened, limit) = synchronized(lock) { response to remaining }
        if (limit == 0L) return -1
        val input = opened?.body?.byteStream() ?: throw IOException("Music source is not open")
        val count = input.read(buffer, offset, if (limit >= 0) minOf(length.toLong(), limit).toInt() else length)
        if (count < 0 && limit > 0) throw java.io.EOFException("Music source ended before the requested range")
        synchronized(lock) { if (response === opened && count > 0 && remaining >= 0) remaining -= count }
        return count
    }

    fun close() = close(null)
    private fun close(owner: Job?) {
        val resources = synchronized(lock) {
            if (owner != null && job !== owner) return
            val owned = Resources(job, call, response, release)
            job = null; call = null; response = null; release = null; remaining = -1
            owned
        }
        resources.job?.cancel()
        resources.call?.cancel()
        try { resources.response?.close() } finally { resources.release?.invoke() }
    }
    private data class Resources(val job: Job?, val call: Call?, val response: Response?, val release: (() -> Unit)?)
}

/** Fresh exact-identity metadata and stream checks for every open/reopen, including seek and retry. */
suspend fun resolveMusicPlaybackStream(repository: MusicRepository, key: MusicKey): MusicStream {
    val track = when (val result = repository.track(key, refresh = true)) {
        is MusicResult.Success -> if (!result.stale && result.value.key == key) result.value
            else throw IOException("Current metadata for this recording is unavailable")
        is MusicResult.Failure -> throw IOException(result.error.message)
    }
    musicPlaybackUnavailable(track)?.let { throw IOException(it) }
    return when (val result = repository.resolveStreams(key)) {
        is MusicResult.Success -> result.value.firstOrNull { it.key == key && it.fileId == (key.file ?: key.id) }
            ?: throw IOException("The selected audio file is unavailable")
        is MusicResult.Failure -> throw IOException(result.error.message)
    }
}
