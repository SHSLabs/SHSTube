package com.shslabs.shstube.share

import androidx.compose.runtime.key
import com.shslabs.shstube.feature.browser.BrowserScreen
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.MainActivity
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.ui.AppTheme
import com.shslabs.shstube.core.downloadsheet.DownloadSheetController
import com.shslabs.shstube.core.downloadsheet.DownloadSheetHost
import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.core.model.ThemeMode
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject

/**
 * Target of "Share → QuickTube" from YouTube, Facebook, TikTok, etc.
 * Shows only the format picker over the current app; the download continues in the background.
 */
class ShareActivity : ComponentActivity() {
    private val sheet: DownloadSheetController by inject()
    private val settings: SettingsRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (!openFrom(intent)) return
        setContent {
            val s by settings.settings.collectAsStateWithLifecycle(AppSettings())
            val target by sheet.target.collectAsStateWithLifecycle()
            AppTheme(s) {
                deep?.let { (url, run) ->
                    key(run) {
                        Box(Modifier.fillMaxSize().alpha(0f)) {
                            BrowserScreen(
                                startUrl = url, autoDownload = true, silent = true, stateKey = "share-$run",
                                onClose = {}, onOpenVideo = {}, onOpenHistory = {}, onOpenBookmarks = {},
                            )
                        }
                        // The page is invisible: never let a tap reach it.
                        Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
                    }
                }
                DownloadSheetHost(onOpenInBrowser = ::openInApp, onDeepSearch = { deep = it to ++deepRuns }, onOpenExisting = ::openDownload)
            }
            // Sheet closed (downloaded or dismissed) → return to the app the user came from.
            LaunchedEffect(target) { if (target == null) finish() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /**
     * Same detection as a pasted link (which opens in the QuickTube browser), but invisible and muted behind
     * the sheet, so sharing finds every video pasting would, without leaving the other app.
     */
    private var deep by mutableStateOf<Pair<String, Int>?>(null)
    private var deepRuns = 0

    private fun openFrom(intent: Intent): Boolean {
        // A new share replaces the last one entirely: its invisible page must not reopen the sheet later.
        deep = null
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        // A shared list of links: bulk download, all of them into one folder.
        val all = text?.let(Urls::extractUrls).orEmpty()
        if (all.size > 1) {
            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_BULK, all.joinToString("\n")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return false
        }
        val url = Urls.extractUrl(text)
        if (url == null) {
            Toast.makeText(this, "No link found to download", Toast.LENGTH_SHORT).show()
            finish()
            return false
        }
        get<com.shslabs.shstube.core.analytics.Analytics>().event(com.shslabs.shstube.core.analytics.Events.SHARE_TO_DOWNLOAD)
        // A shared playlist or channel opens in QuickTube itself (its page, where any or all videos can be downloaded):
        // there's no single video for the sheet to show.
        val kind = get<com.shslabs.shstube.core.data.MediaRepository>().linkKind(Urls.normalize(url))
        if (kind == com.shslabs.shstube.core.model.ItemKind.PLAYLIST || kind == com.shslabs.shstube.core.model.ItemKind.CHANNEL) {
            startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return false
        }
        // Instagram posts (photos and carousels too) are read from the post in the invisible browser straight away.
        if (com.shslabs.shstube.core.extractor.InstagramReader.shortcode(url) != null) {
            sheet.openDirect(com.shslabs.shstube.core.downloadsheet.SheetTarget.Page(url, browserFirst = true))
        } else sheet.open(url)
        return true
    }

    /** "Open" in the "already downloaded" dialog: QuickTube's Play tab (or Downloading, if still in progress). */
    private fun openDownload(task: com.shslabs.shstube.core.model.DownloadTask) {
        val done = task.status == com.shslabs.shstube.core.model.DownloadStatus.COMPLETED
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("open", if (done) "play:${task.id}" else "downloads"),
        )
        finish()
    }

    fun openInApp(url: String) {
        startActivity(
            Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse(url))
                .putExtra(MainActivity.EXTRA_SHOW_SHEET, true),
        )
        finish()
    }
}
