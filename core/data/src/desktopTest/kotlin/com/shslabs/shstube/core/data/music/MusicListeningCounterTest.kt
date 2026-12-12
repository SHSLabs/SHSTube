package com.shslabs.shstube.core.data.music

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicListeningCounterTest {
    @Test fun countsOnlyContiguousPlayingSamplesAndIgnoresSeeksAndBuffering() {
        val counter = MusicListeningCounter()
        counter.sample(0, 0, playing = true, speed = 1f)
        counter.sample(1000, 1000, playing = true, speed = 1f)
        assertEquals(1000L, counter.listenedMs)
        counter.discontinuity()
        counter.sample(60_000, 2000, playing = true, speed = 1f)
        assertEquals(1000L, counter.listenedMs)
        counter.sample(61_000, 3000, playing = false, speed = 1f)
        counter.sample(61_000, 4000, playing = true, speed = 1f)
        counter.sample(62_000, 5000, playing = true, speed = 1f)
        assertEquals(2000L, counter.listenedMs)
    }

    @Test fun finalTrackCompletionIsStickyWithoutInventingListeningTime() {
        val counter = MusicListeningCounter()
        for (second in 0L..6L) counter.sample(second * 1000, second * 1000, true, 1f)
        counter.complete() // STATE_ENDED, including a one-item queue with no transition.
        counter.sample(6000, 6500, false, 1f) // Subsequent pause/onEvents flush.
        assertEquals(true, counter.completed)
        assertEquals(6000L, counter.listenedMs)
        assertEquals(false, MusicListeningCounter().completed) // A new occurrence is not completed.
    }

    @Test fun skipBufferAndSeekDoNotMarkCompletion() {
        val counter = MusicListeningCounter()
        counter.sample(0, 0, true, 1f)
        counter.discontinuity()
        counter.sample(120_000, 500, false, 1f)
        assertEquals(false, counter.completed)
        assertEquals(0L, counter.listenedMs)
        counter.complete()
        assertEquals(0L, counter.listenedMs) // Completion alone cannot pass the history threshold.
    }

    @Test fun accountsForSpeedWithoutCountingLargePositionJumps() {
        val counter = MusicListeningCounter()
        counter.sample(0, 0, true, 2f)
        counter.sample(2000, 1000, true, 2f)
        assertEquals(1000L, counter.listenedMs)
        counter.sample(8000, 2000, true, 1f)
        assertEquals(1000L, counter.listenedMs)
    }
}
