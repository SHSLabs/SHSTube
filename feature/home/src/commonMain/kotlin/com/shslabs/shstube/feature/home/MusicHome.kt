package com.shslabs.shstube.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.data.LocalPlaylistRepository
import com.shslabs.shstube.core.data.music.MusicLibraryRepository
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.LocalPlaylist
import com.shslabs.shstube.core.model.MusicTrack
import com.shslabs.shstube.core.ui.readableWidth
import com.shslabs.shstube.feature.home.music.MusicArtwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
internal fun MusicHome(actions: HomeActions) {
    var destination by rememberSaveable { mutableStateOf("Discover") }
    Column(Modifier.fillMaxSize()) {
        LazyRow(contentPadding = PaddingValues(horizontal = MaterialTheme.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
            items(listOf("Discover", "Library", "Providers")) { name ->
                FilterChip(destination == name, { destination = name }, label = { Text(name) }, shape = MaterialTheme.shapes.medium)
            }
            item { TextButton(actions.openLibrary, shape = MaterialTheme.shapes.medium) { Text("Downloads") } }
        }
        when (destination) {
            "Library" -> MusicLibrary(actions)
            "Providers" -> ProviderMusic(actions)
            else -> DiscoverMusic(actions)
        }
    }
}

private data class LibraryContent(
    val playlists: List<LocalPlaylist> = emptyList(),
    val favorites: List<MusicTrack> = emptyList(),
    val recent: List<MusicTrack> = emptyList(),
    val failed: Boolean = false,
)

/** The library uses only the saved Room rows, including recordings saved by earlier versions. */
@Composable
private fun MusicLibrary(actions: HomeActions) {
    val library = koinInject<MusicLibraryRepository>()
    val playlists = koinInject<LocalPlaylistRepository>()
    var retry by remember { mutableIntStateOf(0) }
    var clearError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val content by remember(library, playlists, retry) {
        combine(playlists.playlists, library.favorites, library.recentPlays) { lists, favorites, recent ->
            LibraryContent(lists.filter { it.isMusic }, favorites, recent.map { it.track }.distinctBy { it.key }.take(20))
        }.catch { emit(LibraryContent(failed = true)) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val data = content
    val space = MaterialTheme.spacing
    LazyColumn(
        Modifier.fillMaxSize().readableWidth(),
        contentPadding = PaddingValues(start = space.lg, end = space.lg, bottom = space.xxl + LocalBottomBarHeight.current),
        verticalArrangement = Arrangement.spacedBy(space.sm),
    ) {
        if (data == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            return@LazyColumn
        }
        if (data.failed) {
            item { TextButton({ retry++ }, shape = MaterialTheme.shapes.medium) { Text("Could not read saved music · Retry") } }
            return@LazyColumn
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Playlists", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                TextButton({ actions.openPlaylists(true) }, shape = MaterialTheme.shapes.medium) { Text("Create or import") }
            }
            if (data.playlists.isEmpty()) Text("No music playlists saved on this device.")
        }
        items(data.playlists, key = { "list:${it.id}" }) { playlist ->
            MusicRow(playlist.name, if (playlist.count == 1) "1 song" else "${playlist.count} songs", playlist.covers.firstOrNull()) {
                actions.openMusicLocalPlaylist(playlist.id)
            }
        }
        for ((label, songs) in listOf("Favorites" to data.favorites, "Recently listened" to data.recent)) {
            item { Text(label, Modifier.padding(top = space.lg).semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
            if (songs.isEmpty()) item { Text(if (label == "Favorites") "No favorite songs yet." else "No listening history on this device.") }
            items(songs, key = { "$label:${it.key.encoded()}" }) { track ->
                MusicRow(track.title, track.credits.joinToString { it.name }, track.artwork.firstOrNull()?.url) {
                    actions.openMusicTrack(track.key)
                }
            }
        }
        if (data.recent.isNotEmpty()) item {
            TextButton({ scope.launch {
                clearError = false
                try { library.clearHistory() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { clearError = true }
            } }, shape = MaterialTheme.shapes.medium) { Text("Clear music listening history") }
            if (clearError) Text("Could not clear listening history.", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun MusicRow(title: String, detail: String, cover: String?, open: () -> Unit) {
    val space = MaterialTheme.spacing
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = open)
        .padding(vertical = space.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.md)) {
        if (cover == null) Icon(QtIcons.LibraryMusic, null, Modifier.size(space.xxxxxl))
        else MusicArtwork(cover, title, Modifier.size(space.xxxxxl))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
