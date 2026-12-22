package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*

/** Public reachability is not recording permission. Keep streaming and offline checks separate. */
fun musicPlaybackUnavailable(track: MusicTrack): String? {
    if (track.key.source !in setOf(MusicSource.AUDIUS, MusicSource.ARCHIVE, MusicSource.YOUTUBE)) return "This source supplies metadata, not audio"
    if (track.playable != MusicPlayable.AVAILABLE || !track.access.public || track.access.streamable == false || track.access.restricted ||
        track.rights.any { it.status in setOf(MusicRightsStatus.RESTRICTED, MusicRightsStatus.CONTRADICTORY) }) return "This recording is unavailable for playback"
    if (track.key.source == MusicSource.YOUTUBE) return if (track.key.id.matches(Regex("[A-Za-z0-9_-]{11}"))) null else "Invalid video ID"
    if (track.key.source == MusicSource.AUDIUS) return null
    val evidence = track.rights.filter { it.source == track.key.source && it.entityId == track.key.id && it.scope in setOf(MusicScope.ITEM, MusicScope.TRACK) }
    if (evidence.isEmpty() || evidence.any { e ->
            when (e.status) {
                MusicRightsStatus.DECLARED_LICENSE -> e.licenseCode == null || MusicRightsPolicy().normalizeLicense(e.licenseUrl) != e.licenseCode
                MusicRightsStatus.VERIFIED_PUBLIC_DOMAIN -> e.verificationReference.isNullOrBlank() || e.jurisdiction.isNullOrBlank()
                else -> true
            }
        }) return "Recording-rights evidence is missing or unsupported; public access alone does not permit playback"
    return null
}
