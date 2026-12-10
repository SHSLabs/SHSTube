package com.shslabs.shstube.feature.library

import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadTask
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
    fun categoriesDoNotDependOnSource() {
        val photo = task(ContentType.IMAGE)
        listOf("torrent", "instagram.com", "camera", null).forEach { source ->
            assertTrue(LibraryFilter.PICTURE.matches(photo.copy(sourceHost = source)))
        }
    }
}
