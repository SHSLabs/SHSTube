package com.shslabs.shstube.core.download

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
    fun connectionsFor(total: Long): Int = when {
        total < 2L * 1024 * 1024 -> 1
        total < 24L * 1024 * 1024 -> 4
        else -> 8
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

/** Live counters for one download task; a ticker copies them to the database twice a second. */
internal class TaskProgress(video: Long, audio: Long, videoTotal: Long, audioTotal: Long) {
    val video = AtomicLong(video)
    val audio = AtomicLong(audio)
    val videoTotal = AtomicLong(videoTotal)
    val audioTotal = AtomicLong(audioTotal)
    val meter = SpeedMeter()

    fun counter(isAudio: Boolean) = if (isAudio) audio else video
    fun totalOf(isAudio: Boolean) = if (isAudio) audioTotal else videoTotal
}

/** Thread-safe bytes/second over a sliding 2 s window. */
internal class SpeedMeter {
    private val window = ArrayDeque<Pair<Long, Int>>()

    @Synchronized fun add(n: Int) {
        val now = System.currentTimeMillis()
        window.addLast(now to n)
        while (window.isNotEmpty() && now - window.first().first > 2000) window.removeFirst()
    }

    @Synchronized fun bytesPerSecond(): Long {
        if (window.isEmpty()) return 0
        val now = System.currentTimeMillis()
        while (window.isNotEmpty() && now - window.first().first > 2000) window.removeFirst()
        if (window.isEmpty()) return 0
        val span = (now - window.first().first).coerceAtLeast(250)
        return window.sumOf { it.second.toLong() } * 1000 / span
    }
}
