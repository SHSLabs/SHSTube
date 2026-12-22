package com.shslabs.shstube.core.extractor

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class Mp4TracksTest {
    private fun box(name: String, bytes: ByteArray) = ByteBuffer.allocate(8 + bytes.size)
        .putInt(8 + bytes.size).put(name.toByteArray()).put(bytes).array()
    private fun track(name: String) = box("trak", box("mdia", box("hdlr", ByteArray(8) + name.toByteArray())))

    @Test fun onlyCompleteTrackTablesCanRuleOutAudio() {
        val video = track("vide")
        val movie = box("moov", video + track("soun"))
        assertEquals(true, mp4HasAudio(movie))
        assertEquals(false, mp4HasAudio(box("moov", video + box("udta", "soun".toByteArray()))))
        assertNull(mp4HasAudio(movie.copyOf(movie.size - 1)))
        assertNull(mp4HasAudio(box("moov", video + box("trak", ByteArray(0)))))
        assertNull(mp4HasAudio(box("mdat", video)))
    }
}
