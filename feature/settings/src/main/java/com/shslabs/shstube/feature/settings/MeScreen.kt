package com.shslabs.shstube.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.data.SavedVideosRepository
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.data.music.MusicLibraryRepository
import com.shslabs.shstube.core.designsystem.MotionTokens
import com.shslabs.shstube.core.model.DownloadStatus
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.ui.readableWidth
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject

private data class ContactLink(val label: String, val value: String, val uri: String)

private val contactLinks = listOf(
    ContactLink("Email", "shslab.org@gmail.com", "mailto:shslab.org@gmail.com"),
    ContactLink("YouTube", "https://youtube.com/shslabs", "https://youtube.com/shslabs"),
    ContactLink("Facebook", "https://facebook.com/shslabs", "https://facebook.com/shslabs"),
    ContactLink("X", "https://x.com/shslabs_org", "https://x.com/shslabs_org"),
    ContactLink("Instagram", "https://instagram.com/shs_shobuj", "https://instagram.com/shs_shobuj"),
    ContactLink("GitHub", "https://github.com/shslabs", "https://github.com/shslabs"),
)

private data class PaymentDetails(val label: String, val value: String)

private val paymentDetails = listOf(
    PaymentDetails("USDT (TRC20)", "TH75J4zaMPwhyR3QxEFdwTCgU2Pp3yPUEr"),
    PaymentDetails("WebMoney WMT", "T202226490170"),
    PaymentDetails("WebMoney WMZ", "Z430378899900"),
    PaymentDetails("bKash (Local)", "01310211442"),
)

