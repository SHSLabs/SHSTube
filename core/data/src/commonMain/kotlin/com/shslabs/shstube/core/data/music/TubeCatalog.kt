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

/** One anonymous client per process. Store display metadata only for selected queues. */
class TubeCatalog internal constructor(private val dao: MusicDao) {
    private val client by lazy { InnerTube(HttpClient(OkHttp)) }
    private val source = MusicSource.YOUTUBE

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

    suspend fun shelves(target: CatalogLink): List<CatalogShelf> = withContext(Dispatchers.IO) {
        val sections = when (target.kind) {
            "Search" -> client.searchPage(target.id).sections
            "Charts" -> client.charts().sections
            "Moods" -> client.moodsAndGenres().sections
            "Releases" -> client.browsePage("FEmusic_new_releases_albums").sections
            "Browse" -> client.browsePage(target.id, target.params).sections
            "Album" -> client.albumPage(target.id)?.let { listOf(Section(it.album.title, it.songs)) + it.sections }.orEmpty()
            "Playlist" -> client.playlistPage(target.id)?.let { listOf(Section(it.playlist.title, it.items.items)) }.orEmpty()
            "Artist" -> client.artistPage(target.id)?.sections.orEmpty()
            "Radio" -> listOf(Section("Radio", client.watchQueue(videoId = target.id, playlistId = "RDAMVM${target.id}").items.items))
            else -> client.home().sections
        }
        sections.map { section -> CatalogShelf(section.title ?: target.title, section.items.mapNotNull(::link)) }
            .filter { it.links.isNotEmpty() }
    }

    suspend fun saveQueueMetadata(tracks: List<MusicTrack>) = withContext(Dispatchers.IO) {
        tracks.forEach { dao.upsertTrack(it.asMusicEntity()) }
    }

    suspend fun lyrics(videoId: String) = withContext(Dispatchers.IO) { client.lyricsForVideo(videoId)?.text }
}
