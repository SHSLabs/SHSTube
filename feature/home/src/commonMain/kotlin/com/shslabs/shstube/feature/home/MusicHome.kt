package com.shslabs.shstube.feature.home

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.data.LocalPlaylistRepository
import com.shslabs.shstube.core.data.music.MusicRepository
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.LocalPlaylist
import com.shslabs.shstube.core.model.MusicAlbum
import com.shslabs.shstube.core.model.MusicArtist
import com.shslabs.shstube.core.model.MusicContext
import com.shslabs.shstube.core.model.MusicError
import com.shslabs.shstube.core.model.MusicErrorKind
import com.shslabs.shstube.core.model.MusicResult
import com.shslabs.shstube.core.model.MusicSection
import com.shslabs.shstube.core.model.MusicTrack
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.CardDefaults
import com.shslabs.shstube.feature.home.music.MusicArtwork
import com.shslabs.shstube.feature.home.music.displayName
import com.shslabs.shstube.core.ui.readableWidth
import com.shslabs.shstube.feature.home.music.label
import com.shslabs.shstube.feature.home.music.MusicState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel


data class MusicHomeUiState(
    val loading: Boolean = false,
    val sections: List<MusicSection> = emptyList(),
    val errors: List<MusicError> = emptyList(),
    val stale: Boolean = false,
    val loaded: Boolean = false,
)

class MusicViewModel(private val music: MusicRepository) : ViewModel() {
    private val _ui = MutableStateFlow(MusicHomeUiState())
    val ui: StateFlow<MusicHomeUiState> = _ui

    fun ensure() {
        if (!_ui.value.loaded && !_ui.value.loading) refresh()
    }

    private var request = 0L
    private var job: kotlinx.coroutines.Job? = null

    fun refresh() {
        job?.cancel()
        val generation = ++request
        _ui.update { it.copy(loading = true, errors = emptyList()) }
        job = viewModelScope.launch {
            val results = try {
                music.home(MusicContext())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val kind = if (error is java.io.IOException) MusicErrorKind.OFFLINE else MusicErrorKind.TEMPORARY
                listOf(MusicResult.Failure(MusicError(kind, "Provider sections could not be loaded")))
            }
            val successes = results.filterIsInstance<MusicResult.Success<List<MusicSection>>>()
            val failures = results.filterIsInstance<MusicResult.Failure>().map { it.error }
            if (generation == request) _ui.value = MusicHomeUiState(
                loading = false,
                sections = successes.flatMap { it.value },
                errors = failures,
                stale = successes.any { it.stale },
                loaded = true,
            )
        }
    }
}

@Composable
internal fun MusicHome(actions: HomeActions) {
    var library by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = MaterialTheme.spacing.lg)) {
            TextButton({ library = false }, enabled = library) { Text("Discover") }
            TextButton({ library = true }, enabled = !library) { Text("Library") }
            TextButton(actions.openLibrary) { Text("Downloads") }
        }
        if (library) MusicLibrary(actions) else DiscoverMusic(actions)
    }
}

