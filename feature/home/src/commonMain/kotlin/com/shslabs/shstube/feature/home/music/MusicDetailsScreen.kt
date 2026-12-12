package com.shslabs.shstube.feature.home.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.ui.readableWidth
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.MusicAlbum
import com.shslabs.shstube.core.model.MusicArtist
import com.shslabs.shstube.core.model.MusicErrorKind
import com.shslabs.shstube.core.model.MusicKey
import com.shslabs.shstube.core.model.MusicTrack
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf


@Composable
fun MusicDetailsScreen(
    key: String,
    kind: String,
    onBack: () -> Unit,
    onOpenArtist: (MusicKey) -> Unit,
    onOpenAlbum: (MusicKey) -> Unit,
    onOpenTrack: (MusicKey) -> Unit,
    onOpenSource: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val musicKey = remember(key) { runCatching { MusicKey.decode(key) }.getOrNull() }
    if (musicKey == null) {
        MusicDetailsLayout("Music details", onBack, modifier) { MusicState("Invalid provider identity", "This music link could not be decoded.") }
        return
    }
    val vm = koinViewModel<MusicDetailsViewModel>(key = "music-$kind-${musicKey.encoded()}") { parametersOf(musicKey, kind) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(musicKey, kind) { vm.load() }
    MusicDetailsLayout(
        title = when (kind) { "artist" -> "Artist details"; "track" -> "Track details"; else -> "Source details" },
        onBack = onBack,
        modifier = modifier,
    ) {
        when {
            ui.loading -> MusicState("Loading provider details", progress = true)
            ui.error != null -> MusicState(
                when (ui.error?.kind) {
                    MusicErrorKind.OFFLINE -> "Offline"
                    MusicErrorKind.UNSUPPORTED -> "Details not supplied by this provider"
                    MusicErrorKind.NOT_FOUND -> "Catalog entry not found"
                    else -> "Details unavailable"
                }, ui.error?.message.orEmpty(), onRetry = if (ui.error?.kind in setOf(MusicErrorKind.UNSUPPORTED, MusicErrorKind.NOT_FOUND)) null else vm::load,
            )
            else -> {
                if (ui.stale) Text("Offline or provider unavailable. Showing cached metadata.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val track = ui.track
                val artist = ui.artist
                val album = ui.album
                when {
                    track != null -> MusicTrackDetails(track, onOpenArtist, onOpenAlbum, onOpenSource)
                    artist != null -> MusicArtistDetails(artist, onOpenSource)
                    album != null -> MusicAlbumDetails(album, onOpenArtist, onOpenTrack, onOpenSource)
                    else -> MusicState("No provider details were returned", "This catalog entry has no available detail record.")
                }
            }
        }
    }
}

@Composable
private fun MusicDetailsLayout(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val space = MaterialTheme.spacing
    Column(modifier.fillMaxSize().readableWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = space.sm, vertical = space.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(space.xxxxxl)) { Icon(QtIcons.ArrowBack, "Back") }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = space.lg).padding(bottom = space.xxl + LocalBottomBarHeight.current).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(space.md),
        ) { content() }
    }
}

