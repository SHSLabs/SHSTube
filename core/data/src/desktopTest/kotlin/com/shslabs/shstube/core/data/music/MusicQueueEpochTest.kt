package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MusicQueueEpochTest {
    @Test fun clearDuringRestoreIsPersistedAndOldRestoreCannotWin() = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val saved = CompletableDeferred<MusicQueueSnapshot>()
        val epoch = MusicQueueEpoch()
        val restoring = epoch.beginRestore()
        val writer = MusicQueueWriter(scope, save = { saved.complete(it) }, onError = { fail("Save failed") }, settle = {})
        try {
            assertTrue(epoch.suppressPersistence)
            epoch.changed() // Clear, including when the queue is already empty.
            assertFalse(epoch.suppressPersistence)
            assertFalse(epoch.isCurrent(restoring))
            val cleared = MusicQueueSnapshot(entries = emptyList(), currentOccurrenceId = null, currentIndex = -1,
                positionMs = 0, shuffle = false, repeatMode = 0, speed = 1f, updatedAt = 1)
            writer.offer(cleared)
            epoch.finishRestore(restoring)
            assertEquals(cleared, withTimeout(2000) { saved.await() })
            assertFalse(epoch.suppressPersistence)
            assertEquals(1L, epoch.revision)
        } finally { scope.cancel() }
    }

    @Test fun staleRestoreCannotReleaseAnotherRestoreOrUndoAMutation() {
        val epoch = MusicQueueEpoch()
        val old = epoch.beginRestore()
        epoch.changed()
        val next = epoch.beginRestore()
        epoch.finishRestore(old)
        assertTrue(epoch.suppressPersistence)
        assertFalse(epoch.isCurrent(old))
        epoch.finishRestore(next)
        assertFalse(epoch.suppressPersistence)
        assertTrue(epoch.isCurrent(next))
    }
}
