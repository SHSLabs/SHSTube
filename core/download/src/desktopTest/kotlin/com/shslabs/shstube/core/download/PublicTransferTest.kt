package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.extractor.HlsClient
import com.shslabs.shstube.core.extractor.InstagramFetcher
import com.shslabs.shstube.core.extractor.InstagramSession
import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.core.model.SubtitleTrack
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.data.dataModule
import com.shslabs.shstube.core.data.videoStream
import com.shslabs.shstube.core.ytdlp.ytDlpModule
import org.koin.dsl.koinApplication
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Network checks are explicit opt-ins. Never store a signed media URL in a test fixture. */
class PublicTransferTest {
    @get:Rule val tmp = TemporaryFolder()
    private val client = OkHttpClient.Builder().readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request()).also { response ->
                if (chain.request().url.host.endsWith(".googlevideo.com")) {
                    val codes = generateSequence(response) { it.priorResponse }.map { it.code }.toList().reversed()
                    println("Video CDN ${chain.request().header("Range")}: $codes")
                }
            }
        }.build()
    private val slots = Semaphore(8)
    private val transport = ParallelHttpDownloader(client, slots, Mutex())
    @Before fun optIn() { assumeTrue(System.getenv("SHSTUBE_LIVE") == "1") }

    private fun inspect(file: File): String {
        val probe = ProcessBuilder("ffprobe", "-v", "error", "-show_entries",
            "stream=codec_name:stream_disposition=attached_pic:format_tags=title,artist", file.path).start()
        val metadata = probe.inputStream.bufferedReader().use { it.readText() }
        assertEquals(0, probe.waitFor())
        return metadata
    }

    private suspend fun save(url: String, headers: Map<String, String> = emptyMap()): File {
        val target = tmp.newFile()
        val bytes = AtomicLong()
        transport.fetch(url, headers, target, 32, bytes, AtomicLong(), SpeedMeter())
        assertEquals(target.length(), bytes.get())
        return target
    }

    @Test fun instagramPublicCarouselToJpeg() = runBlocking {
        val reader = InstagramFetcher(client, object : InstagramSession {
            override fun headersFor(url: String) = emptyMap<String, String>()
        })
        val page = "https://www.instagram.com/p/CG0UU3ylXnv/"
        val post = checkNotNull(reader.read(page, refresh = true))
        assertEquals(10, post.items.size)
        val photo = post.items.first().variants.first()
        val file = save(photo.url, reader.mediaHeaders(photo.url, page))
        val image = checkNotNull(javax.imageio.ImageIO.read(file))
        println("Instagram ${post.items.size} items; JPEG ${image.width}x${image.height} ${file.length()} bytes")
        assertTrue(image.width >= 1080 && image.height >= 1080)
    }

    @Test fun instagramPublicVideoToMp4() = runBlocking {
        val reader = InstagramFetcher(client, object : InstagramSession {
            override fun headersFor(url: String) = emptyMap<String, String>()
        })
        val page = "https://www.instagram.com/p/aye83DjauH/"
        val video = checkNotNull(reader.read(page, refresh = true)).items.single()
        assertTrue(video.isVideo)
        val file = save(video.url, reader.mediaHeaders(video.url, page))
        assertEquals("ftyp", file.inputStream().use { it.readNBytes(8) }.decodeToString(4, 8))
        println("Instagram MP4 ${file.length()} bytes; hasAudio=${video.variants.first().hasAudio}")
        assertFalse(video.variants.first().hasAudio)
    }

    /** Use the public Blender Foundation short. Signed URLs and files are never checked in. */
    @Test fun youtubeWatchToSplitStreamsAudioFileAndCaptions() = runBlocking {
        assumeTrue(System.getenv("SHSTUBE_YOUTUBE_LIVE") == "1")
        val app = koinApplication { modules(dataModule, ytDlpModule) }
        try {
            val media = app.koin.get<MediaRepository>()
            val before = System.nanoTime()
            val details = media.details("https://www.youtube.com/watch?v=aqz-KE-bpKQ")
            val video = checkNotNull(details.videoStream(720))
            val audio = checkNotNull(video.audio)
            println("Watch lookup ${(System.nanoTime() - before) / 1_000_000} ms; ${details.options.size} choices, ${details.subtitles.size} captions")
            assertSame(details, media.details("https://youtu.be/aqz-KE-bpKQ"))
            val request = ParallelHttpDownloader.request(video.url, video.headers, "bytes=0-65535")
            client.newCall(request).execute().use { response ->
                assertEquals(206, response.code)
                assertTrue(response.header("Content-Type").orEmpty().startsWith("video/"))
                assertEquals(65536L, response.body.contentLength())
            }
            val file = save(audio, video.headers)
            val option = details.options.first { it.url == audio }
            assertEquals(option.sizeBytes, file.length())
            assertEquals("ftyp", file.inputStream().use { it.readNBytes(8) }.decodeToString(4, 8))
            transport.saveCaptions(file, "en:true", AppSettings(saveSubtitles = true)) { details.subtitles }
            val srt = tmp.root.resolve(SubtitleFiles.nameFor(file.name, "en-auto"))
            assertTrue(srt.readText().contains(" --> "))
            println("YouTube audio ${file.length()} bytes, auto SRT ${srt.length()} bytes")
            val m4a = tmp.root.resolve("audio.m4a")
            assertTrue(file.renameTo(m4a))
            val artwork = save("https://i.ytimg.com/vi/aqz-KE-bpKQ/hqdefault.jpg").readBytes()
            assertTrue(AudioTags.write(m4a, AudioTags.Tags(details.item.title, "Blender Foundation", artwork)))
            val tags = inspect(m4a)
            assertTrue(tags.contains("codec_name=aac"))
            assertTrue(tags.contains("attached_pic=1"))
            assertTrue(tags.contains("TAG:artist=Blender Foundation"))
            assertTrue(tags.contains("TAG:title=${details.item.title}"))
        } finally { app.close() }
    }

    @Test fun progressiveAndPublicCaption() = runBlocking {
        val file = tmp.root.resolve("flower.mp4")
        assertTrue(save("https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4").renameTo(file))
        val size = file.length()
        assertEquals("ftyp", file.readBytes().decodeToString(4, 8))
        val url = "https://raw.githubusercontent.com/androidx/media/release/libraries/test_data/src/test/assets/media/hls/standalone-webvtt/english_subs.vtt"
        transport.saveCaptions(file, null, AppSettings(saveSubtitles = true, subtitleLanguages = "en", embedSubtitles = true)) {
            listOf(SubtitleTrack("en", "English", url, autoGenerated = false))
        }
        val sidecar = tmp.root.resolve(SubtitleFiles.nameFor(file.name, "en"))
        assertTrue(sidecar.readText().contains(" --> "))
        val tracks = inspect(file)
        assertTrue(tracks.contains("codec_name=mov_text"))
        assertTrue(tracks.contains("codec_name=h264"))
        println("HTTP $size bytes; SRT ${sidecar.length()} bytes; embedded MP4 ${file.length()} bytes")
    }

    @Test fun hlsManifestAndTransportStream() = runBlocking {
        val hls = HlsClient(client)
        val url = "https://test-streams.mux.dev/x36xhzz/url_2/193039199_mp4_h264_aac_ld_7.m3u8"
        val playlist = hls.loadMedia(url, emptyMap())
        assertTrue(playlist.endList && playlist.segments.size > 32)
        val file = tmp.newFile()
        val progress = TaskProgress(0, 0, -1, -1)
        DiskHlsDownloader(hls, transport, slots).fetch(url, emptyMap(), file, false, progress, 32)
        assertEquals(file.length(), progress.video.get())
        assertTrue(file.length() > 1_000_000L)
        assertEquals(0L, file.length() % 188)
        file.inputStream().buffered().use { input ->
            val packet = ByteArray(188)
            while (input.read(packet) == 188) assertEquals(0x47, packet[0].toInt())
        }
        println("HLS ${playlist.segments.size} segments, ${file.length()} bytes")
    }
}
