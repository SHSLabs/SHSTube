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
    val space = MaterialTheme.spacing
    var query by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(destinations.first()) }
    var retry by remember { mutableIntStateOf(0) }
    var shelves by remember { mutableStateOf(emptyList<CatalogShelf>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    LaunchedEffect(target, retry) {
        loading = true
        error = null
        shelves = emptyList()
        scroll.scrollToItem(0)
        try {
            if (target.kind == "Search") delay(350)
            shelves = catalog.shelves(target)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Could not load YouTube Music" }
        loading = false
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
            else if (!loading && shelves.isEmpty()) item { Text("No music found") }
            items(shelves) { shelf ->
                Text(shelf.title, style = MaterialTheme.typography.titleLarge)
                val songs = remember(shelf) { shelf.links.mapNotNull { it.track } }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(space.md)) {
                    items(shelf.links) { link ->
                        val track = link.track
                        Column(Modifier.width(space.xxxxxl * 3)) {
                            Column(Modifier.clickable {
                                if (track == null) { query = ""; target = link }
                                else scope.launch {
                                    try {
                                        catalog.saveQueueMetadata(songs)
                                        actions.playSongs(songs, songs.indexOf(track))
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
                                TextButton({ actions.downloadUrl(track.sourcePage) }) { Text("Download") }
                            }
                        }
                    }
                }
            }
        }
    }
}
