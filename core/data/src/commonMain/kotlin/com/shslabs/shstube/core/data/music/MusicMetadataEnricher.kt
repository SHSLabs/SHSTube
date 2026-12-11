package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*

interface MusicMetadataEnricher {
    suspend fun recording(mbid: String): MusicResult<MusicTrack>
    suspend fun artist(mbid: String): MusicResult<MusicArtist>
    suspend fun release(mbid: String): MusicResult<MusicAlbum>
    suspend fun search(entity: MusicMetadataEntity, query: String, offset: Int = 0): MusicResult<MusicPage>
}

enum class MusicMetadataEntity(val path: String) { RECORDING("recording"), ARTIST("artist"), RELEASE("release"), RELEASE_GROUP("release-group") }

interface MusicArtworkEnricher {
    /** Exact release MBID only; a 404 is Success(emptyList()). */
    suspend fun releaseArtwork(releaseMbid: String): MusicResult<List<MusicArtwork>>
}
