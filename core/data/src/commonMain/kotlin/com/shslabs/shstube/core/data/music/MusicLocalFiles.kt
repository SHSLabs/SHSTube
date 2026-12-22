package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.database.DownloadDao
import com.shslabs.shstube.core.database.MusicDao
import com.shslabs.shstube.core.model.DownloadStatus
import com.shslabs.shstube.core.model.MusicKey
import java.io.File

sealed interface MusicLocalFile {
    data object None : MusicLocalFile
    data object Missing : MusicLocalFile
    data class Available(val uri: String) : MusicLocalFile
}

/** Only exact, completed, non-trash/non-vault download links can provide offline audio. */
class MusicLocalFiles(private val music: MusicDao, private val downloads: DownloadDao) {
    suspend fun trackForDownload(id: Long): com.shslabs.shstube.core.model.MusicTrack? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val link = music.downloadLink(id) ?: return@withContext null
            music.track(link.trackKey)?.asMusicTrack()
        }

    suspend fun lookup(key: MusicKey): MusicLocalFile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (key.source == com.shslabs.shstube.core.model.MusicSource.YOUTUBE) {
            val path = downloads.offlineSongs("https://www.youtube.com/watch?v=${key.id}").firstOrNull { File(it).run { isFile && canRead() && length() > 0 } }
            return@withContext if (path == null) MusicLocalFile.None else MusicLocalFile.Available(File(path).toURI().toString())
        }
        var missing = false
        for (link in music.linksForTrack(key.encoded())) {
            val task = link.downloadId?.let { downloads.get(it) } ?: continue
            if (task.status != DownloadStatus.COMPLETED || task.deletedAt != 0L || task.inVault || link.evidencePayload == "[]") continue
            val file = File(task.filePath)
            if (file.isFile) return@withContext MusicLocalFile.Available(file.toURI().toString())
            missing = true
        }
        if (missing) MusicLocalFile.Missing else MusicLocalFile.None
    }
}
