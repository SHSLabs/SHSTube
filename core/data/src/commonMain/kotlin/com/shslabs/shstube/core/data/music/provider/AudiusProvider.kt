package com.shslabs.shstube.core.data.music.provider

import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.model.*
import kotlinx.serialization.json.JsonArray

internal object AudiusMapper {
    fun track(dto: kotlinx.serialization.json.JsonObject, now: Long): MusicTrack? {
        val id = dto.text("id") ?: return null
        val title = dto.text("title") ?: return null
        val user = dto["user"].obj()
        val permalink = publicUrl(dto.text("permalink")?.let { if (it.startsWith('/')) "https://audius.co$it" else it }) ?: return null
        val restricted = listOf("is_delete", "is_deleted", "is_unlisted", "is_private", "is_stream_gated").any { dto[it] != null && dto.flag(it) != false } ||
            dto["is_available"] != null && dto.flag("is_available") != true || dto["is_streamable"] != null && dto.flag("is_streamable") == null
        val facets = buildList {
            dto.text("genre")?.let { add(MusicFacet(MusicFacetKind.GENRE, fact(MusicSource.AUDIUS, id, "genre", it, MusicScope.TRACK, MusicConfidence.STRUCTURED).copy(value = genreValue(it)))) }
            dto.text("tags")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach {
                add(MusicFacet(MusicFacetKind.GENRE, fact(MusicSource.AUDIUS, id, "tags", it, MusicScope.TRACK, MusicConfidence.TAG).copy(value = genreValue(it))))
            }
            user?.text("location")?.let { add(MusicFacet(MusicFacetKind.CREATOR_LOCATION, fact(MusicSource.AUDIUS, user.text("id") ?: id, "user.location", it, MusicScope.CREATOR_LOCATION))) }
            dto.text("release_date")?.let { raw -> yearValue(raw)?.let { year ->
                add(MusicFacet(MusicFacetKind.YEAR, fact(MusicSource.AUDIUS, id, "release_date", raw, MusicScope.RELEASE_DATE).copy(value = year)))
            } }
            dto.text("created_at")?.let { raw -> yearValue(raw)?.let { year ->
                add(MusicFacet(MusicFacetKind.YEAR, fact(MusicSource.AUDIUS, id, "created_at", raw, MusicScope.UPLOAD_DATE).copy(value = year)))
            } }
        }
        val art = dto["artwork"].obj()?.let { artwork ->
            publicUrl(artwork.text("480x480"))?.let { it to 480 }
                ?: publicUrl(artwork.text("150x150"))?.let { it to 150 }
        }
        return MusicTrack(MusicKey(MusicSource.AUDIUS, id), title,
            credits = user?.text("name")?.let { listOf(MusicCredit(it, user.text("id")?.let { uid -> MusicKey(MusicSource.AUDIUS, uid) }, "uploader")) }.orEmpty(),
            durationMs = durationMs(dto.text("duration")), artwork = art?.let { listOf(MusicArtwork(it.first, permalink, MusicSource.AUDIUS, it.second)) }.orEmpty(),
            sourcePage = permalink, playable = if (restricted) MusicPlayable.RESTRICTED else if (dto.flag("is_streamable") == true) MusicPlayable.AVAILABLE else MusicPlayable.UNKNOWN,
            facets = facets, rights = listOf(MusicRightsEvidence(MusicSource.AUDIUS, id, MusicScope.TRACK, permalink, observedAt = now)),
            access = MusicAccess(public = !restricted, streamable = dto.flag("is_streamable"), downloadable = null, restricted = restricted), refreshedAt = now)
    }
}

class AudiusProvider(private val hosts: AudiusDiscoveryHosts, private val clock: MusicClock = systemMusicClock) : MusicProvider {
    override val source = MusicSource.AUDIUS
    override val capabilities = setOf(MusicCapability.SEARCH, MusicCapability.HOME, MusicCapability.TRENDING, MusicCapability.TRACK, MusicCapability.STREAMS)
    override suspend fun search(query: String, filters: MusicFilters, cursor: MusicCursor?): MusicResult<MusicPage> = musicResult {
        require(query.isNotBlank())
        val offset = offset(cursor)
        page(hosts.get("/tracks/search", mapOf("query" to query, "limit" to "30", "offset" to "$offset")).requireSuccess().body, offset, filters.facets.isNotEmpty())
    }
    override suspend fun trending(context: MusicContext, cursor: MusicCursor?) = musicResult {
        val offset = offset(cursor)
        page(hosts.get("/tracks/trending", mapOf("limit" to "30", "offset" to "$offset")).requireSuccess().body, offset, false)
    }
    override suspend fun homeSections(context: MusicContext): MusicResult<List<MusicSection>> = when (val result = trending(context)) {
        is MusicResult.Success -> MusicResult.Success(listOf(MusicSection("audius-trending", "Trending on Audius", result.value)))
        is MusicResult.Failure -> result
    }
    override suspend fun track(id: MusicKey): MusicResult<MusicTrack> = musicResult { fetch(id) }
    private suspend fun fetch(id: MusicKey): MusicTrack {
        require(id.source == source && id.file == null)
        val data = parseObject(hosts.get("/tracks/${segment(id.id)}").requireSuccess().body)["data"].obj()
        return data?.let { AudiusMapper.track(it, clock.nowMs()) }?.also { require(it.key == id) }
            ?: throw IllegalArgumentException("Missing Audius track")
    }
    override suspend fun resolveStreams(trackId: MusicKey): MusicResult<List<MusicStream>> = musicResult {
        val track = fetch(trackId)
        if (track.access.restricted) throw MusicHttpException(MusicHttpResponse(403, ""))
        if (track.access.streamable != true) throw MusicHttpException(MusicHttpResponse(404, ""))
        // The logical provider route is resolved against a current healthy host. Do not fetch/buffer audio as metadata.
        val route = hosts.streamRoute("/tracks/${segment(trackId.id)}/stream")
        listOf(MusicStream(trackId, trackId.id, route, expiresAt = clock.nowMs() + 60_000, durationMs = track.durationMs))
    }
    override suspend fun downloadAvailability(trackId: MusicKey): MusicDownloadAvailability = when (val result = track(trackId)) {
        is MusicResult.Failure -> if (result.error.kind == MusicErrorKind.RESTRICTED) MusicDownloadAvailability.Restricted(result.error.message) else MusicDownloadAvailability.Unavailable(result.error.message)
        is MusicResult.Success -> if (result.value.access.restricted) MusicDownloadAvailability.Restricted("This Audius track restricts access") else MusicDownloadAvailability.StreamOnly("Audius streaming does not grant offline download permission")
    }
    private fun offset(cursor: MusicCursor?): Int {
        require(cursor == null || cursor.source == source)
        return cursor?.token?.toIntOrNull()?.also { require(it in 0..Int.MAX_VALUE - 30) } ?: if (cursor == null) 0 else throw IllegalArgumentException("Invalid Audius cursor")
    }
    private fun page(body: String, offset: Int, local: Boolean): MusicPage {
        val array = parseObject(body)["data"] as? JsonArray ?: throw IllegalArgumentException("Missing Audius data")
        return MusicPage(source, tracks = array.mapNotNull { it.obj()?.let { dto -> AudiusMapper.track(dto, clock.nowMs()) } },
            next = if (array.size == 30) MusicCursor(source, "${offset + 30}") else null, loadedResultsOnly = local)
    }
}
internal fun segment(value: String): String {
    require(value.isNotBlank() && value !in setOf(".", "..") && value.none { it.isISOControl() })
    return java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
