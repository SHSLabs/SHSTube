package com.shslabs.shstube.core.data.music

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.pages.*
import com.shslabs.shstube.core.database.MusicDao
import com.shslabs.shstube.core.model.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CatalogLink(val title: String, val kind: String, val id: String = "", val params: String? = null,
    val image: String? = null, val track: MusicTrack? = null)
data class CatalogShelf(val title: String, val links: List<CatalogLink>)
class CatalogPage(val shelves: List<CatalogShelf>, val next: (suspend () -> CatalogPage)? = null)

/** One anonymous client per process. Store display metadata only for selected queues. */
class TubeCatalog internal constructor(
    private val dao: MusicDao,
    createClient: () -> InnerTube = { InnerTube(HttpClient(OkHttp)) },
) {
    private val client by lazy(createClient)
    private val source = MusicSource.YOUTUBE
    @Volatile private var homeCache: Pair<Long, CatalogPage>? = null

    private fun link(item: YTItem): CatalogLink? {
        val kind = when (item) {
            is SongItem -> "Song"
            is AlbumItem -> "Album"
            is ArtistItem -> "Artist"
            is PlaylistItem -> "Playlist"
            is BrowseLink -> "Browse"
            else -> return null
        }
        val track = if (item is SongItem) {
            if (!item.id.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
            val page = "https://www.youtube.com/watch?v=${item.id}"
            MusicTrack(MusicKey(source, item.id), item.title, item.artists.map { MusicCredit(it.name) },
                durationMs = item.durationSeconds?.times(1000L), sourcePage = page,
                artwork = listOfNotNull(item.thumbnail?.let { MusicArtwork(it, page, source) }),
                playable = MusicPlayable.AVAILABLE, access = MusicAccess(public = true, streamable = true))
        } else null
        return CatalogLink(item.title, kind, item.id, (item as? BrowseLink)?.params, item.thumbnail, track)
    }

    suspend fun page(target: CatalogLink): CatalogPage = withContext(Dispatchers.IO) {
        fun browse(result: BrowsePage) = mapPage(target, result.sections, result.continuation)
        when (target.kind) {
            "Search" -> client.searchPage(target.id).let { mapPage(target, it.sections, it.continuation) }
            "Charts" -> browse(client.charts())
            "Moods" -> browse(client.moodsAndGenres())
            "Releases" -> browse(client.browsePage("FEmusic_new_releases_albums"))
            "Browse" -> browse(client.browsePage(target.id, target.params))
            "Album" -> client.albumPage(target.id)?.let {
                mapPage(target, listOf(Section(it.album.title, it.songs)) + it.sections, it.songsContinuation)
            } ?: CatalogPage(emptyList())
            "Playlist" -> client.playlistPage(target.id)?.let {
                mapPage(target, listOf(Section(it.playlist.title, it.items.items)), it.items.continuation)
            } ?: CatalogPage(emptyList())
            "Artist" -> mapPage(target, client.artistPage(target.id)?.sections.orEmpty(), null)
            "Radio" -> client.watchQueue(videoId = target.id, playlistId = "RDAMVM${target.id}").items.let {
                mapPage(target, listOf(Section("Radio", it.items)), it.continuation)
            }
            else -> homeCache?.takeIf { System.currentTimeMillis() - it.first in 0L..300_000L }?.second
                ?: browse(client.home()).also { if (it.shelves.isNotEmpty()) homeCache = System.currentTimeMillis() to it }
        }
    }

    private fun mapPage(target: CatalogLink, sections: List<Section>, cursor: PageContinuation?, seen: Set<String> = emptySet()): CatalogPage {
        val shelves = sections.map { section ->
            val links = section.items.mapNotNull(::link) + listOfNotNull(section.more?.let(::link))
            CatalogShelf(section.title ?: target.title, links)
        }.filter { it.links.isNotEmpty() }
        if (cursor == null || cursor.token in seen) return CatalogPage(shelves)
        return CatalogPage(shelves) {
            withContext(Dispatchers.IO) {
                val previous = seen + cursor.token
                val items = when (target.kind) {
                    "Radio" -> client.moreQueue(cursor, "RDAMVM${target.id}")
                    "Album", "Playlist" -> client.moreItems(cursor)
                    "Search" -> client.moreSearchResults(cursor)
                    else -> {
                        val more = client.moreSections(cursor)
                        return@withContext mapPage(target, more.sections, more.continuation, previous)
                    }
                }
                mapPage(target, listOf(Section(target.title, items.items)), items.continuation, previous)
            }
        }
    }

    suspend fun saveQueueMetadata(tracks: List<MusicTrack>) = withContext(Dispatchers.IO) {
        dao.upsertTracks(tracks.distinctBy { it.key }.map { it.asMusicEntity() })
    }

    suspend fun lyrics(videoId: String) = withContext(Dispatchers.IO) { client.lyricsForVideo(videoId)?.text }

    suspend fun clearMetadataCache() {
        homeCache = null
        dao.trimCache(0)
    }
}
