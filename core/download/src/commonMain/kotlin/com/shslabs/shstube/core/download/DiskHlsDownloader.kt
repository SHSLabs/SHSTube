package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.extractor.HlsClient
import com.shslabs.shstube.core.extractor.HlsPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Ordered HLS assembly with bounded streaming buffers, including AES-128; no segment-size heap allocation. */
internal class HlsPlaylistAssemblyRequired : IOException("Unsupported HLS discontinuity or map change")

internal class DiskHlsDownloader(
    private val hls: HlsClient,
    private val transport: ParallelHttpDownloader,
    private val transfers: Semaphore,
    private val consume: suspend (Int) -> Unit = {},
) {
    suspend fun fetch(url: String, headers: Map<String, String>, part: File, isAudio: Boolean, p: TaskProgress, configured: Int = 8) = withContext(Dispatchers.IO) {
        val playlist = try {
            hls.loadMedia(url, headers)
        } catch (e: com.shslabs.shstube.core.extractor.HlsHttpException) {
            throw HttpStatusException(e.code)
        }
        if (!playlist.endList) throw IOException("Live streams can't be downloaded")
        if (playlist.segments.isEmpty()) throw IOException("Empty playlist")
        if (playlist.requiresPlaylistAssembly) throw HlsPlaylistAssemblyRequired()
        if (playlist.init?.key?.let { it.method == "AES-128" && it.iv == null } == true) {
            throw IOException("Encrypted HLS initialization requires an explicit IV")
        }
        // An HTTP layout must never survive an HLS rewrite of its assembled stream.
        for (state in listOf(MultipartState.directory(part), ChunkState.stateFile(part), File(part.path + ".chunks.tmp"), File(part.path + ".streaming"))) {
            if (state.exists() && !state.deleteRecursively()) throw IOException("Could not reset HTTP progress")
        }
        val identity = playlistIdentity(playlist, headers)
        val idx = File(part.path + ".idx")
        val mergeMarker = File(part.path + ".merging")
        val saved = if (mergeMarker.exists()) null else runCatching {
            require(idx.length() in 1..8192)
            idx.readText().split(' ')
        }.getOrNull()
        var done = saved?.getOrNull(0)?.toIntOrNull() ?: 0
        var offset = saved?.getOrNull(1)?.toLongOrNull() ?: 0L
        if (saved?.getOrNull(2) != identity || done !in 0..playlist.segments.size || offset < 0 || !part.exists() || offset > part.length()) {
            done = 0
            offset = 0
        }
        if (done == 0) offset = 0
        val directory = File(part.path + ".hls-segments")
        if (directory.exists() && !directory.deleteRecursively()) throw IOException("Could not reset HLS segments")
        if (!directory.mkdirs()) throw IOException("Could not create HLS segments")
        val keys = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 16
        }
        val keyLock = kotlinx.coroutines.sync.Mutex()
        val segmentProgress = ConcurrentHashMap<Int, DownloadChunk>()
        val counter = p.counter(isAudio)
        val total = p.totalOf(isAudio)
        val committed = java.util.concurrent.atomic.AtomicLong(offset)
        fun activity(index: Int, bytes: Long, size: Long, active: Boolean) {
            segmentProgress[index] = DownloadChunk(index, bytes, size, active)
            val chunks = segmentProgress.values.sortedBy { it.index }
            counter.set(committed.get() + chunks.sumOf { it.downloadedBytes })
            if (isAudio) p.audioChunks = chunks else p.videoChunks = chunks
        }
        counter.set(offset)
        fun checkpoint(output: RandomAccessFile) {
            output.fd.sync()
            val tmp = File(idx.path + ".tmp")
            FileOutputStream(tmp).use { out -> out.write("$done $offset $identity".toByteArray()); out.fd.sync() }
            if (!tmp.renameTo(idx)) throw IOException("Could not persist HLS progress")
        }
        suspend fun append(file: File, output: RandomAccessFile) {
            val buffer = ByteArray(TransferBudget.BUFFER_BYTES)
            file.inputStream().use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    offset += n
                }
            }
        }
        try {
            RandomAccessFile(part, "rw").use { output ->
                output.setLength(offset)
                output.seek(offset)
                // Mark this layout before writing even the initialization segment, including a first-batch failure.
                checkpoint(output)
                if (done == 0) playlist.init?.let { init ->
                    val file = File(directory, "init")
                    segment(init, headers, file, keys, keyLock, p) { _, _, _ -> }
                    append(file, output)
                    file.delete()
                }
                var window = configured.coerceIn(1, TransferBudget.connections())
                while (done < playlist.segments.size) {
                    currentCoroutineContext().ensureActive()
                    val width = minOf(window, TransferBudget.connections())
                    val congested = java.util.concurrent.atomic.AtomicBoolean()
                    val batch = playlist.segments.subList(done, minOf(done + width, playlist.segments.size))
                    segmentProgress.clear()
                    committed.set(offset)
                    val batchStart = done
                    val results = coroutineScope {
                        batch.mapIndexed { i, seg -> async {
                            File(directory, "$i.segment").also { file ->
                                segment(seg, headers, file, keys, keyLock, p, onCongestion = { congested.set(true) }) { bytes, size, active ->
                                    activity(batchStart + i, bytes, size, active)
                                }
                            }
                        } }.awaitAll()
                    }
                    // Keep successful segments; reduce the following batch once for simultaneous retries.
                    window = if (congested.get()) maxOf(1, width / 2) else minOf(width + 1, configured.coerceAtLeast(1))
                    for (file in results) {
                        append(file, output)
                        done++
                        checkpoint(output)
                        file.delete()
                    }
                    counter.set(offset)
                    total.set(offset * playlist.segments.size / done)
                }
            }
            // Retain the final index until task cleanup: restarting during remux must not append duplicates.
            counter.set(offset)
            total.set(offset)
            if (mergeMarker.exists() && !mergeMarker.delete()) throw IOException("Could not reset interrupted merge")
        } finally { directory.deleteRecursively() }
    }

    private fun playlistIdentity(playlist: HlsPlaylist.Media, headers: Map<String, String>): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        fun field(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes)
        }
        fun segment(segment: HlsPlaylist.Segment) {
            field(segment.url)
            field(segment.durationSec.toString())
            field(segment.byteRange.toString())
            field(segment.sequence.toString())
            field(segment.key?.method.orEmpty())
            field(segment.key?.url.orEmpty())
            field(segment.key?.iv?.joinToString("") { "%02x".format(it) }.orEmpty())
        }
        headers.toSortedMap().forEach { (name, value) -> field(name); field(value) }
        field(playlist.mediaSequence.toString())
        field((playlist.init != null).toString())
        playlist.init?.let(::segment)
        playlist.segments.forEach(::segment)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun segment(
        seg: HlsPlaylist.Segment, headers: Map<String, String>, target: File,
        keys: MutableMap<String, ByteArray>, keyLock: kotlinx.coroutines.sync.Mutex, progress: TaskProgress,
        onCongestion: () -> Unit = {},
        activity: (Long, Long, Boolean) -> Unit,
    ) {
        val key = seg.key
        val secret = if (key == null) null else {
            val keyUrl = key.url
            if (key.method != "AES-128" || keyUrl == null) throw IOException("This video is DRM-protected and can't be downloaded")
            keyLock.withLock {
                keys[keyUrl] ?: ParallelHttpDownloader.retry(onCongestion = onCongestion) {
                    transfers.withPermit {
                        transport.execute(ParallelHttpDownloader.request(keyUrl, headers)) { response ->
                            if (!response.isSuccessful) throw HttpStatusException(response.code)
                            val bytes = ByteArray(17)
                            var length = 0
                            val input = response.body.byteStream()
                            while (length < bytes.size) {
                                val n = input.read(bytes, length, bytes.size - length)
                                if (n < 0) break
                                length += n
                            }
                            if (length != 16) throw IOException("Invalid HLS encryption key")
                            bytes.copyOf(16).also { keys[keyUrl] = it }
                        }
                    }
                }
            }
        }
        ParallelHttpDownloader.retry(onCongestion = onCongestion) {
            transfers.withPermit {
                var downloaded = 0L
                var expected = -1L
                activity(0, -1, true)
                try {
                transport.execute(ParallelHttpDownloader.request(seg.url, headers, seg.byteRange?.let { "bytes=${it.first}-${it.last}" })) { response ->
                    if (!response.isSuccessful) throw HttpStatusException(response.code)
                    seg.byteRange?.let { requested ->
                        val range = ResponseRange.parse(response.header("Content-Range"))
                        if (response.code != 206 || range?.first != requested.first || range.last != requested.last) throw IOException("Unexpected HLS byte range")
                    }
                    if (seg.byteRange == null && response.code != 200) throw IOException("Unexpected partial HLS segment")
                    if (response.header("Content-Encoding")?.let { !it.equals("identity", true) } == true) {
                        throw IOException("Unexpected HLS content encoding")
                    }
                    val rangedSize = seg.byteRange?.let { it.last - it.first + 1 }
                    val contentLength = response.body.contentLength()
                    if (rangedSize != null && contentLength >= 0 && contentLength != rangedSize) throw IOException("Unexpected HLS segment size")
                    expected = rangedSize ?: contentLength
                    var publishedAt = 0L
                    val raw = response.body.byteStream()
                    val input = if (secret == null) raw else {
                        val iv = key?.iv ?: ByteArray(16).also { bytes ->
                            var sequence = seg.sequence
                            for (i in 15 downTo 8) { bytes[i] = sequence.toByte(); sequence = sequence shr 8 }
                        }
                        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), IvParameterSpec(iv))
                        CipherInputStream(raw, cipher)
                    }
                    FileOutputStream(target).use { output ->
                        input.use {
                            val buffer = ByteArray(TransferBudget.BUFFER_BYTES)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = it.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                downloaded += n
                                progress.meter.add(n)
                                if (System.nanoTime() - publishedAt > 500_000_000L) {
                                    publishedAt = System.nanoTime()
                                    activity(downloaded, expected, true)
                                }
                                consume(n)
                            }
                        }
                    }
                    if (target.length() == 0L) throw IOException("Empty HLS segment")
                    if (secret == null && expected >= 0 && downloaded != expected) throw IOException("Truncated HLS segment")
                    expected = downloaded
                }
                } finally { activity(downloaded, expected, false) }
            }
        }
    }
}
