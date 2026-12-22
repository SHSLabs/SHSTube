package com.shslabs.shstube.feature.library

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.common.Permissions
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.MotionTokens
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.ContentType
import com.shslabs.shstube.core.model.DownloadStatus
import com.shslabs.shstube.core.model.DownloadTask
import com.shslabs.shstube.core.ui.ConfirmDialog
import com.shslabs.shstube.core.ui.EmptyBox
import com.shslabs.shstube.core.ui.TextInputDialog
import com.shslabs.shstube.core.ui.readableWidth
import org.koin.compose.viewmodel.koinViewModel
import java.io.File

/** The bottom Downloads destination uses the same records and actions as feature downloads. */
@Composable
fun LibraryScreen(
    onOpenDownloading: () -> Unit,
    onOpenPlayer: () -> Unit,
    /** Opens a downloaded file (by MediaStore id) in the app's main player. */
    onOpenMedia: (Long) -> Unit,
    onOpenSource: (String) -> Unit,
    /** Saved / Watch later list. */
    onOpenSaved: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenImage: (Long) -> Unit = onOpenMedia,
) {
    val vm = koinViewModel<LibraryViewModel>()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val speeds by vm.speeds.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val space = MaterialTheme.spacing
    var selection by remember { mutableStateOf<Set<Long>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<DownloadTask?>(null) }
    var renameFor by remember { mutableStateOf<DownloadTask?>(null) }
    var confirmDelete by remember { mutableStateOf<List<Long>?>(null) }

    val open: (DownloadTask) -> Unit = { task ->
        if (task.type == ContentType.OTHER) FileActions.openWith(context, task)
        else vm.open(
            task, if (task.type == ContentType.IMAGE) onOpenImage else onOpenMedia, onOpenPlayer,
            onUnavailable = { Toast.makeText(context, "Couldn't open this file", Toast.LENGTH_SHORT).show() },
        )
    }
    // Re-import files after a reinstall without changing existing download records or their source.
    val scan = {
        vm.importExisting { n ->
            Toast.makeText(
                context, when {
                    n < 0 -> "Couldn't read the download folder"
                    n > 0 -> "Found $n files"
                    else -> "No downloaded files found"
                }, Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val mediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { scan() }
    LifecycleResumeEffect(Unit) { vm.recheckFiles(); onPauseOrDispose { } }
    BackHandler(selection != null || searching) { selection = null; searching = false; vm.query.value = "" }

    Column(modifier.fillMaxSize().statusBarsPadding().readableWidth()) {
        val sel = selection
        AnimatedContent(
            when { sel != null -> 1; searching -> 2; else -> 0 },
            transitionSpec = {
                fadeIn(tween(MotionTokens.Short2, easing = MotionTokens.Easing)) togetherWith
                    fadeOut(tween(MotionTokens.Short2, easing = MotionTokens.Easing))
            }, label = "download header",
        ) { mode ->
            when (mode) {
                1 -> Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LibraryAction(QtIcons.Close, "Cancel selection", { selection = null })
                        Text("${selection.orEmpty().size} selected", style = MaterialTheme.typography.titleLarge)
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = space.sm)) {
                        item {
                            val selected = selection.orEmpty()
                            Row {
                                LibraryAction(QtIcons.SelectAll, "Select all downloads", {
                                    selection = if (selected.size == ui.done.size) emptySet() else ui.done.map { it.id }.toSet()
                                })
                                LibraryAction(QtIcons.Share, "Share selected downloads", {
                                    FileActions.share(context, ui.done.filter { it.id in selected })
                                }, enabled = selected.isNotEmpty())
                                LibraryAction(QtIcons.Lock, "Move selected downloads to vault", {
                                    vm.toVault(selected.toList()); selection = null
                                    Toast.makeText(context, "Moved to vault", Toast.LENGTH_SHORT).show()
                                }, enabled = selected.isNotEmpty())
                                LibraryAction(QtIcons.Delete, "Delete selected downloads", {
                                    confirmDelete = selected.toList()
                                }, enabled = selected.isNotEmpty(), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                2 -> Row(
                    Modifier.fillMaxWidth().padding(horizontal = space.sm, vertical = space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LibraryAction(QtIcons.ArrowBack, "Close search", { searching = false; vm.query.value = "" })
                    TextField(
                        ui.query, { vm.query.value = it }, Modifier.weight(1f),
                        label = { Text("Search downloads") }, singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                        shape = MaterialTheme.shapes.medium,
                    )
                }
                else -> Column {
                    Text(
                        "Downloads", style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.padding(start = space.lg, top = space.md).semantics { heading() },
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = space.sm)) {
                        LibraryAction(QtIcons.BookmarkBorder, "Watch later", onOpenSaved)
                        Spacer(Modifier.weight(1f))
                        LibraryAction(QtIcons.Search, "Search downloads", { searching = true })
                        LibraryAction(QtIcons.Checklist, "Select downloads", { selection = emptySet() }, enabled = ui.done.isNotEmpty())
                    }
                }
            }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = space.lg + LocalBottomBarHeight.current),
        ) {
            if (ui.active.isNotEmpty() && sel == null) item(key = "active") {
                val task = ui.active.first()
                ActiveCard(task, ui.active.size, speeds[task.id] ?: 0, onOpenDownloading)
            }
            if (sel == null) item(key = "categories") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = space.lg, vertical = space.sm),
                    horizontalArrangement = Arrangement.spacedBy(space.sm),
                ) {
                    items(LibraryFilter.entries, key = { it.name }) { filter ->
                        FilterChip(
                            selected = ui.filter == filter,
                            onClick = { vm.filter.value = filter },
                            modifier = Modifier.heightIn(min = space.xxxxxl),
                            shape = MaterialTheme.shapes.medium,
                            label = {
                                Row(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                                    Text(filter.label)
                                    Text("${ui.counts[filter] ?: 0}", style = MonoTextStyle)
                                }
                            },
                        )
                    }
                }
            }
            if (!ui.loaded) item(key = "loading") {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(space.lg))
            }
            ui.error?.let { error -> item(key = "error") {
                Column(Modifier.fillMaxWidth().padding(space.lg)) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = vm::reloadDownloads, shape = MaterialTheme.shapes.medium) { Text("Retry downloads") }
                }
            } }
            if (ui.loaded && ui.error == null && ui.done.isEmpty()) item(key = "empty") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyBox(
                        when {
                            ui.query.isNotBlank() -> "No matches"
                            ui.filter == LibraryFilter.ALL -> "No downloads yet"
                            else -> "No ${ui.filter.label.lowercase()} downloads"
                        },
                        if (ui.query.isNotBlank()) "Try another name" else "Downloaded files from all sources appear here",
                        Modifier.fillMaxWidth().padding(top = space.xxxxxl), QtIcons.Download,
                    )
                    if (ui.query.isBlank() && ui.filter == LibraryFilter.ALL) TextButton(
                        onClick = {
                            if (Permissions.mediaUsable(context)) scan() else mediaLauncher.launch(Permissions.mediaRead)
                        },
                        modifier = Modifier.heightIn(min = space.xxxxxl), shape = MaterialTheme.shapes.medium,
                    ) { Text("Find my downloads") }
                }
            }
            if (ui.done.isNotEmpty()) item(key = "count") {
                Text(
                    "${ui.done.size} file${if (ui.done.size == 1) "" else "s"} · ${Format.bytes(ui.done.sumOf { it.totalBytes.coerceAtLeast(0) })}",
                    style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = space.lg, vertical = space.sm),
                )
            }
            items(ui.done, key = { it.id }) { task ->
                DoneRow(
                    task, watched = ui.watched[task.filePath], selected = sel?.contains(task.id),
                    onClick = {
                        if (sel != null) selection = if (task.id in sel) sel - task.id else sel + task.id
                        else open(task)
                    },
                    onLongClick = { if (sel == null) selection = setOf(task.id) },
                    onMore = { menuFor = task },
                )
            }
        }
    }
    menuFor?.let { task ->
        ItemMenu(
            task, onDismiss = { menuFor = null }, onOpen = { open(task) },
            onVault = { vm.toVault(listOf(task.id)); Toast.makeText(context, "Moved to vault", Toast.LENGTH_SHORT).show() },
            onConvert = {
                Toast.makeText(context, "Converting…", Toast.LENGTH_SHORT).show()
                vm.convertToAudio(task) { ok -> Toast.makeText(context, if (ok) "Saved as audio" else "Conversion failed", Toast.LENGTH_SHORT).show() }
            },
            onListen = {
                vm.open(task, onOpenMedia, onOpenPlayer, audioOnly = true,
                    onUnavailable = { Toast.makeText(context, "Couldn't open this file", Toast.LENGTH_SHORT).show() })
            },
            onShare = { FileActions.share(context, listOf(task)) },
            onOpenWith = { FileActions.openWith(context, task) },
            onRename = { renameFor = task }, onDelete = { confirmDelete = listOf(task.id) },
            onSource = { task.pageUrl?.let(onOpenSource) },
        )
    }
    renameFor?.let { task ->
        TextInputDialog("Rename", task.title, "File name", "Save", onConfirm = { name ->
            vm.rename(task.id, name) { ok -> if (!ok) Toast.makeText(context, "Couldn't rename", Toast.LENGTH_SHORT).show() }
        }, onDismiss = { renameFor = null })
    }
    confirmDelete?.let { ids ->
        ConfirmDialog(
            "Delete ${if (ids.size > 1) "${ids.size} files" else "file"}?",
            "Deleted files stay in the recycle bin for 30 days.", "Delete",
            onConfirm = { vm.delete(ids); selection = null }, onDismiss = { confirmDelete = null },
        )
    }
}

