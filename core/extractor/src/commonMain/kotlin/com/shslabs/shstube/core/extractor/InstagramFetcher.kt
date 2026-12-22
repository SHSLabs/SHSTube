package com.shslabs.shstube.core.extractor

import com.shslabs.shstube.core.common.QtLog
import com.shslabs.shstube.core.common.RequestCache
import com.shslabs.shstube.core.model.FormatKind
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Supplies cookies for the requested origin, never a copied Instagram login cookie for a CDN. */
interface InstagramSession {
    fun headersFor(url: String): Map<String, String>
}

internal expect fun instagramSession(scope: org.koin.core.scope.Scope): InstagramSession

/** The existing reader's bounded HTTP entry point, shared by the sheet and browser. */
class InstagramFetcher(
    client: OkHttpClient,
    private val session: InstagramSession,
    private val fallback: UniversalExtractor? = null,
) {
    private val http = client.newBuilder().callTimeout(8, TimeUnit.SECONDS).followRedirects(false).build()
    private val probes = http.newBuilder().callTimeout(3, TimeUnit.SECONDS).build()
    private val probeSlots = Semaphore(3)
    private data class Key(val api: String, val headers: Map<String, String>, val videoOnly: Boolean)
    private val reads = RequestCache<Key, InstagramPost?>(20)

    suspend fun read(url: String, refresh: Boolean = false): InstagramPost? {
        val api = InstagramReader.requestApiUrl(url) ?: return null
        val key = Key(api, session.headersFor(api).toMap(), InstagramReader.isVideoPermalink(url))
        return reads.get(key, forceRefresh = refresh, ttlMillis = { if (it == null) 5_000 else 120_000 }) {
            withContext(Dispatchers.IO) {
                val started = System.currentTimeMillis()
                val csrf = key.headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value
                    ?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("csrftoken=") }?.substringAfter('=')
                val apiHeaders = key.headers + InstagramReader.API_HEADERS +
                    (csrf?.let { mapOf("X-CSRFToken" to it) } ?: emptyMap()) + mapOf(
                        "Accept" to "application/json", "Referer" to url, "Origin" to "https://www.instagram.com",
                    )
                fun matchesPermalink(post: InstagramPost) = !key.videoOnly || post.items.any { it.isVideo }
                suspend fun apiPost() = get(api, apiHeaders)?.let { InstagramReader.parseApi(it, InstagramReader.storyId(url)) }
                    ?.takeIf(::matchesPermalink)
                suspend fun publicPost() = InstagramReader.postPageUrl(url)?.let { page ->
                    get(page, session.headersFor(page) + ("Accept" to "text/html"))?.let { InstagramReader.parsePostPage(url, it) }
                }
                val signedIn = key.headers.any { (k, v) -> k.equals("Cookie", true) && "sessionid=" in v }
                val post = (if (signedIn) apiPost() ?: publicPost() else publicPost() ?: apiPost())
                    ?: InstagramReader.requestEmbedUrl(url)?.let { embed ->
                        get(embed, session.headersFor(embed) + mapOf("Referer" to url, "Accept" to "text/html"))
                            ?.let(InstagramReader::parseEmbed)?.takeIf(::matchesPermalink)
                    }
                QtLog.i("InstagramTiming", "reader ${if (post == null) "miss" else "success"} in ${System.currentTimeMillis() - started} ms")
                post?.let { checkEmbedAudio(it, url) }
            }
        }
    }

    /** Check the MP4 track table before offering audio extraction. Never reject the video
     * because a host doesn't accept ranges or places its movie index at the end. */
    suspend fun checkEmbedAudio(post: InstagramPost, page: String): InstagramPost = withContext(Dispatchers.IO) {
        post.copy(items = post.items.map { item -> async {
            item.copy(variants = item.variants.map inspect@{ variant ->
                if (!variant.checkAudio || variant.audioUrl != null) return@inspect variant
                val audio = probeSlots.withPermit { audioTrack(variant.url, page) }
                variant.copy(hasAudio = audio ?: variant.hasAudio, checkAudio = false)
            })
        } }.awaitAll())
    }

    private fun audioTrack(url: String, page: String): Boolean? {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return null
        if (!host.endsWith(".cdninstagram.com") && !host.endsWith(".fbcdn.net")) return null
        val limit = 96L * 1024
        return try {
            val request = Request.Builder().url(url).apply {
                mediaHeaders(url, page).forEach { (name, value) -> header(name, value) }
                header("Range", "bytes=0-${limit - 1}")
            }.build()
            probes.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val source = response.body.source()
                source.request(limit)
                mp4HasAudio(source.readByteArray(minOf(source.buffer.size, limit)))
            }
        } catch (_: java.io.IOException) { null }
        catch (_: IllegalArgumentException) { null }
    }

    /** The site engine is a fallback for API/schema misses, never generic poster-image discovery. */
    suspend fun readVideoFallback(url: String): ExtractedPage? {
        if (!InstagramReader.isSupportedUrl(url)) return null
        val page = fallback?.extract(url, session.headersFor(url) + ("Referer" to url)) ?: return null
        if (page.options.none { it.kind == FormatKind.VIDEO || it.kind == FormatKind.IMAGE }) return null
        if (InstagramReader.isVideoPermalink(url) && page.options.none { it.kind == FormatKind.VIDEO }) return null
        // An origin's login cookie must never be copied to a CDN URL by the site engine's headers.
        val sharedHeaders = page.headers.filterKeys { !it.equals("Cookie", ignoreCase = true) }
        return page.copy(headers = sharedHeaders, options = page.options.map { option ->
            option.copy(headers = sharedHeaders + option.headers.filterKeys { !it.equals("Cookie", ignoreCase = true) } +
                mediaHeaders(listOfNotNull(option.url, option.audioUrl), url))
        })
    }

    /** Called separately for every media origin, including carousel images and separate audio. */
    fun mediaHeaders(url: String, pageUrl: String): Map<String, String> = mediaHeaders(listOf(url), pageUrl)

    /** A shared request header map may contain cookies only when every participating URL accepts the same ones. */
    fun mediaHeaders(urls: List<String>, pageUrl: String): Map<String, String> {
        val scoped = urls.map(session::headersFor)
        val first = scoped.firstOrNull().orEmpty()
        return first.filter { (key, value) -> !key.equals("Cookie", ignoreCase = true) || scoped.all { it[key] == value } } + ("Referer" to pageUrl)
    }

    private suspend fun get(url: String, headers: Map<String, String>): String? = coroutineScope {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        val call = http.newCall(request)
        val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) return@use null
                val maxBytes = 4L * 1024 * 1024
                if (response.body.contentLength() > maxBytes) return@use null
                val source = response.body.source()
                if (source.request(maxBytes + 1)) null else source.readUtf8()
            }
        } catch (_: java.io.IOException) {
            currentCoroutineContext().ensureActive()
            null
        } finally { cancellation.cancel() }
    }
}
