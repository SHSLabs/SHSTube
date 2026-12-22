package com.shslabs.shstube.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.core.model.ThemeAccent
import com.shslabs.shstube.core.model.ThemeMode
import com.shslabs.shstube.core.model.VideoEndMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.koin.dsl.module
import java.io.File

/**
 * App settings in a Preferences DataStore. Each platform opens the store in its own place and says where downloads go
 * by default (Android: Download/SHSTube; desktop: ~/Downloads/SHSTube).
 */
class SettingsDataSource(private val dataStore: DataStore<Preferences>, val defaultDownloadDir: String) {
    private object K {
        val theme = stringPreferencesKey("theme")
        val accent = stringPreferencesKey("accent")
        val amoled = booleanPreferencesKey("amoled")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val dir = stringPreferencesKey("download_dir")
        val wifiTasks = intPreferencesKey("max_wifi")
        val mobileTasks = intPreferencesKey("max_mobile")
        val downloadParts = intPreferencesKey("download_parts")
        val speed = intPreferencesKey("speed_limit")
        val mobileData = booleanPreferencesKey("mobile_data")
        val nProgress = booleanPreferencesKey("n_progress")
        val nCompleted = booleanPreferencesKey("n_completed")
        val nRecommended = booleanPreferencesKey("n_recommended")
        val nTools = booleanPreferencesKey("n_tools")
        val toolbar = booleanPreferencesKey("toolbar")
        val pin = stringPreferencesKey("vault_pin")
        val language = stringPreferencesKey("language")
        val region = stringPreferencesKey("region")
        val playbackSpeed = floatPreferencesKey("playback_speed")
        val onboarded = booleanPreferencesKey("onboarded")
        val analytics = booleanPreferencesKey("analytics")
        val playHistory = booleanPreferencesKey("play_history")
        val resume = booleanPreferencesKey("resume_playback")
        val seekStep = intPreferencesKey("seek_step")
        val holdSpeed = floatPreferencesKey("hold_speed")
        val gBrightness = booleanPreferencesKey("g_brightness")
        val gVolume = booleanPreferencesKey("g_volume")
        val gSeek = booleanPreferencesKey("g_seek")
        val gHold = booleanPreferencesKey("g_hold")
        val gDoubleTap = booleanPreferencesKey("g_double_tap")
        val endMode = stringPreferencesKey("video_end_mode")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val autoSubtitles = booleanPreferencesKey("auto_subtitles")
        val saveSubtitles = booleanPreferencesKey("save_subtitles")
        val subtitleLanguages = stringPreferencesKey("subtitle_languages")
        val embedSubtitles = booleanPreferencesKey("embed_subtitles")
        val musicDataSaver = booleanPreferencesKey("music_data_saver")
        val musicLyrics = booleanPreferencesKey("music_lyrics")
        val reduceMeMotion = booleanPreferencesKey("reduce_me_motion")
        val defaultQuality = stringPreferencesKey("default_quality")
        val sponsorBlock = booleanPreferencesKey("sponsor_block")
        val pinnedFolders = stringPreferencesKey("pinned_folders")
        val backgroundPlay = booleanPreferencesKey("background_play")
        val autoPip = booleanPreferencesKey("auto_pip")
        val autoplayNext = booleanPreferencesKey("autoplay_next")
        val showTrending = booleanPreferencesKey("show_trending")
        val captionStyle = stringPreferencesKey("caption_style")
    }

