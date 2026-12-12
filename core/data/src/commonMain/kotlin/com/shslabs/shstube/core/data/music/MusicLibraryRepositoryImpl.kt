package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.data.LocalPlaylistRepository
import com.shslabs.shstube.core.database.*
import com.shslabs.shstube.core.model.*
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class MusicLibraryRepositoryImpl(
    private val dao: MusicDao, private val playlists: LocalPlaylistRepository, private val clock: MusicClock = systemMusicClock,
    private val historyBoundary: MusicHistoryBoundary = MusicHistoryBoundary(),
) : MusicLibraryRepository {
    override val favorites = dao.favorites().map { rows -> rows.map { it.asMusicTrack() } }
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
    override fun isFavorite(key: MusicKey) = dao.observeFavorite(key.encoded())
    override val recentPlays = combine(dao.recentPlays(), dao.observeRecentTracks()) { rows, tracks ->
        val snapshots = tracks.associate { it.trackKey to it.asMusicTrack() }
        rows.mapNotNull { row -> snapshots[row.trackKey]?.let {
            MusicRecentPlay(row.id, it, row.sessionToken, row.startedAt, row.lastPlayedAt, row.listenedMs, row.completed)
        } }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)
    override val recentSearches = dao.recentSearches().map { rows -> rows.map { MusicRecentSearch(it.scopeKey, it.query, musicJson.decodeFromString(it.filtersPayload), it.lastUsedAt) } }
        .flowOn(Dispatchers.Default)
    override fun playlistEntries(playlistId: Long) = playlists.musicEntries(playlistId)
    override suspend fun setFavorite(track: MusicTrack, favorite: Boolean) = withContext(Dispatchers.Default) {
        dao.setFavorite(track.asMusicEntity(), favorite, clock.nowMs())
    }
    override suspend fun toggleFavorite(track: MusicTrack) = withContext(Dispatchers.Default) {
        dao.toggleFavorite(track.asMusicEntity(), clock.nowMs())
    }
    override suspend fun addToPlaylist(playlistId: Long, track: MusicTrack) = playlists.addMusic(playlistId, track)
    override suspend fun recordListening(track: MusicTrack, sessionToken: String, startedAt: Long, lastPlayedAt: Long, listenedMs: Long, completed: Boolean) {
        require(sessionToken.isNotBlank())
        if (listenedMs < 5_000) return
        withContext(Dispatchers.Default) {
            historyBoundary.record(startedAt) {
                dao.recordPlay(track.asMusicEntity(), MusicRecentPlayEntity(trackKey = track.key.encoded(), sessionToken = sessionToken,
                    startedAt = startedAt, lastPlayedAt = lastPlayedAt, listenedMs = listenedMs, completed = completed), lastPlayedAt - 90L * 86_400_000)
            }
        }
    }
    override suspend fun clearHistory() {
        historyBoundary.clear(clock.nowMs()) { dao.clearMusicHistory() }
    }
    override suspend fun rememberSearch(query: String, filters: MusicFilters, historyAllowed: Boolean) {
        val display = normalizedMusicQuery(query)
        if (!historyAllowed || display.isBlank()) return
        val key = musicJson.encodeToString(listOf(display.lowercase(java.util.Locale.ROOT), filters.stableScope()))
        dao.rememberSearch(MusicRecentSearchEntity(key, display, musicJson.encodeToString(filters), clock.nowMs()))
    }
    override suspend fun clearSearches() = dao.clearSearches()
    override suspend fun saveQueue(snapshot: MusicQueueSnapshot) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        validateMusicQueue(snapshot)
        dao.saveQueue(PlaybackQueueSnapshotEntity(schemaVersion = 1, payload = musicJson.encodeToString(snapshot), updatedAt = snapshot.updatedAt))
    }
    override suspend fun queue(): MusicQueueSnapshot? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        dao.queue()?.takeIf { it.schemaVersion == 1 }?.let {
            musicJson.decodeFromString<MusicQueueSnapshot>(it.payload).also(::validateMusicQueue)
        }
    }
    override suspend fun beginDownload(intent: MusicDownloadIntent): MusicDownloadIntent {
        require(intent.downloadId == null && intent.id == 0L && intent.evidence.isNotEmpty())
        require(intent.intentKey.isNotBlank() && intent.trackKey.source == MusicSource.ARCHIVE && intent.trackKey.file == intent.providerFileId)
        require(intent.deletedHistoryId == null && intent.completedAt == null && intent.enqueuedAt == null)
        requireNotNull(dao.track(intent.trackKey.encoded())) { "Save the music snapshot before requesting a download" }
        return dao.beginIntent(MusicDownloadLinkEntity(intentKey = intent.intentKey, trackKey = intent.trackKey.encoded(), downloadId = null,
            deletedHistoryId = null, providerFileId = intent.providerFileId, requestedAt = intent.requestedAt, completedAt = null,
            sourcePage = intent.sourcePage, evidencePayload = musicJson.encodeToString(intent.evidence))).asIntent()
    }
    override suspend fun attachDownload(intentId: Long, downloadId: Long) { check(dao.attachDownload(intentId, downloadId, clock.nowMs()) == 1) }
    override suspend fun pendingDownloads() = dao.pendingIntents().map { it.asIntent() }
    override suspend fun completeDownload(intentId: Long, completedAt: Long) = dao.completeDownload(intentId, completedAt)
    private fun MusicDownloadLinkEntity.asIntent() = MusicDownloadIntent(id, intentKey, MusicKey.decode(trackKey), providerFileId,
        requestedAt, musicJson.decodeFromString(evidencePayload), sourcePage, downloadId, deletedHistoryId, completedAt, enqueuedAt)
}

