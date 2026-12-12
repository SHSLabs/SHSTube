package com.shslabs.shstube.core.data.music

/** Count only contiguous confirmed playing samples. Seeks, buffering and wall-clock jumps add nothing. */
class MusicListeningCounter {
    private var previousPosition: Long? = null
    private var previousTime: Long? = null
    var listenedMs: Long = 0
        private set
    var completed: Boolean = false
        private set
    /** Completion is sticky for this session; a later pause/save must not turn it back into a skip. */
    fun complete() { completed = true; discontinuity() }
    fun sample(positionMs: Long, elapsedMs: Long, playing: Boolean, speed: Float) {
        val oldPosition = previousPosition
        val oldTime = previousTime
        if (playing && oldPosition != null && oldTime != null) {
            val elapsed = elapsedMs - oldTime
            val advanced = positionMs - oldPosition
            if (elapsed in 1..2_000 && advanced >= 0 && advanced <= (elapsed * speed).toLong() + 250) {
                listenedMs += minOf(elapsed, (advanced / speed.coerceAtLeast(0.1f)).toLong())
            }
        }
        previousPosition = positionMs.takeIf { playing }
        previousTime = elapsedMs.takeIf { playing }
    }
    fun discontinuity() { previousPosition = null; previousTime = null }
}
