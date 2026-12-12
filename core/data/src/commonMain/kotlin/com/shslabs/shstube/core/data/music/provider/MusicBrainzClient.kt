package com.shslabs.shstube.core.data.music.provider

import com.shslabs.shstube.core.common.RequestCache
import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.model.*
import okhttp3.HttpUrl.Companion.toHttpUrl

class MusicBrainzClient(
    private val http: MusicHttpTransport, private val scheduler: ProviderRequestScheduler,
    private val clock: MusicClock = systemMusicClock,
) : MusicMetadataEnricher {
    private data class Cached(val result: MusicResult<String>, val expiresAt: Long, val ttl: Long)
    private val cache = RequestCache<String, Cached>(96)
    private suspend fun request(path: String, query: Map<String, String> = emptyMap()): MusicResult<String> {
        val url = "https://musicbrainz.org/ws/2/".toHttpUrl().newBuilder().addPathSegments(path).addQueryParameter("fmt", "json").apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build().toString()
        suspend fun load(force: Boolean) = cache.get(url, forceRefresh = force, ttlMillis = {
            if ((it.result as? MusicResult.Success)?.value?.length?.let { size -> size > MUSIC_MEMORY_PAYLOAD_LIMIT } == true) 0
            else (it.expiresAt - clock.nowMs()).coerceAtLeast(0)
        }) {
            val result = musicResult {
                val body = scheduler.execute(MusicSource.MUSICBRAINZ) {
                    http.get(url, mapOf("User-Agent" to USER_AGENT, "Accept" to "application/json"))
                }.requireSuccess().body
                parseObject(body)
                body
            }
            val ttl = when (result) {
                is MusicResult.Success -> if (emptyMusicBrainzSearch(result.value)) 5 * 60_000L else 86_400_000L
                is MusicResult.Failure -> if (result.error.kind in setOf(MusicErrorKind.NOT_FOUND, MusicErrorKind.NO_RESULTS)) 5 * 60_000L else 0L
            }
            Cached(result, musicDeadline(clock.nowMs(), ttl), ttl)
        }
        val first = load(false)
        return if (first.ttl > 0 && first.expiresAt <= clock.nowMs()) load(true).result else first.result
    }
    override suspend fun recording(mbid: String): MusicResult<MusicTrack> = mapped {
        val id = validatedMbid(mbid)
        mapBody(request("recording/$id", mapOf("inc" to "artists+isrcs+tags"))) {
            requireNotNull(MusicBrainzMapper.recording(parseObject(it))).also { track -> require(track.key.id == id) }
        }
    }
    override suspend fun artist(mbid: String): MusicResult<MusicArtist> = mapped {
        val id = validatedMbid(mbid)
        mapBody(request("artist/$id", mapOf("inc" to "aliases+tags"))) {
            requireNotNull(MusicBrainzMapper.artist(parseObject(it))).also { artist -> require(artist.key.id == id) }
        }
    }
    override suspend fun release(mbid: String): MusicResult<MusicAlbum> = mapped {
        val id = validatedMbid(mbid)
        mapBody(request("release/$id", mapOf("inc" to "artists+recordings+release-groups"))) {
            requireNotNull(MusicBrainzMapper.release(parseObject(it))).also { release -> require(release.key.id == id) }
        }
    }
    override suspend fun search(entity: MusicMetadataEntity, query: String, offset: Int): MusicResult<MusicPage> = mapped {
        require(offset >= 0 && offset <= Int.MAX_VALUE - 25 && query.isNotBlank())
        mapBody(request(entity.path, mapOf("query" to query, "offset" to "$offset", "limit" to "25"))) { body ->
            val root = parseObject(body)
            val rows = root.objects(when (entity) { MusicMetadataEntity.RECORDING -> "recordings"; MusicMetadataEntity.ARTIST -> "artists"; MusicMetadataEntity.RELEASE -> "releases"; MusicMetadataEntity.RELEASE_GROUP -> "release-groups" })
            MusicPage(MusicSource.MUSICBRAINZ,
                tracks = if (entity == MusicMetadataEntity.RECORDING) rows.mapNotNull(MusicBrainzMapper::recording) else emptyList(),
                albums = if (entity in setOf(MusicMetadataEntity.RELEASE, MusicMetadataEntity.RELEASE_GROUP)) rows.mapNotNull { MusicBrainzMapper.release(it, entity == MusicMetadataEntity.RELEASE_GROUP) } else emptyList(),
                artists = if (entity == MusicMetadataEntity.ARTIST) rows.mapNotNull(MusicBrainzMapper::artist) else emptyList(),
                next = if ((root.text("count")?.toLongOrNull() ?: 0) > offset.toLong() + 25) MusicCursor(MusicSource.MUSICBRAINZ, "${offset + 25}") else null)
        }
    }
    private suspend fun <T> mapped(block: suspend () -> MusicResult<T>): MusicResult<T> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            when (val result = musicResult(block)) {
                is MusicResult.Failure -> result
                is MusicResult.Success -> result.value
            }
        }
    private suspend fun <T> mapBody(result: MusicResult<String>, map: (String) -> T): MusicResult<T> = when (result) {
        is MusicResult.Failure -> result
        is MusicResult.Success -> musicResult { map(result.value) }
    }
    companion object { const val USER_AGENT = "SHSTube-MusicLibrary/1.0" }
}
