package com.shslabs.shstube.feature.library

import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadTask

/** Categories of completed files in the shared download records, regardless of their source. */
enum class LibraryFilter(val label: String, private val type: ContentType? = null) {
    ALL("All"),
    PICTURE("Photos", ContentType.IMAGE),
    VIDEO("Videos", ContentType.VIDEO),
    MUSIC("Audio", ContentType.AUDIO),
    OTHER("Other", ContentType.OTHER);

    fun matches(task: DownloadTask): Boolean = type == null || task.type == type
}
