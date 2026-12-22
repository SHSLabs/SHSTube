package com.shslabs.shstube.core.model

import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.serialization.Serializable

@Serializable
enum class MusicSource { AUDIUS, ARCHIVE, MUSICBRAINZ, COVER_ART_ARCHIVE, YOUTUBE }

/** Components are encoded separately; an Archive file, not its enclosing item, identifies a track. */
@Serializable
data class MusicKey(val source: MusicSource, val id: String, val file: String? = null) {
    init {
        require(id.isNotBlank())
        require(file == null || file.isNotBlank())
    }
    fun encoded(): String = listOfNotNull(source.name.lowercase(), encode(id), file?.let(::encode)).joinToString(":")
    companion object {
        private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        fun decode(s: String): MusicKey {
            val parts = s.split(':')
            require(parts.size in 2..3)
            val source = MusicSource.entries.single { it.name.equals(parts[0], true) }
            return MusicKey(source, URLDecoder.decode(parts[1], "UTF-8"), parts.getOrNull(2)?.let { URLDecoder.decode(it, "UTF-8") })
        }
    }
}

@Serializable
enum class MusicScope { TRACK, ITEM, ARTIST_AREA, ARTIST_BEGIN_AREA, CREATOR_LOCATION, RELEASE_COUNTRY, AUDIO_LANGUAGE, RELEASE_TEXT_LANGUAGE, RELEASE_DATE, UPLOAD_DATE, RECORDING_DATE, ITEM_DATE }
@Serializable
enum class MusicConfidence { STRUCTURED, DECLARED, TAG, VERIFIED }
@Serializable
data class MusicFact(
    val source: MusicSource, val entityId: String, val field: String, val raw: String,
    val value: String, val scope: MusicScope, val confidence: MusicConfidence,
    val mappingVersion: Int = 1, val attribution: String? = null, val metadataLicenseUrl: String? = null,
)
@Serializable
enum class MusicFacetKind { GENRE, SUBJECT, COLLECTION, ARTIST_AREA, CREATOR_LOCATION, RELEASE_COUNTRY, AUDIO_LANGUAGE, RELEASE_TEXT_LANGUAGE, SOUNDTRACK, FILM, YEAR }
@Serializable
data class MusicFacet(val kind: MusicFacetKind, val evidence: MusicFact)
@Serializable
data class MusicCredit(val name: String, val key: MusicKey? = null, val role: String? = null, val joinPhrase: String? = null)
@Serializable
data class MusicArtwork(val url: String, val sourcePage: String, val source: MusicSource, val width: Int? = null, val front: Boolean? = null, val approved: Boolean? = null)
@Serializable
data class MusicExternalIds(val recordingMbid: String? = null, val releaseMbid: String? = null, val artistMbids: List<String> = emptyList(), val isrcs: List<String> = emptyList())

@Serializable
enum class MusicRightsStatus { UNKNOWN, DECLARED_LICENSE, VERIFIED_PUBLIC_DOMAIN, CONTRADICTORY, RESTRICTED }
@Serializable
data class MusicRightsEvidence(
    val source: MusicSource, val entityId: String, val scope: MusicScope,
    val sourcePage: String, val status: MusicRightsStatus = MusicRightsStatus.UNKNOWN,
    val licenseUrl: String? = null, val licenseCode: String? = null, val statement: String? = null,
    val attribution: String? = null, val observedAt: Long = 0,
    val jurisdiction: String? = null, val verificationReference: String? = null,
)
@Serializable
data class MusicAccess(
    val public: Boolean = false, val streamable: Boolean? = null, val downloadable: Boolean? = null,
    val restricted: Boolean = false, val reason: String? = null,
)
@Serializable
enum class MusicPlayable { AVAILABLE, UNKNOWN, RESTRICTED, UNAVAILABLE, METADATA_ONLY }
@Serializable
data class MusicTrack(
    val key: MusicKey, val title: String, val credits: List<MusicCredit> = emptyList(),
    val album: MusicKey? = null, val durationMs: Long? = null, val artwork: List<MusicArtwork> = emptyList(),
    val sourcePage: String, val playable: MusicPlayable = MusicPlayable.UNKNOWN,
    val facets: List<MusicFacet> = emptyList(), val externalIds: MusicExternalIds = MusicExternalIds(),
    val rights: List<MusicRightsEvidence> = emptyList(), val access: MusicAccess = MusicAccess(),
    val recordingVersion: String? = null, val refreshedAt: Long = 0, val schemaVersion: Int = 1,
)
@Serializable
data class MusicArtist(
    val key: MusicKey, val name: String, val aliases: List<String> = emptyList(),
    val artwork: List<MusicArtwork> = emptyList(), val sourceLinks: List<String> = emptyList(),
    val mbid: String? = null, val facts: List<MusicFact> = emptyList(),
)
@Serializable
enum class MusicAlbumKind { ALBUM, PLAYLIST, RELEASE, RELEASE_GROUP, ARCHIVE_ITEM, CONCERT }
@Serializable
data class MusicAlbum(
    val key: MusicKey, val kind: MusicAlbumKind, val title: String, val sourcePage: String,
    val credits: List<MusicCredit> = emptyList(), val artwork: List<MusicArtwork> = emptyList(),
    val tracks: List<MusicKey> = emptyList(), val facts: List<MusicFact> = emptyList(),
    val rights: List<MusicRightsEvidence> = emptyList(), val facets: List<MusicFacet> = emptyList(),
)
@Serializable
data class MusicStream(
    val key: MusicKey, val fileId: String, val url: String, val expiresAt: Long? = null,
    val mimeType: String? = null, val codec: String? = null, val durationMs: Long? = null,
    val seekable: Boolean? = null, val rangeSupported: Boolean? = null,
    val headers: Map<String, String> = emptyMap(),
)
@Serializable
sealed interface MusicDownloadAvailability {
    @Serializable data class Allowed(val resource: MusicStream, val evidence: List<MusicRightsEvidence>) : MusicDownloadAvailability
    @Serializable data class StreamOnly(val reason: String) : MusicDownloadAvailability
    @Serializable data class UnknownRights(val reason: String) : MusicDownloadAvailability
    @Serializable data class Restricted(val reason: String) : MusicDownloadAvailability
    @Serializable data class Unavailable(val reason: String) : MusicDownloadAvailability
    @Serializable data class Unsupported(val reason: String) : MusicDownloadAvailability
}

