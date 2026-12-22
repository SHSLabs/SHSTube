package com.shslabs.shstube.feature.home.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.LocalPlaylistRepository
import com.shslabs.shstube.core.data.music.MusicLibraryRepository
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.*
import com.shslabs.shstube.core.ui.readableWidth
import com.shslabs.shstube.core.ui.rememberStorageAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

internal data class MusicLocalPlaylistUiState(
    val loading: Boolean = true,
    val playlist: LocalPlaylist? = null,
    val entries: List<LocalPlaylistEntry> = emptyList(),
    val bindings: Map<Long, MusicTrack> = emptyMap(),
    val error: String? = null,
    val mutationError: String? = null,
    val mutating: Boolean = false,
)

/** Read the existing playlist and binding tables; no second playlist store or legacy media actions. */
internal class MusicLocalPlaylistViewModel(
    private val playlists: LocalPlaylistRepository,
    private val library: MusicLibraryRepository,
    private val id: Long,
) : ViewModel() {
    private val _ui = MutableStateFlow(MusicLocalPlaylistUiState())
    val ui: StateFlow<MusicLocalPlaylistUiState> = _ui
    private var job: Job? = null
    fun mutate(block: suspend () -> Unit) = viewModelScope.launch {
        if (_ui.value.mutating) return@launch
        _ui.update { it.copy(mutating = true, mutationError = null) }
        try { block() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { _ui.update { it.copy(mutationError = "The playlist change could not be saved") } }
        finally { _ui.update { it.copy(mutating = false) } }
    }
    fun rename(name: String) = mutate { playlists.rename(id, name) }
    fun remove(entry: Long) = mutate { playlists.remove(entry) }
    fun moveUp(entry: Long) = mutate {
        val ids = _ui.value.entries.map { it.id }.toMutableList()
        val index = ids.indexOf(entry)
        if (index > 0) { ids.add(index - 1, ids.removeAt(index)); playlists.reorder(id, ids) }
    }
    fun delete(done: () -> Unit) = mutate { playlists.delete(id); done() }
    fun load() {
        job?.cancel()
        _ui.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                combine(playlists.playlist(id), playlists.entries(id), library.playlistEntries(id)) { list, entries, bindings ->
                    MusicLocalPlaylistUiState(false, list, entries, bindings.associate { it.entryId to it.track })
                }.collect { loaded -> _ui.update { loaded.copy(mutating = it.mutating, mutationError = it.mutationError) } }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _ui.update { it.copy(loading = false, error = "The playlist could not be read from this device.") } }
        }
    }
}

