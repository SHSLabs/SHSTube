package com.shslabs.shstube.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private val destinations = listOf(CatalogLink("Home", "Home"), CatalogLink("Charts", "Charts"),
    CatalogLink("Moods & genres", "Moods"), CatalogLink("New releases", "Releases"))

@Composable
internal fun DiscoverMusic(actions: HomeActions) {
    val catalog = koinInject<TubeCatalog>()
    val downloads = koinInject<com.shslabs.shstube.core.downloadsheet.DownloadSheetController>()
    val space = MaterialTheme.spacing
    var query by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(destinations.first()) }
    var retry by remember { mutableIntStateOf(0) }
    var shelves by remember { mutableStateOf(emptyList<CatalogShelf>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var next by remember(target, retry) { mutableStateOf<(suspend () -> CatalogPage)?>(null) }
    var more by remember(target, retry) { mutableStateOf(false) }
    var failedMore by remember(target, retry) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    LaunchedEffect(target, retry) {
        loading = true
        error = null
        shelves = emptyList()
        scroll.scrollToItem(0)
        try {
            if (target.kind == "Search") delay(350)
            val page = catalog.page(target)
            next = page.next
            val results = page.shelves
            val picks = results.flatMap { it.links }.filter { it.track != null }.distinctBy { it.id }.take(12)
            shelves = if (target.kind == "Home" && picks.isNotEmpty() && results.none { it.title.equals("Quick picks", true) })
                listOf(CatalogShelf("Quick picks", picks)) + results else results
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Could not load YouTube Music" }
        loading = false
    }
    LaunchedEffect(target, retry, more) {
        if (!more) return@LaunchedEffect
        failedMore = false
        try {
            next?.invoke()?.let { page ->
                shelves = if (target.kind in setOf("Playlist", "Radio", "Album") && shelves.isNotEmpty()) {
                    listOf(shelves.first().copy(links = shelves.first().links + page.shelves.flatMap { it.links })) + shelves.drop(1)
                } else shelves + page.shelves
                next = page.next
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failedMore = true }
        more = false
    }
    Column(Modifier.fillMaxSize().padding(horizontal = space.lg)) {
        OutlinedTextField(query, { text ->
            query = text
            target = if (text.isBlank()) destinations.first() else CatalogLink("Search", "Search", text.trim())
        }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search YouTube Music") })
        LazyRow { items(destinations) { link ->
            TextButton({ query = ""; target = link }, enabled = link != target) { Text(link.title) }
        } }
        LazyColumn(state = scroll, contentPadding = PaddingValues(bottom = LocalBottomBarHeight.current + space.xxl),
            verticalArrangement = Arrangement.spacedBy(space.md)) {
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (error != null) item { TextButton({ retry++ }) { Text("$error · Retry") } }
            else if (!loading && shelves.isEmpty() && next == null) item { Text("No music found") }
            items(shelves) { shelf ->
                Text(shelf.title, style = MaterialTheme.typography.titleLarge)
                val songs = remember(shelf) { shelf.links.mapNotNull { it.track } }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(space.md)) {
                    itemsIndexed(shelf.links) { index, link ->
                        val track = link.track
                        Column(Modifier.width(space.xxxxxl * 3)) {
                            Column(Modifier.clickable {
                                if (track == null) { query = ""; target = link }
                                else scope.launch {
                                    try {
                                        catalog.saveQueueMetadata(songs)
                                        actions.playSongs(songs, shelf.links.take(index).count { it.track != null })
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) { error = "Could not start the queue" }
                                }
                            }.heightIn(min = space.xxxxxl)) {
                                if (link.image != null) AsyncImage(link.image, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium))
                                Text(link.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                Text(track?.credits?.joinToString { it.name } ?: link.kind, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (track != null) {
                                TextButton({ target = CatalogLink("Radio", "Radio", link.id); query = "" }) { Text("Radio") }
                                TextButton({ downloads.openSong(track) }) { Text("Download") }
                            }
                        }
                    }
                }
            }
            if (next != null) item {
                TextButton({ more = true }, enabled = !more) {
                    Text(when { more -> "Loading…"; failedMore -> "Could not load more · Retry"; else -> "Load more" })
                }
            }
        }
    }
}
