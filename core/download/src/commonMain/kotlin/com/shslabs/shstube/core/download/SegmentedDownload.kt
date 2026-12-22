package com.shslabs.shstube.core.download

import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.BitSet
import java.util.concurrent.atomic.AtomicLong

/** How a file is split into ranged chunks fetched by several connections at once. */
internal object SegmentPlan {
    /** Small enough that a lost connection costs little, big enough to keep request overhead low. */
    const val CHUNK = 4L * 1024 * 1024

    fun chunkCount(total: Long, chunk: Long = CHUNK): Int {
        require(total > 0 && chunk > 0)
        val count = (total - 1) / chunk + 1
        require(count <= Int.MAX_VALUE) { "Too many download chunks" }
        return count.toInt()
    }

    /** Inclusive byte range of chunk [i]. */
    fun range(i: Int, total: Long, chunk: Long = CHUNK): LongRange {
        require(i in 0 until chunkCount(total, chunk))
        val start = i * chunk
        return start..(start + minOf(chunk, total - start) - 1)
    }

    /** Parallel connections for a file of [total] bytes: more for big files, one for tiny ones. */
    fun connectionsFor(total: Long, configured: Int = 8): Int = minOf(configured.coerceIn(1, 32), when {
        total < 2L * 1024 * 1024 -> 1
        total < 24L * 1024 * 1024 -> 4
        total < 64L * 1024 * 1024 -> 8
        total < 128L * 1024 * 1024 -> 16
        else -> 32
    })

    /** N contiguous, balanced ranges, independent of the legacy fixed-size chunk layout. */
    fun partRange(i: Int, total: Long, count: Int): LongRange {
        require(total > 0 && count in 1..32 && count.toLong() <= total && i in 0 until count)
        val size = total / count
        val extra = total % count
        val start = i * size + minOf(i.toLong(), extra)
        return start..(start + size - 1 + if (i.toLong() < extra) 1 else 0)
    }
}

/** Parsed HTTP Content-Range; workers only accept the exact bytes they requested. */
internal data class ResponseRange(val first: Long, val last: Long, val total: Long) {
    companion object {
        private val pattern = Regex("""bytes (\d+)-(\d+)/(\d+)""")

        fun parse(value: String?): ResponseRange? {
            val match = value?.let { pattern.matchEntire(it) } ?: return null
            val first = match.groupValues[1].toLongOrNull() ?: return null
            val last = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].toLongOrNull() ?: return null
            return if (first <= last && last < total) ResponseRange(first, last, total) else null
        }
    }
}

/**
 * Which chunks of a part file are complete, persisted next to it as "<total> <chunk> <bitset hex>" so a
 * paused or killed download resumes where it was. A legacy part file (downloaded front-to-back by older
 * versions) counts its fully written prefix as done.
 */
