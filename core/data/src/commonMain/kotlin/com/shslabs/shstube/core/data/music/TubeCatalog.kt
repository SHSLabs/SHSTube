package com.shslabs.shstube.core.data.music

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.pages.*
import com.shslabs.shstube.core.database.MusicDao
import com.shslabs.shstube.core.model.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

data class CatalogLink(val title: String, val kind: String, val id: String = "", val params: String? = null,
    val image: String? = null, val track: MusicTrack? = null)
data class CatalogShelf(val title: String, val links: List<CatalogLink>)
class CatalogPage(val shelves: List<CatalogShelf>, val next: (suspend () -> CatalogPage)? = null)

/** One anonymous client per process. Store display metadata only for selected queues. */
class TubeCatalog internal constructor(
    private val dao: MusicDao,
    private val fallbackSearch: suspend (String) -> List<MediaItem> = { emptyList() },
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
        val primary = try { withTimeoutOrNull(12_000) { fetch(target) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        val home = target.kind == "Home"
        val result = when {
            primary != null && (primary.shelves.isNotEmpty() || primary.next != null) -> primary
            home || target.kind == "Search" -> {
                val query = if (home) "popular music" else target.id
                val videos = fallbackSearch(query).filter { !it.isLive && it.kind == ItemKind.VIDEO }.mapNotNull { video ->
                    val id = com.shslabs.shstube.core.common.Urls.youtubeVideoId(video.url) ?: return@mapNotNull null
                    val url = "https://www.youtube.com/watch?v=$id"
                    val track = MusicTrack(MusicKey(source, id), video.title, listOfNotNull(video.uploader.takeIf { it.isNotBlank() }?.let { MusicCredit(it) }),
                        durationMs = video.durationSec.takeIf { it > 0 }?.times(1000L), sourcePage = url,
                        artwork = listOfNotNull(video.thumbnail?.let { MusicArtwork(it, url, source) }),
                        playable = MusicPlayable.AVAILABLE, access = MusicAccess(public = true, streamable = true))
                    CatalogLink(video.title, "Song", id, image = video.thumbnail, track = track)
                }.distinctBy { it.id }
                if (videos.isEmpty()) primary ?: error("Music search unavailable")
                else CatalogPage(listOf(CatalogShelf("YouTube results · $query", videos)))
            }
            else -> primary ?: error("Music page unavailable")
        }
        if (!home || result.shelves.any { it.title.equals("Quick picks", true) }) return@withContext result
        // Metrolist HomeViewModel uses the listening database when the server has no picks.
        // Rank real local selections by listening time, then fill remaining slots with favorites.
        val picks = try {
            val tracks = dao.observeRecentTracks().first().associateBy { it.trackKey }
            val recent = dao.recentPlays().first().groupBy { it.trackKey }.entries
                .sortedByDescending { (_, plays) -> plays.sumOf { it.listenedMs } }.mapNotNull { tracks[it.key] }
            (recent + dao.favorites().first()).distinctBy { it.trackKey }.mapNotNull { row ->
                val track = runCatching { row.asMusicTrack() }.getOrNull()?.takeIf { it.key.source == source } ?: return@mapNotNull null
                CatalogLink(track.title, "Song", track.key.id, image = track.artwork.firstOrNull()?.url, track = track)
            }.take(12)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }
        if (picks.isEmpty()) result else CatalogPage(listOf(CatalogShelf("Quick picks", picks)) + result.shelves, result.next)
    }

    private suspend fun fetch(target: CatalogLink): CatalogPage {
        fun browse(result: BrowsePage) = mapPage(target, result.sections, result.continuation)
        return when (target.kind) {
            "Search" -> client.searchPage(target.id).let { mapPage(target, it.sections, it.continuation) }
            "Charts" -> browse(client.charts())
            "Moods" -> browse(client.moodsAndGenres())
            "Releases" -> browse(client.browsePage("FEmusic_new_releases_albums"))
            "Related" -> {
                val id = client.watchQueue(videoId = target.id).relatedBrowseId ?: return CatalogPage(emptyList())
                browse(client.browsePage(id))
            }
            "Browse" -> browse(client.browsePage(target.id, target.params))
            "Album" -> client.albumPage(target.id)?.let {
                mapPage(target, listOf(Section(it.album.title, it.songs)) + it.sections, it.songsContinuation)
            } ?: error("Album unavailable")
            "Playlist" -> client.playlistPage(target.id)?.let {
                mapPage(target, listOf(Section(it.playlist.title, it.items.items)), it.items.continuation)
            } ?: error("Playlist unavailable")
            "Artist" -> mapPage(target, client.artistPage(target.id)?.sections ?: error("Artist unavailable"), null)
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

    suspend fun lyrics(videoId: String): String? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(15_000) {
            val id = client.watchQueue(videoId = videoId).lyricsBrowseId ?: return@withTimeoutOrNull null
            // The same tab may have timed lyrics on a mobile client but no description shelf on web.
            val lines = try { withTimeoutOrNull(5_000) { client.syncedLyrics(id)?.lines } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            lines?.joinToString("\n") { it.text }?.takeIf { it.isNotBlank() }
                ?: client.lyrics(id)?.text?.takeIf { it.isNotBlank() }
        }
    }

    suspend fun clearMetadataCache() {
        homeCache = null
        dao.trimCache(0)
    }
}
