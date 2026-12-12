package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.common.RequestCache
import com.shslabs.shstube.core.database.MusicCatalogCacheEntity
import com.shslabs.shstube.core.database.MusicDao
import com.shslabs.shstube.core.model.*
import kotlinx.serialization.encodeToString

// Entry counts alone can retain hundreds of megabytes of provider JSON on low-memory devices.
internal const val MUSIC_MEMORY_PAYLOAD_LIMIT = 128 * 1024

internal data class MusicCachedPayload(val body: String, val fetchedAt: Long, val stale: Boolean, val etag: String? = null, val lastModified: String? = null)
internal interface MusicCacheStore {
    suspend fun read(source: MusicSource, key: String): MusicCatalogCacheEntity?
    suspend fun write(row: MusicCatalogCacheEntity)
    suspend fun remove(source: MusicSource, key: String)
}
internal class RoomMusicCacheStore(private val dao: MusicDao) : MusicCacheStore {
    override suspend fun read(source: MusicSource, key: String) = dao.cached(source.name, key)
    override suspend fun write(row: MusicCatalogCacheEntity) = dao.cache(row)
    override suspend fun remove(source: MusicSource, key: String) = dao.deleteCache(source.name, key)
}

/** Bounded single-flight memory cache plus evictable Room metadata. Never stores stream resolutions. */
internal class MusicCatalogCache(private val store: MusicCacheStore, private val clock: MusicClock = systemMusicClock) {
    private val memory = RequestCache<String, MusicResult<MusicCachedPayload>>(64)
    suspend fun get(
        source: MusicSource, key: String, ttlMs: Long, refresh: Boolean = false,
        load: suspend (etag: String?, lastModified: String?) -> MusicResult<MusicCachedPayload>,
    ): MusicResult<MusicCachedPayload> {
        require(ttlMs >= 0)
        suspend fun read(force: Boolean) = memory.get("${source.name}:$key", forceRefresh = force,
            ttlMillis = { result ->
                if (result is MusicResult.Success && !result.value.stale && result.value.body.length <= MUSIC_MEMORY_PAYLOAD_LIMIT)
                    (musicDeadline(result.value.fetchedAt, ttlMs) - clock.nowMs()).coerceAtLeast(0) else 0
            }) {
            val old = store.read(source, key)?.takeIf { it.schemaVersion == 1 }
            if (!force && old != null && old.expiresAt > clock.nowMs()) return@get MusicResult.Success(old.asCached(false))
            when (val result = load(old?.etag, old?.lastModified)) {
                is MusicResult.Success -> {
                    val value = result.value
                    if (!value.stale && value.body.length <= MUSIC_MEMORY_PAYLOAD_LIMIT) store.write(MusicCatalogCacheEntity(source.name, key, value.body, 1,
                        value.fetchedAt, musicDeadline(value.fetchedAt, ttlMs), value.etag, value.lastModified))
                    else if (!value.stale) store.remove(source, key)
                    result
                }
                is MusicResult.Failure -> {
                    if (result.error.kind in setOf(MusicErrorKind.RESTRICTED, MusicErrorKind.NOT_FOUND)) store.remove(source, key)
                    if (old != null && result.error.kind in staleMusicErrors)
                        MusicResult.Success(old.asCached(true), stale = true, fetchedAt = old.fetchedAt)
                    else result
                }
            }
        }
        val result = read(refresh)
        // RequestCache uses a monotonic real clock; also honor an injected/advanced policy clock.
        return if (!refresh && result is MusicResult.Success && !result.value.stale &&
            musicDeadline(result.value.fetchedAt, ttlMs) <= clock.nowMs()) read(true) else result
    }
    suspend fun peek(source: MusicSource, key: String): MusicCachedPayload? = store.read(source, key)?.takeIf { it.schemaVersion == 1 }?.asCached(true)
    private fun MusicCatalogCacheEntity.asCached(stale: Boolean) = MusicCachedPayload(payload, fetchedAt, stale, etag, lastModified)
}

internal val staleMusicErrors = setOf(MusicErrorKind.OFFLINE, MusicErrorKind.TEMPORARY, MusicErrorKind.RATE_LIMITED)

/** HTTP validators/negative entries. Stale rights metadata is never supplied to a forced download check. */
internal class CachedMusicHttpTransport(
    private val http: MusicHttpTransport, private val store: MusicCacheStore, private val clock: MusicClock = systemMusicClock,
) : MusicHttpTransport {
    private val memory = RequestCache<String, MusicHttpResponse>(96)
    override suspend fun get(url: String, headers: Map<String, String>): MusicHttpResponse {
        val parsed = safeMusicUrl(url) ?: throw IllegalArgumentException("Unsafe music URL")
        val source = when (parsed.host) {
            "musicbrainz.org" -> MusicSource.MUSICBRAINZ
            "coverartarchive.org" -> MusicSource.COVER_ART_ARCHIVE
            "archive.org" -> if (parsed.encodedPath.startsWith("/metadata/")) MusicSource.ARCHIVE else return http.get(url, headers)
            else -> return http.get(url, headers)
        }
        val force = headers.entries.any { it.key.equals("Cache-Control", true) && it.value == "no-cache" }
        // Room owns TTL here. RequestCache coalesces concurrent loads without a second, inconsistent TTL.
        return memory.get(url, forceRefresh = force, ttlMillis = { 0 }) {
            val old = store.read(source, url)?.takeIf { it.schemaVersion == 1 }
            val stored = old?.let { runCatching { musicJson.decodeFromString<StoredHttp>(it.payload).response() }.getOrNull() }
            if (!force && stored != null && old != null && old.expiresAt > clock.nowMs()) return@get stored
            val conditional = headers.toMutableMap().apply {
                if (!force && stored != null) {
                    old?.etag?.let { put("If-None-Match", it) }
                    old?.lastModified?.let { put("If-Modified-Since", it) }
                }
            }
            val response = http.get(url, conditional)
            val fresh = if (response.code == 304 && stored != null) stored else response
            if (fresh.code in 200..299 || fresh.code == 404) {
                val ttl = when {
                    source == MusicSource.MUSICBRAINZ && (fresh.code == 404 || emptyMusicBrainzSearch(fresh.body)) -> 5 * 60_000L
                    source == MusicSource.ARCHIVE -> 10 * 60_000L
                    else -> 12 * 3_600_000L
                }
                if (fresh.body.length <= MUSIC_MEMORY_PAYLOAD_LIMIT) store.write(MusicCatalogCacheEntity(source.name, url, musicJson.encodeToString(StoredHttp(fresh.code, fresh.body)), 1,
                    clock.nowMs(), musicDeadline(clock.nowMs(), ttl), response.header("ETag") ?: old?.etag?.takeIf { response.code == 304 },
                    response.header("Last-Modified") ?: old?.lastModified?.takeIf { response.code == 304 }))
                else store.remove(source, url)
            } else if (fresh.code in setOf(401, 403, 410, 451)) store.remove(source, url)
            fresh
        }
    }
    @kotlinx.serialization.Serializable private data class StoredHttp(val code: Int, val body: String) {
        fun response() = MusicHttpResponse(code, body)
    }
}

internal fun emptyMusicBrainzSearch(body: String): Boolean = runCatching {
    com.shslabs.shstube.core.data.music.provider.parseObject(body)["count"]?.toString()?.trim('"') == "0"
}.getOrDefault(false)