@Composable
private fun MusicTrackDetails(track: MusicTrack, onOpenArtist: (MusicKey) -> Unit, onOpenAlbum: (MusicKey) -> Unit, onOpenSource: (String) -> Unit) {
    val space = MaterialTheme.spacing
    MusicArtwork(track.artwork.firstOrNull()?.url, track.title, Modifier.fillMaxWidth().aspectRatio(1.6f))
    Text(track.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    MusicArtworkAttribution(track.artwork, onOpenSource)
    MusicMetadataLine("Source", track.key.source.detailName)
    MusicMetadataLine("Availability", track.playable.displayName)
    track.durationMs?.let { MusicMetadataLine("Duration", durationLabel(it)) }
    track.credits.forEach { credit ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${credit.role?.let { "$it: " }.orEmpty()}${credit.name}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            credit.key?.let { artist -> TextButton(shape = MaterialTheme.shapes.medium, onClick = { onOpenArtist(artist) }, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Artist details") } }
        }
    }
    track.album?.let { album -> TextButton(shape = MaterialTheme.shapes.medium, onClick = { onOpenAlbum(album) }, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Open linked release or source item") } }
    com.shslabs.shstube.core.ui.LocalMusicTrackActions.current(track)
    Text("Catalog facts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    if (track.facets.isEmpty()) Text("No genre, language, country, or year facts were supplied by the provider.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    track.facets.forEach { MusicFactRow(it, onOpenSource) }
    if (track.rights.isNotEmpty()) {
        Text("Rights and attribution", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        track.rights.forEach { MusicRightsRow(it, onOpenSource) }
    } else Text("No recording rights statement was supplied. Catalog access is not download permission.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    MusicSourceLink(track.sourcePage, onOpenSource)
}

@Composable
private fun MusicArtistDetails(artist: MusicArtist, onOpenSource: (String) -> Unit) {
    MusicArtwork(artist.artwork.firstOrNull()?.url, artist.name, Modifier.fillMaxWidth().aspectRatio(1.6f))
    Text(artist.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    MusicArtworkAttribution(artist.artwork, onOpenSource)
    MusicMetadataLine("Source", artist.key.source.detailName)
    if (artist.key.source == com.shslabs.shstube.core.model.MusicSource.MUSICBRAINZ) Text("Metadata only · no audio supplied", style = MaterialTheme.typography.labelLarge)
    MusicUnavailableActions()
    artist.mbid?.let { MusicMetadataLine("MusicBrainz ID", it) }
    if (artist.aliases.isNotEmpty()) MusicMetadataLine("Aliases supplied by source", artist.aliases.joinToString())
    Text("Artist area facts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    if (artist.facts.isEmpty()) Text("No artist area or creator location was supplied.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    artist.facts.forEach { MusicFactRow(it, onOpenSource) }
    artist.sourceLinks.forEach { MusicSourceLink(it, onOpenSource) }
}

@Composable
private fun MusicAlbumDetails(album: MusicAlbum, onOpenArtist: (MusicKey) -> Unit, onOpenTrack: (MusicKey) -> Unit, onOpenSource: (String) -> Unit) {
    val space = MaterialTheme.spacing
    MusicArtwork(album.artwork.firstOrNull()?.url, album.title, Modifier.fillMaxWidth().aspectRatio(1.6f))
    Text(album.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    MusicArtworkAttribution(album.artwork, onOpenSource)
    MusicMetadataLine("Entity type", album.kind.detailName)
    if (album.key.source == com.shslabs.shstube.core.model.MusicSource.MUSICBRAINZ) Text("Metadata only · no audio supplied", style = MaterialTheme.typography.labelLarge)
    MusicUnavailableActions()
    MusicMetadataLine("Source", album.key.source.detailName)
    album.credits.forEach { credit ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${credit.role?.let { "$it: " }.orEmpty()}${credit.name}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            credit.key?.let { artist -> TextButton(shape = MaterialTheme.shapes.medium, onClick = { onOpenArtist(artist) }, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Artist details") } }
        }
    }
    album.facts.forEach { MusicFactRow(it, onOpenSource) }
    album.facets.forEach { MusicFactRow(it, onOpenSource) }
    if (album.tracks.isEmpty()) Text("No linked track entries were supplied by the provider.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (album.facts.isEmpty() && album.facets.isEmpty()) Text("No category, language, country, or date facts were supplied.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (album.tracks.isNotEmpty()) {
        Text("Catalog entries", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text("${album.tracks.size} provider-linked entries", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        album.tracks.forEachIndexed { index, key ->
            TextButton(shape = MaterialTheme.shapes.medium, onClick = { onOpenTrack(key) }, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) {
                Text("Open catalog entry ${index + 1} (${key.source.detailName})", Modifier.fillMaxWidth())
            }
        }
    }
    if (album.rights.isNotEmpty()) {
        Text("Rights and attribution", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        album.rights.forEach { MusicRightsRow(it, onOpenSource) }
    }
    MusicSourceLink(album.sourcePage, onOpenSource)
}

private fun durationLabel(durationMs: Long): String {
    if (durationMs < 0) return "Unknown"
    val totalSeconds = durationMs / 1_000
    return "${totalSeconds / 60}:${(totalSeconds % 60).toString().padStart(2, '0')}"
}
