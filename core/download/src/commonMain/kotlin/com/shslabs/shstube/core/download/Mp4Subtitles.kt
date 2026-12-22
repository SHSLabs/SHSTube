package com.shslabs.shstube.core.download

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale

/** Adds 3GPP timed text (tx3g) without shifting any existing audio/video sample offsets. */
internal object Mp4Subtitles {
    private const val MIB = 1024 * 1024
    private val timing = Regex("""(\d+):(\d\d):(\d\d),(\d{3}) --> (\d+):(\d\d):(\d\d),(\d{3})""")

    /** Only a complete, unfragmented file can be replaced. On failure the original and all SRTs remain. */
    fun embed(video: File, captions: List<Pair<String, File>>): Boolean {
        if (video.extension.lowercase() != "mp4" || captions.isEmpty()) return false
        val directory = video.absoluteFile.parentFile ?: return false
        if (video.length() !in 1..(2L * 1024 * MIB) || directory.usableSpace < video.length() + 32L * MIB) return false
        val tmp = File.createTempFile(".subtitles-", ".tmp", directory)
        try {
            video.copyTo(tmp, overwrite = true)
            RandomAccessFile(tmp, "rw").use { out ->
                val boxes = AudioTags.topLevel(out)
                if (boxes.any { it.type == "moof" || it.type == "sidx" } || boxes.none { it.type == "mdat" }) return false
                val last = boxes.lastOrNull() ?: return false
                if (last.offset + last.size != out.length()) return false
                out.seek(last.offset)
                if (out.readInt() == 0) return false // extends to EOF; appended boxes would be swallowed
                val movie = boxes.singleOrNull { it.type == "moov" } ?: return false
                if (movie.header != 8 || movie.size !in 116..(12L * MIB)) return false
                out.seek(movie.offset)
                val header = ByteArray(movie.size.toInt()).also(out::readFully)
                val bytes = ByteBuffer.wrap(header)
                var at = 8
                var mvhd = -1
                var maxId = 0
                while (at < header.size) {
                    val size = bytes.getInt(at)
                    require(size in 8..(header.size - at))
                    when (String(header, at + 4, 4, Charsets.US_ASCII)) {
                        "mvex" -> return false
                        "mvhd" -> { require(size == if (header[at + 8].toInt() == 1) 120 else 108); mvhd = at }
                        "trak" -> {
                            require(size >= 48 && String(header, at + 12, 4, Charsets.US_ASCII) == "tkhd")
                            val id = bytes.getInt(at + if (header[at + 16].toInt() == 1) 36 else 28)
                            require(id in 1..1_000_000)
                            maxId = maxOf(maxId, id)
                        }
                    }
                    at += size
                }
                if (mvhd < 0 || maxId == 0) return false
                val scale = bytes.getInt(mvhd + if (header[mvhd + 8].toInt() == 1) 28 else 20)
                require(scale > 0)
                val nextId = mvhd + bytes.getInt(mvhd) - 4
                var id = maxOf(maxId + 1, bytes.getInt(nextId))
                require(id in 1..1_000_001)
                val tracks = mutableListOf<ByteArray>()
                out.seek(out.length())
                for ((language, srt) in captions.take(16)) {
                    if (srt.length() !in 1..MIB.toLong()) continue
                    val track = writeTrack(out, id, language, srt, scale) ?: continue
                    tracks += track
                    id++
                }
                if (tracks.isEmpty()) return false
                bytes.putInt(nextId, id)
                bytes.putInt(0, header.size + tracks.sumOf { it.size })
                out.write(header)
                tracks.forEach { out.write(it) }
                out.seek(movie.offset + 4)
                out.writeBytes("free")
                out.fd.sync()
            }
            return tmp.renameTo(video)
        } finally { tmp.delete() }
    }

