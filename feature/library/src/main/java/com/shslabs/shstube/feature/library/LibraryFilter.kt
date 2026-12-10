package com.shslabs.shstube.feature.library

import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadTask
import com.shslabs.shstube.core.model.DownloadStatus

/** Categories of completed files in the shared download records, regardless of their source. */
enum class LibraryFilter(val label: String, private val type: ContentType? = null) {
    ALL("All"),
    PICTURE("Photos", ContentType.IMAGE),
    VIDEO("Videos", ContentType.VIDEO),
    MUSIC("Audio", ContentType.AUDIO),
    OTHER("Other", ContentType.OTHER);

    fun matches(task: DownloadTask): Boolean = type == null || task.type == type
}

/** Live transfers lead the summary even when a newer record is paused or failed. */
internal fun List<DownloadTask>.unfinishedDownloads(): List<DownloadTask> =
    filter { it.status != DownloadStatus.COMPLETED && !it.inVault && it.deletedAt == 0L }
        .sortedBy {
            when (it.status) {
                DownloadStatus.RUNNING -> 0
                DownloadStatus.MERGING -> 1
                DownloadStatus.QUEUED -> 2
                DownloadStatus.WAITING_NETWORK -> 3
                DownloadStatus.FAILED -> 4
                else -> 5
            }
        }
