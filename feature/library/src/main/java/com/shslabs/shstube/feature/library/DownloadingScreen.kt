package com.shslabs.shstube.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadStatus
import com.shslabs.shstube.core.model.DownloadTask
import com.shslabs.shstube.core.ui.readableWidth
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun DownloadingScreen(onBack: () -> Unit) {
    val vm = koinViewModel<LibraryViewModel>()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val active = ui.active
    val speeds by vm.speeds.collectAsStateWithLifecycle()
    val chunks by vm.chunks.collectAsStateWithLifecycle()
    var cancel by remember { mutableStateOf<Long?>(null) }
    val anyRunning = active.any { it.status.isActive }
    val space = MaterialTheme.spacing
    Scaffold(topBar = {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().readableWidth()
                .padding(horizontal = space.lg, vertical = space.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space.sm),
        ) {
            DownloadAction(QtIcons.ArrowBack, "Back", onBack)
            Text(
                "Unfinished downloads (${active.size})", Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (active.isNotEmpty()) TextButton(
                onClick = { if (anyRunning) vm.pauseAll() else vm.resumeAll() },
                modifier = Modifier.heightIn(min = space.xxxxxl),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(if (anyRunning) "Pause all" else "Start all")
            }
        }
    }) { pad ->
        if (!ui.loaded) Column(Modifier.fillMaxSize().padding(pad).padding(space.lg)) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Loading downloads…", modifier = Modifier.padding(top = space.md))
        } else if (ui.error != null) Column(Modifier.fillMaxSize().padding(pad).padding(space.lg)) {
            Text(ui.error.orEmpty(), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = vm::reloadDownloads, shape = MaterialTheme.shapes.medium) { Text("Retry downloads") }
        } else if (active.isEmpty()) Box(
            Modifier.fillMaxSize().padding(pad).padding(bottom = LocalBottomBarHeight.current).readableWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(space.xxl),
                verticalArrangement = Arrangement.spacedBy(space.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(QtIcons.Downloading, null, Modifier.size(space.xxxxl), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Nothing downloading", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(
                    "Finished files are in the Downloads tab", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
        } else LazyColumn(
            Modifier.fillMaxSize().padding(pad).readableWidth(),
            contentPadding = PaddingValues(
                start = space.lg, end = space.lg, top = space.sm,
                bottom = space.xxl + LocalBottomBarHeight.current,
            ),
            verticalArrangement = Arrangement.spacedBy(space.md),
        ) {
            items(active, key = { it.id }) { t ->
                DownloadCard(
                    t, speeds[t.id] ?: 0, chunks[t.id].orEmpty(),
                    onPause = { vm.pause(t.id) }, onResume = { vm.resume(t.id) }, onCancel = { cancel = t.id },
                )
            }
        }
    }
    cancel?.let { id ->
        AlertDialog(
            onDismissRequest = { cancel = null },
            title = { Text("Cancel download?") },
            text = { Text("The partially downloaded file will be removed.") },
            shape = MaterialTheme.shapes.large,
            tonalElevation = QtDepth.Elevation,
            confirmButton = {
                TextButton(
                    onClick = { vm.delete(listOf(id)); cancel = null },
                    modifier = Modifier.heightIn(min = space.xxxxxl), shape = MaterialTheme.shapes.medium,
                ) { Text("Cancel download") }
            },
            dismissButton = {
                TextButton(
                    onClick = { cancel = null }, modifier = Modifier.heightIn(min = space.xxxxxl),
                    shape = MaterialTheme.shapes.medium,
                ) { Text("Keep downloading") }
            },
        )
    }
}

/** Download details stay above the actions so titles and status can wrap on small screens. */
@Composable
private fun DownloadCard(
    t: DownloadTask, speed: Long, chunks: List<com.shslabs.shstube.core.download.DownloadChunk>,
    onPause: () -> Unit, onResume: () -> Unit, onCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val space = MaterialTheme.spacing
    val failed = t.status == DownloadStatus.FAILED
    val indeterminate = t.status == DownloadStatus.MERGING || (t.status == DownloadStatus.RUNNING && t.totalBytes <= 0)
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(QtDepth.Border, cs.outline),
        colors = CardDefaults.outlinedCardColors(containerColor = cs.surfaceContainerLow),
        elevation = CardDefaults.outlinedCardElevation(defaultElevation = QtDepth.Elevation),
    ) {
        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.md)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(space.md),
            ) {
                Box(
                    Modifier.width(space.xxxxxl + space.xxl).aspectRatio(16f / 9f)
                        .clip(MaterialTheme.shapes.small).background(cs.surfaceContainerHigh)
                        .border(QtDepth.Border, cs.outline, MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when (t.type) {
                            ContentType.IMAGE -> QtIcons.Image
                            ContentType.AUDIO -> QtIcons.MusicNote
                            else -> QtIcons.Download
                        },
                        null, Modifier.size(space.xxl), tint = cs.onSurfaceVariant,
                    )
                    AsyncImage(t.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    Text(
                        t.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    DownloadSourceBadge(t)
                }
            }
            val progressModifier = Modifier.fillMaxWidth().semantics { contentDescription = "Download progress for ${t.title}" }
            if (indeterminate) LinearProgressIndicator(
                modifier = progressModifier, color = cs.primary, trackColor = cs.surfaceContainerHighest,
            ) else LinearProgressIndicator(
                progress = { t.progress }, modifier = progressModifier,
                color = if (failed) cs.error else cs.primary, trackColor = cs.surfaceContainerHighest,
            )
            Text(
                statusText(t, speed), style = MonoTextStyle,
                color = if (failed) cs.onErrorContainer else cs.onSurfaceVariant,
                modifier = if (failed) Modifier.background(cs.errorContainer, MaterialTheme.shapes.small).padding(space.sm) else Modifier,
            )
            if (t.status == DownloadStatus.RUNNING && chunks.isNotEmpty()) {
                val complete = chunks.count { it.totalBytes > 0 && it.downloadedBytes >= it.totalBytes }
                Text(
                    "Chunks: ${chunks.count { it.active }} active · $complete/${chunks.size} complete",
                    style = MonoTextStyle, color = cs.onSurfaceVariant,
                )
                Text(
                    chunks.joinToString(" · ") { chunk ->
                        val percent = if (chunk.totalBytes > 0) "${(chunk.downloadedBytes.toDouble() / chunk.totalBytes * 100).toInt().coerceIn(0, 100)}%" else "transferring"
                        "${chunk.index + 1}: $percent"
                    },
                    style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(space.sm),
            ) {
                Text(
                    if (!failed && !indeterminate && t.totalBytes > 0) "${(t.progress * 100).toInt()}%" else "",
                    style = MonoTextStyle, modifier = Modifier.weight(1f), color = cs.onSurface,
                )
                when (t.status) {
                    DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.WAITING_NETWORK ->
                        DownloadAction(QtIcons.Pause, "Pause ${t.title}", onPause)
                    DownloadStatus.PAUSED -> DownloadAction(QtIcons.Play, "Resume ${t.title}", onResume)
                    DownloadStatus.FAILED -> DownloadAction(QtIcons.Refresh, "Retry ${t.title}", onResume)
                    else -> Unit
                }
                DownloadAction(QtIcons.Close, "Cancel ${t.title}", onCancel)
            }
        }
    }
}

@Composable
private fun DownloadAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(MaterialTheme.spacing.xxxxxl).clip(MaterialTheme.shapes.medium),
    ) {
        Icon(icon, label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(MaterialTheme.spacing.xxl))
    }
}
