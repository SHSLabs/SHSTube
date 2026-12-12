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