@Serializable
enum class MusicCapability { SEARCH, HOME, TRENDING, CHARTS, ARTIST, ALBUM, TRACK, STREAMS, DOWNLOADS }
@Serializable
data class MusicCursor(val source: MusicSource, val token: String)
@Serializable
data class MusicFilters(
    val sources: Set<MusicSource> = setOf(MusicSource.AUDIUS, MusicSource.ARCHIVE),
    val collections: Set<String> = setOf("audio_music"), val facets: List<MusicFacet> = emptyList(),
) {
    fun stableScope(): String {
        fun part(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        return sources.sortedBy { it.name }.joinToString(",") { it.name } + "|" +
            collections.sorted().joinToString(",") { part(it) } + "|" + facets.sortedBy { "${it.kind}:${it.evidence.scope}:${part(it.evidence.value)}" }
                .joinToString("|") { "${it.kind}:${it.evidence.scope}:${part(it.evidence.value)}" }
    }
}
@Serializable
data class MusicContext(val collections: Set<String> = setOf("audio_music"))
@Serializable
data class MusicPage(
    val source: MusicSource, val tracks: List<MusicTrack> = emptyList(), val albums: List<MusicAlbum> = emptyList(),
    val artists: List<MusicArtist> = emptyList(), val next: MusicCursor? = null,
    val loadedResultsOnly: Boolean = false,
)
@Serializable
data class MusicSection(val id: String, val title: String, val page: MusicPage)
@Serializable
enum class MusicErrorKind { UNSUPPORTED, NO_RESULTS, OFFLINE, RATE_LIMITED, RESTRICTED, NOT_FOUND, TEMPORARY, MALFORMED }
@Serializable
data class MusicError(val kind: MusicErrorKind, val message: String, val retryAt: Long? = null)
sealed interface MusicResult<out T> {
    data class Success<T>(val value: T, val stale: Boolean = false, val fetchedAt: Long? = null) : MusicResult<T>
    data class Failure(val error: MusicError) : MusicResult<Nothing>
}
@Serializable
data class MusicProviderState(val source: MusicSource, val error: MusicError? = null, val stale: Boolean = false, val next: MusicCursor? = null, val loading: Boolean = false)
@Serializable
data class MusicSearchState(
    val query: String, val tracks: List<MusicTrack> = emptyList(), val albums: List<MusicAlbum> = emptyList(),
    val providers: List<MusicProviderState> = emptyList(), val loadedResultsOnly: Boolean = false,
)
@Serializable
data class MusicRecentPlay(val id: Long, val track: MusicTrack, val sessionToken: String, val startedAt: Long, val lastPlayedAt: Long, val listenedMs: Long, val completed: Boolean)
@Serializable
data class MusicRecentSearch(val key: String, val query: String, val filters: MusicFilters, val lastUsedAt: Long)
@Serializable
data class MusicPlaylistEntry(val entryId: Long, val track: MusicTrack)

/** No stream URLs or headers: B3 translates this payload to the existing controller's runtime queue. */
@Serializable
data class MusicQueueEntry(val occurrenceId: String, val trackKey: MusicKey? = null, val legacyUri: String? = null, val title: String? = null) {
    init { require((trackKey == null) != (legacyUri == null)) }
}
@Serializable
data class MusicQueueSnapshot(
    val schemaVersion: Int = 1, val entries: List<MusicQueueEntry>, val currentOccurrenceId: String?,
    val currentIndex: Int, val positionMs: Long, val shuffle: Boolean, val repeatMode: Int, val speed: Float, val updatedAt: Long,
)
@Serializable
data class MusicDownloadIntent(
    val id: Long = 0, val intentKey: String, val trackKey: MusicKey, val providerFileId: String,
    val requestedAt: Long, val evidence: List<MusicRightsEvidence>, val sourcePage: String,
    val downloadId: Long? = null, val deletedHistoryId: Long? = null, val completedAt: Long? = null,
    val enqueuedAt: Long? = null,
)
