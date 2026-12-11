package com.shslabs.shstube.core.data.music.provider

import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.model.MusicSource
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray

/** Only official bootstrap supplies alternate hosts. A failed host is quarantined for the pool TTL. */
class AudiusDiscoveryHosts(
    private val http: MusicHttpTransport, private val scheduler: ProviderRequestScheduler,
    private val clock: MusicClock = systemMusicClock,
) {
    private val mutex = Mutex()
    private var expiresAt = 0L
    private var hosts = listOf(DEFAULT)
    private val failed: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
    suspend fun get(path: String, query: Map<String, String> = emptyMap()): MusicHttpResponse {
        require(path.startsWith('/') && !path.startsWith("//"))
        val pool = pool()
        var index = 0
        return scheduler.execute(MusicSource.AUDIUS) {
            if (index >= pool.size) throw IOException("Audius discovery host budget exhausted")
            val host = pool[index]
            val url = requireNotNull(safeMusicUrl(host)).newBuilder().encodedPath("/v1$path").apply {
                query.forEach { (k, v) -> addQueryParameter(k, v) }
                addQueryParameter("app_name", "SHSTube")
            }.build().toString()
            try {
                val response = http.get(url)
                if (response.code in 500..599) { markFailed(host); index++ }
                // Never rotate on 429, 401/403/451, 404, or any other nonretryable response.
                response
            } catch (e: IOException) { markFailed(host); index++; throw e }
        }
    }
    suspend fun streamRoute(path: String): String {
        require(path.startsWith("/tracks/") && path.endsWith("/stream"))
        return requireNotNull(safeMusicUrl(pool().first())).newBuilder().encodedPath("/v1$path")
            .addQueryParameter("app_name", "SHSTube").build().toString()
    }
    private fun markFailed(host: String) { failed += host }
    private suspend fun pool(): List<String> = mutex.withLock {
        if (clock.nowMs() >= expiresAt) {
            val response = try {
                scheduler.execute(MusicSource.AUDIUS, 1) { http.get("https://api.audius.co/?app_name=SHSTube") }
            } catch (_: IOException) { MusicHttpResponse(503, "") }
            // A throttle/denial applies to the provider, including bootstrap. Do not fall back around it.
            if (response.code == 429 || response.code in setOf(401, 403, 451)) throw MusicHttpException(response)
            val discovered = if (response.code in 200..299) {
                val data = runCatching { parseObject(response.body)["data"] as? JsonArray }.getOrNull()
                data?.strings().orEmpty().mapNotNull { candidate ->
                    safeMusicUrl(candidate)?.takeIf { it.isHttps && it.encodedPath in setOf("/", "/v1", "/v1/") && it.query == null && it.fragment == null }
                        ?.newBuilder()?.encodedPath("/")?.build()?.toString()?.trimEnd('/')
                }.distinct().take(8)
            } else emptyList()
            hosts = (discovered + DEFAULT).distinct()
            failed.clear()
            expiresAt = clock.nowMs() + 5 * 60_000
        }
        hosts.filterNot { it in failed }.take(3).ifEmpty { throw IOException("No healthy Audius discovery host") }
    }
    companion object { private const val DEFAULT = "https://discoveryprovider.audius.co" }
}
