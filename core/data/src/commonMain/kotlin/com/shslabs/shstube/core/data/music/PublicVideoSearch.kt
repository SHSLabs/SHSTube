package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.MediaItem
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Last resort when the music and regular search APIs are unavailable: public video cards only. */
internal object PublicVideoSearch {
    private val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()
    private val videoId = Regex("[a-zA-Z0-9_-]{11}")
    fun search(query: String): List<MediaItem> {
        val url = "https://www.youtube.com/results".toHttpUrl().newBuilder().addQueryParameter("search_query", query).build()
        val request = Request.Builder().url(url).header("Accept-Language", "en").build()
        return http.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            val source = response.body.source()
            check(!source.request(6L * 1024 * 1024 + 1))
            parse(source.readUtf8())
        }
    }

    fun parse(html: String): List<MediaItem> {
        val data = html.substringAfter("var ytInitialData = ", "").substringBefore("</script>").trim().removeSuffix(";")
        if (data.isEmpty()) return emptyList()
        fun JsonElement?.field(name: String) = (this as? JsonObject)?.get(name)
        fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull
        fun JsonElement?.runs() = (field("runs") as? JsonArray)?.joinToString("") { it.field("text").text().orEmpty() }.orEmpty()
        val root = Json.parseToJsonElement(data).field("contents").field("twoColumnSearchResultsRenderer")
            .field("primaryContents").field("sectionListRenderer").field("contents") as? JsonArray ?: return emptyList()
        return root.flatMap { (it.field("itemSectionRenderer").field("contents") as? JsonArray).orEmpty() }
            .mapNotNull { entry ->
                val video = entry.field("videoRenderer") ?: return@mapNotNull null
                val id = video.field("videoId").text()?.takeIf { videoId.matches(it) } ?: return@mapNotNull null
                val title = video.field("title").runs().takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val art = (video.field("thumbnail").field("thumbnails") as? JsonArray)?.lastOrNull()?.field("url").text()
                val length = video.field("lengthText").field("simpleText").text() ?: return@mapNotNull null
                val seconds = length.split(':').fold(0L) { acc, part -> acc * 60 + (part.toLongOrNull() ?: return@mapNotNull null) }
                MediaItem("https://www.youtube.com/watch?v=$id", title, art?.takeIf { it.startsWith("https://") },
                    video.field("ownerText").runs(), durationSec = seconds)
            }.distinctBy { it.url }.take(25)
    }
}
