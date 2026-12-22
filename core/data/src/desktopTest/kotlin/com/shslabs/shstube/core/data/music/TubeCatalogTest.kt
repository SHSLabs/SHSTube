package com.shslabs.shstube.core.data.music

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.metrolist.innertubex.InnerTube
import com.shslabs.shstube.core.database.SHSTubeDatabase
import com.shslabs.shstube.core.model.MusicSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class TubeCatalogTest {
    @Test fun publicSearchNetworkToRoom() = runBlocking {
        org.junit.Assume.assumeTrue(System.getenv("SHSTUBE_LIVE") == "1")
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        val transport = HttpClient(OkHttp)
        try {
            val catalog = TubeCatalog(db.musicDao(), PublicVideoSearch::search) { InnerTube(transport) }
            val page = catalog.page(CatalogLink("Search", "Search", "music"))
            val songs = page.shelves.flatMap { it.links }.mapNotNull { it.track }.distinctBy { it.key }
            assertTrue(songs.isNotEmpty())
            catalog.saveQueueMetadata(songs)
            println("Network to Room: ${songs.size} songs from ${page.shelves.first().title}")
            assertEquals(songs.size, db.musicDao().tracks().size)
        } finally { transport.close(); db.close() }
    }

    @Test fun publicSearchAndEmptyMusicResponseRetainPlayableIds() = runBlocking {
        val html = System.getenv("SHSTUBE_YT_SEARCH_HTML")?.let { java.io.File(it).readText() }
            ?: """<script>var ytInitialData = {"contents":{"twoColumnSearchResultsRenderer":{"primaryContents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[{"videoRenderer":{"videoId":"example_123","title":{"runs":[{"text":"Song"}]},"lengthText":{"simpleText":"3:02"}}}]}}]}}}}};</script>"""
        val cards = PublicVideoSearch.parse(html)
        assertTrue(cards.isNotEmpty())
        val transport = HttpClient(OkHttp) { engine { addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json").body("{}".toResponseBody()).build()
        } } }
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        val inner = InnerTube(transport)
        try {
            val catalog = TubeCatalog(db.musicDao(), { cards }) { inner }
            val songs = catalog.page(CatalogLink("Home", "Home")).shelves.single().links.map { checkNotNull(it.track) }
            assertEquals(cards.map { it.url }, songs.map { it.sourcePage })
            assertTrue(songs.all { musicPlaybackUnavailable(it) == null })
            catalog.saveQueueMetadata(songs)
            assertEquals(songs.size, db.musicDao().tracks().size)
        } finally { inner.close(); transport.close(); db.close() }
    }

    @Test fun anonymousSearchRadioAndLyricsUseTheSameSongIdentity() = runBlocking {
        val id = "example_123"
        val song = """{"videoId":"$id","title":{"runs":[{"text":"Example"}]},
            "longBylineText":{"runs":[{"text":"Artist"}]},"lengthText":{"runs":[{"text":"3:02"}]}}"""
        val search = """{"musicShelfRenderer":{"title":{"runs":[{"text":"Songs"}]},"contents":[
            {"musicResponsiveListItemRenderer":$song},{"musicResponsiveListItemRenderer":${song.replace(id, "bad")}}]}}"""
        val next = """{"playlistPanelRenderer":{"contents":[{"playlistPanelVideoRenderer":$song}]},
            "tabRenderer":{"endpoint":{"browseEndpoint":{"browseId":"MPLYexample"}}}}"""
        val lyrics = """{"musicDescriptionShelfRenderer":{"description":{"runs":[{"text":"One line"}]}}}"""
        val calls = java.util.concurrent.ConcurrentLinkedQueue<okhttp3.Request>()
        val transport = HttpClient(OkHttp) {
            engine {
                addInterceptor { chain ->
                    val req = chain.request()
                    calls.add(req)
                    val body = when (req.url.pathSegments.last()) {
                        "search" -> search
                        "next" -> next
                        "browse" -> lyrics
                        else -> "{}"
                    }
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .header("Content-Type", "application/json").body(body.toResponseBody()).build()
                }
            }
        }
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        val inner = InnerTube(transport)
        try {
            val catalog = TubeCatalog(db.musicDao()) { inner }
            val shelf = catalog.page(CatalogLink("Search", "Search", "Example")).shelves.single()
            assertEquals("Songs", shelf.title)
            val track = checkNotNull(shelf.links.single().track)
            assertEquals(MusicSource.YOUTUBE, track.key.source)
            assertEquals(id, track.key.id)
            assertEquals(182000L, track.durationMs)
            assertEquals("https://www.youtube.com/watch?v=$id", track.sourcePage)
            assertEquals(track, catalog.page(CatalogLink("Radio", "Radio", id)).shelves.single().links.single().track)
            assertEquals("One line", catalog.lyrics(id))
            // One queue lookup for Radio, one shared by the timed and plain lyrics readers.
            assertEquals(2, calls.count { it.url.pathSegments.last() == "next" })
            assertEquals(2, calls.count { it.url.pathSegments.last() == "browse" })
            assertTrue(calls.map { it.url.pathSegments.last() }.containsAll(listOf("search", "next", "browse")))
            calls.forEach { req ->
                assertNull(req.header("Authorization"))
                assertNull(req.header("X-Goog-AuthUser"))
                assertNull(req.header("X-Goog-PageId"))
                // InnerTubeX sets a locale-only PREF on anonymous web requests.
                req.headers("Cookie").forEach { assertTrue(it.matches(Regex("PREF=hl=[A-Za-z-]+&gl=[A-Za-z]+"))) }
            }
            assertTrue(db.musicDao().tracks().isEmpty())
        } finally {
            inner.close()
            transport.close()
            db.close()
        }
    }
}
