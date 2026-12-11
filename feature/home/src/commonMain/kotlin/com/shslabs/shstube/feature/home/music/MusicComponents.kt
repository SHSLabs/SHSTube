package com.shslabs.shstube.feature.home.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.MusicAlbumKind
import com.shslabs.shstube.core.model.MusicConfidence
import com.shslabs.shstube.core.model.MusicFacet
import com.shslabs.shstube.core.model.MusicFacetKind
import com.shslabs.shstube.core.model.MusicPlayable
import com.shslabs.shstube.core.model.MusicRightsEvidence
import com.shslabs.shstube.core.model.MusicRightsStatus
import com.shslabs.shstube.core.model.MusicScope
import com.shslabs.shstube.core.model.MusicSource

@Composable
internal fun MusicUnavailableActions() {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
        Text("Playback and downloads are coming in the next update.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.material3.OutlinedButton(onClick = {}, enabled = false, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = MaterialTheme.spacing.xxxxxl)) {
            Text("Playback unavailable")
        }
        androidx.compose.material3.OutlinedButton(onClick = {}, enabled = false, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = MaterialTheme.spacing.xxxxxl)) {
            Text("Downloads unavailable")
        }
    }
}

@Composable
internal fun MusicArtworkAttribution(artwork: List<com.shslabs.shstube.core.model.MusicArtwork>, onOpenSource: (String) -> Unit) {
    artwork.distinctBy { it.sourcePage }.forEach { art ->
        MusicSourceLink(art.sourcePage, onOpenSource, "Artwork source · ${art.source.detailName}")
    }
}

@Composable
internal fun MusicArtwork(url: String?, label: String, modifier: Modifier = Modifier) {
    val space = MaterialTheme.spacing
    Box(
        modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .semantics { contentDescription = "Artwork for $label; image may be unavailable" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(QtIcons.MusicNote, null, Modifier.size(space.xxl), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url != null) AsyncImage(
            model = url,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        )
    }
}

@Composable
internal fun MusicState(title: String, message: String = "", progress: Boolean = false, onRetry: (() -> Unit)? = null) {
    val space = MaterialTheme.spacing
    Column(
        Modifier.fillMaxSize().padding(space.xxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (progress) CircularProgressIndicator(Modifier.size(space.xxl).semantics { contentDescription = title }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, Modifier.padding(top = if (progress) space.md else space.xs).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (message.isNotBlank()) Text(message, Modifier.padding(top = space.sm), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) TextButton(shape = MaterialTheme.shapes.medium, onClick = onRetry, modifier = Modifier.heightIn(min = space.xxxxxl)) { Text("Try again") }
    }
}

@Composable
internal fun MusicFactRow(fact: MusicFacet, onOpenSource: (String) -> Unit) {
    MusicFactRow(fact.evidence, onOpenSource, fact.kind.displayName)
}

@Composable
internal fun MusicFactRow(fact: com.shslabs.shstube.core.model.MusicFact, onOpenSource: (String) -> Unit, label: String = fact.scope.displayName) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
        Text("$label: ${fact.value}", style = MaterialTheme.typography.bodyLarge)
        Text(
            "${fact.source.detailName} · ${fact.field} · ${fact.confidence.displayName} · ${fact.scope.displayName}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("${fact.source.detailName} entity: ${fact.entityId}", style = com.shslabs.shstube.core.designsystem.MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (fact.raw != fact.value) Text("Raw source value: ${fact.raw}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        fact.attribution?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        fact.metadataLicenseUrl?.let { MusicSourceLink(it, onOpenSource, label = "Metadata license") }
    }
}

@Composable
internal fun MusicRightsRow(evidence: MusicRightsEvidence, onOpenSource: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
        Text("${evidence.status.displayName} · ${evidence.scope.displayName}", style = MaterialTheme.typography.bodyLarge)
        evidence.statement?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        evidence.licenseCode?.let { MusicMetadataLine("License identifier supplied", it) }
        evidence.attribution?.let { MusicMetadataLine("Attribution supplied", it) }
        evidence.jurisdiction?.let { MusicMetadataLine("Jurisdiction", it) }
        evidence.verificationReference?.let { MusicMetadataLine("Verification reference supplied", it) }
        MusicSourceLink(evidence.sourcePage, onOpenSource, label = "Rights source")
        evidence.licenseUrl?.let { MusicSourceLink(it, onOpenSource, label = "License details") }
    }
}

@Composable
internal fun MusicSourceLink(url: String, onOpenSource: (String) -> Unit, label: String = "Open source page") {
    val safe = remember(url) {
        runCatching { java.net.URI(url) }.getOrNull()?.let { uri ->
            uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
        } == true
    }
    TextButton(onClick = { if (safe) onOpenSource(url) }, enabled = safe,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = MaterialTheme.spacing.xxxxxl)
            .semantics { contentDescription = "$label: $url" },
    ) {
        Text("$label · $url", style = com.shslabs.shstube.core.designsystem.MonoTextStyle)
    }
}

