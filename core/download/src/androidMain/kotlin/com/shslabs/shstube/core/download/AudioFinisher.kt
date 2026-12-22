package com.shslabs.shstube.core.download

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.source
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The last steps of an audio download: MP3 conversion when MP3 was chosen, then the cover picture, title and
 * artist written into the file. The cover is also kept in app storage, so the Library shows it offline and after
 * the site's picture link has expired.
 */
internal class AudioFinisher(private val context: Context, private val http: OkHttpClient) {
    /** Converts [file] (any audio the phone decodes) into the MP3 [target] wants; returns the MP3. */
    suspend fun toMp3(file: File, target: File, kbps: Int = 192): File {
        if (Mp3Encoder.isMp3(file)) return file
        val mp3 = File(target.parentFile ?: file.parentFile, target.nameWithoutExtension + ".encoding.mp3")
        val started = System.currentTimeMillis()
        Mp3Encoder.encode(file, mp3, kbps)
        Log.i(TAG, "MP3 conversion took ${System.currentTimeMillis() - started} ms")
        if (file != mp3) file.delete()
        return mp3
    }

    /**
     * Tags [file] and returns the saved cover's path (null when there's no picture). Never fails the download:
     * a song without a cover is still a song.
     */
    fun tag(id: Long, file: File, title: String, thumbnail: String?, headers: Map<String, String>): String? {
        val jpeg = thumbnail?.let { coverFor(it, headers) }
        runCatching { AudioTags.write(file, AudioTags.fromTitle(title, cover = jpeg)) }
            .onFailure { Log.w(TAG, "Tagging failed: $it") }
        if (jpeg == null) return null
        return runCatching {
            val dir = File(context.filesDir, "covers").apply { mkdirs() }
            File(dir, "$id.jpg").apply { writeBytes(jpeg) }.absolutePath
        }.getOrNull()
    }

    /** A square JPEG of the video's picture (the middle of a 16:9 thumbnail, like music apps show), at most 720 px. */
    private fun coverFor(source: String, headers: Map<String, String>): ByteArray? = runCatching {
        fun read(input: okio.BufferedSource) = if (input.request(MAX_IMAGE_BYTES + 1)) null else input.readByteArray()
        val local = File(source)
        val bytes = if (local.isAbsolute && local.isFile) local.source().buffer().use(::read) else {
            val req = Request.Builder().url(source)
                .apply { headers.filterKeys { it == "User-Agent" || it == "Referer" }.forEach { (k, v) -> header(k, v) } }.build()
            http.newCall(req).execute().use { r ->
                if (r.isSuccessful && r.body.contentLength() <= MAX_IMAGE_BYTES) read(r.body.source()) else null
            }
        } ?: return null
        // Limit the decoded allocation as well as the compressed response, including for very wide artwork.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val decode = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize >= MAX_SIDE * 2) inSampleSize *= 2
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decode) ?: return null
        val side = minOf(bmp.width, bmp.height)
        val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        val scaled = if (side > MAX_SIDE) Bitmap.createScaledBitmap(square, MAX_SIDE, MAX_SIDE, true) else square
        ByteArrayOutputStream().also { check(scaled.compress(Bitmap.CompressFormat.JPEG, 90, it)) }.toByteArray()
    }.onFailure { Log.w(TAG, "Could not prepare audio cover") }.getOrNull()

    private companion object {
        const val TAG = "AudioFinisher"
        const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
        const val MAX_SIDE = 720
    }
}
