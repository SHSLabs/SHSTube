package com.shslabs.shstube

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.analytics.Analytics
import com.shslabs.shstube.core.analytics.analyticsModule
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.data.dataModule
import com.shslabs.shstube.core.extractor.NewPipeMediaExtractor
import com.shslabs.shstube.core.extractor.detectCountry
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
    // SupervisorJob isolates sibling work, but a failed launch still reaches Android's fatal
    // exception handler without a handler of its own (e.g. a rejected JobScheduler request).
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, failure ->
        android.util.Log.e("SHSTube", "Background initialization failed: ${failure.javaClass.name}")
    })

    override fun onCreate() {
        super.onCreate()
        installCrashLog()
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
            runCatching { library.purgeExpiredTrash() }
            // Files already in the download folder (e.g. after a reinstall) show up in the library again.
            runCatching { library.importFolder(get<SettingsRepository>().current().downloadDir) }
                .onFailure { android.util.Log.w("Library", "Download directory unavailable", it) }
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

    private fun installCrashLog() {
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                // Exclude exception messages, which may contain signed URLs or private paths.
                runCatching {
                    noBackupFilesDir.resolve("last-crash.txt").bufferedWriter().use { out ->
                        out.appendLine("${java.util.Date()} · Android ${android.os.Build.VERSION.SDK_INT}")
                        generateSequence(error) { it.cause }.take(5).forEach { cause ->
                            out.appendLine(cause.javaClass.name)
                            cause.stackTrace.take(32).forEach { out.appendLine(it.toString()) }
                        }
                    }
                }
            } finally { previous.uncaughtException(thread, error) }
        }
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components { add(VideoFrameDecoder.Factory()) }
        .crossfade(true)
        .build()
}
