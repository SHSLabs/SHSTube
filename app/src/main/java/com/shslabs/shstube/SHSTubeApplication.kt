package com.shslabs.shstube

import android.app.ActivityManager
import android.app.Application
import android.content.Intent
import android.os.Build
import android.util.Log
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.analytics.Analytics
import com.shslabs.shstube.core.analytics.analyticsModule
import com.shslabs.shstube.core.common.CrashReports
import com.shslabs.shstube.crash.CrashActivity
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.data.dataModule
import com.shslabs.shstube.core.extractor.NewPipeMediaExtractor
import com.shslabs.shstube.core.extractor.detectCountry
import java.io.File
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.shslabs.shstube.core.download.DownloadManager
import com.shslabs.shstube.core.download.downloadModule
import com.shslabs.shstube.core.downloadsheet.downloadSheetModule
import com.shslabs.shstube.core.media.mediaModule
import com.shslabs.shstube.core.update.updateModule
import com.shslabs.shstube.core.ytdlp.YtDlpExtractor
import com.shslabs.shstube.core.ytdlp.ytDlpModule
import com.shslabs.shstube.di.featureModules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class SHSTubeApplication : Application(), SingletonImageLoader.Factory {
    // A startup chore that fails (a full disk, a broken engine) is reported, not a reason to close the app.
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
        Log.w("SHSTube", "Startup task failed", e)
        runCatching { get<Analytics>().recordError(e.withoutMessages()) }
    })

    override fun onCreate() {
        super.onCreate()
        // The crash screen runs in a process of its own: it only shows the saved report and must not start the app.
        if (isCrashProcess()) return
        CrashReports.install(this, ::showCrashScreen)
        startKoin {
            androidContext(this@SHSTubeApplication)
            modules(analyticsModule, updateModule, dataModule, downloadModule, mediaModule, downloadSheetModule, ytDlpModule)
            modules(featureModules)
        }
        get<DownloadManager>().start()
        appScope.launch {
            // Respect Settings → Privacy (crash reports + anonymous usage).
            val analytics = get<Analytics>()
            get<SettingsRepository>().settings.map { it.analyticsEnabled }.distinctUntilChanged().collect(analytics::setEnabled)
        }
        appScope.launch {
            val library = get<LibraryRepository>()
            library.purgeExpiredTrash()
            // Files already in the download folder (e.g. after a reinstall) show up in the library again.
            library.importFolder(get<SettingsRepository>().current().downloadDir)
        }
        // New-video alerts for followed channels: scheduled while the setting is on and something is followed.
        appScope.launch {
            kotlinx.coroutines.flow.combine(
                get<SettingsRepository>().settings.map { it.notifyRecommended },
                get<com.shslabs.shstube.core.data.SubscriptionRepository>().subscriptions.map { it.isNotEmpty() },
            ) { on, any -> on && any }.distinctUntilChanged().collect { com.shslabs.shstube.work.NewVideosJob.schedule(this@SHSTubeApplication, it) }
        }
        // Bulk downloads left unfinished when the app was closed carry on.
        appScope.launch { get<com.shslabs.shstube.core.downloadsheet.BulkDownloader>() }
        appScope.launch {
            // Unpack the site engine in the background, then refresh its site support every few days.
            val ytdlp = get<YtDlpExtractor>()
            ytdlp.init()
            val prefs = getSharedPreferences("engine", MODE_PRIVATE)
            // Daily check (cheap: a conditional request that returns 304 when nothing changed).
            if (System.currentTimeMillis() - prefs.getLong("updated", 0) > 24L * 60 * 60 * 1000) {
                ytdlp.update()?.let { prefs.edit().putLong("updated", System.currentTimeMillis()).putString("version", it).apply() }
            }
        }
        appScope.launch {
            get<SettingsRepository>().settings.map { it.contentRegion }.distinctUntilChanged().collect { region ->
                val country = region.ifBlank { detectCountry(this@SHSTubeApplication) }
                get<NewPipeMediaExtractor>().setRegion(java.util.Locale.getDefault().language.ifBlank { "en" }, country)
            }
        }
    }

    /** For crash reporting: messages can name files or addresses, which are never sent (PRIVACY.md). */
    private fun Throwable.withoutMessages(depth: Int = 0): Throwable =
        RuntimeException(javaClass.name, cause?.takeIf { depth < 5 }?.withoutMessages(depth + 1))
            .also { it.stackTrace = stackTrace }

    private fun showCrashScreen() {
        // Only over the app itself: a crash in the background is offered on the next open instead.
        val state = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (state.importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return
        startActivity(Intent(this, CrashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    private fun isCrashProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Application.getProcessName()
        else runCatching { File("/proc/self/cmdline").readText().substringBefore('\u0000') }.getOrDefault("")
        return name.endsWith(":crash")
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components { add(VideoFrameDecoder.Factory()) }
        .crossfade(true)
        .build()
}
