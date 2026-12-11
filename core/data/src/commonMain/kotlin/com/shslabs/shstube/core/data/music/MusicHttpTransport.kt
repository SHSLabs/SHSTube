package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import java.net.InetAddress
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

fun interface MusicClock { fun nowMs(): Long }
val systemMusicClock = MusicClock { System.currentTimeMillis() }
data class MusicHttpResponse(val code: Int, val body: String, val headers: Map<String, String> = emptyMap()) {
    fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
}
interface MusicHttpTransport { suspend fun get(url: String, headers: Map<String, String> = emptyMap()): MusicHttpResponse }

/** No browser/YouTube interceptors, cookies, authenticator, implicit retries or unchecked redirects. */
class OkHttpMusicTransport(plain: OkHttpClient) : MusicHttpTransport {
    private val client = plain.newBuilder().apply {
        interceptors().clear(); networkInterceptors().clear()
        cookieJar(CookieJar.NO_COOKIES)
        authenticator(okhttp3.Authenticator.NONE); proxyAuthenticator(okhttp3.Authenticator.NONE)
        cache(null); proxy(java.net.Proxy.NO_PROXY); followRedirects(false); followSslRedirects(false); retryOnConnectionFailure(false)
        dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).also { addresses ->
                if (addresses.isEmpty() || addresses.any { !publicAddress(it) }) throw IOException("Unsafe music host")
            }
        })
    }.build()
    override suspend fun get(url: String, headers: Map<String, String>): MusicHttpResponse {
        val safe = requireNotNull(safeMusicUrl(url)) { "Unsafe music URL" }
        var current = safe
        val initialHost = current.host
        repeat(5) {
            val request = Request.Builder().url(current).apply {
                // No credential forwarding, including on same-host redirects.
                headers.filterKeys { it.lowercase() in setOf("user-agent", "accept", "if-none-match", "if-modified-since", "cache-control") }
                    .forEach { (k, v) -> header(k, v) }
            }.build()
            val response = execute(request)
            val redirect = response.code in setOf(301, 302, 303, 307, 308)
            if (!redirect) return response
            // MusicBrainz retries/redirects must all enter its one-request-per-second lane.
            // Its canonical HTTPS API must not issue a second hidden request here.
            if (initialHost == "musicbrainz.org") return response
            val next = response.header("Location")?.let { current.resolve(it) }?.toString()?.let(::safeMusicUrl)
                ?: throw IOException("Unsafe music redirect")
            if (current.isHttps && !next.isHttps) throw IOException("Music redirect downgraded HTTPS")
            current = next
        }
        throw IOException("Too many music redirects from $initialHost")
    }
    private suspend fun execute(request: Request): MusicHttpResponse = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        val body = it.body
                        // Metadata only: never buffer audio in this transport.
                        if ((body?.contentLength() ?: 0) > MAX_BODY) throw IOException("Music metadata exceeds size limit")
                        val bytes = body?.byteStream()?.use { stream ->
                            val out = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = stream.read(buffer)
                                if (count < 0) break
                                if (out.size().toLong() + count > MAX_BODY) throw IOException("Music metadata exceeds size limit")
                                out.write(buffer, 0, count)
                            }
                            out.toByteArray()
                        } ?: byteArrayOf()
                        if (bytes.size > MAX_BODY) throw IOException("Music metadata exceeds size limit")
                        val result = MusicHttpResponse(it.code, bytes.toString(Charsets.UTF_8), it.headers.toMultimap().mapValues { h -> h.value.joinToString(",") })
                        if (continuation.isActive) continuation.resume(result)
                    }
                } catch (e: Exception) { if (continuation.isActive) continuation.resumeWithException(e) }
            }
        })
    }
    companion object { private const val MAX_BODY = 4L * 1024 * 1024 }
}

internal fun safeMusicUrl(value: String): HttpUrl? = value.toHttpUrlOrNull()?.takeIf {
    it.scheme in setOf("http", "https") && it.username.isEmpty() && it.password.isEmpty() &&
        it.host != "localhost" && !it.host.endsWith(".localhost") && !it.host.endsWith(".local") && it.port in setOf(80, 443) &&
        !(it.host.matches(Regex("[0-9.]+")) || it.host.contains(':'))
}
private fun publicAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) return false
    val b = address.address.map { it.toInt() and 255 }
    if (b.size == 4) return !(b[0] == 0 || b[0] == 100 && b[1] in 64..127 || b[0] == 192 && b[1] == 0 || b[0] == 198 && b[1] in 18..19 || b[0] >= 224)
    return b.size == 16 && b[0] in 0x20..0x3f
}

internal class MusicHttpException(val response: MusicHttpResponse) : IOException("Music source HTTP ${response.code}")
internal fun MusicHttpResponse.requireSuccess(): MusicHttpResponse { if (code !in 200..299) throw MusicHttpException(this); return this }
internal fun musicDeadline(now: Long, delay: Long): Long = if (delay > Long.MAX_VALUE - now.coerceAtLeast(0)) Long.MAX_VALUE else now + delay
internal fun retryAfterMs(value: String?, now: Long): Long? {
    if (value == null) return null
    value.trim().toLongOrNull()?.let { return it.coerceIn(0, Long.MAX_VALUE / 1000) * 1000 }
    return runCatching { (ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now).coerceAtLeast(0) }.getOrNull()
}
internal suspend fun <T> musicResult(block: suspend () -> T): MusicResult<T> = try {
    MusicResult.Success(block())
} catch (e: CancellationException) { throw e
} catch (e: MusicHttpException) {
    val kind = when (e.response.code) { 404, 410 -> MusicErrorKind.NOT_FOUND; 401, 403, 451 -> MusicErrorKind.RESTRICTED; 429 -> MusicErrorKind.RATE_LIMITED; else -> MusicErrorKind.TEMPORARY }
    MusicResult.Failure(MusicError(kind, when (kind) {
        MusicErrorKind.RESTRICTED -> "This source restricts access to this item"
        MusicErrorKind.NOT_FOUND -> "This item is no longer available"
        MusicErrorKind.RATE_LIMITED -> "This source asked the app to wait"
        else -> "This source is temporarily unavailable"
    }, retryAfterMs(e.response.header("Retry-After"), System.currentTimeMillis())?.let { musicDeadline(System.currentTimeMillis(), it) }))
} catch (e: IOException) { MusicResult.Failure(MusicError(MusicErrorKind.OFFLINE, "Could not reach this music source"))
} catch (e: IllegalArgumentException) { MusicResult.Failure(MusicError(MusicErrorKind.MALFORMED, "This source returned invalid metadata")) }
