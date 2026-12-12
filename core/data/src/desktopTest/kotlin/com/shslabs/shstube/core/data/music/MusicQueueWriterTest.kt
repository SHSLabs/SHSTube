package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MusicQueueWriterTest {
    private fun snapshot(position: Long) = MusicQueueSnapshot(entries = listOf(MusicQueueEntry("one", MusicKey(MusicSource.AUDIUS, "a"))),
        currentOccurrenceId = "one", currentIndex = 0, positionMs = position, shuffle = false, repeatMode = 0, speed = 1f, updatedAt = position)

    @Test fun burstAndInFlightWritesKeepOnlyTheLatestPendingSnapshot() = runBlocking {
        val owner = CoroutineScope(coroutineContext + Job())
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        val saved = mutableListOf<Long>()
        val writer = MusicQueueWriter(owner, save = {
            if (saved.isEmpty()) { entered.complete(Unit); release.await() }
            saved += it.positionMs
            if (it.positionMs == 1000L) done.complete(Unit)
        }, onError = { fail("Unexpected persistence failure") }, settle = {})
        try {
            writer.offer(snapshot(1))
            entered.await()
            (2L..1000L).forEach { writer.offer(snapshot(it)) }
            release.complete(Unit)
            withTimeout(2000) { done.await() }
            assertEquals(listOf(1L, 1000L), saved)
            writer.offer(snapshot(1000).copy(updatedAt = 9999))
            yield()
            assertEquals(2, saved.size)
        } finally { owner.cancel() }
    }

    @Test fun failedWriteCanBeRetriedWithoutChangingTheQueue() = runBlocking {
        val owner = CoroutineScope(coroutineContext + Job())
        val failed = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<Unit>()
        var attempts = 0
        val writer = MusicQueueWriter(owner, save = {
            if (++attempts == 1) throw java.io.IOException("disk")
            saved.complete(Unit)
        }, onError = { failed.complete(Unit) }, settle = {})
        try {
            writer.offer(snapshot(1)); failed.await()
            writer.offer(snapshot(1)); withTimeout(2000) { saved.await() }
            assertEquals(2, attempts)
        } finally { owner.cancel() }
    }
}
