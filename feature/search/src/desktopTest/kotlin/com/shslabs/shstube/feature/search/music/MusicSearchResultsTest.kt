package com.shslabs.shstube.feature.search.music

import com.shslabs.shstube.core.model.*
import org.junit.Assert.*
import org.junit.Test

class MusicSearchResultsTest {
    private fun track(source: MusicSource, id: String, title: String = "Same title") = MusicTrack(
        MusicKey(source, id, if (source == MusicSource.ARCHIVE) "$id.mp3" else null), title,
        sourcePage = "https://example.org/source/$id", durationMs = 7_200_000,
    )
    private fun fact(scope: MusicScope, value: String) = MusicFact(
        MusicSource.MUSICBRAINZ, "entity", "source-field", value, value, scope, MusicConfidence.STRUCTURED,
    )

    @Test fun whitespaceIsNormalizedWithoutInventingAQuery() {
        assertEquals("Real Artist", normalizedQuery("  Real\n Artist  "))
        assertEquals("", normalizedQuery("\t\n "))
        assertEquals("NASHEED", normalizedQuery(" NASHEED "))
    }

    @Test fun snapshotReplacesCachedPageInsteadOfAccumulatingEmissions() {
        val base = MusicSearchUiState(tracks = listOf(track(MusicSource.AUDIUS, "one")))
        val cached = MusicSearchState("q", tracks = listOf(track(MusicSource.AUDIUS, "old")))
        val fresh = MusicSearchState("q", tracks = listOf(track(MusicSource.AUDIUS, "new")))
        assertEquals(2, mergeSearchSnapshot(base, cached, setOf(MusicSource.AUDIUS)).tracks.size)
        val result = mergeSearchSnapshot(base, fresh, setOf(MusicSource.AUDIUS))
        assertEquals(listOf("one", "new"), result.tracks.map { it.key.id })
    }

    @Test fun identicalProviderIdsDedupButSourceVariantsAndLongRecordingsSurvive() {
        val a = track(MusicSource.AUDIUS, "a")
        val b = track(MusicSource.ARCHIVE, "a")
        val result = mergeSearchSnapshot(MusicSearchUiState(), MusicSearchState("q", tracks = listOf(a, a, b)), setOf(MusicSource.AUDIUS, MusicSource.ARCHIVE))
        assertEquals(2, result.tracks.size)
        assertEquals(7_200_000L, result.tracks.last().durationMs)
        assertNotEquals(result.tracks.first().key, result.tracks.last().key)
    }

    @Test fun sourcesInterleaveFairlyRegardlessOfArrivalOrder() {
        val state = MusicSearchUiState(tracks = listOf(track(MusicSource.AUDIUS, "a1"), track(MusicSource.AUDIUS, "a2")))
        val result = mergeSearchSnapshot(state, MusicSearchState("q", tracks = listOf(track(MusicSource.ARCHIVE, "b1"), track(MusicSource.ARCHIVE, "b2"))), setOf(MusicSource.ARCHIVE))
        assertEquals(listOf(MusicSource.ARCHIVE, MusicSource.AUDIUS, MusicSource.ARCHIVE, MusicSource.AUDIUS), result.tracks.map { it.key.source })
    }

    @Test fun missingLanguageAndCountryRemainUnknown() {
        val state = MusicSearchUiState(tracks = listOf(track(MusicSource.AUDIUS, "a")))
        assertTrue(state.availableFacets.isEmpty())
        val filter = MusicFacet(MusicFacetKind.AUDIO_LANGUAGE, fact(MusicScope.AUDIO_LANGUAGE, "eng"))
        assertTrue(state.copy(filters = MusicFilters(facets = listOf(filter))).visibleTracks.isEmpty())
        assertEquals(1, state.visibleTracks.size)
    }

    @Test fun releaseLanguageCountryAndArtistAreaDoNotBecomeAudioLanguage() {
        val facts = listOf(fact(MusicScope.RELEASE_TEXT_LANGUAGE, "eng"), fact(MusicScope.RELEASE_COUNTRY, "GB"), fact(MusicScope.ARTIST_AREA, "GB"))
        val facets = facts.searchFacets()
        assertFalse(facets.any { it.kind == MusicFacetKind.AUDIO_LANGUAGE })
        assertFalse(matchesFacets(facets, listOf(MusicFacet(MusicFacetKind.AUDIO_LANGUAGE, fact(MusicScope.AUDIO_LANGUAGE, "eng")))))
        assertTrue(facets.any { it.kind == MusicFacetKind.RELEASE_COUNTRY })
        assertTrue(facets.any { it.kind == MusicFacetKind.ARTIST_AREA })
    }

    @Test fun yearKeepsItsDateScopeAndRawEvidence() {
        val date = fact(MusicScope.UPLOAD_DATE, "2024-03-01")
        val facet = listOf(date).searchFacets().single()
        assertEquals("2024", facet.evidence.value)
        assertEquals("2024-03-01", facet.evidence.raw)
        assertEquals(MusicScope.UPLOAD_DATE, facet.evidence.scope)
    }

    @Test fun failurePreservesOtherProvidersAndFailedCursorForRetry() {
        val cursor = MusicCursor(MusicSource.ARCHIVE, "2")
        val base = MusicSearchUiState(tracks = listOf(track(MusicSource.AUDIUS, "a")), providers = listOf(
            MusicProviderState(MusicSource.AUDIUS), MusicProviderState(MusicSource.ARCHIVE, next = cursor),
        ))
        val failed = MusicProviderState(MusicSource.ARCHIVE, error = MusicError(MusicErrorKind.OFFLINE, "Offline"))
        val result = mergeSearchSnapshot(base, MusicSearchState("q", providers = listOf(failed)), setOf(MusicSource.ARCHIVE))
        assertEquals(1, result.tracks.size)
        assertEquals(cursor, result.providers.single { it.source == MusicSource.ARCHIVE }.next)
        assertNull(result.providers.single { it.source == MusicSource.AUDIUS }.error)
    }

    @Test fun staleGenerationsCannotCommitAndPagingRotatesSources() {
        val session = MusicSearchSession()
        val old = session.generation
        session.invalidate()
        assertFalse(session.isCurrent(old))
        assertTrue(session.isCurrent(session.generation))
        val providers = listOf(MusicProviderState(MusicSource.ARCHIVE, next = MusicCursor(MusicSource.ARCHIVE, "2")), MusicProviderState(MusicSource.AUDIUS, next = MusicCursor(MusicSource.AUDIUS, "30")))
        assertEquals(MusicSource.ARCHIVE, session.nextSource(providers))
        assertEquals(MusicSource.AUDIUS, session.nextSource(providers))
        assertEquals(MusicSource.ARCHIVE, session.nextSource(providers))
        val cursor = providers.first().next
        assertNull(session.acceptCursor(cursor, cursor))
        val another = MusicCursor(MusicSource.ARCHIVE, "3")
        assertEquals(another, session.acceptCursor(cursor, another))
        assertNull(session.acceptCursor(another, cursor))
        session.resetPages()
        assertEquals(cursor, session.acceptCursor(null, cursor))
    }

    @Test fun sourceEntityAndAvailabilityLabelsRemainDistinct() {
        assertNotEquals(MusicAlbumKind.PLAYLIST.label(), MusicAlbumKind.ALBUM.label())
        assertNotEquals(MusicAlbumKind.CONCERT.label(), MusicAlbumKind.RELEASE.label())
        assertTrue(MusicPlayable.METADATA_ONLY.label().contains("no audio"))
        assertFalse(MusicPlayable.UNKNOWN.label().contains("Metadata only"))
    }
}