/** Retains the shared progress API; the indicator uses semantic theme colors, not a gradient. */
@Composable
fun GradientProgress(progress: Float, modifier: Modifier = Modifier, indeterminate: Boolean = false) {
    if (indeterminate) LinearProgressIndicator(modifier = modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = modifier.fillMaxWidth())
}

@Composable
private fun ActiveCard(task: DownloadTask, count: Int, speed: Long, onClick: () -> Unit) {
    val space = MaterialTheme.spacing
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = space.lg, vertical = space.sm),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.outlinedCardElevation(defaultElevation = QtDepth.Elevation),
    ) {
        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Unfinished downloads ($count)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Icon(QtIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(task.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            DownloadSourceBadge(task)
            GradientProgress(task.progress, indeterminate = task.status == DownloadStatus.MERGING || (task.status == DownloadStatus.RUNNING && task.totalBytes <= 0))
            if (task.totalBytes > 0 && task.status == DownloadStatus.RUNNING) Text(
                "${(task.progress * 100).toInt()}%", style = MonoTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                statusText(task, speed), style = MonoTextStyle,
                color = if (task.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One size unit when transferred and total bytes share it, so the status fits small screens. */
private fun compactProgress(done: Long, total: Long?): String {
    val downloaded = Format.bytes(done)
    if (total == null) return downloaded
    val size = Format.bytes(total)
    return if (downloaded.substringAfterLast(' ') == size.substringAfterLast(' ')) {
        downloaded.substringBeforeLast(' ') + " / " + size
    } else "$downloaded / $size"
}

fun statusText(task: DownloadTask, speed: Long): String = when (task.status) {
    DownloadStatus.RUNNING -> Format.speed(speed) + " · " +
        compactProgress(task.downloadedBytes + task.audioDownloadedBytes, task.totalBytes.takeIf { it > 0 }?.plus(task.audioTotalBytes.coerceAtLeast(0)))
    DownloadStatus.QUEUED -> when {
        task.startAfter > System.currentTimeMillis() -> "Scheduled · " +
            java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(task.startAfter)) + if (task.wifiOnly) " on Wi-Fi" else ""
        task.wifiOnly -> "Waiting for Wi-Fi"
        else -> "Waiting…"
    }
    DownloadStatus.PAUSED -> "Paused"
    DownloadStatus.WAITING_NETWORK -> "Waiting for network"
    DownloadStatus.MERGING -> when (task.filePath.substringAfterLast('.').lowercase()) {
        "mp3" -> "Converting to MP3…"
        "flac", "wav", "aac", "opus" -> "Converting audio…"
        else -> "Processing video…"
    }
    DownloadStatus.FAILED -> com.shslabs.shstube.core.common.DownloadErrors.friendly(task.error)
    DownloadStatus.COMPLETED -> "Completed"
}

@Composable
fun FileThumb(task: DownloadTask, modifier: Modifier) {
    val space = MaterialTheme.spacing
    Box(
        modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val file = File(task.filePath)
        val embedded by androidx.compose.runtime.produceState<ByteArray?>(null, task.filePath, task.completedAt, task.type) {
            value = if (task.type == ContentType.AUDIO && task.status == DownloadStatus.COMPLETED) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { localTags(file, cover = true)?.picture }
            } else null
        }
        val model: Any? = when {
            task.type == ContentType.IMAGE && file.exists() -> file
            embedded != null -> embedded
            task.thumbnail != null -> task.thumbnail
            task.type == ContentType.VIDEO && file.exists() -> file
            else -> null
        }
        Icon(
            when (task.type) {
                ContentType.IMAGE -> QtIcons.Image
                ContentType.AUDIO -> QtIcons.MusicNote
                ContentType.VIDEO -> QtIcons.PlayCircle
                ContentType.OTHER -> QtIcons.Folder
            },
            null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (model != null) AsyncImage(model, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (task.durationSec > 0 && task.type == ContentType.VIDEO) Surface(
            modifier = Modifier.align(Alignment.BottomEnd).padding(space.xs), shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation,
        ) {
            Text(Format.duration(task.durationSec), style = MonoTextStyle, modifier = Modifier.padding(space.xs))
        }
    }
}

@Composable
private fun DoneRow(task: DownloadTask, watched: Float?, selected: Boolean?, onClick: () -> Unit, onLongClick: () -> Unit, onMore: () -> Unit) {
    val space = MaterialTheme.spacing
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = space.lg, end = space.xs, top = space.sm, bottom = space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileThumb(task, Modifier.width(space.xxxxxl + space.xxl).aspectRatio(1f))
        Column(Modifier.weight(1f).padding(horizontal = space.md), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(task.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            DownloadSourceBadge(task)
            task.quality?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                listOf(
                    if (task.type == ContentType.AUDIO && task.durationSec > 0) Format.duration(task.durationSec) else "",
                    Format.bytes(task.totalBytes),
                ).filter { it.isNotBlank() }.joinToString(" · "),
                style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val progress = watched ?: if (task.lastPlayedPositionMs > 0 && task.durationSec > 0) task.lastPlayedPositionMs / 1000f / task.durationSec else null
            if (progress != null && progress > 0f) GradientProgress(progress)
        }
        if (selected != null) LibraryAction(
            if (selected) QtIcons.Check else QtIcons.Checklist,
            if (selected) "Deselect ${task.title}" else "Select ${task.title}", onClick,
        ) else LibraryAction(QtIcons.MoreVert, "Actions for ${task.title}", onMore)
    }
}

@Composable
private fun ItemMenu(
    task: DownloadTask,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onVault: () -> Unit,
    onConvert: () -> Unit,
    onListen: () -> Unit,
    onShare: () -> Unit,
    onOpenWith: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onSource: () -> Unit,
) {
    val space = MaterialTheme.spacing
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = MaterialTheme.shapes.extraLarge, tonalElevation = QtDepth.Elevation,
    ) {
        // A scrolling sheet keeps every action reachable with large fonts and in landscape.
        LazyColumn {
            item {
                Column(Modifier.padding(horizontal = space.lg, vertical = space.sm), verticalArrangement = Arrangement.spacedBy(space.sm)) {
                    Text(task.title, style = MaterialTheme.typography.titleSmall)
                    DownloadSourceBadge(task)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
            fun go(action: () -> Unit) = { onDismiss(); action() }
            item { MenuRow(QtIcons.OpenInNew, "Open", go(onOpen)) }
            item { MenuRow(QtIcons.Share, "Share", go(onShare)) }
            item { MenuRow(QtIcons.OpenInNew, "Open with other app", go(onOpenWith)) }
            item { MenuRow(QtIcons.Edit, "Rename", go(onRename)) }
            item { MenuRow(QtIcons.Lock, "Move to vault", go(onVault)) }
            if (task.type == ContentType.VIDEO) {
                item { MenuRow(QtIcons.Headphones, "Play as audio", go(onListen)) }
                item { MenuRow(QtIcons.AudioFile, "Convert to audio", go(onConvert)) }
            }
            if (task.pageUrl?.let { it.startsWith("https://", true) || it.startsWith("http://", true) } == true) {
                item { MenuRow(QtIcons.OpenInNew, "Open source page", go(onSource)) }
            }
            item { MenuRow(QtIcons.Delete, "Delete file", go(onDelete), MaterialTheme.colorScheme.error) }
            item { Spacer(Modifier.navigationBarsPadding().height(space.md)) }
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurface) {
    val space = MaterialTheme.spacing
    TextButton(
        onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = space.lg, vertical = space.md),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(space.xxl))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = tint, modifier = Modifier.weight(1f).padding(start = space.lg))
    }
}

@Composable
private fun LibraryAction(
    icon: ImageVector, label: String, onClick: () -> Unit,
    enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(MaterialTheme.spacing.xxxxxl)) {
        Icon(icon, label, tint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
