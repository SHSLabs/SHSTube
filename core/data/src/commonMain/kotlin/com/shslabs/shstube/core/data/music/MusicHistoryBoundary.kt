package com.shslabs.shstube.core.data.music

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes clearing against in-flight writes and tells the player to start a new listening session. */
class MusicHistoryBoundary {
    private val lock = Mutex()
    private val _resets = MutableStateFlow(0L)
    val resets: StateFlow<Long> = _resets
    @Volatile private var clearedAt = Long.MIN_VALUE

    /** A new session in the same millisecond as a clear must not be rejected for its entire lifetime. */
    fun sessionStartedAt(now: Long): Long = maxOf(now, clearedAt.let { if (it == Long.MAX_VALUE) it else it + 1 })

    suspend fun record(startedAt: Long, write: suspend () -> Unit) = lock.withLock {
        if (startedAt > clearedAt) write()
    }

    suspend fun clear(now: Long, clear: suspend () -> Unit) = lock.withLock {
        // Once the local transaction starts, publish its boundary even if the caller leaves the screen.
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            clear()
            clearedAt = maxOf(clearedAt, now)
            _resets.value++
        }
    }
}
