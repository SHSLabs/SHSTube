package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.database.MusicDao
import com.shslabs.shstube.core.model.*
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.flowOn

internal class MusicRepositoryImpl(
    providers: List<MusicProvider>, private val cache: MusicCatalogCache, private val dao: MusicDao,
    private val metadata: MusicMetadataEnricher, private val artwork: MusicArtworkEnricher,
    private val clock: MusicClock = systemMusicClock,
) : MusicRepository {
    private val providers = providers.associateBy { it.source }
    override fun search(query: String, filters: MusicFilters, cursors: Map<MusicSource, MusicCursor>): Flow<MusicSearchState> = channelFlow {
        val normalized = normalizedMusicQuery(query)
        if (normalized.isBlank()) { send(MusicSearchState(normalized)); return@channelFlow }
        val selected = providers.values.filter { it.source in filters.sources && (cursors.isEmpty() || it.source in cursors) }.sortedBy { it.source.name }
        require(cursors.all { (source, cursor) -> source == cursor.source }) { "Music cursor source mismatch" }
        val pages = linkedMapOf<MusicSource, MusicPage>()
        val statuses = selected.associate { it.source to MusicProviderState(it.source, loading = true) }.toMutableMap()
        val mutex = Mutex()
        suspend fun emitState() {
            val tracks = fairInterleave(pages.toSortedMap(compareBy { it.name }).values.map { it.tracks }).distinctBy { it.key }
                .filter { track -> matchesMusicFacets(track.facets, filters.facets) }
            val albums = fairInterleave(pages.toSortedMap(compareBy { it.name }).values.map { it.albums }).distinctBy { it.key }
                .filter { album -> matchesMusicFacets(album.facets, filters.facets) }
            send(MusicSearchState(normalized, tracks, albums,
                statuses.values.sortedBy { it.source.name }, filters.facets.isNotEmpty() || pages.values.any { it.loadedResultsOnly }))
        }
        emitState()
        selected.map { provider -> async {
            val cursor = cursors[provider.source]
            val key = searchCacheKey(normalized, filters, cursor)
            val cached = cache.peek(provider.source, key)
            if (cached != null) mutex.withLock {
                decodePage(cached.body)?.let { pages[provider.source] = it; statuses[provider.source] = MusicProviderState(provider.source, stale = true, next = it.next, loading = true); emitState() }
            }
            val result = cachedPage(provider.source, key, 10 * 60_000) { provider.search(normalized, filters, cursor) }
            mutex.withLock {
                when (result) {
                    is MusicResult.Success -> { pages[provider.source] = result.value; statuses[provider.source] = MusicProviderState(provider.source, stale = result.stale, next = result.value.next) }
                    is MusicResult.Failure -> { pages.remove(provider.source); statuses[provider.source] = MusicProviderState(provider.source, error = result.error) }
                }
                emitState()
            }
        } }.awaitAll()
    }.flowOn(Dispatchers.Default)
    override suspend fun home(context: MusicContext): List<MusicResult<List<MusicSection>>> = withContext(Dispatchers.Default) {
        providers.values.sortedBy { it.source.name }.map { provider -> async {
            val key = "home:" + context.collections.sorted().joinToString(",")
            when (val cached = cache.get(provider.source, key, 15 * 60_000) { _, _ ->
                when (val result = provider.homeSections(context)) {
                    is MusicResult.Success -> MusicResult.Success(MusicCachedPayload(musicJson.encodeToString(result.value), clock.nowMs(), false))
                    is MusicResult.Failure -> result
                }
            }) {
                is MusicResult.Failure -> cached
                is MusicResult.Success -> {
                    val mapped = musicResult { musicJson.decodeFromString<List<MusicSection>>(cached.value.body) }
                    if (mapped is MusicResult.Success) MusicResult.Success(mapped.value, cached.value.stale, cached.value.fetchedAt) else mapped
                }
            }
        } }.awaitAll()
    }
    override suspend fun savedTrack(key: MusicKey): MusicTrack? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        dao.track(key.encoded())?.let { row ->
            try { row.asMusicTrack() } catch (_: IllegalArgumentException) { null }
        }
    }
    override suspend fun track(key: MusicKey, refresh: Boolean): MusicResult<MusicTrack> = withContext(Dispatchers.Default) {
        // Only display metadata is saved. The service resolves the live audio URL on open.
        if (key.source == MusicSource.YOUTUBE) return@withContext savedTrack(key)?.let { MusicResult.Success(it) }
            ?: MusicResult.Failure(MusicError(MusicErrorKind.NOT_FOUND, "Song metadata is unavailable"))
        if (key.source !in providers && key.source != MusicSource.MUSICBRAINZ) return@withContext unsupported()
        val snapshot = dao.track(key.encoded())?.let { row -> runCatching { row.asMusicTrack() }.getOrNull()?.let { row to it } }
        if (!refresh && snapshot != null && clock.nowMs() - snapshot.first.refreshedAt in 0L until 600_000L)
            return@withContext MusicResult.Success(snapshot.second, fetchedAt = snapshot.first.refreshedAt)
        val provider = providers[key.source]
        val result = if (key.source == MusicSource.MUSICBRAINZ && key.file == null) metadata.recording(key.id)
            else if (refresh) provider?.refreshTrack(key) ?: return@withContext unsupported()
            else provider?.track(key) ?: return@withContext unsupported()
        when (result) {
            is MusicResult.Success -> {
                if (result.value.key != key) return@withContext MusicResult.Failure(MusicError(MusicErrorKind.MALFORMED, "Source returned a different music identity"))
                val current = result.value.copy(refreshedAt = clock.nowMs())
                dao.upsertTrack(current.asMusicEntity())
                MusicResult.Success(current, result.stale, clock.nowMs())
            }
            is MusicResult.Failure -> if (snapshot != null && result.error.kind in setOf(MusicErrorKind.OFFLINE, MusicErrorKind.TEMPORARY, MusicErrorKind.RATE_LIMITED))
                MusicResult.Success(snapshot.second, stale = true, fetchedAt = snapshot.first.refreshedAt) else result
        }
    }
    override suspend fun artist(key: MusicKey): MusicResult<MusicArtist> = cachedValue(key.source, "artist:${key.encoded()}", 86_400_000) {
        if (key.source == MusicSource.MUSICBRAINZ && key.file == null) metadata.artist(key.id)
        else providers[key.source]?.artist(key) ?: unsupported()
    }
    override suspend fun album(key: MusicKey): MusicResult<MusicAlbum> = cachedValue(key.source, "album:${key.encoded()}", 86_400_000) {
        if (key.source == MusicSource.MUSICBRAINZ && key.file == null) metadata.release(key.id)
        else providers[key.source]?.album(key) ?: unsupported()
    }
    private suspend inline fun <reified T> cachedValue(
        source: MusicSource, key: String, ttl: Long, crossinline load: suspend () -> MusicResult<T>,
    ): MusicResult<T> = withContext(Dispatchers.Default) {
        when (val result = cache.get(source, key, ttl) { _, _ ->
            when (val value = load()) {
                is MusicResult.Success -> MusicResult.Success(MusicCachedPayload(musicJson.encodeToString(value.value), clock.nowMs(), value.stale))
                is MusicResult.Failure -> value
            }
        }) {
            is MusicResult.Failure -> result
            is MusicResult.Success -> when (val decoded = musicResult { musicJson.decodeFromString<T>(result.value.body) }) {
                is MusicResult.Failure -> decoded
                is MusicResult.Success -> MusicResult.Success(decoded.value, result.value.stale, result.value.fetchedAt)
            }
        }
    }
    override suspend fun resolveStreams(key: MusicKey): MusicResult<List<MusicStream>> = withContext(Dispatchers.Default) {
        providers[key.source]?.resolveStreams(key) ?: unsupported()
    }
    override suspend fun downloadAvailability(key: MusicKey): MusicDownloadAvailability = withContext(Dispatchers.Default) {
        providers[key.source]?.downloadAvailability(key) ?: MusicDownloadAvailability.Unsupported("This source supplies metadata, not audio")
    }
    override suspend fun enrich(track: MusicTrack): MusicResult<MusicTrack> = withContext(Dispatchers.Default) {
        val recordingId = track.externalIds.recordingMbid ?: return@withContext MusicResult.Success(track)
        val recording = metadata.recording(recordingId)
        if (recording !is MusicResult.Success || !strongRecordingMatch(track, recording.value)) return@withContext MusicResult.Success(track)
        val art = if (track.artwork.isEmpty()) track.externalIds.releaseMbid?.let { id -> artwork.releaseArtwork(id) } else null
        val enriched = track.copy(facets = (track.facets + recording.value.facets).distinct(),
            artwork = if (art is MusicResult.Success) art.value else track.artwork)
        dao.upsertTrack(enriched.asMusicEntity())
        MusicResult.Success(enriched)
    }
    private suspend fun cachedPage(source: MusicSource, key: String, ttl: Long, load: suspend () -> MusicResult<MusicPage>): MusicResult<MusicPage> =
        when (val result = cache.get(source, key, ttl) { _, _ -> when (val page = load()) {
            is MusicResult.Success -> {
                page.value.tracks.take(30).forEach { dao.upsertTrack(it.asMusicEntity()) }
                MusicResult.Success(MusicCachedPayload(musicJson.encodeToString(page.value), clock.nowMs(), false))
            }
            is MusicResult.Failure -> page
        } }) {
            is MusicResult.Failure -> result
            is MusicResult.Success -> decodePage(result.value.body)?.let { MusicResult.Success(it, result.value.stale, result.value.fetchedAt) }
                ?: MusicResult.Failure(MusicError(MusicErrorKind.MALFORMED, "Saved catalog metadata is not supported"))
        }
    private fun decodePage(body: String): MusicPage? = runCatching { musicJson.decodeFromString<MusicPage>(body) }.getOrNull()
}

