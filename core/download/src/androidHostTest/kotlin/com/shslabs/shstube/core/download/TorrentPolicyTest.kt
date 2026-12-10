package com.shslabs.shstube.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentPolicyTest {
    @Test
    fun activeTorrentsHonorLowerUserLimitsAndDeviceBudget() {
        assertEquals(1, TorrentPolicy.activeLimit(1, mobile = false))
        assertEquals(2, TorrentPolicy.activeLimit(4, mobile = false))
        assertEquals(1, TorrentPolicy.activeLimit(2, mobile = true))
        assertEquals(1, TorrentPolicy.activeLimit(0, mobile = true))
    }

    @Test
    fun fallbackTrackersRequireKnownPublicTrackerlessMetadata() {
        assertTrue(TorrentPolicy.mayAddFallback(hasMetadata = true, privateTorrent = false, hasTrackers = false))
        assertFalse(TorrentPolicy.mayAddFallback(hasMetadata = false, privateTorrent = false, hasTrackers = false))
        assertFalse(TorrentPolicy.mayAddFallback(hasMetadata = true, privateTorrent = true, hasTrackers = false))
        assertFalse(TorrentPolicy.mayAddFallback(hasMetadata = true, privateTorrent = false, hasTrackers = true))
    }

    @Test
    fun memoryAndConnectionBudgetsAreBoundedForLowMemoryPhones() {
        assertEquals(80, TorrentPolicy.SESSION_CONNECTIONS)
        assertEquals(40, TorrentPolicy.TORRENT_CONNECTIONS)
        assertEquals(4 * 1024 * 1024, TorrentPolicy.DISK_QUEUE_BYTES)
        assertTrue(TorrentPolicy.CHECKPOINT_MILLIS >= 120_000L)
    }
}
