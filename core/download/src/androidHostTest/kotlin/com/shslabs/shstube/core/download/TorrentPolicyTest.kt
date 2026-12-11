package com.shslabs.shstube.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentPolicyTest {
    @Test
    fun torrentAdmissionHasItsOwnParallelTransferBudget() {
        assertEquals(50, TorrentPolicy.MAX_ACTIVE)
        assertTrue(TorrentPolicy.MAX_ACTIVE > com.shslabs.shstube.core.model.AppSettings().maxTasksWifi)
        assertTrue(TorrentPolicy.MAX_ACTIVE > com.shslabs.shstube.core.model.AppSettings().maxTasksMobile)
    }

    @Test
    fun fallbackTrackersRequireKnownPublicTrackerlessMetadata() {
        assertTrue(TorrentPolicy.mayAddFallback(hasMetadata = true, privateTorrent = false, hasTrackers = false))
        assertFalse(TorrentPolicy.mayAddFallback(hasMetadata = false, privateTorrent = false, hasTrackers = false))
        assertFalse(TorrentPolicy.mayAddFallback(hasMetadata = true, privateTorrent = true, hasTrackers = false))
        assertFalse(TorrentPolicy.mayAddFallback(hasMetadata = true, privateTorrent = false, hasTrackers = true))
    }

    @Test
    fun throughputBudgetsAllowManyPeersAndQueuedBlocks() {
        assertEquals(768, TorrentPolicy.SESSION_CONNECTIONS)
        assertEquals(256, TorrentPolicy.TORRENT_CONNECTIONS)
        assertTrue(TorrentPolicy.LOW_MEMORY_CONNECTIONS < TorrentPolicy.SESSION_CONNECTIONS)
        assertTrue(TorrentPolicy.LOW_MEMORY_TORRENT_CONNECTIONS < TorrentPolicy.TORRENT_CONNECTIONS)
        assertTrue(TorrentPolicy.LOW_MEMORY_CONNECTIONS <= 96)
        assertTrue(TorrentPolicy.LOW_MEMORY_TORRENT_CONNECTIONS <= TorrentPolicy.LOW_MEMORY_CONNECTIONS)
        assertTrue(TorrentPolicy.LOW_MEMORY_ACTIVE in 1..4)
        assertEquals(32 * 1024 * 1024, TorrentPolicy.DISK_QUEUE_BYTES)
        assertTrue(TorrentPolicy.CHECKPOINT_MILLIS >= 120_000L)
    }
}
