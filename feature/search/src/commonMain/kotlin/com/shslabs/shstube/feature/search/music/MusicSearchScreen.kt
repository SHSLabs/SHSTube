package com.shslabs.shstube.feature.search.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.data.music.MusicMetadataEntity
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.*
import com.shslabs.shstube.core.ui.readableWidth
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun MusicSearchScreen(
    initial: String,
    source: String = "",
    onBack: () -> Unit,
    onOpenTrack: (MusicKey) -> Unit,
    onOpenAlbum: (MusicKey) -> Unit,
    onOpenArtist: (MusicKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = koinViewModel<MusicSearchViewModel> { parametersOf(initial, source) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val space = MaterialTheme.spacing
    Column(modifier.fillMaxSize().readableWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = space.sm, vertical = space.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(space.xxxxxl)) { Icon(QtIcons.ArrowBack, "Back from music search") }
            OutlinedTextField(
                value = ui.query, onValueChange = vm::setQuery,
                label = { Text("Search music") }, singleLine = true,
                modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submit(); focus.clearFocus() }),
                trailingIcon = {
                    if (ui.query.isNotEmpty()) IconButton(onClick = { vm.setQuery("") }, modifier = Modifier.size(space.xxxxxl)) {
                        Icon(QtIcons.Close, "Clear music query")
                    }
                },
            )
            IconButton(onClick = { vm.submit(); focus.clearFocus() }, enabled = ui.query.isNotBlank(), modifier = Modifier.size(space.xxxxxl)) {
                Icon(QtIcons.Search, "Submit music search")
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = space.lg, end = space.lg, top = space.sm, bottom = space.xxl + LocalBottomBarHeight.current),
            verticalArrangement = Arrangement.spacedBy(space.md),
        ) {
            item(key = "lanes") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                    item { FilterChip(selected = !ui.metadata, onClick = { vm.setMetadata(false) }, label = { Text("Audio catalogs") }, modifier = Modifier.heightIn(min = space.xxxxxl)) }
                    item { FilterChip(selected = ui.metadata, onClick = { vm.setMetadata(true) }, label = { Text("MusicBrainz · metadata only") }, modifier = Modifier.heightIn(min = space.xxxxxl)) }
                }
            }
            if (ui.metadata) {
                item(key = "metadata-note") {
                    Text("MusicBrainz supplies catalog metadata, not audio. Choose an entity and submit to search; typing does not contact MusicBrainz.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item(key = "metadata-entities") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                        items(listOf(MusicMetadataEntity.ARTIST, MusicMetadataEntity.RECORDING, MusicMetadataEntity.RELEASE), key = { it.name }) { entity ->
                            FilterChip(selected = ui.metadataEntity == entity, onClick = { vm.selectMetadataEntity(entity) }, label = { Text(entity.name.lowercase().replaceFirstChar { it.uppercase() }) }, modifier = Modifier.heightIn(min = space.xxxxxl))
                        }
                    }
                }
            } else {
                item(key = "providers") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                        items(listOf(MusicSource.AUDIUS, MusicSource.ARCHIVE), key = { it.name }) { provider ->
                            FilterChip(selected = provider in ui.filters.sources, onClick = { vm.selectSource(provider) }, label = { Text(provider.label()) }, modifier = Modifier.heightIn(min = space.xxxxxl))
                        }
                    }
                }
                item(key = "types") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                        items(listOf(MusicSearchType.ALL, MusicSearchType.TRACKS, MusicSearchType.ALBUMS), key = { it.name }) { type ->
                            FilterChip(selected = ui.type == type, onClick = { vm.selectType(type) }, label = { Text(type.label) }, modifier = Modifier.heightIn(min = space.xxxxxl))
                        }
                    }
                }
            }
            if (ui.availableFacets.isNotEmpty() || ui.filters.facets.isNotEmpty()) {
                item(key = "facets-note") {
                    Text("Filters apply to loaded results only. Unknown values do not match. Area, release country, language and date scopes are separate provider facts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item(key = "facets") {
                    val facts = (ui.filters.facets + ui.availableFacets).distinctBy { Triple(it.kind, it.evidence.scope, it.evidence.value) }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                        item { FilterChip(selected = ui.filters.facets.isEmpty(), onClick = vm::clearFacet, label = { Text("All facts") }, modifier = Modifier.heightIn(min = space.xxxxxl)) }
                        items(facts, key = { "${it.kind}:${it.evidence.scope}:${it.evidence.value}" }) { fact ->
                            FilterChip(selected = fact in ui.filters.facets, onClick = { vm.selectFacet(fact) },
                                label = { Text("${fact.label()} · ${fact.evidence.source.label()}") }, modifier = Modifier.heightIn(min = space.xxxxxl))
                        }
                    }
                }
            }
            ui.historyError?.let { message -> item(key = "history-error") { Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
            if (ui.query.isBlank()) {
                item(key = "recent-title") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recent music searches", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        if (recent.isNotEmpty()) TextButton(shape = MaterialTheme.shapes.medium, onClick = { vm.clearHistory() }, modifier = Modifier.heightIn(min = space.xxxxxl).semantics { contentDescription = "Clear recent music searches on this device" }) { Text("Clear") }
                    }
                }
                if (recent.isEmpty()) item(key = "recent-empty") {
                    Text("No music searches saved on this device. Search Audius and Internet Archive, or submit a MusicBrainz metadata search.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(recent, key = { "recent:${it.key}" }) { search ->
                    TextButton(shape = MaterialTheme.shapes.medium, onClick = { vm.useRecent(search) }, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(search.query, style = MaterialTheme.typography.bodyLarge)
                            Text(search.filters.sources.joinToString { it.label() }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (ui.suggestions.isNotEmpty()) {
                item(key = "suggestions-title") { Text("Previously loaded titles and creators", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall) }
                items(ui.suggestions, key = { "suggestion:$it" }) { suggestion ->
                    TextButton(shape = MaterialTheme.shapes.medium, onClick = { vm.submit(suggestion) }, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text(suggestion, Modifier.fillMaxWidth()) }
                }
            }
            items(ui.providers, key = { "provider:${it.source}" }) { provider ->
                MusicProviderStatus(provider, ui.loading || ui.loadingMore) { vm.retry(provider.source) }
            }
            if (ui.loading) item(key = "loading") { MusicSearchMessage("Searching selected providers", progress = true) }
            if (ui.hasSearched && !ui.loading && ui.resultCount == 0) item(key = "empty") {
                val failed = ui.providers.any { it.error != null } || ui.error != null
                MusicSearchMessage(
                    if (failed) "No results available from the responding providers" else "No matching catalog entries",
                    if (ui.filters.facets.isNotEmpty()) "No loaded entries have this provider fact. Clear the filter or load more results."
                    else if (failed) "One or more sources are offline or unavailable. Retry a source above; other sources remain independent."
                    else "Try a different query or source. Missing categories, languages and countries are not guessed.",
                )
            }
            if (ui.resultCount > 0) item(key = "results-title") {
                Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    Text("Catalog results", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text("${ui.resultCount} loaded entries · source variants stay separate", style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Playback and downloads are checked against the selected source and recording rights.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(ui.visibleTracks, key = { "track:${it.key.encoded()}" }) { track ->
                MusicSearchResultCard(track.title, track.key.source, track.playable.label(), track.artwork.firstOrNull()?.url,
                    track.credits.joinToString { it.name }, { onOpenTrack(track.key) })
                com.shslabs.shstube.core.ui.LocalMusicTrackActions.current(track)
            }
            items(ui.visibleAlbums, key = { "album:${it.key.encoded()}" }) { album ->
                MusicSearchResultCard(album.title, album.key.source, album.kind.label(), album.artwork.firstOrNull()?.url,
                    album.credits.joinToString { it.name }, { onOpenAlbum(album.key) })
            }
            items(ui.visibleArtists, key = { "artist:${it.key.encoded()}" }) { artist ->
                MusicSearchResultCard(artist.name, artist.key.source, "Artist · metadata only · no audio supplied", artist.artwork.firstOrNull()?.url,
                    artist.aliases.joinToString(), { onOpenArtist(artist.key) })
            }
            if (ui.loadingMore) item(key = "loading-more") { MusicSearchMessage("Loading the next provider page", progress = true) }
            if (!ui.loading && !ui.loadingMore && ui.providers.any { it.next != null && it.error == null }) item(key = "more") {
                TextButton(shape = MaterialTheme.shapes.medium, onClick = vm::loadMore, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Load more results") }
            }
            if (ui.metadata && !ui.hasSearched && ui.query.isNotBlank()) item(key = "submit-note") { MusicSearchMessage("Submit to search MusicBrainz", "Metadata search only runs when you submit.") }
        }
    }
}

@Composable
private fun MusicProviderStatus(provider: MusicProviderState, busy: Boolean, onRetry: () -> Unit) {
    val space = MaterialTheme.spacing
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.xs)) {
        Text(provider.source.label(), style = MaterialTheme.typography.labelLarge)
        val error = provider.error
        Text(when {
            provider.loading -> "Loading provider catalog"
            error != null -> "${error.label()}: ${error.message}"
            provider.stale -> "Offline or provider unavailable · showing cached metadata"
            else -> "Provider response loaded"
        }, style = MaterialTheme.typography.bodySmall, color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if (error != null) TextButton(shape = MaterialTheme.shapes.medium, onClick = onRetry, enabled = !busy, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Retry ${provider.source.label()}") }
    }
}

@Composable
private fun MusicSearchMessage(title: String, message: String = "", progress: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
        if (progress) CircularProgressIndicator(Modifier.size(MaterialTheme.spacing.xxl).semantics { contentDescription = title })
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
