package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.MusicQueueSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One writer and one pending value: bursts cannot accumulate stale database writes. */
class MusicQueueWriter(
    scope: CoroutineScope,
    private val save: suspend (MusicQueueSnapshot) -> Unit,
    private val onError: () -> Unit,
    private val settle: suspend () -> Unit = { delay(250) },
) {
    private val pending = Channel<MusicQueueSnapshot>(Channel.CONFLATED)
    private var last: MusicQueueSnapshot? = null

    init {
        scope.launch {
            for (first in pending) {
                settle()
                var latest = first
                while (true) latest = pending.tryReceive().getOrNull() ?: break
                try {
                    save(latest)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Allow an identical later sample to retry a failed write.
                    if (last == latest.copy(updatedAt = 0)) last = null
                    onError()
                }
            }
        }
    }

    /** Called on the controller thread. Timestamps alone do not trigger a write. */
    fun offer(snapshot: MusicQueueSnapshot) {
        val content = snapshot.copy(updatedAt = 0)
        if (content == last) return
        last = content
        pending.trySend(snapshot)
    }
}
