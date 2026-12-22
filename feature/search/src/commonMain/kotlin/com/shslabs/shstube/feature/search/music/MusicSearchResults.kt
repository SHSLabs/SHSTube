package com.shslabs.shstube.feature.search.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.designsystem.QtDepth
import androidx.compose.material3.CardDefaults
import com.shslabs.shstube.core.data.music.MusicMetadataEntity
import com.shslabs.shstube.core.model.*

/** Local presentation filters never imply that a provider searched an exhaustive category. */
enum class MusicSearchType(val label: String) { ALL("All"), TRACKS("Tracks"), ALBUMS("Albums / source items"), ARTISTS("Artists") }

data class MusicSearchUiState(
    val query: String = "",
    val filters: MusicFilters = MusicFilters(),
    val type: MusicSearchType = MusicSearchType.ALL,
    val metadata: Boolean = false,
    val metadataEntity: MusicMetadataEntity = MusicMetadataEntity.ARTIST,
    val tracks: List<MusicTrack> = emptyList(),
    val albums: List<MusicAlbum> = emptyList(),
    val artists: List<MusicArtist> = emptyList(),
    val providers: List<MusicProviderState> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val hasSearched: Boolean = false,
    val error: MusicError? = null,
    val historyError: String? = null,
    val suggestions: List<String> = emptyList(),
) {
    val availableFacets: List<MusicFacet> get() = (tracks.flatMap { it.facets } + albums.flatMap { it.searchFacets() } + artists.flatMap { it.facts.searchFacets() })
        .filter { it.evidence.value.isNotBlank() }.distinctBy { Triple(it.kind, it.evidence.scope, it.evidence.value) }
    val visibleTracks get() = if (type in setOf(MusicSearchType.ALL, MusicSearchType.TRACKS)) tracks.filter { matchesFacets(it.facets, filters.facets) } else emptyList()
    val visibleAlbums get() = if (type in setOf(MusicSearchType.ALL, MusicSearchType.ALBUMS)) albums.filter { matchesFacets(it.searchFacets(), filters.facets) } else emptyList()
    val visibleArtists get() = if (type in setOf(MusicSearchType.ALL, MusicSearchType.ARTISTS)) artists.filter { matchesFacets(it.facts.searchFacets(), filters.facets) } else emptyList()
    val resultCount get() = visibleTracks.size + visibleAlbums.size + visibleArtists.size
}