internal fun matchesMusicFacets(actual: List<MusicFacet>, wanted: List<MusicFacet>): Boolean = wanted.all { filter ->
    actual.any { it.kind == filter.kind && it.evidence.scope == filter.evidence.scope && it.evidence.value == filter.evidence.value }
}
internal fun searchCacheKey(query: String, filters: MusicFilters, cursor: MusicCursor?) = "search:" +
    musicJson.encodeToString(listOf(normalizedMusicQuery(query).lowercase(java.util.Locale.ROOT), filters.stableScope(), cursor?.token.orEmpty()))
internal fun <T> fairInterleave(lists: List<List<T>>): List<T> = buildList {
    repeat(lists.maxOfOrNull { it.size } ?: 0) { rank -> lists.forEach { it.getOrNull(rank)?.let(::add) } }
}
/** Evidence can group variants, never replace their keys/rights. Fuzzy display names alone cannot match. */
internal fun strongRecordingMatch(a: MusicTrack, b: MusicTrack): Boolean {
    val mbidPattern = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    fun mbid(value: String?) = value?.takeIf { it.matches(mbidPattern) }?.lowercase(java.util.Locale.ROOT)
    fun isrcs(track: MusicTrack) = track.externalIds.isrcs.map { it.uppercase(java.util.Locale.ROOT) }
        .filter { it.matches(Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")) }.toSet()
    val sameMbid = mbid(a.externalIds.recordingMbid)?.let { it == mbid(b.externalIds.recordingMbid) } == true
    val sameIsrc = isrcs(a).intersect(isrcs(b)).isNotEmpty()
    if (!sameMbid && !sameIsrc) return false
    if (a.recordingVersion != b.recordingVersion) return false
    val aDurationMs = a.durationMs
    val bDurationMs = b.durationMs
    if (aDurationMs == null || bDurationMs == null || aDurationMs < 0 || bDurationMs < 0 || kotlin.math.abs(aDurationMs - bDurationMs) > 2000) return false
    val aCredits = (a.credits.mapNotNull { it.key?.takeIf { key -> key.source == MusicSource.MUSICBRAINZ }?.id } + a.externalIds.artistMbids).mapNotNull(::mbid).toSet()
    val bCredits = (b.credits.mapNotNull { it.key?.takeIf { key -> key.source == MusicSource.MUSICBRAINZ }?.id } + b.externalIds.artistMbids).mapNotNull(::mbid).toSet()
    return aCredits.isNotEmpty() && aCredits.intersect(bCredits).isNotEmpty()
}
