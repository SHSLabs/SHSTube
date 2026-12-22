package com.shslabs.shstube.feature.player

import com.shslabs.shstube.core.designsystem.icon.QtIcons
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.shadow
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.QtIconButton
import com.shslabs.shstube.core.designsystem.pressable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.common.SubtitleSidecars
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.media.PlayerController
import com.shslabs.shstube.core.model.SubtitleTrack
import com.shslabs.shstube.core.playerui.CaptionMenu
import com.shslabs.shstube.core.playerui.CaptionSheet
import com.shslabs.shstube.core.playerui.CaptionStyleSheet
import com.shslabs.shstube.core.playerui.FullscreenEffect
import com.shslabs.shstube.core.playerui.SeekBar
import com.shslabs.shstube.core.playerui.SpeedButton
import com.shslabs.shstube.core.playerui.VideoPlayerBox
import com.shslabs.shstube.core.playerui.AutoPipEffect
import com.shslabs.shstube.core.playerui.LocalPipMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.File
import java.net.URI

@Composable
fun PlayerScreen(onBack: () -> Unit, onPip: () -> Unit = {}) {
    val controller = koinInject<PlayerController>()
    val state by controller.state.collectAsStateWithLifecycle()
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    LaunchedEffect(state.current, state.starting, state.error) {
        if (state.current == null && !state.starting && state.error == null) onBack()
    }
    if (state.current == null) {
        Box(Modifier.fillMaxSize().padding(MaterialTheme.spacing.lg), contentAlignment = Alignment.Center) {
            if (state.starting) androidx.compose.material3.CircularProgressIndicator()
            else state.error?.let { message ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    androidx.compose.material3.TextButton(onBack, shape = MaterialTheme.shapes.medium) { Text("Back") }
                }
            }
        }
        return
    }
    val inPip = LocalPipMode.current
    FullscreenEffect(fullscreen && !inPip)
    BackHandler(fullscreen) { fullscreen = false }
    AutoPipEffect(controller, state)
    // Back just leaves; only the picture-in-picture button sends the video to the floating window.
    fun leave(toPip: Boolean = false) {
        if (toPip) { onPip(); return }
        onBack()
    }
    BackHandler(!fullscreen) { leave() }
    val current = state.current ?: return
    val captions = key(current.occurrenceId, current.uri) {
        val tracks by produceState(emptyList<SubtitleTrack>()) {
            if (current.isVideo && current.uri.startsWith("file:")) value = withContext(Dispatchers.IO) {
                runCatching { SubtitleSidecars.tracks(File(URI(current.uri))) }.getOrDefault(emptyList())
            }
        }
        if (tracks.isEmpty()) null else CaptionMenu(tracks, tracks.firstOrNull { it.url == current.subtitleUri }) { track ->
            val playing = controller.state.value.current
            if (playing?.occurrenceId == current.occurrenceId && playing.subtitleUri != track?.url) {
                controller.replaceCurrent(playing.copy(subtitleUri = track?.url, startPositionMs = controller.currentPositionMs))
            }
        }
    }

    if (fullscreen || inPip) {
        VideoPlayerBox(controller, state, Modifier.fillMaxSize(), fullscreen = true, onToggleFullscreen = { fullscreen = false },
            overlayControls = !inPip, onRetry = controller::reloadCurrent, onPip = { leave(toPip = true) }, captions = captions)
        return
    }
    val showVideo = current.isVideo && !state.audioOnly
    val brand = com.shslabs.shstube.core.designsystem.LocalQtExtras.current.brand
    val brandStart = com.shslabs.shstube.core.designsystem.LocalQtExtras.current.brandStart

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            QtIconButton(QtIcons.ExpandMore, "Collapse", { leave() })
            Text(if (state.queue.size > 1) "${state.index + 1} / ${state.queue.size}" else "", Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (showVideo && captions != null) {
                var picker by remember(current.occurrenceId) { mutableStateOf(false) }
                var style by remember(current.occurrenceId) { mutableStateOf(false) }
                IconButton({ picker = true }, Modifier.size(MaterialTheme.spacing.xxxxxl)) {
                    Icon(QtIcons.ClosedCaption, "Captions: ${captions.selected?.label ?: "Off"}")
                }
                if (picker) CaptionSheet(captions, onDismiss = { picker = false }, onStyle = { picker = false; style = true })
                if (style) CaptionStyleSheet { style = false }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
            if (showVideo) {
                VideoPlayerBox(
                    controller, state,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .aspectRatio(if (state.videoWidth > 0 && state.videoHeight > 0) (state.videoWidth.toFloat() / state.videoHeight).coerceIn(0.5f, 2f) else 16f / 9f),
                    onToggleFullscreen = { fullscreen = true },
                    overlayControls = false,
                )
            } else {
                Box(
                    Modifier.fillMaxWidth(0.82f).aspectRatio(1f).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(QtIcons.MusicNote, null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
                    if (current.artwork != null) AsyncImage(current.artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
        Text(
            current.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
        SeekBar(state, controller, Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.lg))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                SpeedButton(state.speed) { controller.setSpeed(it) }
            }
            QtIconButton(QtIcons.SkipPrevious, "Previous", controller::previous, size = 56.dp, iconSize = 34.dp)
            val playAction = if (state.error != null) controller::reloadCurrent else controller::togglePlay
            Box(
                Modifier.size(76.dp).shadow(16.dp, CircleShape, ambientColor = brandStart.copy(alpha = .5f), spotColor = brandStart.copy(alpha = .5f))
                    .clip(CircleShape).background(brand).pressable(scaleDown = 0.9f, haptic = true, onClick = playAction),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (state.error != null) QtIcons.Replay else if (state.isPlaying) QtIcons.Pause else QtIcons.Play,
                    if (state.error != null) "Retry" else "Play/Pause",
                    tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(40.dp))
            }
            QtIconButton(QtIcons.SkipNext, "Next", controller::next, size = 56.dp, iconSize = 34.dp)
            if (current.isVideo) QtIconButton(QtIcons.Fullscreen, "Fullscreen", { if (state.audioOnly) controller.setAudioOnly(false); fullscreen = true },
                container = MaterialTheme.colorScheme.surfaceContainerHigh)
            else QtIconButton(
                if (state.repeatMode == Player.REPEAT_MODE_ONE) QtIcons.RepeatOne else QtIcons.Repeat, "Repeat",
                {
                    controller.setRepeat(when (state.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF })
                },
                tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
        }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).pressable(scaleDown = 0.97f, onClick = { showQueue = true }).padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(QtIcons.PlaylistPlay, null, tint = MaterialTheme.colorScheme.primary)
                Text(if (current.isVideo) "All videos" else "All music", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 10.dp))
                if (state.queue.size > 1) Text("  ${state.queue.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            QtIconButton(QtIcons.Shuffle, "Shuffle", { if (state.shuffle) controller.setShuffle(false) else controller.shufflePlay() },
                tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            if (current.isVideo) Row(
                Modifier.clip(RoundedCornerShape(50)).background(if (state.audioOnly) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.primary)
                    .pressable(scaleDown = 0.94f, haptic = true, onClick = { controller.setAudioOnly(!state.audioOnly) }).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val c = if (state.audioOnly) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary
                Icon(if (state.audioOnly) QtIcons.Videocam else QtIcons.Headphones, null, tint = c, modifier = Modifier.size(18.dp))
                Text(if (state.audioOnly) "Watch" else "Listen", color = c, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showQueue) ModalBottomSheet(onDismissRequest = { showQueue = false }) {
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            itemsIndexed(state.queue) { i, item ->
                Row(
                    Modifier.fillMaxWidth().clickable { controller.skipTo(i); showQueue = false }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(width = 88.dp, height = 50.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        if (item.artwork != null) AsyncImage(item.artwork, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Text(
                        item.title, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (i == state.index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (i == state.index) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** Playback bar docked above navigation while an item remains loaded, including when paused. */
@Composable
fun MiniPlayer(onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val controller = koinInject<PlayerController>()
    val state by controller.state.collectAsStateWithLifecycle()
    val current = state.current ?: return
    val space = MaterialTheme.spacing
    val colors = MaterialTheme.colorScheme
    val playAction = if (state.error != null) controller::reloadCurrent else controller::togglePlay
    val progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    val playbackDescription = when {
        state.error != null -> "Playback error"
        state.isBuffering -> "Buffering"
        state.ended -> "Finished"
        state.isPlaying -> "Playing"
        else -> "Paused"
    }

    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = space.lg).padding(top = space.sm),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        border = BorderStroke(QtDepth.Border, colors.outline),
        tonalElevation = QtDepth.Elevation,
        shadowElevation = QtDepth.Elevation,
    ) {
        Column(
            Modifier.clickable(onClickLabel = "Open player", role = Role.Button, onClick = onExpand)
                .semantics { stateDescription = playbackDescription },
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = space.sm, end = space.xs, top = space.sm, bottom = space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(space.xxxxxl).clip(MaterialTheme.shapes.small).background(colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (current.isVideo && !state.audioOnly) QtIcons.Videocam else QtIcons.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(space.xxl),
                        tint = colors.onSurfaceVariant,
                    )
                    if (current.artwork != null) AsyncImage(
                        current.artwork, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = space.md)) {
                    Text(
                        current.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    )
                    if (current.artist.isNotBlank()) Text(
                        current.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
                FilledIconButton(
                    onClick = playAction,
                    modifier = Modifier.size(space.xxxxxl),
                    shape = MaterialTheme.shapes.medium,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                ) {
                    Icon(
                        if (state.error != null) QtIcons.Replay else if (state.playWhenReady && !state.ended) QtIcons.Pause else QtIcons.Play,
                        contentDescription = if (state.error != null) "Retry playback" else if (state.playWhenReady && !state.ended) "Pause playback" else "Resume playback",
                        modifier = Modifier.size(space.xxl),
                    )
                }
                IconButton(onClick = controller::stop, modifier = Modifier.size(space.xxxxxl)) {
                    Icon(QtIcons.Close, contentDescription = "Close player", modifier = Modifier.size(space.xxl), tint = colors.onSurfaceVariant)
                }
            }
            Box(Modifier.fillMaxWidth().height(space.xs).background(colors.surfaceContainerHigh).progressSemantics(progress)) {
                Box(Modifier.fillMaxWidth(progress).height(space.xs).background(colors.primary))
            }
        }
    }
}
