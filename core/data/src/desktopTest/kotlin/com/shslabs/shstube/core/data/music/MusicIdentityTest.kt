package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class MusicIdentityTest {
    @Test fun keysRoundTripWithoutDelimiterCollisions() {
        listOf(
            MusicKey(MusicSource.AUDIUS, "abc"),
            MusicKey(MusicSource.ARCHIVE, "item:with+spaces", "folder/a:b + %.mp3"),
            MusicKey(MusicSource.ARCHIVE, "unicode", "曲.flac"),
        ).forEach { assertEquals(it, MusicKey.decode(it.encoded())) }
        assertNotEquals(MusicKey(MusicSource.ARCHIVE, "a:b", "c").encoded(), MusicKey(MusicSource.ARCHIVE, "a", "b:c").encoded())
    }
    @Test fun snapshotsKeepUnknownRightsAndMissingValues() {
        val track = MusicTrack(MusicKey(MusicSource.AUDIUS, "a"), "Track", sourcePage = "https://audius.co/example/track")
        assertEquals(track, Json.decodeFromString<MusicTrack>(Json.encodeToString(track)))
        assertNull(track.durationMs)
        assertEquals(MusicPlayable.UNKNOWN, track.playable)
        assertTrue(track.rights.isEmpty())
        assertTrue(track.facets.isEmpty())
    }
    @Test fun capabilitiesDoNotIncludeUnverifiedEndpoints() {
        assertEquals(MusicErrorKind.UNSUPPORTED, unsupported().error.kind)
    }
}
