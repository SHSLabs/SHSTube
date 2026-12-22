package com.shslabs.shstube.core.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** HTTP context captured from one browser media element; never installed as app-wide request defaults. */
@UnstableApi
object BrowserPlaybackDataSource {
    const val EXTRA_HTTP_HEADERS = "browser_http_context"
    private data class RequestContext(val uri: String, val headers: Map<String, String>)
    private val contexts = object : LinkedHashMap<String, RequestContext>(MAX_CONTEXTS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RequestContext>?) = size > MAX_CONTEXTS
    }

    /** Only an opaque handle crosses the session boundary; cookies remain in this process. */
    internal fun rememberHeaders(uri: String, headers: Map<String, String>): String = synchronized(contexts) {
        java.util.UUID.randomUUID().toString().also { contexts[it] = RequestContext(uri, headers.toMap()) }
    }

    fun forItem(context: Context, item: MediaItem): DataSource.Factory? {
        val key = item.requestMetadata.extras?.getString(EXTRA_HTTP_HEADERS) ?: return null
        val request = synchronized(contexts) { contexts[key] } ?: return null
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        if (uri != request.uri) return null
        val origin = uri.toHttpUrlOrNull() ?: return null
        return DataSource.Factory { DefaultDataSource(context, ChunkedHttpDataSource(BrowserHttpSource(origin, request.headers))) }
    }

    // Redirects are handled below so credentials cannot follow a stream onto an unrelated origin.
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private class BrowserHttpSource(
        private val origin: HttpUrl,
        private val headers: Map<String, String>,
    ) : BaseDataSource(true) {
        private var response: Response? = null
        private var stream: InputStream? = null
        private var remaining = C.LENGTH_UNSET.toLong()
        private var opened = false
        private var resolvedUri: Uri? = null

        override fun open(dataSpec: DataSpec): Long {
            transferInitializing(dataSpec)
            if (dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET) throw IOException("Browser media requires a GET request")
            var url = dataSpec.uri.toString().toHttpUrlOrNull() ?: throw IOException("Invalid browser media URL")
            try {
                for (redirect in 0..MAX_REDIRECTS) {
                    val request = Request.Builder().url(url)
                    val sameOrigin = url.scheme == origin.scheme && url.host == origin.host && url.port == origin.port
                    (headers + dataSpec.httpRequestHeaders).forEach { (name, value) ->
                        val sensitive = name.equals("Cookie", true) || name.equals("Authorization", true) || name.equals("Proxy-Authorization", true)
                        if ((!sensitive || sameOrigin) && (!name.equals("Referer", true) && !name.equals("Origin", true) || url.isHttps || !origin.isHttps) &&
                            !name.equals("Host", true)) request.header(name, value)
                    }
                    request.header("Accept-Encoding", "identity")
                    if (dataSpec.position > 0 || dataSpec.length != C.LENGTH_UNSET.toLong()) {
                        val end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) "" else (dataSpec.position + dataSpec.length - 1).toString()
                        request.header("Range", "bytes=${dataSpec.position}-$end")
                    }
                    val result = client.newCall(request.build()).execute()
                    if (result.code in REDIRECT_CODES) {
                        val next = result.header("Location")?.let(url::resolve)
                        result.close()
                        if (redirect == MAX_REDIRECTS || next == null || url.isHttps && !next.isHttps) {
                            throw IOException("Browser stream redirect could not be followed")
                        }
                        url = next
                        continue
                    }
                    if (!result.isSuccessful) {
                        val status = result.code
                        result.close()
                        throw IOException("Browser stream returned HTTP $status")
                    }
                    response = result
                    resolvedUri = Uri.parse(url.toString())
                    val body = result.body
                    val input = body.byteStream()
                    stream = input
                    val skip = if (result.code == 200) dataSpec.position else 0L
                    remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length
                    else body.contentLength().takeIf { it >= 0 }?.let { (it - skip).coerceAtLeast(0) } ?: C.LENGTH_UNSET.toLong()
                    opened = true
                    transferStarted(dataSpec)
                    var skipped = 0L
                    val buffer = ByteArray(8192)
                    while (skipped < skip) {
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), skip - skipped).toInt())
                        if (read == -1) throw EOFException("Browser stream ended before the requested position")
                        skipped += read
                        bytesTransferred(read)
                    }
                    return remaining
                }
                throw IOException("Too many browser stream redirects")
            } catch (error: Exception) {
                close()
                if (error is IOException) throw error
                throw IOException("Could not open browser stream", error)
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            val size = if (remaining == C.LENGTH_UNSET.toLong()) length else minOf(length.toLong(), remaining).toInt()
            val read = checkNotNull(stream).read(buffer, offset, size)
            if (read == -1) return C.RESULT_END_OF_INPUT
            if (remaining != C.LENGTH_UNSET.toLong()) remaining -= read
            bytesTransferred(read)
            return read
        }

        override fun getUri(): Uri? = resolvedUri
        override fun getResponseHeaders(): Map<String, List<String>> = response?.headers?.toMultimap().orEmpty()

        override fun close() {
            try {
                response?.close()
            } finally {
                response = null
                stream = null
                resolvedUri = null
                if (opened) {
                    opened = false
                    transferEnded()
                }
            }
        }
    }

    private const val MAX_REDIRECTS = 8
    private const val MAX_CONTEXTS = 32
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
}
