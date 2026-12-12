package com.shslabs.shstube.core.playerui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.data.LocalPlaylistRepository
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.model.MusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Legacy/video callers retain their original API. */
@Composable
fun SaveToPlaylistSheet(item: MediaItem, isMusic: Boolean, onDismiss: () -> Unit) {
    val repository = koinInject<LocalPlaylistRepository>()
    PlaylistSaveSheet(isMusic, { id -> repository.add(id, item) }, onDismiss)
}

/** Provider snapshots and bindings are saved by the existing atomic playlist operation. */
@Composable
fun SaveMusicToPlaylistSheet(track: MusicTrack, onDismiss: () -> Unit) {
    val repository = koinInject<LocalPlaylistRepository>()
    PlaylistSaveSheet(true, { id -> repository.addMusic(id, track) }, onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistSaveSheet(isMusic: Boolean, add: suspend (Long) -> Boolean, onDismiss: () -> Unit) {
    val repository = koinInject<LocalPlaylistRepository>()
    val scope = rememberCoroutineScope()
    val space = MaterialTheme.spacing
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var retry by remember { mutableStateOf(0) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val lists by remember(repository, isMusic, retry) {
        repository.playlists.map { lists -> loading = false; lists.filter { it.isMusic == isMusic } }
            .catch { loading = false; error = "Saved playlists could not be read"; emit(emptyList()) }
    }.collectAsStateWithLifecycle(emptyList())
    fun save(id: Long?) {
        if (busy || id == null && name.isBlank()) return
        busy = true
        scope.launch {
            try {
                val destination = id ?: repository.create(name.trim(), isMusic)
                if (add(destination)) onDismiss() else error = "This recording is already in the playlist"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "The recording could not be saved to this playlist" }
            finally { busy = false }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, tonalElevation = QtDepth.Elevation,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(space.lg), verticalArrangement = Arrangement.spacedBy(space.sm)) {
            Text("Save to playlist", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(name, { name = it.take(60) }, label = { Text("New playlist name") }, singleLine = true,
                shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(), enabled = !busy)
            TextButton({ save(null) }, enabled = !busy && name.isNotBlank(), shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Create and save") }
            if (loading) CircularProgressIndicator(Modifier.size(space.xxl))
            if (!loading && lists.isEmpty() && error == null) Text("No playlists saved on this device", style = MaterialTheme.typography.bodyMedium)
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                TextButton({ error = null; loading = true; retry++ }, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Retry saved playlists") }
            }
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(lists, key = { it.id }) { playlist ->
                    Column(Modifier.fillMaxWidth().heightIn(min = space.xxxxxl).clickable(enabled = !busy) { save(playlist.id) }.padding(space.sm)) {
                        Text(playlist.name, style = MaterialTheme.typography.titleSmall)
                        Text(itemCount(playlist.count, isMusic), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (busy) Text("Saving recording", style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun itemCount(n: Int, music: Boolean) = "$n " + when { music && n == 1 -> "song"; music -> "songs"; n == 1 -> "video"; else -> "videos" }