    val settings: Flow<AppSettings> = dataStore.data.map(::settingsFrom)

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { p ->
            val old = settingsFrom(p)
            val s = transform(old)
            p[K.theme] = s.themeMode.name
            p[K.accent] = s.accent.name
            p[K.amoled] = s.amoled
            p[K.dynamic] = s.dynamicColor
            p[K.dir] = s.downloadDir
            p[K.wifiTasks] = s.maxTasksWifi
            p[K.mobileTasks] = s.maxTasksMobile
            p[K.downloadParts] = s.downloadParts.coerceIn(1, 32)
            p[K.speed] = s.speedLimitKbps
            p[K.mobileData] = s.allowMobileData
            p[K.nProgress] = s.notifyProgress
            p[K.nCompleted] = s.notifyCompleted
            p[K.nRecommended] = s.notifyRecommended
            p[K.nTools] = s.notifyTools
            p[K.toolbar] = s.toolbarNotification
            if (s.vaultPin == null) p.remove(K.pin) else p[K.pin] = s.vaultPin!!
            p[K.language] = s.language
            p[K.region] = s.contentRegion
            p[K.playbackSpeed] = s.playbackSpeed
            p[K.onboarded] = s.onboarded
            p[K.analytics] = s.analyticsEnabled
            p[K.playHistory] = s.playHistory
            p[K.resume] = s.resumePlayback
            p[K.seekStep] = s.seekStepSec
            p[K.holdSpeed] = s.holdSpeed
            p[K.gBrightness] = s.gestureBrightness
            p[K.gVolume] = s.gestureVolume
            p[K.gSeek] = s.gestureSeek
            p[K.gHold] = s.gestureHoldSpeed
            p[K.gDoubleTap] = s.gestureDoubleTap
            p[K.endMode] = s.videoEndMode.name
            p[K.keepScreenOn] = s.keepScreenOn
            p[K.autoSubtitles] = s.autoSubtitles
            p[K.saveSubtitles] = s.saveSubtitles
            p[K.subtitleLanguages] = s.subtitleLanguages.take(256)
            p[K.embedSubtitles] = s.embedSubtitles
            p[K.musicDataSaver] = s.musicDataSaver
            p[K.musicLyrics] = s.musicLyrics
            p[K.reduceMeMotion] = s.reduceMeMotion
            p[K.defaultQuality] = s.defaultQuality
            p[K.sponsorBlock] = s.sponsorBlock
            p[K.pinnedFolders] = s.pinnedFolders.joinToString(",")
            p[K.backgroundPlay] = s.backgroundPlay
            p[K.autoPip] = s.autoPip
            p[K.autoplayNext] = s.autoplayNext
            p[K.showTrending] = s.showTrending
            p[K.captionStyle] = s.captionStyle.encode()
        }
    }

    // Only the previous default follows the rename. Custom folders (even ones named QuickTube) stay untouched.
    // Existing files stay at their recorded absolute paths and are also read by the library's legacy-folder import.
    private fun downloadDirectory(stored: String?): String {
        val current = File(defaultDownloadDir)
        val legacy = File(current.parentFile, "QuickTube")
        return if (stored == null || current.name == "SHSTube" && File(stored).absoluteFile == legacy.absoluteFile) {
            defaultDownloadDir
        } else stored
    }

    private fun settingsFrom(p: Preferences) = AppSettings(
        themeMode = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        accent = p[K.accent]?.let { runCatching { ThemeAccent.valueOf(it) }.getOrNull() } ?: ThemeAccent.MINT,
        amoled = p[K.amoled] ?: false,
        dynamicColor = p[K.dynamic] ?: false,
        downloadDir = downloadDirectory(p[K.dir]),
        maxTasksWifi = p[K.wifiTasks] ?: 4,
        maxTasksMobile = p[K.mobileTasks] ?: 2,
        downloadParts = (p[K.downloadParts] ?: 8).coerceIn(1, 32),
        speedLimitKbps = p[K.speed] ?: 0,
        allowMobileData = p[K.mobileData] ?: true,
        notifyProgress = p[K.nProgress] ?: true,
        notifyCompleted = p[K.nCompleted] ?: true,
        notifyRecommended = p[K.nRecommended] ?: true,
        notifyTools = p[K.nTools] ?: true,
        toolbarNotification = p[K.toolbar] ?: false,
        vaultPin = p[K.pin],
        language = p[K.language] ?: "en",
        contentRegion = p[K.region] ?: "",
        playbackSpeed = p[K.playbackSpeed] ?: 1f,
        onboarded = p[K.onboarded] ?: false,
        analyticsEnabled = p[K.analytics] ?: true,
        playHistory = p[K.playHistory] ?: true,
        resumePlayback = p[K.resume] ?: true,
        seekStepSec = p[K.seekStep] ?: 10,
        holdSpeed = p[K.holdSpeed] ?: 2f,
        gestureBrightness = p[K.gBrightness] ?: true,
        gestureVolume = p[K.gVolume] ?: true,
        gestureSeek = p[K.gSeek] ?: true,
        gestureHoldSpeed = p[K.gHold] ?: true,
        gestureDoubleTap = p[K.gDoubleTap] ?: true,
        videoEndMode = p[K.endMode]?.let { runCatching { VideoEndMode.valueOf(it) }.getOrNull() } ?: AppSettings().videoEndMode,
        keepScreenOn = p[K.keepScreenOn] ?: true,
        autoSubtitles = p[K.autoSubtitles] ?: true,
        saveSubtitles = p[K.saveSubtitles] ?: true,
        subtitleLanguages = p[K.subtitleLanguages].orEmpty(),
        embedSubtitles = p[K.embedSubtitles] ?: false,
        musicDataSaver = p[K.musicDataSaver] ?: false,
        musicLyrics = p[K.musicLyrics] ?: true,
        reduceMeMotion = p[K.reduceMeMotion] ?: false,
        defaultQuality = p[K.defaultQuality] ?: "ASK",
        sponsorBlock = p[K.sponsorBlock] ?: true,
        pinnedFolders = p[K.pinnedFolders]?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty(),
        backgroundPlay = p[K.backgroundPlay] ?: true,
        autoPip = p[K.autoPip] ?: true,
        autoplayNext = p[K.autoplayNext] ?: true,
        showTrending = p[K.showTrending] ?: false,
        captionStyle = com.shslabs.shstube.core.model.CaptionStyle.decode(p[K.captionStyle]),
    )
}

val datastoreModule = module {
    single { createSettingsDataSource(this) }
}

internal expect fun createSettingsDataSource(scope: org.koin.core.scope.Scope): SettingsDataSource