internal fun validateMusicQueue(snapshot: MusicQueueSnapshot) {
    require(snapshot.schemaVersion == 1 && snapshot.entries.all { it.occurrenceId.isNotBlank() } &&
        snapshot.entries.map { it.occurrenceId }.toSet().size == snapshot.entries.size)
    require(snapshot.positionMs >= 0 && snapshot.speed.isFinite() && snapshot.speed > 0 && snapshot.repeatMode in 0..2)
    require(snapshot.entries.isEmpty() && snapshot.currentIndex == -1 && snapshot.currentOccurrenceId == null ||
        snapshot.entries.getOrNull(snapshot.currentIndex)?.occurrenceId == snapshot.currentOccurrenceId && snapshot.currentOccurrenceId != null)
    require(snapshot.entries.all {
        if (it.trackKey != null) it.legacyUri == null else safeLegacyMusicQueueUri(it.legacyUri.orEmpty())
    })
}

/** Shared by queue capture and validation so rejected browser URLs never discard a saved queue. */
fun safeLegacyMusicQueueUri(value: String): Boolean {
        val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return false
        // Generic remote URLs can contain sessions. Only stable local files and the existing logical route are portable here.
        if (uri.scheme !in setOf("file", "content", "qtaudio") || uri.userInfo != null || uri.fragment != null) return false
        if (uri.scheme != "qtaudio") return uri.query == null
        val params = uri.rawQuery?.split('&').orEmpty()
        if (uri.host != "stream" || params.size != 1 || !params.single().startsWith("url=")) return false
        val page = runCatching { java.net.URLDecoder.decode(params.single().substringAfter('='), "UTF-8") }.getOrNull() ?: return false
        val source = safeMusicUrl(page) ?: return false
        // Retain canonical extractor pages only, never signed/session media URLs.
        return source.host in setOf("youtube.com", "www.youtube.com", "music.youtube.com", "youtu.be", "soundcloud.com", "www.soundcloud.com") &&
            source.queryParameterNames.all { it in setOf("v", "list", "index") }
}