@Composable
fun MeScreen(onDownloads: () -> Unit, onSaved: () -> Unit, onPlaylists: () -> Unit, onHistory: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val spacing = MaterialTheme.spacing
    val bottomBarHeight = LocalBottomBarHeight.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val settings = koinInject<SettingsRepository>()
    val reduced by remember(settings) { settings.settings.map { it.reduceMeMotion }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = true)
    var linksVisible by rememberSaveable { mutableStateOf(true) }

    fun confirm(message: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }

    fun openLink(uri: String) {
        val intent = Intent(
            if (uri.startsWith("mailto:")) Intent.ACTION_SENDTO else Intent.ACTION_VIEW,
            Uri.parse(uri),
        )
        if (runCatching { context.startActivity(intent) }.isFailure) {
            confirm("No app can open this link.")
        }
    }

    fun copy(details: PaymentDetails) {
        val copied = runCatching {
            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
            clipboard.setPrimaryClip(ClipData.newPlainText(details.label, details.value))
        }.isSuccess
        confirm(if (copied) "${details.label} copied" else "Couldn't copy ${details.label}")
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        snackbarHost = {
            SnackbarHost(snackbar, Modifier.padding(bottom = bottomBarHeight + spacing.sm)) { data ->
                Surface(
                    modifier = Modifier.padding(horizontal = spacing.lg).semantics { liveRegion = LiveRegionMode.Polite },
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    tonalElevation = QtDepth.Elevation,
                    shadowElevation = QtDepth.Elevation,
                ) {
                    Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(spacing.lg))
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).readableWidth(),
            contentPadding = PaddingValues(
                start = spacing.lg,
                end = spacing.lg,
                top = spacing.lg,
                bottom = bottomBarHeight + spacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Me", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).semantics { heading() })
                    androidx.compose.material3.IconButton(onSettings) { Icon(QtIcons.Settings, "Open settings") }
                }
            }
            item { LibrarySummary(onDownloads, onSaved, onPlaylists, onHistory, reduced) }
            item { MeSectionHeading("Developer") }
            item {
                MeCard {
                    val accent by animateColorAsState(
                        if (linksVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        if (reduced) snap() else tween(MotionTokens.Short2, easing = MotionTokens.Easing), label = "Developer links",
                    )
                    Column(
                        Modifier.fillMaxWidth()
                            .semantics { stateDescription = if (linksVisible) "Expanded" else "Collapsed" }
                            .clickable(role = Role.Button, onClickLabel = if (linksVisible) "Hide developer links" else "Show developer links") {
                                linksVisible = !linksVisible
                            }.padding(spacing.xxl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        Image(
                            painterResource(R.drawable.jd_avatar),
                            contentDescription = "Photo of Sazzad Hussain Shobuj",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.border(QtDepth.Border, accent, MaterialTheme.shapes.large)
                                .padding(spacing.xs).size(spacing.xxxxxl).clip(MaterialTheme.shapes.medium),
                        )
                        Text(
                            "Sazzad Hussain Shobuj",
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                        )
                        Text("Developer · SHSLabs", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Icon(QtIcons.ExpandMore, null, Modifier.rotate(if (linksVisible) 180f else 0f))
                    }
                    Details(linksVisible, reduced) {
                        MeDivider()
                        MeActionRow("Company", "@Shslab-inc", QtIcons.OpenInNew, "Open company on GitHub") {
                            openLink("https://github.com/Shslab-inc")
                        }
                        MeDivider()
                        MeActionRow("Blog", "https://shslab.cyou", QtIcons.OpenInNew, "Open blog") {
                            openLink("https://shslab.cyou")
                        }
                        MeDivider()
                        MeActionRow("GitHub", "shslabs/SHSTube", QtIcons.OpenInNew, "Open GitHub repository") {
                            openLink("https://github.com/shslabs/SHSTube")
                        }
                    }
                }
            }
            item { MeSectionHeading("Contact") }
            item {
                MeCard {
                    contactLinks.forEachIndexed { index, link ->
                        if (index > 0) MeDivider()
                        MeActionRow(link.label, link.value, QtIcons.OpenInNew, "Open ${link.label}") {
                            openLink(link.uri)
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    MeSectionHeading("Support and payments")
                    Text(
                        "Tap a row to copy its details.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                MeCard {
                    paymentDetails.forEachIndexed { index, details ->
                        if (index > 0) MeDivider()
                        MeActionRow(details.label, details.value, QtIcons.ContentCopy, "Copy ${details.label}") {
                            copy(details)
                        }
                    }
                }
            }
        }
    }
}

private data class LibraryStats(val files: Int, val bytes: Long, val saved: Int, val favorites: Int, val listenedMs: Long)

@Composable
private fun Details(visible: Boolean, reduced: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible = visible,
        enter = if (reduced) EnterTransition.None else expandVertically(tween(MotionTokens.Short4, easing = MotionTokens.Easing)),
        exit = if (reduced) ExitTransition.None else shrinkVertically(tween(MotionTokens.Short4, easing = MotionTokens.Easing))) {
        Column { content() }
    }
}

@Composable
private fun LibrarySummary(onDownloads: () -> Unit, onSaved: () -> Unit, onPlaylists: () -> Unit, onHistory: () -> Unit, reduced: Boolean) {
    val library = koinInject<LibraryRepository>()
    val saved = koinInject<SavedVideosRepository>()
    val music = koinInject<MusicLibraryRepository>()
    val spacing = MaterialTheme.spacing
    var expanded by rememberSaveable { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    val stats by remember(library, saved, music, retry) {
        // A progress update for an unfinished transfer should not rescan all the completed files.
        val sizes = library.downloads.map { tasks ->
            tasks.filter { it.status == DownloadStatus.COMPLETED && !it.inVault && it.deletedAt == 0L }
                .map { it.filePath }.distinct()
        }.distinctUntilChanged().map { paths ->
            paths.mapNotNull { path -> java.io.File(path).takeIf { it.isFile && it.canRead() }?.length() }
        }.flowOn(kotlinx.coroutines.Dispatchers.IO)
        combine(sizes, saved.saved, music.favorites, music.recentPlays) { files, videos, favorites, plays ->
            LibraryStats(files.size, files.sum(), videos.size,
                favorites.size, plays.sumOf { it.listenedMs.coerceAtLeast(0) })
        }.distinctUntilChanged().flowOn(kotlinx.coroutines.Dispatchers.Default).catch { failed = true }
    }.collectAsStateWithLifecycle(initialValue = null)
    // Compose observes Android's animator duration scale, including the zero-motion setting.
    val rotation by animateFloatAsState(if (expanded) 180f else 0f,
        if (reduced) snap() else tween(MotionTokens.Short2, easing = MotionTokens.Easing), label = "Library details")
    MeCard {
        Row(Modifier.fillMaxWidth().sizeIn(minHeight = spacing.xxxxxl)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .clickable(role = Role.Button, onClickLabel = if (expanded) "Collapse library" else "Expand library") { expanded = !expanded }
            .padding(spacing.lg), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            Icon(QtIcons.LibraryMusic, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text("Your library", style = MaterialTheme.typography.titleLarge)
                Text(when {
                    failed -> "Could not load library totals"
                    stats == null -> "Reading this device…"
                    else -> "${Format.bytes(stats!!.bytes)} in downloads"
                }, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(QtIcons.ExpandMore, null, Modifier.rotate(rotation))
        }
        Details(expanded, reduced) {
                if (failed) androidx.compose.material3.TextButton({ failed = false; retry++ }, shape = MaterialTheme.shapes.medium) { Text("Retry library totals") }
                val totals = stats
                MeDivider()
                MeActionRow("Downloads", totals?.let { "Completed: ${it.files}" } ?: "On this device", QtIcons.Download, "Open downloads", onDownloads)
                MeDivider()
                MeActionRow("Watch later", totals?.let { "Saved: ${it.saved}" } ?: "Saved videos", QtIcons.PlayCircle, "Open saved videos", onSaved)
                MeDivider()
                MeActionRow("Music playlists", totals?.let { "Favorite songs: ${it.favorites}" } ?: "Saved playlists", QtIcons.MusicNote, "Open music playlists", onPlaylists)
                MeDivider()
                MeActionRow("Watch history", "Previously played videos", QtIcons.History, "Open watch history", onHistory)
                if (totals != null && totals.listenedMs > 0) {
                    MeDivider()
                    Text("Music in recent history · ${Format.durationMs(totals.listenedMs)}", Modifier.padding(spacing.lg), style = MonoTextStyle)
                }
        }
    }
}

@Composable
private fun MeSectionHeading(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

@Composable
private fun MeCard(content: @Composable () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = CardDefaults.outlinedCardElevation(
            defaultElevation = QtDepth.Elevation,
            pressedElevation = QtDepth.Elevation,
            focusedElevation = QtDepth.Elevation,
            hoveredElevation = QtDepth.Elevation,
            draggedElevation = QtDepth.Elevation,
            disabledElevation = QtDepth.Elevation,
        ),
        border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
    ) { content() }
}

@Composable
private fun MeDivider() {
    HorizontalDivider(thickness = QtDepth.Border, color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun MeActionRow(
    label: String,
    value: String,
    actionIcon: ImageVector,
    actionLabel: String,
    onClick: () -> Unit,
) {
    val spacing = MaterialTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth()
            .sizeIn(minWidth = spacing.xxxxxl, minHeight = spacing.xxxxxl)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = MaterialTheme.colorScheme.primary),
                role = Role.Button,
                onClickLabel = actionLabel,
                onClick = onClick,
            )
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(actionIcon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(spacing.xxl))
    }
}
