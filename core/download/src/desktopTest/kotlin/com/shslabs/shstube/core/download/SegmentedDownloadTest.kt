package com.shslabs.shstube.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class SegmentedDownloadTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun plansChunksCoveringEveryByte() {
        val total = 10L * 1024 * 1024 + 123
        val n = SegmentPlan.chunkCount(total)
        assertEquals(3, n)
        assertEquals(0L..SegmentPlan.CHUNK - 1, SegmentPlan.range(0, total))
        assertEquals(total - 1, SegmentPlan.range(n - 1, total).last)
        val covered = (0 until n).sumOf { SegmentPlan.range(it, total).let { r -> r.last - r.first + 1 } }
        assertEquals(total, covered)
        assertEquals(1, SegmentPlan.connectionsFor(500_000))
        assertEquals(8, SegmentPlan.connectionsFor(500L * 1024 * 1024))
    }

    @Test
    fun stateSurvivesRestart() {
        val part = tmp.newFile("v.part")
        val total = 9L * 1024 * 1024
        val s = ChunkState.load(part, total)
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        assertEquals(listOf(0, 1, 2), s.pending())
        s.markDone(1)
        val again = ChunkState.load(part, total)
        assertEquals(listOf(0, 2), again.pending())
        assertEquals(SegmentPlan.CHUNK, again.doneBytes())
        again.markDone(0); again.markDone(2)
        assertTrue(ChunkState.load(part, total).isComplete())
    }

    @Test
    fun sizeChangeResetsState() {
        val part = tmp.newFile("v.part")
        ChunkState.load(part, 9L * 1024 * 1024).markDone(0)
        assertEquals(3, ChunkState.load(part, 10L * 1024 * 1024).pending().size)
    }

    @Test
    fun emptyManifestNeverTreatsPreallocationAsDownloaded() {
        val part = tmp.newFile("empty.part")
        val total = 3 * SegmentPlan.CHUNK
        ChunkState.load(part, total)
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        val restored = ChunkState.load(part, total)
        assertEquals(listOf(0, 1, 2), restored.pending())
        assertEquals(0L, restored.doneBytes())
    }

    @Test
    fun malformedManifestResetsWithoutTrustingPreallocation() {
        val part = tmp.newFile("invalid.part")
        val total = 3 * SegmentPlan.CHUNK
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        for (hex in listOf("zz", "1", "08")) {
            ChunkState.stateFile(part).writeText("$total ${SegmentPlan.CHUNK} $hex")
            assertEquals(listOf(0, 1, 2), ChunkState.load(part, total).pending())
        }
    }

    @Test
    fun interruptedManifestWriteDoesNotBecomeALegacyPrefix() {
        val part = tmp.newFile("interrupted.part")
        val total = 2 * SegmentPlan.CHUNK
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        java.io.File(ChunkState.stateFile(part).path + ".tmp").writeText("incomplete")
        assertEquals(listOf(0, 1), ChunkState.load(part, total).pending())
    }

    @Test
    fun truncatedPartLosesOnlyUnavailableChunks() {
        val part = tmp.newFile("truncated.part")
        val total = 2 * SegmentPlan.CHUNK
        val state = ChunkState.load(part, total)
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        state.markDone(0); state.markDone(1)
        RandomAccessFile(part, "rw").use { it.setLength(SegmentPlan.CHUNK) }
        val restored = ChunkState.load(part, total)
        assertEquals(listOf(1), restored.pending())
        assertEquals(SegmentPlan.CHUNK, restored.doneBytes())
    }

    @Test
    fun validatesContentRangeBeforeWriting() {
        assertEquals(ResponseRange(0, 0, 10), ResponseRange.parse("bytes 0-0/10"))
        assertEquals(ResponseRange(4, 9, 10), ResponseRange.parse("bytes 4-9/10"))
        assertNull(ResponseRange.parse(null))
        assertNull(ResponseRange.parse("bytes 0-10/10"))
        assertNull(ResponseRange.parse("bytes 8-4/10"))
        assertNull(ResponseRange.parse("bytes 0-1/*"))
        assertNull(ResponseRange.parse("bytes 0-1/999999999999999999999"))
    }

    @Test
    fun legacyFrontToBackPartKeepsPrefix() {
        val part = tmp.newFile("old.part")
        part.writeBytes(ByteArray((SegmentPlan.CHUNK + 1000).toInt()))
        val s = ChunkState.load(part, 3 * SegmentPlan.CHUNK)
        assertTrue(s.isDone(0))
        assertFalse(s.isDone(1))
    }
}
