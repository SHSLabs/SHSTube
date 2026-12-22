package com.shslabs.shstube.core.download

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** Shared, disk-backed HTTP transport. No response body or complete chunk is buffered in memory. */
internal class ParallelHttpDownloader(
    private val http: OkHttpClient,
    private val transfers: Semaphore,
    private val mergeLock: Mutex,
    private val connectionLimit: () -> Int = { TransferBudget.connections() },
    private val consume: suspend (Int) -> Unit = {},
    private val musicScheduler: com.shslabs.shstube.core.data.music.ProviderRequestScheduler? = null,
    private val musicHttp: com.shslabs.shstube.core.data.music.MusicMediaHttp? = null,
    private val calls: (OkHttpClient) -> okhttp3.Call.Factory = { it },
) {
    private data class Probe(val total: Long, val ranges: Boolean, val validator: String?)
    private class RangeRejected : IOException("The server rejected byte ranges")

    suspend fun fetch(
        url: String, headers: Map<String, String>, part: File, configured: Int,
        counter: AtomicLong, total: AtomicLong, meter: SpeedMeter,
        activity: (List<DownloadChunk>) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        // An HLS assembled stream is not a legacy HTTP prefix, even when a refresh changes protocol.
        val hlsIndex = File(part.path + ".idx")
        val hlsTemporaryIndex = File(part.path + ".idx.tmp")
        if (hlsIndex.exists() || hlsTemporaryIndex.exists()) {
            discard(part)
            for (index in listOf(hlsIndex, hlsTemporaryIndex)) {
                if (index.exists() && !index.delete()) throw IOException("Could not reset HLS progress")
            }
        }
        // A non-range response is never a validated resumable prefix, even if the server later enables ranges.
        if (File(part.path + ".streaming").exists()) discard(part)
        val probe = retry { transfers.withPermit { probe(url, headers) } }
        total.set(probe.total)
        if (probe.ranges && probe.total > 0) {
            // Validators are scoped to a resource, not globally unique across URLs or login sessions.
            val digest = MessageDigest.getInstance("SHA-256")
            fun identityField(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
                digest.update(bytes)
            }
            identityField(url)
            identityField(probe.validator.orEmpty())
            headers.entries.sortedBy { it.key.lowercase(java.util.Locale.ROOT) }.forEach {
                identityField(it.key.lowercase(java.util.Locale.ROOT)); identityField(it.value)
            }
            val identity = digest.digest().joinToString("") { "%02x".format(it) }
            val state = MultipartState.load(part, probe.total, if (headers.containsKey(MUSIC_INTENT_HEADER)) 1 else minOf(configured, connectionLimit()), identity)
            counter.set(state.downloadedBytes())
            val active = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
            fun publish() = activity((0 until state.count).map { i ->
                DownloadChunk(i, state.progress[i].get(), state.size(i), i in active)
            })
            publish()
            try {
                // Preserve the saved layout but reduce the number of writers under memory pressure.
                var width = minOf(state.count, configured, connectionLimit()).coerceAtLeast(1)
                while (true) {
                    val workers = Semaphore(width)
                    try {
                        coroutineScope {
                            state.pending().map { i -> async {
                                workers.withPermit {
                                    fetchPart(url, headers, state, i, probe.validator, counter, meter, width > 1) { running ->
                                        if (running) active.add(i) else active.remove(i)
                                        publish()
                                    }
                                }
                            } }.awaitAll()
                        }
                        break
                    } catch (e: IOException) {
                        currentCoroutineContext().ensureActive()
                        // We have already read a valid byte at this signed URL. If one parallel
                        // YouTube range is refused, try the unfinished parts serially once. A
                        // second refusal propagates to the engine's normal link refresh.
                        if (width > 1 && e is HttpStatusException && e.code == 403 &&
                            url.toHttpUrlOrNull()?.host?.endsWith(".googlevideo.com") == true) {
                            width = 1
                            delay(750)
                            continue
                        }
                        if (width == 1 || !e.transientConnection()) throw e
                        // All writers have joined. Reopen only unfinished ranges at their next byte.
                        width = maxOf(1, width / 2)
                        delay(if (e is HttpStatusException) 5000L else 750L)
                    }
                }
            } catch (_: RangeRejected) {
                currentCoroutineContext().ensureActive()
                discard(part)
                activity(emptyList())
                sequential(url, headers, part, counter, total, meter)
                return@withContext
            }
            mergeLock.withLock { state.mergeInto(part) }
        } else {
            // No reliable ranges means restart, never append an unvalidated representation.
            if (MultipartState.directory(part).exists() || ChunkState.stateFile(part).exists() || File(part.path + ".chunks.tmp").exists()) discard(part)
            activity(emptyList())
            sequential(url, headers, part, counter, total, meter)
        }
    }

    private suspend fun probe(url: String, headers: Map<String, String>): Probe = try {
        execute(request(url, headers, "bytes=0-0")) { r ->
            val validator = r.header("ETag")?.takeUnless { it.startsWith("W/", true) } ?: r.header("Last-Modified")
            when {
                r.code in setOf(400, 405, 416, 501) -> Probe(-1, false, validator)
                !r.isSuccessful -> throw HttpStatusException(r.code)
                r.code == 206 -> {
                    val range = ResponseRange.parse(r.header("Content-Range"))
                    if (range?.first == 0L && range.last == 0L) Probe(range.total, true, validator)
                    else Probe(-1, false, validator)
                }
                else -> Probe(r.body.contentLength(), false, validator)
            }
        }
    } catch (e: java.net.ProtocolException) {
        currentCoroutineContext().ensureActive()
        Probe(-1, false, null)
    }

    private suspend fun fetchPart(
        url: String, headers: Map<String, String>, state: MultipartState, i: Int, validator: String?,
        counter: AtomicLong, meter: SpeedMeter, adaptive: Boolean, activity: (Boolean) -> Unit,
    ) {
        val range = state.range(i)
        val progress = state.progress[i]
        val buffer = ByteArray(TransferBudget.BUFFER_BYTES)
        var publishedAt = 0L
        RandomAccessFile(state.file(i), "rw").use { output ->
            try {
                retry(adaptive) {
                    while (progress.get() < state.size(i)) transfers.withPermit {
                        activity(true)
                        try {
                            val first = range.first + progress.get()
                            val last = minOf(range.last, first + minOf(SegmentPlan.CHUNK - 1, range.last - first))
                            val req = request(url, headers, "bytes=$first-$last").newBuilder()
                                .apply { validator?.let { header("If-Range", it) } }.build()
                            execute(req) { r ->
                                if (r.code in setOf(200, 400, 405, 416, 501)) throw RangeRejected()
                                if (!r.isSuccessful) throw HttpStatusException(r.code)
                                val receivedValidator = r.header("ETag")?.takeUnless { it.startsWith("W/", true) } ?: r.header("Last-Modified")
                                if (validator != null && receivedValidator != null && validator != receivedValidator) throw RangeRejected()
                                val expected = last - first + 1
                                if (r.code != 206 || ResponseRange.parse(r.header("Content-Range")) != ResponseRange(first, last, state.total) ||
                                    r.header("Content-Encoding")?.let { !it.equals("identity", true) } == true ||
                                    r.body.contentLength().let { it >= 0 && it != expected }) throw RangeRejected()
                                output.seek(progress.get())
                                val input = r.body.byteStream()
                                var remaining = expected
                                while (remaining > 0) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                    if (n < 0) throw IOException("Connection closed early")
                                    output.write(buffer, 0, n)
                                    remaining -= n
                                    progress.addAndGet(n.toLong())
                                    counter.addAndGet(n.toLong())
                                    meter.add(n)
                                    if (System.nanoTime() - publishedAt > 500_000_000L) {
                                        publishedAt = System.nanoTime()
                                        activity(true)
                                    }
                                    consume(n)
                                }
                            }
                        } finally { activity(false) }
                    }
                }
            } finally { output.fd.sync() }
        }
        activity(false)
    }

    private suspend fun sequential(
        url: String, headers: Map<String, String>, part: File, counter: AtomicLong, total: AtomicLong, meter: SpeedMeter,
    ) {
        // Servers without byte ranges cannot resume safely; retries overwrite the incomplete prefix.
        java.io.FileOutputStream(File(part.path + ".streaming")).use { marker ->
            marker.write(1)
            marker.fd.sync()
        }
        retry {
            transfers.withPermit {
                counter.set(0)
                RandomAccessFile(part, "rw").use { output ->
                    output.setLength(0)
                    try {
                        execute(request(url, headers)) { r ->
                            if (!r.isSuccessful) throw HttpStatusException(r.code)
                            if (r.code != 200) throw IOException("Unexpected single-stream response")
                            val expected = r.body.contentLength()
                            total.set(expected)
                            val buffer = ByteArray(TransferBudget.BUFFER_BYTES)
                            val input = r.body.byteStream()
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (expected >= 0 && n > expected - counter.get()) throw IOException("Unexpected download size")
                                output.write(buffer, 0, n)
                                counter.addAndGet(n.toLong())
                                meter.add(n)
                                consume(n)
                            }
                            if (expected >= 0 && counter.get() != expected) throw IOException("Connection closed early")
                            total.set(counter.get())
                        }
                    } finally { output.fd.sync() }
                }
            }
        }
        val mergeMarker = File(part.path + ".merging")
        if (mergeMarker.exists() && !mergeMarker.delete()) throw IOException("Could not reset interrupted merge")
    }

    /** Also used by disk-backed HLS transfers; cancellation interrupts blocking socket reads. */
    suspend fun <T> execute(request: Request, block: suspend (Response) -> T): T = coroutineScope {
        val isMusic = request.header(MUSIC_INTENT_HEADER) != null
        val source = com.shslabs.shstube.core.model.MusicSource.ARCHIVE
        if (isMusic && (musicScheduler == null || musicHttp == null)) throw IOException("Music request policy is unavailable")
        val client = if (isMusic) musicHttp!!.client(http, source) else http
        val release = if (isMusic) musicScheduler!!.acquireMedia(source) else null
        try {
            val call = calls(client).newCall(request)
            val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                call.execute().use { block(it) }
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                throw e
            } finally { cancellation.cancel() }
        } finally { release?.invoke() }
    }

    companion object {
        fun request(url: String, headers: Map<String, String>, range: String? = null): Request = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> if (!k.equals("Range", true) && !k.equals("If-Range", true) && !k.equals("Accept-Encoding", true)) header(k, v) }
            if (headers.keys.none { it.equals("User-Agent", true) }) header("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36")
            header("Accept-Encoding", "identity")
            range?.let { header("Range", it) }
        }.build()

        private fun discard(part: File) {
            RandomAccessFile(part, "rw").use { it.setLength(0) }
            val files = listOf(MultipartState.directory(part), ChunkState.stateFile(part), File(part.path + ".chunks.tmp"), File(part.path + ".streaming"))
            files.forEach { if (it.exists() && !it.deleteRecursively()) throw IOException("Could not reset download parts") }
        }

        private fun IOException.transientConnection() = this is java.net.SocketException || this is java.net.SocketTimeoutException ||
            this is java.io.EOFException || message == "Connection closed early" || this is HttpStatusException && code in setOf(408, 429, 503)

        suspend fun <T> retry(adaptive: Boolean = false, onCongestion: () -> Unit = {}, block: suspend () -> T): T {
            var attempt = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                try { return block() } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    val fatal = e is RangeRejected || e is HttpStatusException && e.code in 400..499 && e.code !in setOf(408, 429)
                    if (e.transientConnection()) {
                        if (adaptive) throw e
                        onCongestion()
                    }
                    if (fatal || attempt >= 5 || e.message?.contains("ENOSPC") == true || e.message?.contains("No space left") == true) throw e
                    delay(minOf(15_000L, 500L shl attempt++) + Random.nextLong(250))
                }
            }
        }
    }
}

/** Small fixed buffers and global socket budgets, not a per-download allocation proportional to file size. */
internal object TransferBudget {
    const val BUFFER_BYTES = 128 * 1024
    @Volatile var lowRamDevice: Boolean = false
    fun constrained(): Boolean {
        val runtime = Runtime.getRuntime()
        val headroom = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        return lowRamDevice || runtime.maxMemory() <= 256L * 1024 * 1024 || headroom < 64L * 1024 * 1024
    }
    fun connections() = if (constrained()) 4 else 32
    fun transfers() = if (constrained()) 6 else 32
}
