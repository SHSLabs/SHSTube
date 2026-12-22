package com.shslabs.shstube.feature.settings

import com.shslabs.shstube.core.ui.readableWidth
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import org.koin.compose.viewmodel.koinViewModel
import java.util.Locale

private fun speedLabel(kbps: Int) = when {
    kbps <= 0 -> "Unlimited"
    kbps >= 1024 -> "${kbps / 1024} MB/s"
    else -> "$kbps KB/s"
}

private val speedSteps = listOf(0, 128, 256, 512, 1024, 2048, 5120)

@Composable
fun DownloadSettingsScreen(onBack: () -> Unit) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<String?>(null) }
    Scaffold(topBar = { SettingsTopBar("Download settings", onBack) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).readableWidth()
                .verticalScroll(rememberScrollState()).padding(bottom = MaterialTheme.spacing.xxl),
        ) {
            GroupLabel("Storage")
            SettingsGroup {
                val context = androidx.compose.ui.platform.LocalContext.current
                NavRow(QtIcons.Folder, "Download path", remember(s.downloadDir) { folderLabel(context, s.downloadDir) }) { dialog = "path" }
            }
            GroupLabel("Downloads")
            SettingsGroup {
                NavRow(QtIcons.Hd, "Default quality", qualityLabel(s.defaultQuality)) { dialog = "quality" }
            }
            GroupLabel("Subtitles")
            SettingsGroup {
                SwitchRow("Save subtitles", "YouTube videos come with their captions (.srt) when they have them", s.saveSubtitles, QtIcons.Subtitles) { v ->
                    vm.update { it.copy(saveSubtitles = v) }
                }
                NavRow(QtIcons.ClosedCaption, "Preferred languages", s.subtitleLanguages.ifBlank { "Automatic" }) { dialog = "languages" }
                if (s.saveSubtitles) {
                    RowDivider()
                    SwitchRow("Embed MP4 subtitles", "Add selectable text tracks when supported. Keeps the SRT files and needs space for a temporary video copy.", s.embedSubtitles, QtIcons.Subtitles) { v ->
                        vm.update { it.copy(embedSubtitles = v) }
                    }
                }
            }
            GroupLabel("Network")
            SettingsGroup {
                NavRow(QtIcons.Downloading, "Max download tasks", "Wi-Fi: ${s.maxTasksWifi} tasks · Mobile data: ${s.maxTasksMobile} tasks") { dialog = "tasks" }
                RowDivider()
                NavRow(QtIcons.Downloading, "Parts per download", "Up to ${s.downloadParts} parallel parts · Fewer for small files") { dialog = "parts" }
                RowDivider()
                NavRow(QtIcons.Speed, "Download speed limit", speedLabel(s.speedLimitKbps)) { dialog = "speed" }
                RowDivider()
                SwitchRow("Download via mobile data", "Media will be downloaded using cellular data", s.allowMobileData, QtIcons.SignalCellular) { v ->
                    vm.update { it.copy(allowMobileData = v) }
                }
            }
        }
    }
    when (dialog) {
        "path" -> FolderPickerDialog(s.downloadDir, onPick = { p -> vm.update { it.copy(downloadDir = p) }; dialog = null }, onDismiss = { dialog = null })
        "quality" -> AlertDialog(
            onDismissRequest = { dialog = null },
                modifier = Modifier.border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraLarge),
                shape = MaterialTheme.shapes.extraLarge,
                tonalElevation = QtDepth.Elevation,
            title = { Text("Default quality") },
            text = {
                Column {
                    Text("The format the download sheet starts on. You can still pick another one.", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = MaterialTheme.spacing.sm))
                    qualityChoices.forEach { q -> RadioRow(qualityLabel(q), s.defaultQuality == q) { vm.update { it.copy(defaultQuality = q) }; dialog = null } }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Close") } },
        )
        "tasks" -> {
            var wifi by remember { mutableFloatStateOf(s.maxTasksWifi.toFloat()) }
            var mobile by remember { mutableFloatStateOf(s.maxTasksMobile.toFloat()) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                modifier = Modifier.border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraLarge),
                shape = MaterialTheme.shapes.extraLarge,
                tonalElevation = QtDepth.Elevation,
                title = { Text("Max download tasks") },
                text = {
                    Column {
                        Text("Wi-Fi: ${wifi.toInt()} tasks")
                        Slider(wifi, { wifi = it }, valueRange = 1f..8f, steps = 6)
                        Text("Mobile data: ${mobile.toInt()} tasks")
                        Slider(mobile, { mobile = it }, valueRange = 1f..8f, steps = 6)
                        Text("Notice: Turning up this number might slow down your phone.", style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = { TextButton(onClick = { vm.update { it.copy(maxTasksWifi = wifi.toInt(), maxTasksMobile = mobile.toInt()) }; dialog = null }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
            )
        }
        "languages" -> {
            var codes by remember { mutableStateOf(s.subtitleLanguages) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text("Preferred subtitle languages") },
                text = { androidx.compose.material3.OutlinedTextField(codes, { codes = it.take(256) },
                    label = { Text("Language codes, e.g. en, bn, es") }, supportingText = { Text("Leave blank for automatic selection") }) },
                confirmButton = { TextButton({ vm.update { it.copy(subtitleLanguages = codes.trim()) }; dialog = null }) { Text("Save") } })
        }
        "parts" -> AlertDialog(
            onDismissRequest = { dialog = null },
            modifier = Modifier.border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraLarge),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = QtDepth.Elevation,
            title = { Text("Parts per download") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Applied to new downloads. Small files use fewer parts; servers without range support use one stream.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = MaterialTheme.spacing.sm),
                    )
                    var parts by remember { mutableFloatStateOf(s.downloadParts.toFloat()) }
                    Text("Maximum parts: ${parts.toInt()}")
                    Slider(parts, { parts = kotlin.math.round(it) }, valueRange = 1f..32f, steps = 30,
                        onValueChangeFinished = { vm.update { it.copy(downloadParts = parts.toInt()) } })
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Close") } },
        )
        "speed" -> {
            var idx by remember { mutableFloatStateOf(speedSteps.indexOf(s.speedLimitKbps).coerceAtLeast(0).toFloat()) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                modifier = Modifier.border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraLarge),
                shape = MaterialTheme.shapes.extraLarge,
                tonalElevation = QtDepth.Elevation,
                title = { Text("Download speed limit") },
                text = {
                    Column {
                        Text("If your phone gets slow while downloading, please reduce the limit.", style = MaterialTheme.typography.bodySmall)
                        Text(speedLabel(speedSteps[idx.toInt()]), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = MaterialTheme.spacing.md))
                        Slider(idx, { idx = it }, valueRange = 0f..(speedSteps.size - 1).toFloat(), steps = speedSteps.size - 2)
                    }
                },
                confirmButton = { TextButton(onClick = { vm.update { it.copy(speedLimitKbps = speedSteps[idx.toInt()]) }; dialog = null }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
            )
        }
    }
}

