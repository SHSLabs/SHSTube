package com.shslabs.shstube.core.data

import android.content.Context
import android.util.AtomicFile
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun androidBrowserAdBlockRepository(context: Context): BrowserAdBlockRepository {
    // Idempotent when AndroidX Startup has already provided the public-suffix asset context.
    okhttp3.OkHttp.initialize(context)
    val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()
    return CachedBrowserAdBlockRepository(
        store = AndroidBrowserFilterStore(context),
        compileFilter = NativeFilter::compile,
        bundled = { list ->
            // Android's asset merger expands *.txt.gz and drops the .gz suffix.
            val file = list.url.substringAfterLast('/')
            context.assets.open("browser-filters/$file").bufferedReader(Charsets.UTF_8).use { it.readText() }
        },
        fetch = { list, cached ->
            val request = Request.Builder().url(list.url).apply {
                cached?.etag?.let { header("If-None-Match", it) }
                cached?.modified?.let { header("If-Modified-Since", it) }
            }.build()
            client.newCall(request).execute().use { response ->
                if (response.code == 304) BrowserFilterResponse(notModified = true)
                else {
                    if (!response.isSuccessful) throw IOException("Filter list HTTP ${response.code}")
                    val body = response.body ?: throw IOException("Missing filter list body")
                    val limit = CachedBrowserAdBlockRepository.MAX_LIST_BYTES
                    if (body.contentLength() > limit) throw IOException("Filter list is too large")
                    val bytes = ByteArrayOutputStream()
                    body.byteStream().use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (bytes.size() + read > limit) throw IOException("Filter list is too large")
                            bytes.write(buffer, 0, read)
                        }
                    }
                    BrowserFilterResponse(false, BrowserFilterCopy(bytes.toString("UTF-8"), response.header("ETag"), response.header("Last-Modified")))
                }
            }
        },
        // OkHttp's bundled public-suffix data handles co.uk and private suffixes without a network lookup.
        siteDomain = { host ->
            try { "https://$host/".toHttpUrlOrNull()?.topPrivateDomain() ?: host }
            catch (_: IllegalStateException) { host } // Keep filtering when the suffix asset cannot be read.
        },
    )
}

private class AndroidBrowserFilterStore(context: Context) : BrowserFilterStore {
    private val directory = File(context.filesDir, "browser-filters")
    private val prefs = context.getSharedPreferences("browser-ad-block", Context.MODE_PRIVATE)
    override var options: BrowserOptions
        get() = BrowserOptions(prefs.getString("custom", "").orEmpty(), prefs.getBoolean("youtube", true),
            prefs.getBoolean("background", true), prefs.getBoolean("enabled", true))
        set(value) { check(prefs.edit().putString("custom", value.custom).putBoolean("youtube", value.youtube)
            .putBoolean("background", value.background).putBoolean("enabled", value.enabled).commit()) }

    override var lastChecked: Long
        get() = prefs.getLong("checked", 0)
        set(value) { check(prefs.edit().putLong("checked", value).commit()) }
    override var lastUpdated: Long
        get() = prefs.getLong("updated", 0)
        set(value) { check(prefs.edit().putLong("updated", value).commit()) }
    override var allowedHosts: Set<String>
        get() = prefs.getStringSet("allowed-hosts", emptySet()).orEmpty().toSet()
        set(value) { check(prefs.edit().putStringSet("allowed-hosts", value.toSet()).commit()) }

    override fun read(id: String): BrowserFilterCopy? {
        val file = AtomicFile(File(directory, "$id.json"))
        val json = file.openRead().use { input -> JSONObject(input.bufferedReader().readText()) }
        return BrowserFilterCopy(json.getString("text"), json.optString("etag").ifBlank { null }, json.optString("modified").ifBlank { null })
    }

    override fun write(id: String, copy: BrowserFilterCopy) {
        check(directory.mkdirs() || directory.isDirectory)
        val file = AtomicFile(File(directory, "$id.json"))
        val output = file.startWrite()
        try {
            val json = JSONObject().put("text", copy.text).put("etag", copy.etag.orEmpty()).put("modified", copy.modified.orEmpty())
            output.write(json.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }
}
