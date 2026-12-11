package com.shslabs.shstube.core.data.music.provider

import com.shslabs.shstube.core.common.RequestCache
import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.model.*

class CoverArtClient(private val http: MusicHttpTransport, private val scheduler: ProviderRequestScheduler) : MusicArtworkEnricher {
    private val cache = RequestCache<String, MusicResult<List<MusicArtwork>>>(64)
    override suspend fun releaseArtwork(releaseMbid: String): MusicResult<List<MusicArtwork>> {
        val id = try { validatedMbid(releaseMbid) } catch (_: IllegalArgumentException) {
            return MusicResult.Failure(MusicError(MusicErrorKind.MALFORMED, "An exact release MBID is required for artwork"))
        }
        return cache.get(id, ttlMillis = { result -> if (result is MusicResult.Success) 12 * 3_600_000 else 0 }) {
            musicResult {
                val response = scheduler.execute(MusicSource.COVER_ART_ARCHIVE) { http.get("https://coverartarchive.org/release/$id") }
                if (response.code == 404) emptyList() else {
                    val root = parseObject(response.requireSuccess().body)
                    root.objects("images").filter { it.flag("front") == true }.mapNotNull { image ->
                        val thumbs = image["thumbnails"].obj()
                        val url = publicUrl(thumbs?.text("250")) ?: publicUrl(thumbs?.text("small")) ?: return@mapNotNull null
                        MusicArtwork(url, "https://coverartarchive.org/release/$id", MusicSource.COVER_ART_ARCHIVE, 250,
                            front = image.flag("front"), approved = image.flag("approved"))
                    }
                }
            }
        }
    }
}