@Composable
private fun MusicLibrary(actions: HomeActions) {
    val vm = koinViewModel<MusicViewModel>()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val space = MaterialTheme.spacing
    LaunchedEffect(Unit) { vm.ensure() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = space.lg, vertical = space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Music", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(
                shape = MaterialTheme.shapes.medium,
                onClick = { actions.openMusicSearch("") },
                modifier = Modifier.heightIn(min = space.xxxxxl).semantics { contentDescription = "Search music from providers" },
            ) {
                Icon(QtIcons.Search, null, Modifier.size(space.xl))
                Text("Search", Modifier.padding(start = space.sm))
            }
        }
        LazyColumn(
            Modifier.fillMaxSize().readableWidth(),
            contentPadding = PaddingValues(bottom = space.xxl + LocalBottomBarHeight.current),
            verticalArrangement = Arrangement.spacedBy(space.xxl),
        ) {
            item(key = "local-playlists") { MyPlaylists(actions) }
            item(key = "local-listening") { MusicLocalListening(actions) }
            if (ui.loading) item(key = "loading") { MusicState("Loading provider music", progress = true) }
            if (ui.stale) item(key = "offline-cache") {
                Text("Offline or provider unavailable. Showing cached catalog metadata.", Modifier.padding(horizontal = space.lg), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (ui.errors.isNotEmpty()) item(key = "errors") {
                MusicState(
                    if (ui.errors.all { it.kind == MusicErrorKind.OFFLINE }) "Offline" else "Some providers are unavailable",
                    ui.errors.joinToString(" ") { it.message }, onRetry = if (ui.loading) null else vm::refresh,
                )
            }
            if (ui.loaded && !ui.loading && ui.sections.isEmpty() && ui.errors.isEmpty()) item(key = "empty") {
                MusicState("No provider sections are available", "The connected sources returned no sections.", onRetry = vm::refresh)
            }
            items(ui.sections, key = { "${it.page.source}:${it.id}" }) { section -> MusicSectionContent(section, actions) }
            if (!ui.loading && ui.sections.isNotEmpty()) item(key = "refresh") {
                TextButton(shape = MaterialTheme.shapes.medium, onClick = vm::refresh, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Refresh provider sections") }
            }
        }
    }
}

@Composable
private fun MusicSectionContent(section: MusicSection, actions: HomeActions) {
    val space = MaterialTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(space.md)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = space.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(section.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(section.page.source.displayName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(shape = MaterialTheme.shapes.medium, onClick = { actions.openMusicSourceSearch(section.page.source) }, modifier = Modifier.heightIn(min = space.xxxxxl)) {
                Text("Search source", style = MaterialTheme.typography.labelLarge)
            }
        }
        val facts = remember(section) {
            (section.page.tracks.flatMap { it.facets } + section.page.albums.flatMap { it.facets })
                .distinctBy { Triple(it.kind, it.evidence.scope, it.evidence.value) }
                .take(8)
        }
        if (facts.isNotEmpty()) LazyRow(
            contentPadding = PaddingValues(horizontal = space.lg),
            horizontalArrangement = Arrangement.spacedBy(space.sm),
        ) {
            items(facts, key = { "${it.kind}:${it.evidence.scope}:${it.evidence.value}" }) { fact ->
                Text(
                    "${fact.kind.label} · ${fact.evidence.scope.name.lowercase().replace('_', ' ')}: ${fact.evidence.value}",
                    modifier = Modifier.border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small).padding(space.sm),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (section.page.tracks.isEmpty() && section.page.albums.isEmpty() && section.page.artists.isEmpty()) {
            Text("No catalog entries in this section.", Modifier.padding(horizontal = space.lg), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (section.page.tracks.isNotEmpty()) LazyRow(
            contentPadding = PaddingValues(horizontal = space.lg),
            horizontalArrangement = Arrangement.spacedBy(space.md),
        ) {
            items(section.page.tracks, key = { it.key.encoded() }) { track ->
                MusicTrackCard(track, actions, Modifier.width(space.xxxxxl * 4))
            }
        }
        if (section.page.albums.isNotEmpty()) LazyRow(
            contentPadding = PaddingValues(horizontal = space.lg),
            horizontalArrangement = Arrangement.spacedBy(space.md),
        ) {
            items(section.page.albums, key = { it.key.encoded() }) { album ->
                MusicAlbumCard(album, actions, Modifier.width(space.xxxxxl * 4))
            }
        }
        if (section.page.artists.isNotEmpty()) LazyRow(
            contentPadding = PaddingValues(horizontal = space.lg),
            horizontalArrangement = Arrangement.spacedBy(space.md),
        ) {
            items(section.page.artists, key = { it.key.encoded() }) { artist ->
                MusicArtistCard(artist, actions, Modifier.width(space.xxxxxl * 3))
            }
        }
    }
}

@Composable
private fun MusicHomeCard(label: String, onClick: () -> Unit, modifier: Modifier,
    secondaryActions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.outlinedCardElevation(
            defaultElevation = QtDepth.Elevation, pressedElevation = QtDepth.Elevation,
            focusedElevation = QtDepth.Elevation, hoveredElevation = QtDepth.Elevation,
            draggedElevation = QtDepth.Elevation, disabledElevation = QtDepth.Elevation,
        ),
    ) {
        Column(Modifier.fillMaxWidth().heightIn(min = MaterialTheme.spacing.xxxxxl)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick), content = content)
        secondaryActions()
    }
}

@Composable
private fun MusicTrackCard(track: MusicTrack, actions: HomeActions, modifier: Modifier = Modifier) {
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme
    MusicHomeCard("Open track details for ${track.title}", { actions.openMusicTrack(track.key) }, modifier,
        secondaryActions = { com.shslabs.shstube.core.ui.LocalMusicTrackActions.current(track) }) {
        MusicArtwork(track.artwork.firstOrNull()?.url, track.title, Modifier.fillMaxWidth().aspectRatio(1f))
        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (track.credits.isNotEmpty()) Text(
                track.credits.joinToString { it.name },
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("${track.key.source.displayName} · ${track.playable.displayName}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun MusicAlbumCard(album: MusicAlbum, actions: HomeActions, modifier: Modifier = Modifier) {
    val space = MaterialTheme.spacing
    MusicHomeCard("Open ${album.kind.displayName} details for ${album.title}", { actions.openMusicAlbum(album.key) }, modifier) {
        MusicArtwork(album.artwork.firstOrNull()?.url, album.title, Modifier.fillMaxWidth().aspectRatio(1f))
        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(album.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(album.kind.displayName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(album.key.source.displayName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MusicArtistCard(artist: MusicArtist, actions: HomeActions, modifier: Modifier = Modifier) {
    val space = MaterialTheme.spacing
    MusicHomeCard("Open artist details for ${artist.name}", { actions.openMusicArtist(artist.key) }, modifier) {
        MusicArtwork(artist.artwork.firstOrNull()?.url, artist.name, Modifier.fillMaxWidth().aspectRatio(1f))
        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(artist.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${artist.key.source.displayName} artist", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MyPlaylists(actions: HomeActions) {
    val repo = koinInject<LocalPlaylistRepository>()
    var localLoading by remember { mutableStateOf(true) }
    var localError by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    val lists by remember(repo, retry) {
        repo.playlists.map { entries -> entries.filter { it.isMusic }.also { localLoading = false } }
            .onStart { localLoading = true; localError = false }
            .catch { localLoading = false; localError = true; emit(emptyList()) }
    }.collectAsStateWithLifecycle(emptyList())
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme
    val size = space.xxxxxl * 2 + space.xxl
    Column(Modifier.padding(top = space.lg)) {
        Row(Modifier.fillMaxWidth().padding(start = space.lg, end = space.sm, bottom = space.sm), verticalAlignment = Alignment.CenterVertically) {
            Text("Your playlists", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
            TextButton(shape = MaterialTheme.shapes.medium, onClick = { actions.openPlaylists(true) }, modifier = Modifier.heightIn(min = space.xxxxxl).semantics { contentDescription = "See all music playlists" }) { Text("See all") }
        }
        if (localLoading) Text("Loading saved playlists", Modifier.padding(horizontal = space.lg), style = MaterialTheme.typography.bodySmall)
        if (localError) {
            Text("Saved playlists could not be read from this device.", Modifier.padding(horizontal = space.lg), style = MaterialTheme.typography.bodySmall, color = cs.error)
            TextButton(shape = MaterialTheme.shapes.medium, onClick = { retry++ }, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Retry saved playlists") }
        }
        if (!localLoading && !localError && lists.isEmpty()) Text("No music playlists saved on this device.", Modifier.padding(horizontal = space.lg), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        LazyRow(contentPadding = PaddingValues(horizontal = space.lg), horizontalArrangement = Arrangement.spacedBy(space.lg)) {
            item(key = "new") {
                Column(Modifier.width(size).clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button, onClickLabel = "Create or import a music playlist", onClick = { actions.openPlaylists(true) })) {
                    Box(Modifier.size(size).clip(MaterialTheme.shapes.medium).border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
                        .background(cs.surfaceContainerLow), contentAlignment = Alignment.Center) {
                        Icon(QtIcons.Add, null, tint = cs.onSurface, modifier = Modifier.size(space.xxxl))
                    }
                    Text(if (lists.isEmpty()) "New playlist" else "New / import", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = space.sm))
                }
            }
            items(lists, key = { it.id }) { playlist -> MusicPlaylistCard(playlist, size, actions) }
        }
    }
}

@Composable
private fun MusicLocalListening(actions: HomeActions) {
    val library = koinInject<com.shslabs.shstube.core.data.music.MusicLibraryRepository>()
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableStateOf(0) }
    var favoritesLoading by remember { mutableStateOf(true) }
    var recentLoading by remember { mutableStateOf(true) }
    val favorites by remember(library, retry) {
        library.favorites.onStart { favoritesLoading = true }
            .map { favoritesLoading = false; it }
            .catch { favoritesLoading = false; error = "Favorites could not be read from this device"; emit(emptyList()) }
    }.collectAsStateWithLifecycle(emptyList())
    val recent by remember(library, retry) {
        library.recentPlays.onStart { recentLoading = true }
            .map { recentLoading = false; it }
            .catch { recentLoading = false; error = "Listening history could not be read from this device"; emit(emptyList()) }
    }.collectAsStateWithLifecycle(emptyList())
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val space = MaterialTheme.spacing
    Column(Modifier.fillMaxWidth().padding(horizontal = space.lg), verticalArrangement = Arrangement.spacedBy(space.sm)) {
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton({ error = null; retry++ }, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Retry saved music") }
        }
        Text("Favorites", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        if (favoritesLoading) Text("Loading favorites", style = MaterialTheme.typography.bodySmall)
        if (!favoritesLoading && error == null && favorites.isEmpty()) Text("No favorite recordings saved on this device", style = MaterialTheme.typography.bodyMedium)
        favorites.forEach { track -> TextButton({ actions.openMusicTrack(track.key) }, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text(track.title) } }
        Text("Recently listened", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        if (recentLoading) Text("Loading listening history", style = MaterialTheme.typography.bodySmall)
        if (!recentLoading && error == null && recent.isEmpty()) Text("No confirmed listening history on this device", style = MaterialTheme.typography.bodyMedium)
        recent.distinctBy { it.track.key }.take(20).forEach { play -> TextButton({ actions.openMusicTrack(play.track.key) }, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text(play.track.title) } }
        if (recent.isNotEmpty()) TextButton({ scope.launch {
            try { library.clearHistory() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Listening history could not be cleared" }
        } }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Clear music listening history") }
    }
}

@Composable
private fun MusicPlaylistCard(playlist: LocalPlaylist, size: androidx.compose.ui.unit.Dp, actions: HomeActions) {
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme
    Column(Modifier.width(size).clip(MaterialTheme.shapes.medium)
        .clickable(role = Role.Button, onClickLabel = "Open music playlist ${playlist.name}", onClick = { actions.openMusicLocalPlaylist(playlist.id) })) {
        Box(Modifier.size(size).clip(MaterialTheme.shapes.medium).border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
            .background(cs.surfaceContainerLow), contentAlignment = Alignment.Center) {
            val covers = playlist.covers
            when {
                covers.isEmpty() -> Icon(QtIcons.LibraryMusic, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(space.xxxl))
                covers.size < 4 -> AsyncImage(covers.first(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else -> Column(Modifier.fillMaxSize()) {
                    for (row in 0..1) Row(Modifier.weight(1f)) {
                        for (column in 0..1) AsyncImage(covers[row * 2 + column], null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxSize())
                    }
                }
            }
        }
        Text(playlist.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = space.sm))
        Text(if (playlist.count == 1) "1 song" else "${playlist.count} songs", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
    }
}
