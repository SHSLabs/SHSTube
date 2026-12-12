package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicPlaybackPolicyTest {
    private fun track(source: MusicSource, rights: List<MusicRightsEvidence> = emptyList()) = MusicTrack(
        key = if (source == MusicSource.ARCHIVE) MusicKey(source, "archive-id", "track.mp3") else MusicKey(source, "track-id"),
        title = "Track", sourcePage = "https://source.example/track", playable = MusicPlayable.AVAILABLE,
        access = MusicAccess(public = true, streamable = true), rights = rights,
    )

    @Test fun audiusStreamingDoesNotRequireDownloadEvidence() {
        assertNull(musicPlaybackUnavailable(track(MusicSource.AUDIUS)))
        assertEquals("This recording is unavailable for playback", musicPlaybackUnavailable(
            track(MusicSource.AUDIUS).copy(access = MusicAccess(public = true, restricted = true))))
    }

    @Test fun archiveRequiresExactSupportedRightsEvidence() {
        val unknown = track(MusicSource.ARCHIVE, listOf(MusicRightsEvidence(MusicSource.ARCHIVE, "archive-id", MusicScope.ITEM,
            "https://archive.org/details/archive-id")))
        assertEquals("Recording-rights evidence is missing or unsupported; public access alone does not permit playback", musicPlaybackUnavailable(unknown))
        val cc = MusicRightsEvidence(MusicSource.ARCHIVE, "archive-id", MusicScope.ITEM, "https://archive.org/details/archive-id",
            status = MusicRightsStatus.DECLARED_LICENSE, licenseUrl = "https://creativecommons.org/licenses/by/4.0/", licenseCode = "CC-BY-4.0")
        assertNull(musicPlaybackUnavailable(track(MusicSource.ARCHIVE, listOf(cc))))
        assertEquals("Recording-rights evidence is missing or unsupported; public access alone does not permit playback",
            musicPlaybackUnavailable(track(MusicSource.ARCHIVE, listOf(cc.copy(licenseCode = "CC0-1.0")))))
    }
}
