package com.shslabs.shstube.core.navigation

import com.shslabs.shstube.core.model.ItemKind
import com.shslabs.shstube.core.model.MediaItem
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class VideoQueueTest {
    private val first = MediaItem("https://www.youtube.com/watch?v=abcdefghijk", "First")
    private val last = MediaItem("https://www.youtube.com/watch?v=lmnopqrstuv", "Last")

    @After fun reset() = VideoQueue.clear()

    @Test fun playlistSnapshotIncludesPreviousItemsAndStopsAtEnd() {
        VideoQueue.start("Playlist", listOf(first, last))
        assertEquals(listOf(first, last), VideoQueue.snapshotFor(last.url))
        assertEquals(last, VideoQueue.nextAfter(first.url))
        assertNull(VideoQueue.nextAfter(last.url))
        assertTrue(VideoQueue.autoplayLocked)
    }

    @Test fun playlistFiltersNonVideosAndPreservesLiveEntries() {
        val live = last.copy(isLive = true)
        VideoQueue.start("Playlist", listOf(first, MediaItem("channel", "Channel", kind = ItemKind.CHANNEL), live))
        assertEquals(listOf(first, live), VideoQueue.snapshotFor(first.url))
        assertTrue(VideoQueue.autoplayLocked)
    }

    @Test fun aliasesMatchAndUnrelatedVideosDoNotInheritQueue() {
        VideoQueue.start("Playlist", listOf(first, last))
        assertEquals(listOf(first, last), VideoQueue.snapshotFor("https://youtu.be/abcdefghijk"))
        assertNull(VideoQueue.snapshotFor("https://example.com/another-video"))
    }

    @Test fun feedFiltersNonVideosAndDuplicatesAndKeepsAutoplayPreference() {
        VideoQueue.startFeed("Feed", listOf(first, first, MediaItem("channel", "Channel", kind = ItemKind.CHANNEL), last), first)
        assertEquals(listOf(first, last), VideoQueue.snapshotFor(first.url))
        assertFalse(VideoQueue.autoplayLocked)
    }

    @Test fun aliasesAreDeduplicatedBeforeQueueHandoff() {
        VideoQueue.startFeed("Feed", listOf(first, first.copy(url = "https://youtu.be/abcdefghijk"), last), first)
        assertEquals(listOf(first, last), VideoQueue.snapshotFor(first.url))
        assertEquals(1 to 2, VideoQueue.position(first.url))
    }

    @Test fun selectedVideoMissingFromTheVisibleSnapshotIsIncluded() {
        VideoQueue.startFeed("Feed", listOf(first), last)
        assertEquals(listOf(first, last), VideoQueue.snapshotFor(last.url))
    }

    @Test fun openingANonVideoDoesNotReplaceThePlayingQueue() {
        VideoQueue.start("Playlist", listOf(first, last))
        VideoQueue.startFeed("Feed", emptyList(), MediaItem("channel", "Channel", kind = ItemKind.CHANNEL))
        assertEquals(listOf(first, last), VideoQueue.snapshotFor(first.url))
        assertTrue(VideoQueue.autoplayLocked)
    }

    @Test fun clearDropsQueueNameAndPolicy() {
        VideoQueue.startFeed("Feed", listOf(first), first)
        VideoQueue.clear()
        assertNull(VideoQueue.snapshotFor(first.url))
        assertNull(VideoQueue.position(first.url))
        assertEquals("", VideoQueue.name)
        assertTrue(VideoQueue.autoplayLocked)
    }

    @Test fun snapshotIsNotChangedByTheSourceList() {
        val source = mutableListOf(first, last)
        VideoQueue.start("Playlist", source)
        source.clear()
        assertEquals(listOf(first, last), VideoQueue.snapshotFor(first.url))
    }
}
