package com.shslabs.shstube.feature.home.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
    fun load() {
        job?.cancel()
        _ui.value = MusicLocalPlaylistUiState()
        job = viewModelScope.launch {
            try {
                combine(playlists.playlist(id), playlists.entries(id), library.playlistEntries(id)) { list, entries, bindings ->
                    MusicLocalPlaylistUiState(false, list, entries, bindings.associate { it.entryId to it.track })
                }.collect { _ui.value = it }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _ui.value = MusicLocalPlaylistUiState(loading = false, error = "The playlist could not be read from this device.") }
        }
    }
}

@Composable
fun MusicLocalPlaylistScreen(id: Long, onBack: () -> Unit, onOpenTrack: (MusicKey) -> Unit, modifier: Modifier = Modifier) {
    val vm = koinViewModel<MusicLocalPlaylistViewModel>(key = "music-local-$id") { parametersOf(id) }
    val ui by vm.ui.collectAsStateWithLifecycle()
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
                item(key = "availability") { MusicUnavailableActions() }
                item(key = "local") { Text("Saved on this device · available offline as catalog metadata", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (ui.entries.isEmpty()) item(key = "empty") { MusicState("This playlist is empty", "No saved entries are available.") }
                items(ui.entries, key = { it.id }) { entry ->
                    val track = ui.bindings[entry.id]
                    if (track != null) OutlinedCard(onClick = { onOpenTrack(track.key) }, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)
                        .semantics { contentDescription = "Open saved track details for ${track.title}, ${track.key.source.displayName}" },
                        shape = MaterialTheme.shapes.medium,
                        border = androidx.compose.foundation.BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
                        elevation = CardDefaults.outlinedCardElevation(
                            defaultElevation = QtDepth.Elevation, pressedElevation = QtDepth.Elevation,
                            focusedElevation = QtDepth.Elevation, hoveredElevation = QtDepth.Elevation,
                            draggedElevation = QtDepth.Elevation, disabledElevation = QtDepth.Elevation,
                        ),
                    ) {
                        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                            Text(track.title, style = MaterialTheme.typography.titleSmall)
                            Text("${track.key.source.displayName} · ${track.playable.displayName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                            Text(entry.item.title, style = MaterialTheme.typography.titleSmall)
                            Text("Legacy saved entry · playback and downloads unavailable in this update", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