    private fun box(type: String, write: DataOutputStream.() -> Unit): ByteArray {
        val buf = ByteArrayOutputStream()
        DataOutputStream(buf).apply { writeInt(0); writeBytes(type); write() }
        return buf.toByteArray().also { ByteBuffer.wrap(it).putInt(it.size) }
    }

    private fun writeTrack(out: RandomAccessFile, id: Int, language: String, file: File, scale: Int): ByteArray? {
        val sizes = mutableListOf<Int>()
        val durations = mutableListOf<Int>()
        var pos = 0L
        val offset = out.filePointer
        out.writeInt(0); out.writeBytes("mdat")
        fun sample(end: Long, text: String) {
            if (end <= pos) return
            val data = text.toByteArray(Charsets.UTF_8)
            require(data.size <= 65535 && end <= Int.MAX_VALUE)
            sizes += data.size + 2
            durations += (end - pos).toInt()
            out.writeShort(data.size); out.write(data)
            pos = end
        }
        for (block in file.readText(Charsets.UTF_8).splitToSequence("\n\n")) {
            val lines = block.lines()
            val fields = timing.matchEntire(lines.getOrNull(1) ?: continue)?.groupValues ?: continue
            fun ms(i: Int) = fields[i].toLong() * 3_600_000 + fields[i + 1].toLong() * 60_000 +
                fields[i + 2].toLong() * 1_000 + fields[i + 3].toLong()
            val start = ms(1); val end = ms(5)
            if (end <= maxOf(pos, start)) continue
            sample(start, "")
            sample(end, lines.drop(2).joinToString("\n"))
        }
        val finish = out.filePointer
        out.seek(offset); out.writeInt((finish - offset).toInt()); out.seek(finish)
        if (sizes.isEmpty()) return null
        val duration = pos * scale / 1000
        require(duration in 1..0xffffffffL)
        val iso = runCatching { Locale.forLanguageTag(language).isO3Language }.getOrDefault("und")
            .takeIf { it.matches(Regex("[a-z]{3}")) } ?: "und"
        val packed = iso.fold(0) { acc, ch -> (acc shl 5) or (ch.code - 96) }
        return box("trak") {
            write(box("tkhd") {
                writeInt(2); writeLong(0); writeInt(id); writeInt(0); writeInt(duration.toInt()); writeLong(0); writeLong(0)
                for (n in intArrayOf(65536, 0, 0, 0, 65536, 0, 0, 0, 1 shl 30)) writeInt(n)
                writeLong(0)
            })
            write(box("mdia") {
                write(box("mdhd") { writeInt(0); writeLong(0); writeInt(1000); writeInt(pos.toInt()); writeShort(packed); writeShort(0) })
                write(box("hdlr") { writeLong(0); writeBytes("sbtl"); writeLong(0); writeInt(0); writeBytes("Subtitle\u0000") })
                write(box("minf") {
                    write(box("nmhd") { writeInt(0) })
                    write(box("dinf") { write(box("dref") { writeInt(0); writeInt(1); write(box("url ") { writeInt(1) }) }) })
                    write(box("stbl") {
                        write(box("stsd") {
                            writeInt(0); writeInt(1)
                            write(box("tx3g") {
                                writeLong(1); writeInt(0); writeShort(0x01ff); writeInt(0); writeLong(0)
                                writeInt(0); writeShort(1); writeByte(0); writeByte(18); writeInt(-1)
                                write(box("ftab") { writeShort(1); writeShort(1); writeByte(5); writeBytes("Arial") })
                            })
                        })
                        write(box("stts") { writeInt(0); writeInt(sizes.size); durations.forEach { writeInt(1); writeInt(it) } })
                        write(box("stsc") { writeInt(0); writeInt(1); writeInt(1); writeInt(sizes.size); writeInt(1) })
                        write(box("stsz") { writeLong(0); writeInt(sizes.size); sizes.forEach { writeInt(it) } })
                        write(box("co64") { writeInt(0); writeInt(1); writeLong(offset + 8) })
                    })
                })
            })
        }
    }
}
