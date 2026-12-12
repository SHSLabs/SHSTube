package com.shslabs.shstube.core.data.music

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MusicHistoryBoundaryTest {
    @Test fun queuedResumeWriteCannotRecreateClearedProviderHistory() = runBlocking {
        val boundary = MusicHistoryBoundary()
        var resume: Long? = 1000
        val queuedBeforeClear = 5L
        boundary.clear(10) { resume = null }
        boundary.record(queuedBeforeClear) { resume = 1000 }
        assertNull(resume)
        boundary.record(11) { resume = 2000 }
        assertEquals(2000L, resume ?: -1L)
    }

    @Test fun cancellationAfterClearStartsStillPublishesTheCommittedBoundary() = runBlocking {
        val boundary = MusicHistoryBoundary()
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var rows = 1
        val clearing = launch {
            boundary.clear(10) { entered.complete(Unit); finish.await(); rows = 0 }
        }
        entered.await()
        clearing.cancel()
        finish.complete(Unit)
        clearing.join()
        boundary.record(9) { rows++ }
        assertEquals(0, rows)
        assertEquals(1L, boundary.resets.value)
        boundary.record(11) { rows++ }
        assertEquals(1, rows)
    }

    @Test fun failedClearDoesNotPublishOrRejectValidHistoryWrites() = runBlocking {
        val boundary = MusicHistoryBoundary()
        try { boundary.clear(10) { throw java.io.IOException("Fixture transaction failure") }; fail("Clear failed") }
        catch (_: java.io.IOException) { }
        var written = false
        boundary.record(1) { written = true }
        assertTrue(written)
        assertEquals(0L, boundary.resets.value)
    }

    @Test fun sessionRestartedInTheClearMillisecondCanRecordAgain() = runBlocking {
        val boundary = MusicHistoryBoundary()
        boundary.clear(10) {}
        var written = false
        boundary.record(boundary.sessionStartedAt(10)) { written = true }
        assertTrue(written)
        assertEquals(11L, boundary.sessionStartedAt(5)) // Clock rollback cannot resurrect the old boundary.
    }

    @Test fun repeatedClearsDoNotMoveTheBoundaryBackwards() = runBlocking {
        val boundary = MusicHistoryBoundary()
        boundary.clear(10) {}
        boundary.clear(5) {}
        var written = false
        boundary.record(8) { written = true }
        boundary.record(10) { written = true }
        assertFalse(written)
        assertEquals(2L, boundary.resets.value)
    }

    @Test fun clearWaitsForAnInFlightWriteAndRejectsOldSessionTotals() = runBlocking {
        val boundary = MusicHistoryBoundary()
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val write = launch { boundary.record(1) { entered.complete(Unit); finish.await(); events += "old" } }
        entered.await()
        val clear = launch { boundary.clear(10) { events.clear() } }
        yield(); finish.complete(Unit)
        write.join(); clear.join()
        boundary.record(1) { events += "stale" }
        boundary.record(11) { events += "new" }
        assertEquals(listOf("new"), events)
        assertEquals(1L, boundary.resets.value)
    }
}
