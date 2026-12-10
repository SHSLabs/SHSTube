package com.shslabs.shstube

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import com.shslabs.shstube.core.playerui.PipState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.shslabs.shstube.core.common.Permissions
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.designsystem.MotionTokens
import com.shslabs.shstube.core.downloadsheet.DownloadSheetController
import com.shslabs.shstube.core.media.PlayerController
import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.core.model.ThemeMode
import com.shslabs.shstube.core.navigation.DownloadingRoute
import com.shslabs.shstube.core.navigation.LibraryRoute
import com.shslabs.shstube.core.navigation.PlayerRoute
import com.shslabs.shstube.core.update.UpdateManager
import com.shslabs.shstube.core.update.UpdatePrompt
import com.shslabs.shstube.navigation.AppNavHost
import com.shslabs.shstube.player.FloatingPlayerActivity
import com.shslabs.shstube.core.navigation.VideoRoute
import androidx.navigation.NavDestination.Companion.hasRoute
import com.shslabs.shstube.navigation.UrlRouter
import com.shslabs.shstube.ui.AppTheme
import com.shslabs.shstube.ui.isDark
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {
    private val settings: SettingsRepository by inject()
    private val router: UrlRouter by inject()
    private val sheet: DownloadSheetController by inject()
    private val player: PlayerController by inject()
    private val updates: UpdateManager by inject()
    private var pendingIntent by mutableStateOf<Intent?>(null)

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splash ->
                if (savedInstanceState != null || !ValueAnimator.areAnimatorsEnabled()) {
                    splash.remove()
                    return@setOnExitAnimationListener
                }
                // The first app frame is already ready; never hold startup for the icon.
                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = MotionTokens.Short4.toLong()
                    interpolator = TimeInterpolator { it }
                    addUpdateListener { animation ->
                        val progress = animation.animatedValue as Float
                        val enter = MotionTokens.Easing.transform((progress * 2f).coerceAtMost(1f))
                        val exit = MotionTokens.Easing.transform((progress * 2f - 1f).coerceIn(0f, 1f))
                        splash.iconView?.apply {
                            scaleX = 0.92f + 0.08f * enter
                            scaleY = scaleX
                        }
                        splash.alpha = 1f - exit
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            splash.remove()
                        }

                        override fun onAnimationCancel(animation: Animator) {
                            splash.remove()
                        }
                    })
                    start()
                }
            }
        }
        enableEdgeToEdge()
        requestStartupPermissions()
        player.connect()
        // Look for a new GitHub release (throttled; release builds only unless the URL was overridden for testing).
        if (savedInstanceState == null) {
            updates.cleanUpInstalledUpdates()
            updates.consumeJustUpdated()?.let { v ->
                android.widget.Toast.makeText(this, "SHS Tube updated to $v", android.widget.Toast.LENGTH_SHORT).show()
            }
            updates.checkOnLaunch(force = BuildConfig.UPDATE_URL_OVERRIDDEN)
        }
        if (savedInstanceState == null) pendingIntent = intent
        setContent {
            val s by settings.settings.collectAsStateWithLifecycle(AppSettings())
            val nav = rememberNavController()
            val dark = s.isDark()
            // Again after rotation too (full-screen video): it resets the bars' style.
            val orientation = androidx.compose.ui.platform.LocalConfiguration.current.orientation
            DisposableEffect(dark, orientation) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            AppTheme(s) {
                // Back on the first screen: leave like the home button would. Handled here (registered before the
                // screens' own handlers, so it only runs when none of them does), Android has no back gesture left to
                // animate with its shrinking "back to home" card.
                androidx.activity.compose.BackHandler { moveTaskToBack(true) }
                AppNavHost(nav)
                UpdatePrompt()
            }
            LaunchedEffect(pendingIntent) {
                val i = pendingIntent ?: return@LaunchedEffect
                pendingIntent = null
                // Expanded from the floating window: the video's page if it's still open, else the full player.
                if (i.getStringExtra("open") == "expand") {
                    val d = nav.currentDestination
                    if (d?.hasRoute(VideoRoute::class) != true && d?.hasRoute(PlayerRoute::class) != true) nav.navigate(PlayerRoute) { launchSingleTop = true }
                    return@LaunchedEffect
                }
                handleIntent(i) { route -> nav.navigate(route) { launchSingleTop = true } }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Leaving the app from a playing video (Settings → Player → Picture-in-picture): it goes on in the floating
        // window, a task of its own, so opening QuickTube again doesn't close it.
        if (PipState.wanted.value && !PipState.floating.value) FloatingPlayerActivity.start(this)
    }

    override fun onStop() {
        super.onStop()
        // Gallery playback may have outlived its activity and now belong to the mini-player.
        val playback = player.state.value
        val current = playback.current
        if (!isChangingConfigurations && !PipState.floating.value && !PipState.galleryVisible.value &&
            current?.isVideo == true && !playback.audioOnly && !player.prefs.backgroundPlay) player.pause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingIntent = intent
    }

    private fun handleIntent(intent: Intent, navigate: (Any) -> Unit) {
        // Several links shared at once (or "Bulk download" from a share): the bulk screen with them filled in.
        intent.getStringExtra(EXTRA_BULK)?.let { navigate(com.shslabs.shstube.core.navigation.BulkRoute(it)); return }
        intent.getStringExtra("open")?.let { open ->
            when {
                open == "downloads" -> navigate(DownloadingRoute)
                open == "player" -> {
                    val current = player.state.value.current
                    if (current?.id?.startsWith("gallery:") == true) {
                        current.id.removePrefix("gallery:").toLongOrNull()?.let { id ->
                            com.shslabs.shstube.player.GalleryPlayerActivity.start(this, id)
                        }
                    } else if (current?.isVideo == true && current.id.startsWith("web:")) {
                        navigate(VideoRoute(current.historyKey ?: current.id.removePrefix("web:"), current.title, current.artwork))
                    } else navigate(PlayerRoute)
                }
                open.startsWith("play:") -> navigate(LibraryRoute)
            }
            return
        }
        val url = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> Urls.extractUrl(intent.getStringExtra(Intent.EXTRA_TEXT))
            else -> null
        } ?: return
        // Shared text or the share popup's fallback means "download this"; a tapped YouTube link just opens it.
        val pasted = intent.action == Intent.ACTION_SEND || intent.getBooleanExtra(EXTRA_SHOW_SHEET, false)
        navigate(if (pasted) router.routeForPasted(url) else router.routeFor(url))
    }

    private fun requestStartupPermissions() {
        // Only what this Android version needs: notifications (13+) and storage (10 and older).
        val perms = (Permissions.notifications + Permissions.storageWrite).filterNot { Permissions.granted(this, arrayOf(it)) }
        if (perms.isNotEmpty()) permissionLauncher.launch(perms.toTypedArray())
    }

    companion object {
        const val EXTRA_SHOW_SHEET = "show_sheet"
        const val EXTRA_BULK = "bulk_links"
    }
}
