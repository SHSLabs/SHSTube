package com.shslabs.shstube.core.download

import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class MultipartDownloadTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun balancedPartsCoverEveryByteAndRespectConnectionLimit() {
        for (count in 1..32) {
            val total = 101L
            val ranges = (0 until count).map { SegmentPlan.partRange(it, total, count) }
            assertEquals(0L, ranges.first().first)
            assertEquals(total - 1, ranges.last().last)
            assertEquals(total, ranges.sumOf { it.last - it.first + 1 })
            ranges.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
        }
        assertEquals(1, SegmentPlan.connectionsFor(500_000))
        assertEquals(4, SegmentPlan.connectionsFor(10L * 1024 * 1024))
        assertEquals(6, SegmentPlan.connectionsFor(100L * 1024 * 1024, 6))
        assertEquals(1, SegmentPlan.connectionsFor(Long.MAX_VALUE, 1))
        assertEquals(32, SegmentPlan.connectionsFor(Long.MAX_VALUE, 100))
        assertEquals(16, SegmentPlan.connectionsFor(100L * 1024 * 1024, 32))
    }

    @Test
    fun partialOffsetsAndCompletedPartsSurviveProcessRestartAndSettingChange() {
        val part = tmp.newFile("resume.part")
        val total = 10L * 1024 * 1024
        val state = MultipartState.load(part, total, 4, "\"v1\"")
        RandomAccessFile(state.file(0), "rw").use { it.setLength(state.size(0)) }
        state.file(1).writeBytes(ByteArray(123))
        val restored = MultipartState.load(part, total, 8, "\"v1\"")
        assertEquals(4, restored.count)
        assertFalse(0 in restored.pending())
        assertEquals(123L, restored.progress[1].get())
        assertEquals(restored.size(0) + 123, restored.downloadedBytes())
        assertEquals(restored.range(1).first + 123, restored.range(1).first + restored.progress[1].get())
    }

    @Test
    fun orderedMergeReplacesInterruptedOutputAndRetainsSourceParts() = runBlocking {
        val part = tmp.newFile("merge.part")
        val expected = ByteArray(2 * 1024 * 1024 + 13) { (it % 251).toByte() }
        val state = MultipartState.load(part, expected.size.toLong(), 4, null)
        for (i in 0 until state.count) {
            val range = state.range(i)
            state.file(i).writeBytes(expected.copyOfRange(range.first.toInt(), range.last.toInt() + 1))
        }
        part.writeText("interrupted merge")
        val mergeMarker = File(part.path + ".merging").apply { writeText("1") }
        val restored = MultipartState.load(part, expected.size.toLong(), 4, null)
        assertTrue(restored.pending().isEmpty())
        restored.mergeInto(part)
        assertFalse(mergeMarker.exists())
        assertArrayEquals(expected, part.readBytes())
        assertTrue((0 until restored.count).all { restored.file(it).exists() })
        // A restart during post-processing can rebuild the stream without another HTTP request.
        part.delete()
        MultipartState.load(part, expected.size.toLong(), 4, null).mergeInto(part)
        assertArrayEquals(expected, part.readBytes())
    }

    @Test
    fun interruptedMergeNeverChangesSavedOffsets() = runBlocking {
        val part = tmp.newFile("cancel.part")
        val total = 2L * 1024 * 1024
        val state = MultipartState.load(part, total, 4, null)
        for (i in 0 until state.count) RandomAccessFile(state.file(i), "rw").use { it.setLength(state.size(i)) }
        val merge = launch {
            currentCoroutineContext().cancel()
            state.mergeInto(part)
        }
        merge.join()
        assertTrue(merge.isCancelled)
        assertTrue(MultipartState.load(part, total, 4, null).pending().isEmpty())
    }

    @Test
    fun changedRepresentationOrSizeDiscardsOldOffsets() {
        val part = tmp.newFile("changed.part")
        val total = 2L * 1024 * 1024
        val first = MultipartState.load(part, total, 4, "\"v1\"")
        first.file(0).writeBytes(ByteArray(123))
        val changed = MultipartState.load(part, total, 4, "\"v2\"")
        assertEquals(0L, changed.downloadedBytes())
        changed.file(0).writeBytes(ByteArray(123))
        assertEquals(0L, MultipartState.load(part, total + 1, 4, "\"v2\"").downloadedBytes())
    }

    @Test
    fun invalidManifestDoesNotTrustAnInterruptedMerge() {
        val part = tmp.newFile("invalid.part")
        val total = 2L * 1024 * 1024
        MultipartState.load(part, total, 4, null)
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        File(MultipartState.directory(part), "manifest").writeText("incomplete")
        assertEquals(0L, MultipartState.load(part, total, 4, null).downloadedBytes())
    }

    @Test
    fun legacySequentialPrefixMigratesIncludingPartialPart() {
        val part = tmp.newFile("legacy.part")
        val bytes = ByteArray(700_123) { (it % 251).toByte() }
        part.writeBytes(bytes)
        val state = MultipartState.load(part, 2L * 1024 * 1024, 4, null)
        assertEquals(bytes.size.toLong(), state.downloadedBytes())
        assertEquals(state.size(0), state.progress[0].get())
        assertEquals(bytes.size - state.size(0), state.progress[1].get())
        assertArrayEquals(bytes.copyOfRange(0, state.size(0).toInt()), state.file(0).readBytes())
    }

    @Test
    fun legacySparseFileOnlyMigratesKnownCompletedChunks() {
        val part = tmp.newFile("sparse.part")
        val total = 4 * SegmentPlan.CHUNK
        val legacy = ChunkState.load(part, total)
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        legacy.markDone(1)
        val state = MultipartState.load(part, total, 4, null)
        assertEquals(SegmentPlan.CHUNK, state.downloadedBytes())
        assertEquals(listOf(0, 2, 3), state.pending())
    }

    @Test
    fun truncatedPartResumesAtItsActualLengthAndOversizedPartRestarts() {
        val part = tmp.newFile("truncated.part")
        val total = 2L * 1024 * 1024
        val state = MultipartState.load(part, total, 4, null)
        RandomAccessFile(state.file(0), "rw").use { it.setLength(state.size(0) + 1) }
        state.file(1).writeBytes(ByteArray(37))
        val restored = MultipartState.load(part, total, 4, null)
        assertEquals(0L, restored.progress[0].get())
        assertEquals(37L, restored.progress[1].get())
    }

    @Test(expected = IOException::class)
    fun incompletePartsCannotBeMerged() = runBlocking {
        val part = tmp.newFile("missing.part")
        MultipartState.load(part, 2L * 1024 * 1024, 4, null).mergeInto(part)
    }
}