private val qualityChoices = listOf("ASK", "P360", "P1080", "BEST", "AUDIO", "MP3")

private fun qualityLabel(q: String) = when (q) {
    "P360" -> "Fast (360p)"
    "P1080" -> "Full HD (1080p)"
    "BEST" -> "Best available (up to 4K)"
    "AUDIO" -> "Music (M4A)"
    "MP3" -> "Music (MP3)"
    else -> "High quality (720p)"
}

@Composable
fun NotificationSettingsScreen(onBack: () -> Unit) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    Scaffold(topBar = { SettingsTopBar("Notifications", onBack) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).readableWidth()
                .verticalScroll(rememberScrollState()).padding(bottom = MaterialTheme.spacing.xxl),
        ) {
            NotificationPermissionBanner()
            GroupLabel("Download notifications")
            SettingsGroup {
                SwitchRow("Download progress", "Show each download's progress (off: one quiet line while downloading)", s.notifyProgress, QtIcons.Downloading) { v -> vm.update { it.copy(notifyProgress = v) } }
                RowDivider()
                SwitchRow("Download completed", "Notify me when download is complete", s.notifyCompleted, QtIcons.CheckCircle) { v -> vm.update { it.copy(notifyCompleted = v) } }
            }
            GroupLabel("Subscriptions")
            SettingsGroup {
                SwitchRow("New videos", "Notify me when channels I follow upload (checked a few times a day)", s.notifyRecommended, QtIcons.Notifications) { v -> vm.update { it.copy(notifyRecommended = v) } }
            }
        }
    }
}

@Composable
fun ThemeSettingsScreen(onBack: () -> Unit) = AppearanceScreen(onBack)

@Composable
fun RegionScreen(onBack: () -> Unit) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    val countries = remember {
        listOf("") + Locale.getISOCountries().sortedBy { Locale("", it).displayCountry }
    }
    Scaffold(topBar = { SettingsTopBar("Content region", onBack) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).readableWidth()) {
            item {
                Text("Trending and music feeds follow this region. Pull to refresh the feed after changing it.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(MaterialTheme.spacing.lg))
            }
            items(countries) { c ->
                RadioRow(if (c.isEmpty()) "Auto (SIM / network)" else Locale("", c).displayCountry, s.contentRegion == c) {
                    vm.update { it.copy(contentRegion = c) }
                }
            }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val spacing = MaterialTheme.spacing
    Scaffold(topBar = { SettingsTopBar("About", onBack) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).readableWidth().verticalScroll(rememberScrollState()).padding(spacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(spacing.lg),
        ) {
            Text("SHS Tube", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            Text("Developed by SHSLabs", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Version ${appVersion(context)}", style = com.shslabs.shstube.core.designsystem.MonoTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "Search, watch and download videos and music from YouTube and the web. " +
                    "Share any link to SHS Tube to download without leaving the app you're in.",
                textAlign = TextAlign.Center,
            )
            Text("Open-source software", style = MaterialTheme.typography.titleSmall)
            Text(
                "NewPipe Extractor and InnerTubeX (GPLv3) · adblock-rust (MPL 2.0) · Ktor (Apache 2.0) · " +
                    "AndroidX Media3, Room, Navigation, DataStore (Apache 2.0) · Koin (Apache 2.0) · " +
                    "Coil (Apache 2.0) · OkHttp (Apache 2.0) · Kotlin Coroutines & Serialization (Apache 2.0)",
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Only download content you have the right to save. Respect the terms of the sites you use.",
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


/** Shown when app notifications are blocked; rechecks after returning from system settings. */
@Composable
fun NotificationPermissionBanner() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        granted = androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose {}
    }
    if (granted) return
    val spacing = MaterialTheme.spacing
    Surface(
        modifier = Modifier.padding(spacing.lg).fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.error),
        tonalElevation = QtDepth.Elevation,
        shadowElevation = QtDepth.Elevation,
    ) {
        Column(Modifier.padding(spacing.lg), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(spacing.sm)) {
            Text("Notifications are off", style = MaterialTheme.typography.titleSmall)
            Text("Allow notifications to see download progress and completion alerts", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = {
                val intent = if (android.os.Build.VERSION.SDK_INT >= 26) {
                    android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                } else {
                    android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${context.packageName}"))
                }
                context.startActivity(intent)
            }) { Text("Open notification settings") }
        }
    }
}