@Composable
internal fun MusicSearchResultCard(title: String, source: MusicSource, kind: String, artwork: String?, credits: String, onOpen: () -> Unit) {
    val space = MaterialTheme.spacing
    OutlinedCard(onClick = onOpen, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)
        .semantics { contentDescription = "Open details for $title, ${source.label()}, $kind" },
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.outlinedCardElevation(
            defaultElevation = QtDepth.Elevation,
            pressedElevation = QtDepth.Elevation,
            focusedElevation = QtDepth.Elevation,
            hoveredElevation = QtDepth.Elevation,
            draggedElevation = QtDepth.Elevation,
            disabledElevation = QtDepth.Elevation,
        ),
    ) {
        Column(Modifier.padding(space.md), verticalArrangement = Arrangement.spacedBy(space.sm)) {
            if (artwork != null) AsyncImage(artwork, null, modifier = Modifier.size(space.xxxxxl * 2), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (credits.isNotBlank()) Text(credits, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${source.label()} · $kind", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun MusicAlbum.searchFacets(): List<MusicFacet> = (facets + facts.searchFacets()).distinct()

/** Project known scopes only. A title/artist/location never supplies an inferred language or country. */
internal fun List<MusicFact>.searchFacets(): List<MusicFacet> = mapNotNull { fact ->
    val kind = when (fact.scope) {
        MusicScope.ARTIST_AREA, MusicScope.ARTIST_BEGIN_AREA -> MusicFacetKind.ARTIST_AREA
        MusicScope.CREATOR_LOCATION -> MusicFacetKind.CREATOR_LOCATION
        MusicScope.RELEASE_COUNTRY -> MusicFacetKind.RELEASE_COUNTRY
        MusicScope.AUDIO_LANGUAGE -> MusicFacetKind.AUDIO_LANGUAGE
        MusicScope.RELEASE_TEXT_LANGUAGE -> MusicFacetKind.RELEASE_TEXT_LANGUAGE
        MusicScope.RELEASE_DATE, MusicScope.UPLOAD_DATE, MusicScope.RECORDING_DATE, MusicScope.ITEM_DATE -> MusicFacetKind.YEAR
        else -> return@mapNotNull null
    }
    if (kind == MusicFacetKind.YEAR) {
        val year = Regex("^[0-9]{4}(?:-|$)").find(fact.value)?.value?.take(4) ?: return@mapNotNull null
        MusicFacet(kind, fact.copy(value = year))
    } else MusicFacet(kind, fact)
}

internal fun normalizedQuery(value: String): String = value.trim().replace(Regex("\\s+"), " ")
internal fun matchesFacets(actual: List<MusicFacet>, wanted: List<MusicFacet>): Boolean = wanted.all { filter ->
    actual.any { it.kind == filter.kind && it.evidence.scope == filter.evidence.scope && it.evidence.value == filter.evidence.value }
}

/** Each flow emission is a snapshot of this request, not another page to append to the last emission. */
internal fun mergeSearchSnapshot(base: MusicSearchUiState, page: MusicSearchState, requested: Set<MusicSource>): MusicSearchUiState {
    val statuses = (base.providers.filterNot { it.source in requested } + page.providers).sortedBy { it.source.name }
    val failed = page.providers.filter { it.error != null }.map { it.source }.toSet()
    fun <T> merge(old: List<T>, incoming: List<T>, source: (T) -> MusicSource, key: (T) -> MusicKey): List<T> {
        // The base is frozen at request start. Cache -> fresh emissions replace the same page.
        val lists = (old + incoming).associateBy(key).values.groupBy(source).toSortedMap(compareBy { it.name }).values.toList()
        return buildList { repeat(lists.maxOfOrNull { it.size } ?: 0) { rank -> lists.forEach { it.getOrNull(rank)?.let(::add) } } }
    }
    return base.copy(
        tracks = merge(base.tracks, page.tracks, { it.key.source }, { it.key }),
        albums = merge(base.albums, page.albums, { it.key.source }, { it.key }),
        providers = statuses.map { status ->
            if (status.source in failed) status.copy(next = base.providers.firstOrNull { it.source == status.source }?.next) else status
        },
    )
}

internal fun MusicSource.label(): String = when (this) {
    MusicSource.YOUTUBE -> "YouTube Music"
    MusicSource.AUDIUS -> "Audius"
    MusicSource.ARCHIVE -> "Internet Archive"
    MusicSource.MUSICBRAINZ -> "MusicBrainz"
    MusicSource.COVER_ART_ARCHIVE -> "Cover Art Archive"
}
internal fun MusicError.label(): String = when (kind) {
    MusicErrorKind.OFFLINE -> "Offline"
    MusicErrorKind.RATE_LIMITED -> "Rate limited"
    MusicErrorKind.RESTRICTED -> "Access restricted"
    MusicErrorKind.NO_RESULTS -> "No results"
    MusicErrorKind.UNSUPPORTED -> "Not supported"
    MusicErrorKind.NOT_FOUND -> "Not found"
    MusicErrorKind.MALFORMED -> "Invalid provider response"
    MusicErrorKind.TEMPORARY -> "Provider unavailable"
}
internal fun MusicFacet.label(): String = "${kind.label()} · ${evidence.scope.name.lowercase().replace('_', ' ')}: ${evidence.value}"
internal fun MusicFacetKind.label(): String = when (this) {
    MusicFacetKind.GENRE -> "Genre / tag"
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
internal fun MusicPlayable.label(): String = when (this) {
    MusicPlayable.AVAILABLE -> "Provider marks stream available"
    MusicPlayable.UNKNOWN -> "Availability unknown"
    MusicPlayable.RESTRICTED -> "Restricted by provider"
    MusicPlayable.UNAVAILABLE -> "Unavailable"
    MusicPlayable.METADATA_ONLY -> "Metadata only · no audio supplied"
}
internal fun MusicAlbumKind.label(): String = when (this) {
    MusicAlbumKind.ALBUM -> "Album"
    MusicAlbumKind.PLAYLIST -> "Provider playlist"
    MusicAlbumKind.RELEASE -> "Release · metadata only"
    MusicAlbumKind.RELEASE_GROUP -> "Release group · metadata only"
    MusicAlbumKind.ARCHIVE_ITEM -> "Archive source item"
    MusicAlbumKind.CONCERT -> "Concert recording"
}
