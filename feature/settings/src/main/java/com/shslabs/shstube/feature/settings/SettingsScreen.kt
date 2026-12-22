package com.shslabs.shstube.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.icon.BrandIcons
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.ThemeMode
import com.shslabs.shstube.core.ui.readableWidth
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

class SettingsActions(
    val downloadSettings: () -> Unit,
    val playerSettings: () -> Unit,
    val notificationSettings: () -> Unit,
    val theme: () -> Unit,
    val recycleBin: () -> Unit,
    val deletedHistory: () -> Unit,
    val statusSaver: () -> Unit,
    val vault: () -> Unit,
    val storageClean: () -> Unit,
    val largeFiles: () -> Unit,
    val appManager: () -> Unit,
    val region: () -> Unit,
    val about: () -> Unit,
)

@Composable
fun SettingsScreen(actions: SettingsActions) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    val trash by vm.trashCount.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val updates = org.koin.compose.koinInject<com.shslabs.shstube.core.update.UpdateManager>()
    val updateState by updates.state.collectAsStateWithLifecycle()
    val backup = org.koin.compose.koinInject<com.shslabs.shstube.core.data.BackupManager>()
    val catalog = org.koin.compose.koinInject<com.shslabs.shstube.core.data.music.TubeCatalog>()
    val backupScope = androidx.compose.runtime.rememberCoroutineScope()
    var crash by remember { mutableStateOf<String?>(null) }
    val log = remember(context) { context.noBackupFilesDir.resolve("last-crash.txt") }
    crash?.let { detail ->
        AlertDialog(onDismissRequest = { crash = null }, title = { Text("Last crash") },
            text = { Text(detail, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { crash = null }, shape = MaterialTheme.shapes.medium) { Text("Close") } },
            dismissButton = { TextButton(shape = MaterialTheme.shapes.medium, onClick = {
                backupScope.launch {
                    crash = if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { !log.exists() || log.delete() }) null else "Could not delete log"
                }
            }) { Text("Delete") } })
    }
    val backupOut = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        backupScope.launch {
            val ok = runCatching {
                val text = backup.export()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }
            }.isSuccess
            android.widget.Toast.makeText(context, if (ok) "Backup saved" else "Couldn't save the backup", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val backupIn = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        backupScope.launch {
            val r = runCatching {
                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                }
                backup.import(text)
            }
            android.widget.Toast.makeText(
                context, r.fold({ "Restored: " + it.summary() }, { it.message?.takeIf { m -> "SHS Tube" in m } ?: "That file isn't a SHS Tube backup" }),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }
    val updateSummary = when (updateState) {
        is com.shslabs.shstube.core.update.UpdateState.Checking -> "Checking…"
        is com.shslabs.shstube.core.update.UpdateState.UpToDate -> "You're on the latest version"
        is com.shslabs.shstube.core.update.UpdateState.Failed -> "Couldn't check. Tap to try again"
        is com.shslabs.shstube.core.update.UpdateState.Downloading -> (updateState as com.shslabs.shstube.core.update.UpdateState.Downloading)
            .let { d -> "Downloading update… " + if (d.total > 0) "${d.bytes * 100 / d.total}%" else "" }
        is com.shslabs.shstube.core.update.UpdateState.Installing -> "Installing update…"
        else -> "Version ${appVersion(context)}"
    }
    val spacing = MaterialTheme.spacing
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).readableWidth(),
            contentPadding = PaddingValues(bottom = spacing.xxl + LocalBottomBarHeight.current),
        ) {
            item {
                Text(
                    "Settings", style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.lg).semantics { heading() },
                )
            }
            item { GroupLabel("Downloads and subtitles") }
            item {
                SettingsGroup {
                    NavRow(QtIcons.Download, "Downloads", "Folder, speed, parallel parts and subtitle languages", onClick = actions.downloadSettings)
                }
            }
            item { GroupLabel("Playback and notifications") }
            item {
                SettingsGroup {
                    NavRow(QtIcons.PlayCircle, "Player", "Background play, autoplay, gestures, picture-in-picture", onClick = actions.playerSettings)
                    RowDivider()
                    NavRow(QtIcons.Notifications, "Notifications", onClick = actions.notificationSettings)
                }
            }
            item { GroupLabel("Music") }
            item {
                SettingsGroup {
                    SwitchRow("Use less data", if (s.musicDataSaver) "Prefer the lowest available audio bitrate" else "Prefer the highest available audio bitrate",
                        s.musicDataSaver, QtIcons.MusicNote) { enabled -> vm.update { it.copy(musicDataSaver = enabled) } }
                    RowDivider()
                    SwitchRow("Lyrics", "Show the lyrics button for YouTube Music songs", s.musicLyrics, QtIcons.Lyrics) { enabled ->
                        vm.update { it.copy(musicLyrics = enabled) }
                    }
                    RowDivider()
                    NavRow(QtIcons.Storage, "Clear music catalog cache", "Keep downloads, playlists, favorites and listening history") {
                        backupScope.launch {
                            val result = try { catalog.clearMetadataCache(); "Music catalog cache cleared" }
                                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                catch (_: Exception) { "Could not clear music catalog cache" }
                            android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            item { GroupLabel("Appearance and content") }
            item {
                SettingsGroup {
                    NavRow(QtIcons.Palette, "Appearance", trailing = when (s.themeMode) {
                        ThemeMode.SYSTEM -> "System"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark"
                    }, onClick = actions.theme)
                    RowDivider()
                    SwitchRow("Reduce motion", "Turn off transitions on the Me tab", s.reduceMeMotion, QtIcons.ExpandMore) { value ->
                        vm.update { it.copy(reduceMeMotion = value) }
                    }
                    RowDivider()
                    NavRow(QtIcons.Public, "Content region", trailing = s.contentRegion.ifBlank { "Auto" }, onClick = actions.region)
                    RowDivider()
                    SwitchRow("Recommended on home", "Show videos picked for you (or trending) on the Home tab", s.showTrending, QtIcons.TrendingUp) { v ->
                        vm.update { it.copy(showTrending = v) }
                    }
                }
            }
            item { GroupLabel("Files and recovery") }
            item {
                SettingsGroup {
                    NavRow(QtIcons.RestoreFromTrash, "Recover deleted files", trailing = if (trash > 0) "$trash" else null, onClick = actions.recycleBin)
                    RowDivider()
                    NavRow(QtIcons.History, "Deleted downloads", "Download again anything no longer on this phone", onClick = actions.deletedHistory)
                    RowDivider()
                    NavRow(BrandIcons.WhatsApp, "WhatsApp status saver", onClick = actions.statusSaver)
                    RowDivider()
                    NavRow(QtIcons.Lock, "Vault", "Hide private files behind a PIN", onClick = actions.vault)
                }
            }
            item { GroupLabel("Storage and apps") }
            item {
                SettingsGroup {
                    NavRow(QtIcons.CleaningServices, "Free up space", "Temporary files and cache", onClick = actions.storageClean)
                    RowDivider()
                    NavRow(QtIcons.FolderZip, "Large files", "Find big videos, music and photos", onClick = actions.largeFiles)
                    RowDivider()
                    NavRow(QtIcons.Apps, "App uninstaller", onClick = actions.appManager)
                }
            }
            item { GroupLabel("Browser and ad blocking") }
            item { BrowserPreferences() }
            item { GroupLabel("Privacy") }
            item {
                SettingsGroup {
                    SwitchRow(
                        "Share crash reports & usage", "Anonymous: never URLs, titles, searches or files. See PRIVACY.md",
                        s.analyticsEnabled, QtIcons.Shield,
                    ) { v -> vm.update { it.copy(analyticsEnabled = v) } }
                }
            }
            // Moving to another phone: history, playlists, subscriptions, watch later and settings in one file.
            item { GroupLabel("Data, backup and diagnostics") }
            item {
                SettingsGroup {
                    NavRow(QtIcons.Info, "Crash log", "Last uncaught exception on this device") {
                        backupScope.launch {
                            crash = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching { if (log.exists()) log.readText() else "No crashes recorded" }.getOrDefault("Could not read log")
                            }
                        }
                    }
                    RowDivider()
                    NavRow(QtIcons.Download, "Back up to a file", "History, playlists, subscriptions, watch later, settings") {
                        backupOut.launch("shs-tube-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".json")
                    }
                    RowDivider()
                    NavRow(QtIcons.Restore, "Restore from a file", "Adds them to this phone; nothing here is deleted") {
                        backupIn.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                    }
                }
            }
            item { GroupLabel("About and updates") }
            item {
                SettingsGroup {
                    NavRow(QtIcons.Feedback, "Feedback") {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:shslab.org@gmail.com"))
                            .putExtra(Intent.EXTRA_SUBJECT, "SHS Tube feedback"), "Send feedback"))
                    }
                    RowDivider()
                    NavRow(QtIcons.Share, "Share SHS Tube") {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(
                            Intent.EXTRA_TEXT, "Download videos and music with SHS Tube: https://github.com/shslabs/SHSTube",
                        ), "Share SHS Tube"))
                    }
                    RowDivider()
                    NavRow(QtIcons.Downloading, "Check for updates", updateSummary) { updates.checkOrShow() }
                    RowDivider()
                    NavRow(QtIcons.Info, "About", trailing = "v" + appVersion(context), onClick = actions.about)
                }
            }
        }
    }
}

fun appVersion(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
