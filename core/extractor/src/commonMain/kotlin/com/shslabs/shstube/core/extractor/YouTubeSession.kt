package com.shslabs.shstube.core.extractor

import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/** Reads only the normal browser profile. Private WebView sessions never enter native extraction. */
fun interface YouTubeSession {
    fun cookiesFor(url: String): String?
}

internal expect fun youtubeSession(scope: org.koin.core.scope.Scope): YouTubeSession

/** Runs at each network hop so redirects cannot carry browser cookies to a different origin or CDN. */
internal class YouTubeSessionInterceptor(private val session: YouTubeSession) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(withSession(chain.request()))

    private data class OriginalCookies(val origin: String, val values: List<String>)

    internal fun withSession(request: Request): Request {
        val host = request.url.host
        val origin = "${request.url.scheme}://$host:${request.url.port}"
        val previous = request.tag(OriginalCookies::class.java)
        // OkHttp follow-up requests may copy network-interceptor headers. Remove our previous injection first.
        val base = if (previous == null) request else request.newBuilder().removeHeader("Cookie").apply {
            if (origin == previous.origin) previous.values.forEach { addHeader("Cookie", it) }
        }.build()
        if (!base.url.isHttps || (host != "youtube.com" && !host.endsWith(".youtube.com"))) return base
        // NewPipe's Innertube mobile/TV clients have their own authentication protocol. Do not mix browser
        // cookies into those API requests; only the website's HTML document requests can reuse this session.
        val path = base.url.encodedPath
        val document = path == "/" || path == "/watch" || path == "/playlist" || path == "/results" ||
            listOf("/feed/", "/channel/", "/c/", "/user/", "/@", "/shorts/").any(path::startsWith)
        if (base.method != "GET" || !document) return base
        val cookie = runCatching { session.cookiesFor(base.url.toString()) }.getOrNull()
            ?.takeIf { it.isNotBlank() && '\r' !in it && '\n' !in it } ?: return base
        // Keep extractor-specific consent cookies; browser values win for duplicate names.
        val cookies = linkedMapOf<String, String>()
        (base.headers.values("Cookie") + cookie).forEach { header ->
            header.split(';').forEach { part ->
                val name = part.substringBefore('=').trim()
                if ('=' in part && name.isNotEmpty()) cookies[name] = part.substringAfter('=').trim()
            }
        }
        return base.newBuilder()
            .tag(OriginalCookies::class.java, previous ?: OriginalCookies(origin, base.headers.values("Cookie")))
            .header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            .build()
    }
}
