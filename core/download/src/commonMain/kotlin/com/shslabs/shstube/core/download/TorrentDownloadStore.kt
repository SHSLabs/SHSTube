package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.database.DownloadDao
import com.shslabs.shstube.core.database.asEntity
import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadStatus
import com.shslabs.shstube.core.model.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Aggregate rows have no playable file and must never be admitted to the HTTP scheduler. */
internal class TorrentDownloadStore(private val dao: DownloadDao) {
    suspend fun sync(transfers: List<TorrentTransfer>) {
        val rows = dao.byStatus(statuses).filter { torrentId(it.pageUrl) != null }.groupBy { torrentId(it.pageUrl) }
        for (transfer in transfers) {
            val previous = rows[transfer.id].orEmpty()
            if (transfer.phase == TorrentPhase.COMPLETED) {
                if (previous.isNotEmpty()) dao.delete(previous.map { it.id })
                continue
            }
            val old = previous.firstOrNull()
            val row = DownloadTask(
                title = transfer.name, pageUrl = PREFIX + transfer.id, sourceHost = "torrent", thumbnail = null,
                url = "magnet:?xt=urn:btih:${transfer.id}", audioUrl = null, filePath = "",
                mimeType = "application/x-bittorrent", type = ContentType.OTHER, quality = null,
                totalBytes = transfer.totalBytes, downloadedBytes = transfer.downloadedBytes,
                status = status(transfer.phase), error = transfer.error,
            ).asEntity().let { fresh ->
                if (old == null) fresh else old.copy(
                    title = fresh.title, totalBytes = fresh.totalBytes, downloadedBytes = fresh.downloadedBytes,
                    status = fresh.status, error = fresh.error,
                )
            }
            if (old == null) dao.insert(row) else if (row != old) dao.update(row)
            if (previous.size > 1) dao.delete(previous.drop(1).map { it.id })
        }
    }

    suspend fun remove(id: String) {
        val ids = dao.byStatus(statuses).filter { torrentId(it.pageUrl) == id }.map { it.id }
        if (ids.isNotEmpty()) dao.delete(ids)
    }

    companion object {
        private const val PREFIX = "quicktube:torrent:"
        private val HASH = Regex("[0-9a-f]{40}")
        private val statuses = DownloadStatus.entries.filter { it != DownloadStatus.COMPLETED }

        fun torrentId(pageUrl: String?): String? = pageUrl?.takeIf { it.startsWith(PREFIX) }
            ?.removePrefix(PREFIX)?.takeIf { HASH.matches(it) }

        fun status(phase: TorrentPhase): DownloadStatus = when (phase) {
            TorrentPhase.QUEUED -> DownloadStatus.QUEUED
            TorrentPhase.METADATA, TorrentPhase.CHECKING, TorrentPhase.DOWNLOADING -> DownloadStatus.RUNNING
            TorrentPhase.PAUSED -> DownloadStatus.PAUSED
            TorrentPhase.WAITING_NETWORK -> DownloadStatus.WAITING_NETWORK
            TorrentPhase.SAVING -> DownloadStatus.MERGING
            TorrentPhase.COMPLETED -> DownloadStatus.COMPLETED
            TorrentPhase.ERROR -> DownloadStatus.FAILED
        }
    }
}

/** Keep the existing Downloads speed API while both engines own their own transfer counters. */
internal fun torrentAwareSpeeds(
    http: StateFlow<Map<Long, Long>>,
    dao: DownloadDao,
    torrents: TorrentManager,
    scope: CoroutineScope,
): StateFlow<Map<Long, Long>> = combine(http, dao.observeAll(), torrents.state) { speeds, rows, session ->
    val byHash = session.torrents.associateBy { it.id }
    speeds + rows.mapNotNull { row ->
        val hash = TorrentDownloadStore.torrentId(row.pageUrl) ?: return@mapNotNull null
        row.id to (byHash[hash]?.downloadBytesPerSecond ?: 0L)
    }.toMap()
}.stateIn(scope, SharingStarted.Eagerly, emptyMap())
