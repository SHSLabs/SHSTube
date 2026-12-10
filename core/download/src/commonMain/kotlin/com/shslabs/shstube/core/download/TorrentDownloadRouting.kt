package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.database.DownloadDao
import com.shslabs.shstube.core.model.DownloadStatus

/** Resolve persistent aggregate IDs before dispatching existing Downloads controls. */
internal class TorrentDownloadRouting(private val dao: DownloadDao, private val torrents: TorrentManager) {
    suspend fun pause(id: Long): Boolean = route(id) { torrents.pause(it) }
    suspend fun resume(id: Long): Boolean = route(id) { torrents.resume(it) }

    suspend fun remove(id: Long): Boolean {
        val hash = TorrentDownloadStore.torrentId(dao.get(id)?.pageUrl) ?: return false
        torrents.start()
        if (torrents.state.value.torrents.any { it.id == hash }) torrents.remove(hash)
        else dao.delete(listOf(id)) // Failed native restore must not strand an unremovable aggregate.
        return true
    }

    private suspend fun route(id: Long, action: suspend (String) -> Unit): Boolean {
        val hash = TorrentDownloadStore.torrentId(dao.get(id)?.pageUrl) ?: return false
        torrents.start()
        if (torrents.state.value.torrents.any { it.id == hash }) action(hash)
        else dao.updateStatus(id, DownloadStatus.FAILED, "Torrent couldn't be restored. Open Torrents to retry or remove it.")
        return true
    }
}
