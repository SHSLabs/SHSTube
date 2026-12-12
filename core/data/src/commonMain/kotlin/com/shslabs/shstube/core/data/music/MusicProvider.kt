package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*

/** Catalog operations only. Metadata services implement MusicMetadataEnricher instead. */
interface MusicProvider {
    val source: MusicSource
    val capabilities: Set<MusicCapability>
    suspend fun search(query: String, filters: MusicFilters, cursor: MusicCursor? = null): MusicResult<MusicPage>
    suspend fun homeSections(context: MusicContext): MusicResult<List<MusicSection>> = unsupported()
    suspend fun trending(context: MusicContext, cursor: MusicCursor? = null): MusicResult<MusicPage> = unsupported()
    suspend fun charts(kind: String, context: MusicContext, cursor: MusicCursor? = null): MusicResult<MusicPage> = unsupported()
    suspend fun artist(id: MusicKey): MusicResult<MusicArtist> = unsupported()
    suspend fun album(id: MusicKey): MusicResult<MusicAlbum> = unsupported()
    suspend fun track(id: MusicKey): MusicResult<MusicTrack>
    /** Bypass provider browse caches for a current access check, not merely the repository snapshot. */
    suspend fun refreshTrack(id: MusicKey): MusicResult<MusicTrack> = track(id)
    suspend fun resolveStreams(trackId: MusicKey): MusicResult<List<MusicStream>>
    suspend fun downloadAvailability(trackId: MusicKey): MusicDownloadAvailability
}

internal fun unsupported(): MusicResult.Failure = MusicResult.Failure(MusicError(MusicErrorKind.UNSUPPORTED, "This source does not support this operation"))
