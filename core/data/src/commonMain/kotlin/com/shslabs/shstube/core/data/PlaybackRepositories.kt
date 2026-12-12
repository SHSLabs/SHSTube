package com.shslabs.shstube.core.data

import com.shslabs.shstube.core.database.PlayHistoryDao
import com.shslabs.shstube.core.database.PlayHistoryEntity
import com.shslabs.shstube.core.database.SavedVideoDao
import com.shslabs.shstube.core.database.asEntity
import com.shslabs.shstube.core.database.asModel
import com.shslabs.shstube.core.model.SavedVideo
import kotlinx.coroutines.flow.map

internal class PlaybackHistoryRepositoryImpl(private val dao: PlayHistoryDao, private val music: com.shslabs.shstube.core.database.MusicDao? = null,
    private val musicHistory: com.shslabs.shstube.core.data.music.MusicHistoryBoundary = com.shslabs.shstube.core.data.music.MusicHistoryBoundary()) : PlaybackHistoryRepository {
    override val entries = dao.observe().map { list -> list.map { it.asModel() } }

    override suspend fun all() = dao.all().map { it.asModel() }

    override suspend fun save(
        key: String, title: String, positionMs: Long, durationMs: Long, opened: Boolean, thumbnail: String?, uploader: String?,
    ) {
        val old = dao.get(key)
        val now = System.currentTimeMillis()
        dao.upsert(
            PlayHistoryEntity(
                itemKey = key, title = title.ifBlank { old?.title.orEmpty() }, positionMs = positionMs,
                durationMs = if (durationMs > 0) durationMs else old?.durationMs ?: 0,
                openedAt = if (opened || old == null) now else old.openedAt,
                thumbnail = thumbnail ?: old?.thumbnail, uploader = uploader?.takeIf { it.isNotBlank() } ?: old?.uploader,
            ),
        )
        if (old == null) dao.trim(PlaybackHistoryRepository.MAX_ENTRIES)
    }

    override suspend fun clear() {
        musicHistory.clear(System.currentTimeMillis()) { music?.clearMusicHistory(); dao.clear() }
    }
    override suspend fun remove(keys: List<String>) = dao.delete(keys)
}

internal class SavedVideosRepositoryImpl(private val dao: SavedVideoDao) : SavedVideosRepository {
    override val saved = dao.observe().map { list -> list.map { it.asModel() } }
    override fun isSaved(url: String) = dao.isSaved(url)
    override suspend fun save(video: SavedVideo) = dao.upsert(video.asEntity())
    override suspend fun remove(urls: List<String>) = dao.delete(urls)
}
