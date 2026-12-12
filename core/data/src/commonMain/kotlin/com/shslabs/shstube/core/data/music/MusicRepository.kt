package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.flow.Flow

interface MusicRepository {
    /** Per-source cursors are passed back unchanged. Enrichment is explicitly separate from search. */
    fun search(query: String, filters: MusicFilters = MusicFilters(), cursors: Map<MusicSource, MusicCursor> = emptyMap()): Flow<MusicSearchState>
    suspend fun home(context: MusicContext = MusicContext()): List<MusicResult<List<MusicSection>>>
    suspend fun track(key: MusicKey, refresh: Boolean = false): MusicResult<MusicTrack>
    /** Local snapshot only: restore must not fetch an entire queue from providers at startup. */
    suspend fun savedTrack(key: MusicKey): MusicTrack? = null
    suspend fun artist(key: MusicKey): MusicResult<MusicArtist>
    suspend fun album(key: MusicKey): MusicResult<MusicAlbum>
    suspend fun resolveStreams(key: MusicKey): MusicResult<List<MusicStream>>
    suspend fun downloadAvailability(key: MusicKey): MusicDownloadAvailability
    /** Only explicit identifier-linked enrichment; never sends a private library automatically. */
    suspend fun enrich(track: MusicTrack): MusicResult<MusicTrack>
}
