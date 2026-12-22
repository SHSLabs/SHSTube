package com.shslabs.shstube.core.downloadsheet

import com.shslabs.shstube.core.data.dataModule
import com.shslabs.shstube.core.model.*
import com.shslabs.shstube.core.ytdlp.ytDlpModule
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.dsl.koinApplication

class PublicSongTest {
    @Test fun songToAudioSheetAndFirstMediaRange() = runBlocking {
        val id = System.getenv("SHSTUBE_LIVE_SONG")
        assumeTrue(id != null)
        val app = koinApplication { modules(dataModule, ytDlpModule, downloadSheetModule) }
        try {
            val url = "https://www.youtube.com/watch?v=$id"
            val track = MusicTrack(MusicKey(MusicSource.YOUTUBE, checkNotNull(id)), id, sourcePage = url)
            val result = app.koin.get<LinkResolver>().resolveSong(track)
            assertNull(result.error)
            val choices = withMp3(result.options, result.durationSec)
            assertTrue(choices.all { it.kind == FormatKind.AUDIO })
            assertEquals("mp3", choices[1].ext)
            val first = choices.first()
            assertEquals("m4a", first.ext)
            val request = Request.Builder().url(first.url).apply {
                (result.headers + first.headers).forEach { (name, value) -> header(name, value) }
                header("Range", "bytes=0-65535")
            }.build()
            app.koin.get<OkHttpClient>().newCall(request).execute().use { response ->
                assertEquals(206, response.code)
                assertTrue(response.header("Content-Type").orEmpty().startsWith("audio/"))
                assertEquals(65536, response.body.bytes().size)
                println("Song sheet ${choices.size} audio choices, ${first.bitrate} kbps M4A, HTTP ${response.code}")
            }
        } finally { app.close() }
    }
}
