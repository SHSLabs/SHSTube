package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*

/** Permission and technical accessibility are independent; an empty/unknown claim stays unknown. */
class MusicRightsPolicy {
    fun normalizeLicense(url: String?): String? {
        val parsed = url?.let(::safeMusicUrl) ?: return null
        if (parsed.host !in setOf("creativecommons.org", "www.creativecommons.org")) return null
        val path = parsed.encodedPath.trim('/')
        return when {
            path.matches(Regex("licenses/by/(1\\.0|2\\.0|2\\.5|3\\.0|4\\.0)")) -> "CC-BY-${path.substringAfterLast('/')}"
            path.matches(Regex("licenses/by-sa/(1\\.0|2\\.0|2\\.5|3\\.0|4\\.0)")) -> "CC-BY-SA-${path.substringAfterLast('/')}"
            path == "publicdomain/zero/1.0" -> "CC0-1.0"
            else -> null // NC, ND, PD marks and free-text declarations are not blanket download grants.
        }
    }
    fun download(track: MusicTrack, resource: MusicStream?): MusicDownloadAvailability {
        if (track.key.source !in setOf(MusicSource.AUDIUS, MusicSource.ARCHIVE)) return MusicDownloadAvailability.Unsupported("This source supplies metadata, not audio")
        if (track.access.restricted || track.rights.any { it.status == MusicRightsStatus.RESTRICTED }) return MusicDownloadAvailability.Restricted(track.access.reason ?: "This item restricts access")
        if (track.playable == MusicPlayable.UNAVAILABLE || resource == null) return MusicDownloadAvailability.Unavailable("No supported public audio file is available")
        if (track.key.source == MusicSource.AUDIUS) return MusicDownloadAvailability.StreamOnly("Audius streaming does not grant offline download permission")
        if (track.rights.any { it.status == MusicRightsStatus.CONTRADICTORY }) return MusicDownloadAvailability.UnknownRights("This item's rights statements conflict")
        if (!track.access.public || track.access.downloadable != true) return MusicDownloadAvailability.Restricted("This file is not publicly downloadable")
        val evidence = track.rights.filter { it.source == track.key.source && it.entityId == track.key.id && it.scope in setOf(MusicScope.ITEM, MusicScope.TRACK) }
        if (evidence.any { it.status == MusicRightsStatus.UNKNOWN } || evidence.mapNotNull { it.licenseCode }.distinct().size > 1)
            return MusicDownloadAvailability.UnknownRights("Not all recording-rights claims agree")
        val allowed = evidence.filter { e ->
            e.status == MusicRightsStatus.DECLARED_LICENSE && e.licenseCode != null && normalizeLicense(e.licenseUrl) == e.licenseCode && !e.attribution.isNullOrBlank() ||
                e.status == MusicRightsStatus.VERIFIED_PUBLIC_DOMAIN && !e.verificationReference.isNullOrBlank() && !e.jurisdiction.isNullOrBlank()
        }
        if (allowed.isEmpty()) return MusicDownloadAvailability.UnknownRights("No supported recording-rights evidence; collection membership and public access are not permission")
        if (resource.key != track.key || resource.fileId != track.key.file || safeMusicUrl(resource.url) == null) return MusicDownloadAvailability.Unavailable("Audio resource does not match the selected file")
        return MusicDownloadAvailability.Allowed(resource, allowed)
    }
}
