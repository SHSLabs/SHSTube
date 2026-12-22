package com.shslabs.shstube.feature.home.music

import com.shslabs.shstube.core.model.*
import org.junit.Assert.*
import org.junit.Test

class MusicPresentationTest {
    @Test fun providerIdentityRoundTripsWithoutFlatteningArchiveFiles() {
        val key = MusicKey(MusicSource.ARCHIVE, "concert:2024", "set 1/track:01.flac")
        assertEquals(key, MusicKey.decode(key.encoded()))
        assertNotEquals(key, MusicKey(MusicSource.ARCHIVE, key.id, "set 1/track:01.mp3"))
        assertTrue(runCatching { MusicKey.decode("not-a-provider") }.isFailure)
    }

    @Test fun availabilityDistinguishesPlaybackChecksFromMetadataOnly() {
        assertTrue(MusicPlayable.AVAILABLE.displayName.contains("checked on play"))
        assertEquals("YouTube Music", MusicSource.YOUTUBE.detailName)
        assertTrue(MusicPlayable.METADATA_ONLY.displayName.contains("metadata only"))
        assertNotEquals(MusicPlayable.UNKNOWN.displayName, MusicPlayable.METADATA_ONLY.displayName)
    }

    @Test fun albumKindsAndSourcesAreNotRelabeled() {
        assertEquals("Provider playlist", MusicAlbumKind.PLAYLIST.displayName)
        assertEquals("Internet Archive item", MusicAlbumKind.ARCHIVE_ITEM.detailName)
        assertEquals("Concert recording", MusicAlbumKind.CONCERT.detailName)
        assertEquals("MusicBrainz release", MusicAlbumKind.RELEASE.detailName)
        assertEquals("MusicBrainz", MusicSource.MUSICBRAINZ.detailName)
        assertNotEquals(MusicFacetKind.AUDIO_LANGUAGE.displayName, MusicFacetKind.RELEASE_TEXT_LANGUAGE.displayName)
        assertNotEquals(MusicFacetKind.ARTIST_AREA.displayName, MusicFacetKind.RELEASE_COUNTRY.displayName)
    }
}