internal class ChunkState private constructor(
    private val file: File,
    val total: Long,
    val chunk: Long,
    private val done: BitSet,
) {
    val count = SegmentPlan.chunkCount(total, chunk)

    @Synchronized fun isDone(i: Int) = done[i]

    @Synchronized fun markDone(i: Int) {
        require(i in 0 until count)
        done.set(i)
        save()
    }

    @Synchronized fun pending(): List<Int> = (0 until count).filter { !done[it] }

    @Synchronized fun doneBytes(): Long = (0 until count).filter { done[it] }.sumOf { SegmentPlan.range(it, total, chunk).let { r -> r.last - r.first + 1 } }

    @Synchronized fun isComplete() = done.cardinality() == count

    private fun save() {
        val tmp = File(file.path + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write("$total $chunk ${done.toByteArray().joinToString("") { "%02x".format(it) }}\n".toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        // Never replace a good manifest with a partially written one after a process exit.
        if (!tmp.renameTo(file)) {
            // Windows cannot always replace by rename; the temp prevents mistaking a crash for legacy data.
            if ((file.exists() && !file.delete()) || !tmp.renameTo(file)) throw IOException("Could not persist download chunks")
        }
    }

    companion object {
        fun stateFile(part: File) = File(part.path + ".chunks")

        fun load(part: File, total: Long, chunk: Long = SegmentPlan.CHUNK): ChunkState {
            val count = SegmentPlan.chunkCount(total, chunk)
            val f = stateFile(part)
            val tmp = File(f.path + ".tmp")
            val hadState = f.exists() || tmp.exists()
            val bits = runCatching {
                val saved = f.readText().trimEnd('\r', '\n').split(' ', limit = 3)
                require(saved.size == 3 && saved[0].toLong() == total && saved[1].toLong() == chunk && part.exists())
                val hex = saved[2]
                require(hex.length % 2 == 0 && hex.length.toLong() <= ((count.toLong() + 7) / 8) * 2)
                require(hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
                val done = BitSet.valueOf(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
                require(done.length() <= count)
                // A missing/truncated part cannot contain chunks beyond its actual on-disk length.
                for (i in 0 until count) {
                    if (done[i] && SegmentPlan.range(i, total, chunk).last >= part.length()) done.clear(i)
                }
                done
            }.getOrNull() ?: BitSet().also { done ->
                if (!hadState && part.exists() && part.length() <= total) {
                    // Only a part with no chunk manifest can be a legacy front-to-back download.
                    val prefix = part.length()
                    for (i in 0 until count) {
                        if (SegmentPlan.range(i, total, chunk).last < prefix) done.set(i) else break
                    }
                }
            }
            return ChunkState(f, total, chunk, bits).also { it.save() }
        }
    }
}

/**
 * Android's resumable multipart layout, alongside the existing stream part. Each numbered file is a
 * contiguous prefix of its range: its length is the resume offset, including an unfinished part.
 * The manifest is installed before any network writes and retains the layout across setting changes.
 */
internal class MultipartState private constructor(
    val directory: File,
    val total: Long,
    val count: Int,
) {
    val progress: List<AtomicLong> = List(count) { i -> AtomicLong(file(i).length()) }

    fun range(i: Int) = SegmentPlan.partRange(i, total, count)
    fun file(i: Int) = File(directory, "$i.part")
    fun size(i: Int) = range(i).let { it.last - it.first + 1 }
    fun downloadedBytes() = progress.sumOf { it.get() }
    fun pending() = (0 until count).filter { progress[it].get() < size(it) }

    /** Keep the source parts until task cleanup, so interruption during media processing is resumable. */
    suspend fun mergeInto(part: File) {
        val context = kotlinx.coroutines.currentCoroutineContext()
        val buffer = ByteArray(128 * 1024)
        java.io.RandomAccessFile(part, "rw").use { out ->
            // Reserve the final length before copying; an interrupted merge is never a valid prefix.
            out.setLength(total)
            out.seek(0)
            for (i in 0 until count) {
                context.ensureActive()
                if (file(i).length() != size(i)) throw IOException("Incomplete download part $i")
                file(i).inputStream().use { input ->
                    while (true) {
                        context.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
            }
            out.fd.sync()
        }
        if (part.length() != total) throw IOException("Incorrect merged download size")
        // Reassembly restored the original stream after a killed, destructive in-place media merge.
        val marker = File(part.path + ".merging")
        if (marker.exists() && !marker.delete()) throw IOException("Could not reset interrupted merge")
    }

    companion object {
        fun directory(part: File) = File(part.path + ".parts")

        fun load(part: File, total: Long, configured: Int, validator: String?): MultipartState {
            require(total > 0)
            val dir = directory(part)
            val hadState = dir.exists()
            val manifest = File(dir, "manifest")
            val saved = runCatching {
                require(manifest.length() in 1..8192)
                val lines = manifest.readLines()
                require(lines.size == 4 && lines[0] == "1" && lines[1].toLong() == total)
                require(lines[3] == validator.orEmpty())
                lines[2].toInt().also { require(it in 1..32 && it.toLong() <= total) }
            }.getOrNull()
            val count = saved ?: SegmentPlan.connectionsFor(total, configured)
            if (saved == null && dir.exists() && !dir.deleteRecursively()) throw IOException("Could not reset download parts")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create download parts")
            if (saved == null) {
                // Import old sequential prefixes or completed legacy chunks once. Never mistake a
                // preallocated sparse file (or an interrupted merge) for fully downloaded bytes.
                if (!hadState && part.exists() && part.length() <= total) importLegacy(part, dir, total, count)
                val tmp = File(dir, "manifest.tmp")
                FileOutputStream(tmp).use { out ->
                    out.write("1\n$total\n$count\n${validator.orEmpty()}\n".toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                if (!tmp.renameTo(manifest)) throw IOException("Could not persist download parts")
            }
            for (i in 0 until count) {
                val file = File(dir, "$i.part")
                val range = SegmentPlan.partRange(i, total, count)
                // A corrupt/oversized part cannot be used as a valid prefix.
                if (file.length() > range.last - range.first + 1) {
                    java.io.RandomAccessFile(file, "rw").use { it.setLength(0) }
                }
            }
            return MultipartState(dir, total, count)
        }

        private fun importLegacy(part: File, dir: File, total: Long, count: Int) {
            val legacy = if (ChunkState.stateFile(part).exists() || File(part.path + ".chunks.tmp").exists()) {
                ChunkState.load(part, total)
            } else null
            val buffer = ByteArray(128 * 1024)
            java.io.RandomAccessFile(part, "r").use { input ->
                for (i in 0 until count) {
                    val range = SegmentPlan.partRange(i, total, count)
                    var end = minOf(range.last + 1, input.length())
                    if (legacy != null) {
                        var pos = range.first
                        while (pos < end) {
                            val chunk = (pos / legacy.chunk).toInt()
                            if (!legacy.isDone(chunk)) break
                            pos = minOf(end, SegmentPlan.range(chunk, total, legacy.chunk).last + 1)
                        }
                        end = pos
                    }
                    if (end <= range.first) continue
                    input.seek(range.first)
                    FileOutputStream(File(dir, "$i.part")).use { out ->
                        var remaining = end - range.first
                        while (remaining > 0) {
                            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (n < 0) throw IOException("Truncated legacy download")
                            out.write(buffer, 0, n)
                            remaining -= n
                        }
                        out.fd.sync()
                    }
                }
            }
        }
    }
}

/** Live counters for one download task; a ticker copies them to the database twice a second. */
internal class TaskProgress(video: Long, audio: Long, videoTotal: Long, audioTotal: Long) {
    val video = AtomicLong(video)
    val audio = AtomicLong(audio)
    val videoTotal = AtomicLong(videoTotal)
    val audioTotal = AtomicLong(audioTotal)
    val meter = SpeedMeter()
    @Volatile var videoChunks: List<DownloadChunk> = emptyList()
    @Volatile var audioChunks: List<DownloadChunk> = emptyList()

    @Synchronized fun chunks(): List<DownloadChunk> {
        val video = videoChunks
        val audio = audioChunks
        val shift = (video.maxOfOrNull { it.index } ?: -1) + 1
        return video + audio.map { it.copy(index = it.index + shift) }
    }
    fun counter(isAudio: Boolean) = if (isAudio) audio else video
    fun totalOf(isAudio: Boolean) = if (isAudio) audioTotal else videoTotal
}

/** Thread-safe bytes/second over a sliding 2 s window. */
internal class SpeedMeter {
    private val window = ArrayDeque<Pair<Long, Long>>()

    @Synchronized fun add(n: Int) {
        val now = System.nanoTime() / 1_000_000
        // Aggregate 100 ms buckets: even a very fast LAN cannot grow this queue per read.
        val bucket = now / 100 * 100
        if (window.lastOrNull()?.first == bucket) {
            val last = window.removeLast()
            window.addLast(bucket to last.second + n)
        } else window.addLast(bucket to n.toLong())
        while (window.isNotEmpty() && now - window.first().first > 2000) window.removeFirst()
    }

    @Synchronized fun bytesPerSecond(): Long {
        if (window.isEmpty()) return 0
        val now = System.nanoTime() / 1_000_000
        while (window.isNotEmpty() && now - window.first().first > 2000) window.removeFirst()
        if (window.isEmpty()) return 0
        val span = (now - window.first().first).coerceAtLeast(250)
        return window.sumOf { it.second } * 1000 / span
    }
}
