package com.shslabs.shstube.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.downloadsheet.DownloadSheetController
import com.shslabs.shstube.core.media.PlayerController
import com.shslabs.shstube.core.playerui.MusicTrackActions
import com.shslabs.shstube.core.playerui.SaveToPlaylistSheet
import com.shslabs.shstube.core.playerui.SeekBar
import org.koin.compose.koinInject

/** One controller/session for provider music, legacy songs and the existing mini-player. */
@Composable
fun MusicPlayerScreen(onBack: () -> Unit) {
    val controller = koinInject<PlayerController>()
    val sheet = koinInject<DownloadSheetController>()
    val state by controller.state.collectAsStateWithLifecycle()
    val current = state.current
    val space = MaterialTheme.spacing
    var saveLegacy by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    LaunchedEffect(current == null) { if (current == null) onBack() }
    if (current == null) return
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(space.lg),
        verticalArrangement = Arrangement.spacedBy(space.md)) {
        item(key = "playback-controls") {
        Column(verticalArrangement = Arrangement.spacedBy(space.md)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.size(space.xxxxxl)) { Icon(QtIcons.ArrowBack, "Back from music player") }
            Text("Now playing", style = MaterialTheme.typography.titleLarge)
        }
        Box(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
            Icon(QtIcons.MusicNote, null, Modifier.size(space.xxxxxl), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            current.artwork?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
        }
        Text(current.title, style = MaterialTheme.typography.headlineSmall)
        Text(current.artist.ifBlank { "Artist not supplied" }, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        current.musicTrack?.let { Text(it.key.source.name.lowercase().replace('_', ' '), style = MaterialTheme.typography.labelMedium) }
        SeekBar(state, controller, Modifier.fillMaxWidth())
        if (state.isBuffering) { CircularProgressIndicator(Modifier.size(space.xxl)); Text("Buffering audio", style = MaterialTheme.typography.bodySmall) }
        state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(controller::previous, Modifier.size(space.xxxxxl)) { Icon(QtIcons.SkipPrevious, "Previous track") }
            IconButton(if (state.error != null) controller::reloadCurrent else controller::togglePlay, Modifier.size(space.xxxxxl)) {
                Icon(if (state.error != null) QtIcons.Replay else if (state.playWhenReady) QtIcons.Pause else QtIcons.Play,
                    if (state.error != null) "Retry music playback" else if (state.playWhenReady) "Pause music" else "Play music")
            }
            IconButton(controller::next, Modifier.size(space.xxxxxl)) { Icon(QtIcons.SkipNext, "Next track") }
        }
        TextButton({ controller.setShuffle(!state.shuffle) }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Shuffle: ${if (state.shuffle) "on" else "off"}") }
        TextButton({ controller.setRepeat(when (state.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }) },
            shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) {
            Text("Repeat: ${when (state.repeatMode) { Player.REPEAT_MODE_ALL -> "queue"; Player.REPEAT_MODE_ONE -> "track"; else -> "off" }}")
        }
        Text("Playback speed ${state.speed}×", style = MaterialTheme.typography.labelLarge)
        Slider(value = state.speed.coerceIn(0.5f, 2f), onValueChange = controller::setSpeed, valueRange = 0.5f..2f,
            modifier = Modifier.semantics { contentDescription = "Music playback speed" })
        val track = current.musicTrack
        if (track?.key?.source == com.shslabs.shstube.core.model.MusicSource.YOUTUBE) {
            val catalog = koinInject<com.shslabs.shstube.core.data.music.TubeCatalog>()
            var show by remember(track.key) { mutableStateOf(false) }
            val preferences = koinInject<com.shslabs.shstube.core.data.SettingsRepository>()
            val settings by preferences.settings.collectAsStateWithLifecycle(com.shslabs.shstube.core.model.AppSettings())
            TextButton({ sheet.openSong(track) }) { Text("Download options") }
            if (settings.musicLyrics) TextButton({ show = !show }) { Text(if (show) "Hide lyrics" else "Lyrics") }
            if (settings.musicLyrics && show) {
                val lyrics by produceState("Loading lyrics…", track.key) {
                    value = try { catalog.lyrics(track.key.id) ?: "Lyrics unavailable" }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { "Could not load lyrics" }
                }
                Text(lyrics)
            }
        }
        if (track != null) MusicTrackActions(track)
        else current.historyKey?.let { page ->
            TextButton({ saveLegacy = true }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Save to playlist") }
            TextButton({ sheet.open(page) }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Download options") }
        }
        Text("Queue · ${state.queue.size} entries", style = MaterialTheme.typography.titleLarge)
        }
        }
        itemsIndexed(state.queue, key = { _, item -> item.occurrenceId }) { index, item ->
                Surface(shape = MaterialTheme.shapes.medium, border = androidx.compose.foundation.BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
                    tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation) {
                    Column(Modifier.fillMaxWidth().padding(space.sm)) {
                        TextButton({ controller.skipTo(index) }, shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl).semantics { selected = index == state.index }) {
                            Text(if (index == state.index) "Current · ${item.title}" else item.title)
                        }
                        Row {
                            TextButton({ controller.removeFromQueue(index) }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Remove") }
                            TextButton({ controller.moveInQueue(index, index - 1) }, enabled = index > 0, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Move up") }
                        }
                    }
                }
        }
        item(key = "clear-queue") {
            TextButton(controller::clearQueue, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Clear queue") }
        }
    }
    val historyKey = current.historyKey
    if (saveLegacy && historyKey != null) SaveToPlaylistSheet(
        com.shslabs.shstube.core.model.MediaItem(url = historyKey, title = current.title, thumbnail = current.artwork, uploader = current.artist), true,
    ) { saveLegacy = false }
}