@Composable
fun MusicLocalPlaylistScreen(id: Long, onBack: () -> Unit, onOpenTrack: (MusicKey) -> Unit, modifier: Modifier = Modifier) {
    val vm = koinViewModel<MusicLocalPlaylistViewModel>(key = "music-local-$id") { parametersOf(id) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val playlistPlay = com.shslabs.shstube.core.ui.LocalMusicPlaylistPlay.current
    val downloads = org.koin.compose.koinInject<com.shslabs.shstube.core.download.MusicDownloadCoordinator>()
    val batch = org.koin.compose.koinInject<com.shslabs.shstube.core.downloadsheet.BatchDownloader>()
    val storage = rememberStorageAccess()
    val scope = rememberCoroutineScope()
    var rename by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    var bulkResult by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    fun play(entries: List<LocalPlaylistEntry>) {
        if (playing) return
        playing = true
        actionError = null
        scope.launch {
            try { playlistPlay(entries, ui.bindings) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { actionError = error.message ?: "Playlist playback is unavailable" }
            finally { playing = false }
        }
    }
    fun downloadPlaylist() {
        if (downloading) return
        downloading = true
        bulkResult = null
        val tracks = ui.entries.mapNotNull { ui.bindings[it.id] }
        val (songs, recordings) = tracks.partition { it.key.source == MusicSource.YOUTUBE }
        val unlinked = ui.entries.size - tracks.size
        fun enqueue() {
            scope.launch {
                try {
                    batch.enqueueSongs(songs)
                    val result = downloads.enqueueAll(recordings)
                    bulkResult = buildList {
                        if (songs.isNotEmpty()) add("Songs sent for audio lookup: ${songs.distinctBy { it.key }.size}. See Downloads for progress.")
                        if (recordings.isNotEmpty()) add("Other recordings queued or already saved: ${result.accepted}.")
                        if (result.failures.isNotEmpty()) add("Skipped: ${result.failures.size}. ${result.failures.values.distinct().joinToString(" ")}")
                        if (unlinked > 0) add("Use the original download options for $unlinked older entries.")
                    }.joinToString(" ")
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { bulkResult = "Could not queue all downloads. Try again." }
                finally { downloading = false }
            }
        }
        if (tracks.isEmpty() || storage.granted()) enqueue()
        else storage.request { granted ->
            if (granted) enqueue() else {
                downloading = false
                bulkResult = "Storage permission is needed to save downloads."
            }
        }
    }
    val space = MaterialTheme.spacing
    LaunchedEffect(id) { vm.load() }
    Column(modifier.fillMaxSize().readableWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = space.sm, vertical = space.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.size(space.xxxxxl)) { Icon(QtIcons.ArrowBack, "Back from music playlist") }
            Text(ui.playlist?.name ?: "Music playlist", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        when {
            ui.loading -> MusicState("Loading saved playlist", progress = true)
            ui.error != null -> MusicState("Playlist unavailable", ui.error.orEmpty(), onRetry = vm::load)
            ui.playlist == null -> MusicState("Playlist not found", "This playlist may have been removed from this device.")
            else -> LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(start = space.lg, end = space.lg, bottom = space.xxl + LocalBottomBarHeight.current),
                verticalArrangement = Arrangement.spacedBy(space.md),
            ) {
                item(key = "mutations") {
                    Column {
                        if (ui.mutating) Text("Saving playlist change", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        ui.mutationError?.let {
                            Text("Playlist change not saved. $it. Try the action again.",
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.fillMaxWidth().padding(vertical = space.sm)
                                    .semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        TextButton({ play(ui.entries) }, enabled = !ui.mutating && !playing && ui.entries.isNotEmpty(), shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.heightIn(min = space.xxxxxl)) { Text(if (playing) "Checking playlist playback" else "Play playlist in order") }
                        actionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        TextButton({ name = ui.playlist?.name.orEmpty(); rename = true }, enabled = !ui.mutating, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Rename playlist") }
                        TextButton({ deleting = true }, enabled = !ui.mutating, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Delete playlist") }
                        TextButton(::downloadPlaylist, enabled = !ui.mutating && !downloading && ui.entries.isNotEmpty(),
                            shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) {
                            Text(if (downloading) "Preparing downloads" else "Download permitted items")
                        }
                        bulkResult?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    }
                }
                item(key = "local") { Text("Saved on this device · available offline as catalog metadata", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (ui.entries.isEmpty()) item(key = "empty") { MusicState("This playlist is empty", "No saved entries are available.") }
                items(ui.entries, key = { it.id }) { entry ->
                    val track = ui.bindings[entry.id]
                    if (track != null) OutlinedCard(modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        border = androidx.compose.foundation.BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
                        elevation = CardDefaults.outlinedCardElevation(
                            defaultElevation = QtDepth.Elevation, pressedElevation = QtDepth.Elevation,
                            focusedElevation = QtDepth.Elevation, hoveredElevation = QtDepth.Elevation,
                            draggedElevation = QtDepth.Elevation, disabledElevation = QtDepth.Elevation,
                        ),
                    ) {
                        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                            TextButton({ onOpenTrack(track.key) }, shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)
                                    .semantics { contentDescription = "Open saved track details for ${track.title}, ${track.key.source.displayName}" }) {
                                Text(track.title, style = MaterialTheme.typography.titleSmall)
                            }
                            Text("${track.key.source.displayName} · ${track.playable.displayName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            com.shslabs.shstube.core.ui.LocalMusicTrackActions.current(track)
                        }
                    } else OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                        border = androidx.compose.foundation.BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
                        elevation = CardDefaults.outlinedCardElevation(
                            defaultElevation = QtDepth.Elevation, pressedElevation = QtDepth.Elevation,
                            focusedElevation = QtDepth.Elevation, hoveredElevation = QtDepth.Elevation,
                            draggedElevation = QtDepth.Elevation, disabledElevation = QtDepth.Elevation,
                        ),
                    ) {
                        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                            Text(entry.item.title, style = MaterialTheme.typography.titleSmall)
                            TextButton({ play(listOf(entry)) }, enabled = !playing, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Play saved legacy entry") }
                        }
                    }
                    Column {
                        TextButton({ vm.remove(entry.id) }, enabled = !ui.mutating, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Remove from playlist") }
                        TextButton({ vm.moveUp(entry.id) }, enabled = !ui.mutating && ui.entries.firstOrNull()?.id != entry.id, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Move up") }
                    }
                }
            }
        }
    }
    if (rename) AlertDialog(onDismissRequest = { rename = false }, title = { Text("Rename playlist") },
        text = { OutlinedTextField(name, { name = it.take(60) }, enabled = !ui.mutating, label = { Text("Playlist name") }, shape = MaterialTheme.shapes.medium) },
        confirmButton = { TextButton({ vm.rename(name); rename = false }, enabled = !ui.mutating && name.isNotBlank(), shape = MaterialTheme.shapes.medium) { Text("Rename") } },
        dismissButton = { TextButton({ rename = false }, shape = MaterialTheme.shapes.medium) { Text("Cancel") } })
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete playlist?") },
        text = { Text("Remove this playlist and its saved entries from this device. Downloaded files are kept.") },
        confirmButton = { TextButton({ deleting = false; vm.delete(onBack) }, enabled = !ui.mutating, shape = MaterialTheme.shapes.medium) { Text("Delete playlist") } },
        dismissButton = { TextButton({ deleting = false }, shape = MaterialTheme.shapes.medium) { Text("Cancel") } })
}
