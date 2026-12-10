package com.shslabs.shstube.player

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import com.shslabs.shstube.core.playerui.pipParams
import com.shslabs.shstube.core.playerui.PipState
import com.shslabs.shstube.core.playerui.shouldPip
import com.shslabs.shstube.core.playerui.videoRatio
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.media.PlayerController
import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.feature.gallery.player.GalleryPlayerScreen
import com.shslabs.shstube.ui.AppTheme
import org.koin.android.ext.android.inject

/**
 * Hosts the gallery player in its own task, so picture-in-picture shrinks only the player: the rest of the app stays
 * usable behind the floating window, and the launcher icon opens the app, not the video.
 */
class GalleryPlayerActivity : ComponentActivity() {
    private val settings: SettingsRepository by inject()
    private val player: PlayerController by inject()
    private var mediaId by mutableLongStateOf(-1L)
    // Bumped for each new video, so a video opened while another plays (even in PiP) gets a fresh screen.
    private var request by mutableIntStateOf(0)

    private val pipListener = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> {
        PipState.galleryVisible.value = it.isInPictureInPictureMode || lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        // Closing the floating window hides the picture; background playback still follows the player's setting.
        if (!it.isInPictureInPictureMode && lifecycle.currentState == androidx.lifecycle.Lifecycle.State.CREATED) {
            if (ownsPlayback() && !player.state.value.audioOnly && !player.prefs.backgroundPlay) player.pause()
            finishAndRemoveTask()
        }
    }

    private fun ownsPlayback() = player.state.value.current?.id?.startsWith("gallery:") == true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        addOnPictureInPictureModeChangedListener(pipListener)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        mediaId = intent.getLongExtra(EXTRA_MEDIA_ID, -1L)
        player.connect()
        setContent {
            val s by settings.settings.collectAsStateWithLifecycle(AppSettings())
            AppTheme(s) {
                key(request) { GalleryPlayerScreen(mediaId, onBack = ::finish) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val id = intent.getLongExtra(EXTRA_MEDIA_ID, -1L)
        if (id != -1L && id != mediaId) {
            mediaId = id
            request++
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters on its own (auto-enter); older versions need asking.
        val s = player.state.value
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S && player.shouldPip(s)) {
            runCatching { enterPictureInPictureMode(pipParams(this, s.videoRatio(), s.isPlaying, autoEnter = false)) }
        }
    }

    override fun onStart() {
        super.onStart()
        PipState.galleryVisible.value = true
    }

    override fun onStop() {
        super.onStop()
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode
        PipState.galleryVisible.value = inPip
        // Leaving the screen keeps the service-owned queue. Only an explicit background-play opt-out pauses video.
        if (ownsPlayback() && !inPip && !isChangingConfigurations &&
            !player.state.value.audioOnly && !player.prefs.backgroundPlay) player.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        removeOnPictureInPictureModeChangedListener(pipListener)
        if (!isChangingConfigurations) {
            PipState.galleryVisible.value = false
        }
    }

    companion object {
        private const val EXTRA_MEDIA_ID = "media_id"

        fun start(context: Context, mediaId: Long) {
            context.startActivity(Intent(context, GalleryPlayerActivity::class.java).putExtra(EXTRA_MEDIA_ID, mediaId))
        }
    }
}
