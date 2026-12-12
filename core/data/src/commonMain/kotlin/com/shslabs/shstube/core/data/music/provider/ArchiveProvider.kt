package com.shslabs.shstube.core.data.music.provider

import com.shslabs.shstube.core.common.RequestCache
import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.model.*
import okhttp3.HttpUrl.Companion.toHttpUrl

class ArchiveProvider(
    private val http: MusicHttpTransport, private val scheduler: ProviderRequestScheduler,
    private val rights: MusicRightsPolicy, private val clock: MusicClock = systemMusicClock,
) : MusicProvider {
    override val source = MusicSource.ARCHIVE
    override val capabilities = setOf(MusicCapability.SEARCH, MusicCapability.HOME, MusicCapability.ALBUM, MusicCapability.TRACK, MusicCapability.STREAMS, MusicCapability.DOWNLOADS)
    private val metadata = RequestCache<String, ArchiveItem>(4)
    override suspend fun search(query: String, filters: MusicFilters, cursor: MusicCursor?): MusicResult<MusicPage> = musicResult {
        require(cursor == null || cursor.source == source)
        val page = cursor?.token?.toIntOrNull() ?: if (cursor == null) 1 else throw IllegalArgumentException("Invalid Archive cursor")
        require(page in 1 until Int.MAX_VALUE)
        require(filters.collections.all { it in archiveCollections }) { "Unsupported Archive collection" }
        val collections = filters.collections
        require(collections.isNotEmpty()) { "Unsupported Archive collection" }
        val q = buildArchiveQuery(query, collections)
        val url = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder().addQueryParameter("q", q)
            .addQueryParameter("output", "json").addQueryParameter("rows", "30").addQueryParameter("page", "$page")
            .apply { listOf("identifier", "title", "creator", "collection", "subject", "language", "date", "year", "licenseurl").forEach { addQueryParameter("fl[]", it) } }.build()
        val response = parseObject(scheduler.execute(source) { http.get(url.toString()) }.requireSuccess().body)["response"].obj()
            ?: throw IllegalArgumentException("Missing Archive response")
        val albums = response.objects("docs").mapNotNull { dto ->
            val id = dto.text("identifier") ?: return@mapNotNull null
            if (dto["title"].strings().isEmpty()) return@mapNotNull null
            ArchiveMapper.searchAlbum(id, dto, rights, clock.nowMs())
        }
        val count = response.text("numFound")?.toLongOrNull() ?: 0
        MusicPage(source, albums = albums, next = if (page.toLong() * 30 < count) MusicCursor(source, "${page + 1}") else null,
            loadedResultsOnly = filters.facets.isNotEmpty())
    }
    override suspend fun homeSections(context: MusicContext): MusicResult<List<MusicSection>> = when (val result = search("", MusicFilters(collections = context.collections), null)) {
        is MusicResult.Success -> MusicResult.Success(listOf(MusicSection("archive-collections", "Internet Archive collections", result.value)))
        is MusicResult.Failure -> result
    }
    private suspend fun item(id: String): ArchiveItem = metadata.get(id, ttlMillis = { 10 * 60_000 }) { fetchItem(id) }
    private suspend fun fetchItem(id: String, refresh: Boolean = false): ArchiveItem {
        val response = scheduler.execute(source) { http.get("https://archive.org/metadata/${segment(id)}", if (refresh) mapOf("Cache-Control" to "no-cache") else emptyMap()) }.requireSuccess()
        return ArchiveMapper.item(id, parseObject(response.body), rights, clock.nowMs())
    }
    override suspend fun album(id: MusicKey): MusicResult<MusicAlbum> = musicResult { require(id.source == source && id.file == null); item(id.id).album }
    override suspend fun track(id: MusicKey): MusicResult<MusicTrack> = musicResult {
        require(id.source == source && id.file != null)
        exactTrack(id, item(id.id))
    }
    override suspend fun refreshTrack(id: MusicKey): MusicResult<MusicTrack> = musicResult {
        require(id.source == source && id.file != null)
        exactTrack(id, metadata.get(id.id, forceRefresh = true, ttlMillis = { 10 * 60_000 }) { fetchItem(id.id, refresh = true) })
    }
    private fun exactTrack(id: MusicKey, item: ArchiveItem): MusicTrack {
        require(id.source == source && id.file != null)
        item.tracks.firstOrNull { it.key == id }?.let { return it }
        val file = item.files.firstOrNull { it.name == id.file } ?: throw MusicHttpException(MusicHttpResponse(404, ""))
        // A previously saved alternative remains that exact file, even if current preference changed.
        val template = item.tracks.firstOrNull { t -> t.key.file == file.original || item.files.firstOrNull { it.name == t.key.file }?.original == file.name ||
            file.original != null && item.files.firstOrNull { it.name == t.key.file }?.original == file.original }
            ?: throw MusicHttpException(MusicHttpResponse(404, ""))
        return template.copy(key = id, title = file.title ?: item.album.title, durationMs = file.duration, sourcePage = archiveFileUrl(id.id, file.name),
            access = item.access.copy(downloadable = item.access.downloadable == true && file.downloadAllowed))
    }
    override suspend fun resolveStreams(trackId: MusicKey): MusicResult<List<MusicStream>> = musicResult {
        require(trackId.source == source && trackId.file != null)
        val item = fetchItem(trackId.id, refresh = true)
        val track = exactTrack(trackId, item)
        musicPlaybackUnavailable(track)?.let { throw java.io.IOException(it) }
        if (track.access.restricted) throw MusicHttpException(MusicHttpResponse(403, ""))
        val file = item.files.singleOrNull { it.name == trackId.file } ?: throw MusicHttpException(MusicHttpResponse(404, ""))
        // An alternate is only a same-recording fallback; B3 must not resume bytes against another representation.
        buildList {
            add(ArchiveMapper.resource(track, file))
            ArchiveMapper.alternate(item, file.name)?.let { add(ArchiveMapper.resource(track, it)) }
        }
    }
    override suspend fun downloadAvailability(trackId: MusicKey): MusicDownloadAvailability {
        // Force current access/rights at each download request; never trust the browse cache for permission.
        return when (val result = musicResult {
            require(trackId.source == source && trackId.file != null)
            val item = fetchItem(trackId.id, refresh = true)
            val track = exactTrack(trackId, item)
            val file = item.files.firstOrNull { it.name == trackId.file }
            rights.download(track, file?.let { ArchiveMapper.resource(track, it) })
        }) {
            is MusicResult.Failure -> if (result.error.kind == MusicErrorKind.RESTRICTED) MusicDownloadAvailability.Restricted(result.error.message) else MusicDownloadAvailability.Unavailable(result.error.message)
            is MusicResult.Success -> result.value
        }
    }
}

internal fun buildArchiveQuery(query: String, collections: Set<String>): String {
    require(collections.isNotEmpty() && collections.all { it in archiveCollections })
    fun quote(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    return "mediatype:audio AND (" + collections.sorted().joinToString(" OR ") { "collection:${quote(it)}" } + ")" +
        query.trim().takeIf { it.isNotEmpty() }?.let { " AND (title:${quote(it)} OR creator:${quote(it)} OR subject:${quote(it)})" }.orEmpty()
}
