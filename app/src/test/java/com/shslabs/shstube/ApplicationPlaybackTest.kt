package com.shslabs.shstube

import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.media3.session.MediaSessionService
import com.shslabs.shstube.core.data.BackupManager
import com.shslabs.shstube.core.data.BrowserAdBlockRepository
import com.shslabs.shstube.core.data.BrowserResourceType
import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.data.LocalPlaylistRepository
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.data.music.MusicLibraryRepository
import com.shslabs.shstube.core.data.music.TubeCatalog
import com.shslabs.shstube.core.download.DownloadLaterJob
import com.shslabs.shstube.core.download.DownloadManager
import com.shslabs.shstube.core.download.NetworkMonitor
import com.shslabs.shstube.core.download.NetworkType
import com.shslabs.shstube.core.download.TorrentManager
import com.shslabs.shstube.core.downloadsheet.LinkResolver
import com.shslabs.shstube.core.downloadsheet.SheetUi
import com.shslabs.shstube.core.downloadsheet.toRequest
import com.shslabs.shstube.core.media.PlayItem
import com.shslabs.shstube.core.media.MusicPlayback
import com.shslabs.shstube.core.media.PlaybackService
import com.shslabs.shstube.core.media.PlayerController
import com.shslabs.shstube.feature.library.toPlayItem
import com.shslabs.shstube.feature.browser.BrowserViewModel
import com.shslabs.shstube.feature.browser.PageVideo
import com.shslabs.shstube.core.model.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.android.get
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The application starts background workers and may contact update services. Run explicitly. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SHSTubeApplication::class)
class ApplicationPlaybackTest {
    @Test fun launchWithProductionGraphThenPlayFromDisk() {
        val app = RuntimeEnvironment.getApplication() as SHSTubeApplication
        val service = Robolectric.buildService(PlaybackService::class.java)
        val activity = Robolectric.buildActivity(MainActivity::class.java)
        try {
            val player = app.get<PlayerController>()
            app.get<TubeCatalog>()
            app.get<LinkResolver>()
            val component = ComponentName(app, PlaybackService::class.java)
            val intent = Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(component)
            shadowOf(app).setComponentNameAndServiceForBindService(component, service.create().get().onBind(intent))
            activity.setup()
            assertFalse(activity.get().isFinishing)
            val denied = object : android.content.ContextWrapper(app) {
                override fun getSystemService(name: String): Any? = when (name) {
                    CONNECTIVITY_SERVICE, JOB_SCHEDULER_SERVICE -> throw SecurityException("Unavailable service")
                    else -> super.getSystemService(name)
                }
            }
            assertEquals(NetworkType.NONE, NetworkMonitor(denied).currentType())
            DownloadLaterJob.schedule(denied, System.currentTimeMillis() + 10_000, false)
            val file = app.cacheDir.resolve("সঙ্গীত #1+%.wav")
            val pcm = 16000 * 120
            val bytes = ByteBuffer.allocate(44 + pcm).order(ByteOrder.LITTLE_ENDIAN)
            bytes.put("RIFF".toByteArray()).putInt(36 + pcm).put("WAVEfmt ".toByteArray()).putInt(16)
                .putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(pcm)
            file.writeBytes(bytes.array())
            val item = PlayItem("disk", file.path, "From disk", isVideo = false)
            val main = shadowOf(Looper.getMainLooper())
            fun play(entry: PlayItem) {
                player.play(listOf(entry))
                val deadline = System.nanoTime() + 15_000_000_000L
                while (System.nanoTime() < deadline) {
                    main.idleFor(Duration.ofMillis(1))
                    val state = player.state.value
                    if (state.error != null || state.current == entry && state.isPlaying && !state.starting) break
                    Thread.yield()
                }
                assertNull(player.state.value.error)
                assertEquals(entry, player.state.value.current)
                assertTrue(player.state.value.isPlaying)
            }
            play(item)
            player.stop()
            main.idleFor(Duration.ofMillis(100))
            assertFalse(player.state.value.isPlaying)
            val restored = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                // No Android JNI runtime exists in this test. An empty install must not load it.
                val torrents = app.get<TorrentManager>()
                torrents.start()
                assertNull(torrents.state.value.error)
                assertFalse(torrents.state.value.starting)
                val settings = app.get<SettingsRepository>()
                val songs = app.get<MusicLibraryRepository>()
                val lists = app.get<LocalPlaylistRepository>()
                val backup = app.get<BackupManager>()
                val song = MusicTrack(MusicKey(MusicSource.YOUTUBE, "example_123"), "Saved song",
                    sourcePage = "https://www.youtube.com/watch?v=example_123")
                val id = lists.create("Saved", isMusic = true)
                assertTrue(songs.addToPlaylist(id, song))
                assertTrue(songs.toggleFavorite(song))
                val now = System.currentTimeMillis()
                songs.recordListening(song, "session", now - 9000, now, 9000, false)
                assertEquals(song, songs.recentPlays.first().first().track)
                settings.update { it.copy(downloadParts = 32, subtitleLanguages = "bn,en", musicDataSaver = true, reduceMeMotion = true) }
                val snapshot = backup.export()
                lists.delete(id)
                songs.setFavorite(song, false)
                settings.update { it.copy(downloadParts = 1, subtitleLanguages = "", musicDataSaver = false, reduceMeMotion = false) }
                backup.import(snapshot)
                assertEquals(32, settings.current().downloadParts)
                assertEquals("bn,en", settings.current().subtitleLanguages)
                assertTrue(settings.current().musicDataSaver)
                assertTrue(settings.current().reduceMeMotion)
                assertEquals(song, songs.favorites.first().single())
                val list = lists.playlists.first().single { it.name == "Saved" }
                app.get<LibraryRepository>().addLocalFile(DownloadTask(title = song.title, pageUrl = song.sourcePage,
                    sourceHost = "youtube.com", thumbnail = null, url = file.toURI().toString(), audioUrl = null,
                    filePath = file.path, mimeType = "audio/wav", type = ContentType.AUDIO, quality = null,
                    status = DownloadStatus.COMPLETED, completedAt = now))
                songs.playlistEntries(list.id).first().single().track
            }
            // A logical qtaudio entry must resolve the exact completed file without a network lookup.
            play(MusicPlayback.item(restored))
            assertEquals(120_000L, player.state.value.durationMs)
            runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                // Simulate a recent update attempt with no disk copies. No HTTP request is due.
                val filters = app.get<BrowserAdBlockRepository>()
                app.getSharedPreferences("browser-ad-block", 0).edit().putLong("checked", System.currentTimeMillis()).commit()
                filters.refreshIfDue()
                val snapshot = filters.state.value
                println("Bundled network rules: ${snapshot.ruleCount}, native=${snapshot.native}")
                assertFalse(snapshot.loading)
                assertNull(snapshot.lastUpdated)
                assertTrue(snapshot.ruleCount > 100_000)
                val ad = "https://securepubads.g.doubleclick.net/tag/js/gpt.js"
                val site = "https://example.org/"
                assertTrue(filters.shouldBlock(ad, site, BrowserResourceType.SCRIPT))
                assertFalse(filters.shouldBlock(ad, site, BrowserResourceType.MEDIA))
                filters.setAllowed(site, true)
                assertFalse(filters.shouldBlock(ad, site, BrowserResourceType.SCRIPT))
                filters.setAllowed(site, false)
            }
            if (System.getenv("SHSTUBE_ANDROID_TRANSFERS") == "1") {
                player.stop()
                main.idleFor(Duration.ofMillis(100))
                liveTransfers(app, player)
            }
        } finally {
            activity.close()
            service.destroy()
            stopKoin()
        }
    }

    /** Robolectric supplies the Android platform; use the actual resolver, queue, Room, CDN and service. */
    private fun liveTransfers(app: SHSTubeApplication, player: PlayerController) {
        val network = app.getSystemService(android.net.ConnectivityManager::class.java)
        val capabilities = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(capabilities).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(network).setNetworkCapabilities(checkNotNull(network.activeNetwork), capabilities)
        assertEquals(NetworkType.WIFI, app.get<NetworkMonitor>().currentType())
        val sheet = app.get<LinkResolver>()
        val main = shadowOf(Looper.getMainLooper())
        fun checkTrack(item: PlayItem, kind: String, dispatched: Boolean = false) {
            if (!dispatched) player.play(listOf(item))
            val deadline = System.nanoTime() + 60_000_000_000L
            val controller = checkNotNull(player.player.value)
            while (System.nanoTime() < deadline) {
                main.idleFor(Duration.ofMillis(5))
                if (player.state.value.error != null || controller.currentMediaItem?.mediaId == item.occurrenceId &&
                    controller.currentTracks.groups.any { it.getTrackFormat(0).sampleMimeType?.startsWith(kind) == true }) break
                Thread.sleep(5)
            }
            val tracks = controller.currentTracks.groups.map { it.getTrackFormat(0).sampleMimeType }
            println("App ${android.net.Uri.parse(item.uri).scheme} tracks: $tracks; duration=${controller.duration}; error=${controller.playerError?.errorCodeName}")
            assertEquals(item.occurrenceId, controller.currentMediaItem?.mediaId)
            assertTrue(tracks.any { it?.startsWith(kind) == true })
            assertTrue(controller.duration > 0)
            player.stop()
            main.idleFor(Duration.ofMillis(100))
        }
        suspend fun download(page: SheetUi, kind: FormatKind): DownloadTask {
            assertNull(page.error)
            val choice = page.options.first { it.kind == kind }
            val request = choice.toRequest(page.title, page.pageUrl, page.thumbnail, page.durationSec, page.headers)
            val id = app.get<DownloadManager>().enqueue(request)
            println("Queued $kind ${choice.ext} ${choice.sizeBytes} bytes")
            var last = -1L
            val task = withTimeout(180_000) {
                app.get<LibraryRepository>().observe(id).filterNotNull().first {
                    val chunk = it.downloadedBytes / (1024 * 1024)
                    if (chunk != last) {
                        println("Queue $kind ${it.status}: ${it.downloadedBytes} / ${it.totalBytes} bytes")
                        last = chunk
                    }
                    it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED
                }
            }
            assertEquals(task.error, DownloadStatus.COMPLETED, task.status)
            val size = java.io.File(task.filePath).length()
            assertEquals(task.totalBytes, size)
            assertTrue(size > 100_000)
            println("Android engine $kind: $size bytes; local cover=${task.thumbnail?.let { java.io.File(it).isFile }}")
            return task
        }
        val video = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            app.get<SettingsRepository>().update { it.copy(downloadDir = app.cacheDir.path, musicDataSaver = false) }
            download(sheet.resolve("https://www.instagram.com/p/CG0UU3ylXnv/"), FormatKind.IMAGE)
            download(sheet.resolve("https://www.instagram.com/p/aye83DjauH/"), FormatKind.VIDEO)
        }
        checkTrack(video.toPlayItem(), "video/")
        val id = System.getenv("SHSTUBE_ANDROID_SONG") ?: "fRyhqobl0sk"
        val url = "https://www.youtube.com/watch?v=$id"
        val details = runBlocking(kotlinx.coroutines.Dispatchers.IO) { app.get<MediaRepository>().details(url) }
        val song = MusicTrack(MusicKey(MusicSource.YOUTUBE, id), details.item.title,
            listOf(MusicCredit(details.item.uploader)), sourcePage = url)
        checkTrack(MusicPlayback.item(song), "audio/")
        // Supply the WebView bridge event. The ViewModel, session, stream and position are real.
        val browser = app.get<BrowserViewModel>()
        browser.onUrlChanged("https://m.youtube.com/watch?v=$id", song.title)
        val element = PageVideo(listOf("blob:https://m.youtube.com/example"), true, true, 12.5,
            details.item.durationSec.toDouble(), false, false, 360.0, 360.0, null)
        browser.onPageReport("main", true, listOf(element.copy(playing = false)), song.title, null)
        assertNull(browser.continueInBackground(false))
        browser.onPageReport("main", true, listOf(element), song.title, null)
        browser.privateSession = true
        assertNull(browser.continueInBackground(false))
        browser.privateSession = false
        val stopped = player.state.value
        assertNull(stopped.current)
        assertFalse(stopped.starting)
        println("Before browser handoff: empty queue, playWhenReady=${stopped.playWhenReady}")
        val occurrence = checkNotNull(browser.continueInBackground(false))
        assertNull(browser.continueInBackground(false))
        browser.onPageReport("main", true, listOf(element), song.title, null)
        assertNull(browser.continueInBackground(false))
        val transferred = checkNotNull(player.state.value.current)
        assertEquals(occurrence, transferred.occurrenceId)
        assertEquals(12_500L, transferred.startPositionMs)
        assertFalse(transferred.isVideo)
        checkTrack(transferred, "audio/", dispatched = true)
        val audio = runBlocking(kotlinx.coroutines.Dispatchers.IO) { download(sheet.resolveSong(song), FormatKind.AUDIO) }
        checkTrack(audio.toPlayItem(), "audio/")
    }
}
