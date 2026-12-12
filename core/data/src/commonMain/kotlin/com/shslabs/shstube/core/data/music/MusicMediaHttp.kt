package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.MusicSource
import java.io.IOException
import java.net.InetAddress
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.OkHttpClient

/** Isolated media transport: no browser credentials; validate every redirect and DNS lookup. */
class MusicMediaHttp(private val scheduler: ProviderRequestScheduler) {
    private val playbackBase by lazy { OkHttpClient() }
    private val playbackClients = mutableMapOf<MusicSource, OkHttpClient>()
    /** All player data sources share pools/dispatchers instead of allocating a client for each queue occurrence. */
    fun client(source: MusicSource): OkHttpClient = synchronized(playbackClients) {
        playbackClients.getOrPut(source) { client(playbackBase, source) }
    }

    fun client(plain: OkHttpClient, source: MusicSource): OkHttpClient = plain.newBuilder().apply {
        interceptors().clear()
        networkInterceptors().clear()
        cookieJar(CookieJar.NO_COOKIES)
        authenticator(okhttp3.Authenticator.NONE)
        proxyAuthenticator(okhttp3.Authenticator.NONE)
        proxy(java.net.Proxy.NO_PROXY)
        cache(null)
        followRedirects(false)
        followSslRedirects(false)
        retryOnConnectionFailure(false)
        dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).also { addresses ->
                if (addresses.isEmpty() || addresses.any { !publicMusicAddress(it) }) throw IOException("Unsafe music host")
            }
        })
        addInterceptor(policy(source))
    }.build()

    /** Shared response/redirect policy, also exercised with an in-memory exchange in tests. */
    internal fun policy(source: MusicSource) = okhttp3.Interceptor { chain ->
            var request = chain.request()
            repeat(5) {
                val safe = safeMusicUrl(request.url.toString())?.takeIf { it.isHttps }
                    ?: throw IOException("Unsafe music media URL")
                request = request.newBuilder().url(safe).headers(okhttp3.Headers.Builder().apply {
                    // Only byte-selection headers, never cookies, referer, authorization or internal task markers.
                    for (name in listOf("Range", "If-Range", "Accept-Encoding")) request.header(name)?.let { add(name, it) }
                    add("User-Agent", "SHSTube/1.0")
                }.build()).build()
                val response = chain.proceed(request)
                scheduler.mediaResponse(source, response.code, response.header("Retry-After"))
                if (response.code !in setOf(301, 302, 303, 307, 308)) {
                    if (response.isSuccessful && response.header("Content-Type")?.let {
                            it.startsWith("text/", true) || it.contains("json", true)
                        } == true) {
                        response.close()
                        throw IOException("The source did not return audio")
                    }
                    return@Interceptor response
                }
                val next = response.header("Location")?.let { request.url.resolve(it) }
                response.close()
                if (next == null || !next.isHttps || safeMusicUrl(next.toString()) == null) throw IOException("Unsafe music redirect")
                request = request.newBuilder().url(next).build()
            }
            throw IOException("Too many music redirects")
    }
}

/** Used by both the metadata and media clients; no private/link-local/reserved destinations. */
internal fun publicMusicAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) return false
    val b = address.address.map { it.toInt() and 255 }
    if (b.size == 4) return !(b[0] == 0 || b[0] == 100 && b[1] in 64..127 || b[0] == 192 && b[1] == 0 || b[0] == 198 && b[1] in 18..19 || b[0] >= 224)
    return b.size == 16 && b[0] in 0x20..0x3f
}
