package com.shslabs.shstube.feature.library

import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadTask
import com.shslabs.shstube.core.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFilterTest {
    private fun task(type: ContentType) = DownloadTask(
        title = "Downloaded file", pageUrl = null, sourceHost = null, thumbnail = null,
        url = "file:///downloads/file", audioUrl = null, filePath = "/downloads/file",
        mimeType = "application/octet-stream", type = type, quality = null,
    )

    @Test
    fun everyRecordedTypeHasExactlyOneCategoryBesidesAll() {
        ContentType.entries.forEach { type ->
            val record = task(type)
            assertTrue(LibraryFilter.ALL.matches(record))
            assertEquals(1, LibraryFilter.entries.count { it != LibraryFilter.ALL && it.matches(record) })
        }
    }

    @Test
    fun otherIncludesNonMediaFilesAndDoesNotMixWithMedia() {
        assertTrue(LibraryFilter.OTHER.matches(task(ContentType.OTHER)))
        assertFalse(LibraryFilter.OTHER.matches(task(ContentType.VIDEO)))
        assertFalse(LibraryFilter.PICTURE.matches(task(ContentType.OTHER)))
    }

    @Test
    fun runningTransferLeadsNewerPausedAndFailedRecords() {
        val base = task(ContentType.VIDEO)
        val records = listOf(
            base.copy(id = 1, status = DownloadStatus.PAUSED),
            base.copy(id = 2, status = DownloadStatus.FAILED),
            base.copy(id = 3, status = DownloadStatus.QUEUED),
            base.copy(id = 4, status = DownloadStatus.RUNNING),
            base.copy(id = 5, status = DownloadStatus.MERGING),
        )
        assertEquals(listOf(4L, 5L, 3L, 2L, 1L), records.unfinishedDownloads().map { it.id })
    }

    @Test
    fun unfinishedListExcludesCompletedVaultAndDeletedRecords() {
        val base = task(ContentType.VIDEO)
        val records = listOf(
            base.copy(id = 1, status = DownloadStatus.COMPLETED),
            base.copy(id = 2, inVault = true),
            base.copy(id = 3, deletedAt = 1),
            base.copy(id = 4, status = DownloadStatus.RUNNING),
        )
        assertEquals(listOf(4L), records.unfinishedDownloads().map { it.id })
    }

    @Test
    fun equalPriorityPreservesRepositoryOrdering() {
        val base = task(ContentType.VIDEO).copy(status = DownloadStatus.RUNNING)
        assertEquals(listOf(2L, 1L), listOf(base.copy(id = 2), base.copy(id = 1)).unfinishedDownloads().map { it.id })
    }

    @Test
    fun categoriesDoNotDependOnSource() {
        val photo = task(ContentType.IMAGE)
        listOf("torrent", "instagram.com", "camera", null).forEach { source ->
            assertTrue(LibraryFilter.PICTURE.matches(photo.copy(sourceHost = source)))
        }
    }
}
