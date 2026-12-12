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
    private var clearedAt = Long.MIN_VALUE

    suspend fun record(startedAt: Long, write: suspend () -> Unit) = lock.withLock {
        if (startedAt > clearedAt) write()
    }

    suspend fun clear(now: Long, clear: suspend () -> Unit) = lock.withLock {
        clear()
        clearedAt = maxOf(clearedAt, now)
        _resets.value++
    }
}
