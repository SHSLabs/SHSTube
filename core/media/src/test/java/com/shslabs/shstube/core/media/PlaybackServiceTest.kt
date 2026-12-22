package com.shslabs.shstube.core.media

import android.net.Uri
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/** Exercise the real service, preloader, session callback and controller without network or codecs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackServiceTest {
    private fun wav(seconds: Int = 1): File {
        val audio = File(RuntimeEnvironment.getApplication().cacheDir, "test #1.wav")
        val pcm = 16000 * seconds
        java.nio.ByteBuffer.allocate(44 + pcm).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8000); putInt(16000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm)
            audio.writeBytes(array())
        }
        return audio
    }

    @Test fun firstTapBindsAndPlaysThroughAppControllerAndNotification() {
        val app = RuntimeEnvironment.getApplication()
        val user = PlayerController(app)
        startKoin { modules(module { single { user } }) }
        val lifecycle = Robolectric.buildService(PlaybackService::class.java)
        val main = shadowOf(Looper.getMainLooper())
        try {
            val service = lifecycle.create().get()
            val component = ComponentName(app, PlaybackService::class.java)
            val intent = Intent(androidx.media3.session.MediaSessionService.SERVICE_INTERFACE).setComponent(component)
            shadowOf(app).setComponentNameAndServiceForBindService(component, service.onBind(intent))
            // The shadow audio sink can drain a one-second file between looper turns.
            val file = wav(seconds = 120)
            val items = listOf("One", "Two").map { PlayItem(it, file.path, it, isVideo = false) }
            user.play(items)
            val deadline = System.nanoTime() + 8_000_000_000L
            while (!user.state.value.isPlaying && user.state.value.error == null && System.nanoTime() < deadline) {
                main.idleFor(Duration.ofMillis(1))
                Thread.yield()
            }
            val state = user.state.value
            assertNull(state.error)
            assertFalse(state.starting)
            assertEquals(items.first(), state.current)
            assertTrue(state.isPlaying)
            fun action(command: String) {
                service.onStartCommand(Intent(command), 0, 1)
                main.idleFor(Duration.ofMillis(25))
            }
            action(PlaybackNotificationProvider.ACTION_TOGGLE)
            assertFalse(user.state.value.playWhenReady)
            user.seekTo(450)
            user.setRepeat(androidx.media3.common.Player.REPEAT_MODE_ALL)
            user.setShuffle(true)
            main.idleFor(Duration.ofMillis(25))
            assertEquals(450L, user.state.value.positionMs)
            assertTrue(user.state.value.shuffle)
            assertEquals(androidx.media3.common.Player.REPEAT_MODE_ALL, user.state.value.repeatMode)
            user.setShuffle(false)
            main.idleFor(Duration.ofMillis(25))
            action(PlaybackNotificationProvider.ACTION_NEXT)
            assertEquals(items.last(), user.state.value.current)
            action(PlaybackNotificationProvider.ACTION_PREVIOUS)
            assertEquals(items.first(), user.state.value.current)
            user.moveInQueue(0, 1)
            main.idleFor(Duration.ofMillis(25))
            assertEquals(items.reversed(), user.state.value.queue)
            action(PlaybackNotificationProvider.ACTION_STOP)
            assertTrue(user.state.value.queue.isEmpty())
        } finally { lifecycle.destroy(); stopKoin() }
    }

    @Test fun serviceAcceptsLocalAndOnlineRequestsThroughSession() {
        val app = RuntimeEnvironment.getApplication()
        startKoin { modules(module { single { PlayerController(app) } }) }
        val lifecycle = Robolectric.buildService(PlaybackService::class.java)
        try {
            val service = lifecycle.create().get()
            val session = service.sessions.singleOrNull() ?: checkNotNull(service.onGetSession(
                androidx.media3.session.MediaSession.ControllerInfo.createTestOnlyControllerInfo(
                    app.packageName, android.os.Process.myPid(), app.applicationInfo.uid, 1, 1, true, android.os.Bundle.EMPTY, false)))
            val future = MediaController.Builder(app, session.token).buildAsync()
            val main = shadowOf(Looper.getMainLooper())
            main.idleFor(Duration.ofMillis(100))
            assertTrue(future.isDone)
            val controller = future.get()
            try {
                val audio = wav()
                val urls = listOf(Uri.fromFile(audio), Uri.parse(OnlineAudio.uri("https://www.youtube.com/watch?v=aqz-KE-bpKQ")),
                    Uri.parse("https://example.org/video.mp4"))
                val items = urls.mapIndexed { index, uri ->
                    MediaItem.Builder().setMediaId("item$index")
                        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build()).build()
                }
                PlaybackService.preloader?.newQueue(items.mapIndexed { i, item -> item.mediaId to i }.toMap())
                controller.setMediaItems(items)
                main.idleFor(Duration.ofMillis(100))
                val player = checkNotNull(PlaybackService.exo)
                assertEquals(urls, (0 until player.mediaItemCount).map { player.getMediaItemAt(it).localConfiguration?.uri })
                controller.removeMediaItems(1, 3)
                controller.prepare()
                val deadline = System.nanoTime() + 8_000_000_000L
                while (player.playbackState != androidx.media3.common.Player.STATE_READY && player.playerError == null && System.nanoTime() < deadline) {
                    main.idleFor(Duration.ofMillis(10))
                    Thread.yield()
                }
                player.playerError?.let { throw it }
                assertEquals(androidx.media3.common.Player.STATE_READY, player.playbackState)
                assertEquals(1000L, player.duration)
                controller.seekTo(500L)
                main.idleFor(Duration.ofMillis(100))
                assertEquals(500L, player.currentPosition)
            } finally { controller.release() }
        } finally { lifecycle.destroy(); stopKoin() }
    }
}