@Composable
internal fun MusicMetadataLine(label: String, value: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

internal val MusicSource.detailName: String get() = when (this) {
    MusicSource.AUDIUS -> "Audius"
    MusicSource.ARCHIVE -> "Internet Archive"
    MusicSource.MUSICBRAINZ -> "MusicBrainz"
    MusicSource.COVER_ART_ARCHIVE -> "Cover Art Archive"
}
internal val MusicSource.displayName: String get() = when (this) {
    MusicSource.AUDIUS -> "Audius"
    MusicSource.ARCHIVE -> "Internet Archive"
    MusicSource.MUSICBRAINZ -> "MusicBrainz"
    MusicSource.COVER_ART_ARCHIVE -> "Cover Art Archive"
}
internal val MusicAlbumKind.displayName: String get() = when (this) {
    MusicAlbumKind.ALBUM -> "Album"
    MusicAlbumKind.PLAYLIST -> "Provider playlist"
    MusicAlbumKind.RELEASE -> "Release"
    MusicAlbumKind.RELEASE_GROUP -> "Release group"
    MusicAlbumKind.ARCHIVE_ITEM -> "Archive source item"
    MusicAlbumKind.CONCERT -> "Concert recording"
}
internal val MusicAlbumKind.detailName: String get() = when (this) {
    MusicAlbumKind.ALBUM -> "Album"
    MusicAlbumKind.PLAYLIST -> "Provider playlist"
    MusicAlbumKind.RELEASE -> "MusicBrainz release"
    MusicAlbumKind.RELEASE_GROUP -> "MusicBrainz release group"
    MusicAlbumKind.ARCHIVE_ITEM -> "Internet Archive item"
    MusicAlbumKind.CONCERT -> "Concert recording"
}
internal val MusicFacetKind.label: String get() = displayName
internal val MusicFacetKind.displayName: String get() = when (this) {
    MusicFacetKind.GENRE -> "Genre"
    MusicFacetKind.SUBJECT -> "Source subject"
    MusicFacetKind.COLLECTION -> "Archive collection"
    MusicFacetKind.ARTIST_AREA -> "Artist area"
    MusicFacetKind.CREATOR_LOCATION -> "Creator location"
    MusicFacetKind.RELEASE_COUNTRY -> "Release country"
    MusicFacetKind.AUDIO_LANGUAGE -> "Audio language"
    MusicFacetKind.RELEASE_TEXT_LANGUAGE -> "Release text language"
    MusicFacetKind.SOUNDTRACK -> "Soundtrack classification"
    MusicFacetKind.FILM -> "Film association"
    MusicFacetKind.YEAR -> "Year"
}
internal val MusicPlayable.displayName: String get() = when (this) {
    MusicPlayable.AVAILABLE -> "provider marks stream available; not playable in this update"
    MusicPlayable.UNKNOWN -> "availability unknown"
    MusicPlayable.RESTRICTED -> "restricted by provider"
    MusicPlayable.UNAVAILABLE -> "unavailable"
    MusicPlayable.METADATA_ONLY -> "metadata only"
}
private val MusicScope.displayName: String get() = when (this) {
    MusicScope.TRACK -> "Track"
    MusicScope.ITEM -> "Source item"
    MusicScope.ARTIST_AREA -> "Artist area"
    MusicScope.ARTIST_BEGIN_AREA -> "Artist begin area"
    MusicScope.CREATOR_LOCATION -> "Creator location"
    MusicScope.RELEASE_COUNTRY -> "Release country"
    MusicScope.AUDIO_LANGUAGE -> "Audio language"
    MusicScope.RELEASE_TEXT_LANGUAGE -> "Release text language"
    MusicScope.RELEASE_DATE -> "Release date"
    MusicScope.UPLOAD_DATE -> "Upload date"
    MusicScope.RECORDING_DATE -> "Recording date"
    MusicScope.ITEM_DATE -> "Source item date"
}
private val MusicConfidence.displayName: String get() = name.lowercase().replace('_', ' ')
private val MusicRightsStatus.displayName: String get() = name.lowercase().replace('_', ' ')
