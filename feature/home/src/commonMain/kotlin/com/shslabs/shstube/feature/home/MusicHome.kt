package com.shslabs.shstube.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.ItemKind
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.model.SearchFilter
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/** Music shelves retain their own list, cover, artist and playlist layouts. */
enum class ShelfStyle { SPEED_DIAL, QUICK_PICKS, SONGS, ARTISTS, PLAYLISTS }

data class MusicShelf(val title: String, val items: List<MediaItem>, val style: ShelfStyle)

/** A mood chip and the YouTube Music searches its shelves come from (song search, playlist search). */
data class Mood(val label: String, val shelves: List<Triple<String, String, ShelfStyle>>)

private val moods = listOf(
    Mood("For you", listOf(
        Triple("Speed dial", "top hits", ShelfStyle.SPEED_DIAL),
        Triple("Quick picks", "trending songs", ShelfStyle.QUICK_PICKS),
        // Built from the artists of the songs above (see MusicViewModel).
        Triple("Artists for you", "", ShelfStyle.ARTISTS),
        Triple("Rediscover", "best songs of all time", ShelfStyle.SONGS),
        Triple("Featured playlists", "top hits playlist", ShelfStyle.PLAYLISTS),
        Triple("New releases", "new songs", ShelfStyle.SONGS),
        Triple("Chill & lofi", "lofi chill songs", ShelfStyle.SONGS),
    )),
    Mood("Relax", listOf(Triple("Quick picks", "relaxing songs", ShelfStyle.QUICK_PICKS), Triple("Calm playlists", "relaxing music playlist", ShelfStyle.PLAYLISTS), Triple("Acoustic", "acoustic songs", ShelfStyle.SONGS))),
    Mood("Energize", listOf(Triple("Quick picks", "energetic songs", ShelfStyle.QUICK_PICKS), Triple("Upbeat playlists", "upbeat playlist", ShelfStyle.PLAYLISTS), Triple("Dance hits", "dance hits", ShelfStyle.SONGS))),
    Mood("Workout", listOf(Triple("Quick picks", "workout songs", ShelfStyle.QUICK_PICKS), Triple("Gym playlists", "workout music playlist", ShelfStyle.PLAYLISTS), Triple("Running", "running songs", ShelfStyle.SONGS))),
    Mood("Romance", listOf(Triple("Quick picks", "romantic songs", ShelfStyle.QUICK_PICKS), Triple("Love playlists", "romantic songs playlist", ShelfStyle.PLAYLISTS), Triple("Love ballads", "love ballads", ShelfStyle.SONGS))),
    Mood("Sad", listOf(Triple("Quick picks", "sad songs", ShelfStyle.QUICK_PICKS), Triple("Heartbreak playlists", "sad songs playlist", ShelfStyle.PLAYLISTS), Triple("Slow & emotional", "emotional songs", ShelfStyle.SONGS))),
    Mood("Party", listOf(Triple("Quick picks", "party songs", ShelfStyle.QUICK_PICKS), Triple("Party playlists", "party playlist", ShelfStyle.PLAYLISTS), Triple("Club hits", "club hits", ShelfStyle.SONGS))),
    Mood("Focus", listOf(Triple("Quick picks", "focus music", ShelfStyle.QUICK_PICKS), Triple("Study playlists", "study music playlist", ShelfStyle.PLAYLISTS), Triple("Instrumental", "instrumental music", ShelfStyle.SONGS))),
    Mood("Bollywood", listOf(Triple("Quick picks", "bollywood hits", ShelfStyle.QUICK_PICKS), Triple("Bollywood playlists", "bollywood playlist", ShelfStyle.PLAYLISTS), Triple("Arijit Singh", "arijit singh songs", ShelfStyle.SONGS))),
    Mood("Bangla", listOf(Triple("Quick picks", "bangla songs", ShelfStyle.QUICK_PICKS), Triple("Bangla playlists", "bangla song playlist", ShelfStyle.PLAYLISTS), Triple("Bangla band", "bangla band songs", ShelfStyle.SONGS))),
)

data class MusicUiState(
    val mood: Int = 0,
    val shelves: List<MusicShelf> = emptyList(),
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
)

class MusicViewModel(private val media: MediaRepository) : ViewModel() {
    private val _ui = MutableStateFlow(MusicUiState())
    val ui: StateFlow<MusicUiState> = _ui
    /** Shelves already loaded per mood, so switching chips back is instant. */
    private val cache = mutableMapOf<Int, List<MusicShelf>>()
    private var job: Job? = null

    /** "Artists for you": the artists of the songs shown, each looked up as an artist (their own channel and picture). */
    private suspend fun withArtists(mood: Int, shelves: List<MusicShelf>): List<MusicShelf> {
        val at = moods[mood].shelves.indexOfFirst { it.third == ShelfStyle.ARTISTS }
        if (at < 0) return shelves
        val names = shelves.filter { it.style != ShelfStyle.PLAYLISTS }.flatMap { s -> s.items.map { it.uploader } }
            .map { it.removeSuffix(" - Topic").substringBefore(",").substringBefore(" & ").substringBefore(" x ").trim() }
            // Compilation channels ("Top Hits 2023", "Lofi Music") aren't artists.
            .filter { it.length in 2..40 && !Regex("""(?i)\b(top|hits?|songs?|playlists?|music|mix|lofi|official|records?|vevo)\b|\d{4}""").containsMatchIn(it) }
            .distinctBy { it.lowercase() }.take(10)
        val artists = coroutineScope {
            // Only results that are that artist (same name), not a channel that merely mentions it.
            names.map { n ->
                async {
                    runCatching { media.search(n, SearchFilter.MUSIC_ARTISTS).items.firstOrNull { it.kind == ItemKind.CHANNEL && it.title.equals(n, ignoreCase = true) } }.getOrNull()
                        ?.let { it.copy(thumbnail = musicArt(it.thumbnail, it.url)) }
                }
            }.awaitAll().filterNotNull().distinctBy { it.url }
        }
        if (artists.size < 3) return shelves
        val title = moods[mood].shelves[at].first
        // Same place as in the mood's list (after the shelves before it that loaded).
        val before = moods[mood].shelves.take(at).count { m -> shelves.any { it.title == m.first } }
        return shelves.toMutableList().apply { add(before, MusicShelf(title, artists, ShelfStyle.ARTISTS)) }
    }

    fun ensure() { if (_ui.value.shelves.isEmpty() && !_ui.value.loading) select(_ui.value.mood) }

    fun select(mood: Int, refresh: Boolean = false) {
        job?.cancel()
        if (refresh) cache.remove(mood)
        cache[mood]?.let { _ui.value = MusicUiState(mood, it); return }
        _ui.update { MusicUiState(mood, if (refresh) it.shelves else emptyList(), loading = !refresh, refreshing = refresh) }
        job = viewModelScope.launch {
            val shelves = coroutineScope {
                moods[mood].shelves.filter { it.third != ShelfStyle.ARTISTS }.map { (title, query, style) ->
                    async {
                        val filter = when (style) {
                            ShelfStyle.PLAYLISTS -> SearchFilter.PLAYLISTS
                            ShelfStyle.ARTISTS -> SearchFilter.MUSIC_ARTISTS
                            else -> SearchFilter.MUSIC
                        }
                        runCatching { media.search(query, filter).items }.getOrNull()
                            // Songs, not hour-long mixes or live radio.
                            ?.filter {
                                when (style) {
                                    ShelfStyle.PLAYLISTS -> it.kind == ItemKind.PLAYLIST
                                    ShelfStyle.ARTISTS -> it.kind == ItemKind.CHANNEL
                                    else -> it.kind == ItemKind.VIDEO && !it.isLive && it.durationSec <= 600
                                }
                            }
                            ?.map { it.copy(thumbnail = musicArt(it.thumbnail, it.url)) }
                            ?.take(if (style == ShelfStyle.QUICK_PICKS || style == ShelfStyle.SPEED_DIAL) 17 else 12)
                            ?.takeIf { it.isNotEmpty() }?.let { MusicShelf(title, it, style) }
                    }
                }.awaitAll().filterNotNull()
            }.let { songs -> withArtists(mood, songs) }
            if (shelves.isNotEmpty()) cache[mood] = shelves
            _ui.value = MusicUiState(mood, shelves, error = if (shelves.isEmpty()) "Couldn't load music. Check your connection." else null)
        }
    }
}

/** Mood filters and all existing music shelves use flat surfaces and neutral controls. */
@Composable
internal fun MusicHome(actions: HomeActions, onDownload: (MediaItem) -> Unit) {
    val vm = koinViewModel<MusicViewModel>()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val space = MaterialTheme.spacing
    LaunchedEffect(Unit) { vm.ensure() }
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.selectableGroup(),
            contentPadding = PaddingValues(horizontal = space.lg, vertical = space.xs),
            horizontalArrangement = Arrangement.spacedBy(space.sm),
        ) {
            itemsIndexed(moods) { index, mood -> HomeFilterChip(mood.label, ui.mood == index, { vm.select(index) }) }
        }
        when {
            ui.loading -> MusicLoading()
            ui.error != null && ui.shelves.isEmpty() -> MusicError(ui.error!!, { vm.select(ui.mood, refresh = true) })
            else -> {
                val pull = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
                PullToRefreshBox(
                    ui.refreshing, onRefresh = { vm.select(ui.mood, refresh = true) }, Modifier.fillMaxSize(), state = pull,
                    indicator = {
                        androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                            pull, ui.refreshing, Modifier.align(Alignment.TopCenter),
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                ) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = space.xs, bottom = space.xxl + LocalBottomBarHeight.current)) {
                    item(key = "mine") { MyPlaylists(actions) }
                    items(ui.shelves, key = { it.title }) { shelf ->
                        Column(Modifier.padding(top = space.xxl)) {
                            ShelfHeader(shelf, onPlayAll = { if (shelf.style.playable) actions.playMusic(shelf.items, 0) })
                            when (shelf.style) {
                                ShelfStyle.SPEED_DIAL -> SpeedDial(shelf.items, onPlay = { actions.playMusic(shelf.items, it) },
                                    onShuffle = { actions.playMusic(shelf.items.shuffled(), 0) })
                                ShelfStyle.ARTISTS -> LazyRow(contentPadding = PaddingValues(horizontal = space.lg), horizontalArrangement = Arrangement.spacedBy(space.lg)) {
                                    items(shelf.items, key = { it.url }) { item -> ArtistCard(item) { actions.openItem(item) } }
                                }
                                ShelfStyle.QUICK_PICKS -> QuickPicks(shelf.items, onPlay = { actions.playMusic(shelf.items, it) }, onDownload = onDownload)
                                ShelfStyle.SONGS -> LazyRow(contentPadding = PaddingValues(horizontal = space.lg), horizontalArrangement = Arrangement.spacedBy(space.lg)) {
                                    itemsIndexed(shelf.items, key = { _, it -> it.url }) { index, item -> SongCard(item, { actions.playMusic(shelf.items, index) }, { onDownload(item) }) }
                                }
                                ShelfStyle.PLAYLISTS -> LazyRow(contentPadding = PaddingValues(horizontal = space.lg), horizontalArrangement = Arrangement.spacedBy(space.lg)) {
                                    items(shelf.items, key = { it.url }) { item -> PlaylistCard(item) { actions.openItem(item) } }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun ShelfHeader(shelf: MusicShelf, onPlayAll: () -> Unit) {
    val space = MaterialTheme.spacing
    Row(Modifier.fillMaxWidth().padding(start = space.lg, end = space.sm, bottom = space.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(shelf.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
        if (shelf.style.playable && shelf.style != ShelfStyle.SPEED_DIAL) {
            MusicTextAction("Play all", "Play all songs in ${shelf.title}", onPlayAll)
        }
    }
}

/** Four song rows per column, with width limited on larger windows. */
@Composable
private fun QuickPicks(songs: List<MediaItem>, onPlay: (Int) -> Unit, onDownload: (MediaItem) -> Unit) {
    val space = MaterialTheme.spacing
    BoxWithConstraints {
        val column = minOf((maxWidth - space.lg * 2).coerceAtLeast(space.xxxxxl), space.xxxxxl * 8 + space.xxxl)
        LazyRow(contentPadding = PaddingValues(horizontal = space.lg), horizontalArrangement = Arrangement.spacedBy(space.lg)) {
            items(songs.indices.chunked(4), key = { it.first() }) { group ->
                Column(Modifier.width(column)) {
                    group.forEach { index -> SongRow(songs[index], { onPlay(index) }, { onDownload(songs[index]) }) }
                }
            }
        }
    }
}

@Composable
private fun SongRow(item: MediaItem, onPlay: () -> Unit, onDownload: () -> Unit) {
    val space = MaterialTheme.spacing
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = "Play ${item.title}", onClick = onPlay)
            .padding(vertical = space.sm), verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeThumbnail(item.thumbnail, Modifier.size(space.xxxxxl))
        Column(Modifier.weight(1f).padding(horizontal = space.md)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.uploader, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.durationSec > 0) Text(Format.duration(item.durationSec), style = MonoTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HomeIconAction(QtIcons.Download, "Download ${item.title}", onDownload)
    }
}

/** Square cover and separate text/action area keep titles readable in either theme. */
@Composable
private fun SongCard(item: MediaItem, onPlay: () -> Unit, onDownload: () -> Unit) {
    val space = MaterialTheme.spacing
    Column(Modifier.width(space.xxxxxl * 3 + space.xxl)) {
        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = "Play ${item.title}", onClick = onPlay)) {
            HomeThumbnail(item.thumbnail, Modifier.fillMaxWidth().aspectRatio(1f))
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = space.sm))
            Text(item.uploader, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (item.durationSec > 0) Text(Format.duration(item.durationSec), style = MonoTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            else Box(Modifier.weight(1f))
            HomeIconAction(QtIcons.Download, "Download ${item.title}", onDownload)
        }
    }
}

@Composable
private fun PlaylistCard(item: MediaItem, onClick: () -> Unit) {
    val space = MaterialTheme.spacing
    Column(Modifier.width(space.xxxxxl * 4 + space.sm).clip(MaterialTheme.shapes.medium)
        .clickable(role = Role.Button, onClickLabel = "Open playlist ${item.title}", onClick = onClick)) {
        HomeThumbnail(item.thumbnail, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = space.sm))
        if (item.uploader.isNotBlank()) Text(item.uploader, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.streamCount > 0) Text("${item.streamCount} songs", style = MonoTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = space.xs))
    }
}

private val ShelfStyle.playable get() = this != ShelfStyle.PLAYLISTS && this != ShelfStyle.ARTISTS

/**
 * Song art at a size that stays sharp on big cards and never shows YouTube's black bars: YouTube Music's square art
 * asked for at 544 px, and video frames taken from the 16:9 HD thumbnail (cropped square by the card) instead of the
 * 4:3 one with bars.
 */
internal fun musicArt(url: String?, pageUrl: String): String? {
    val u = url ?: return null
    if ("googleusercontent.com" in u || "ggpht.com" in u) return u.replace(Regex("""=w\d+-h\d+[^/?]*$|=s\d+[^/?]*$"""), "") + "=w544-h544-l90-rj"
    // The video id from the page, or from the thumbnail's own address (".../vi/<id>/hqdefault.jpg").
    val id = com.shslabs.shstube.core.common.Urls.youtubeVideoId(pageUrl) ?: Regex("""/vi(?:_webp)?/([\w-]{11})/""").find(u)?.groupValues?.get(1)
    return if ("ytimg.com" in u && id != null) "https://i.ytimg.com/vi/$id/hq720.jpg" else u
}

/** Three rows per speed-dial column; row height grows with the system font size. */
@Composable
private fun SpeedDial(songs: List<MediaItem>, onPlay: (Int) -> Unit, onShuffle: () -> Unit) {
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme
    BoxWithConstraints {
        val tile = minOf((maxWidth - space.lg * 2).coerceAtLeast(space.xxxxxl), space.xxxxxl * 5 + space.xl)
        LazyRow(contentPadding = PaddingValues(horizontal = space.lg), horizontalArrangement = Arrangement.spacedBy(space.sm)) {
            items((listOf(-1) + songs.indices).chunked(3), key = { it.first() }) { group ->
                Column(Modifier.width(tile), verticalArrangement = Arrangement.spacedBy(space.sm)) {
                    group.forEach { index ->
                        if (index == -1) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = space.xxxxxl + space.lg)
                                    .clip(MaterialTheme.shapes.medium).border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
                                    .background(cs.surfaceContainerLow)
                                    .clickable(role = Role.Button, onClickLabel = "Shuffle play", onClick = onShuffle)
                                    .padding(horizontal = space.lg, vertical = space.sm), verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(QtIcons.Shuffle, null, tint = cs.onSurface, modifier = Modifier.size(space.xxl))
                                Text("Shuffle play", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = space.md))
                            }
                        } else {
                            val song = songs[index]
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = space.xxxxxl + space.lg)
                                    .clip(MaterialTheme.shapes.medium).border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
                                    .background(cs.surfaceContainerLow)
                                    .clickable(role = Role.Button, onClickLabel = "Play ${song.title}", onClick = { onPlay(index) })
                                    .padding(space.sm), verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HomeThumbnail(song.thumbnail, Modifier.size(space.xxxxxl))
                                Column(Modifier.weight(1f).padding(start = space.md)) {
                                    Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(song.uploader, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistCard(item: MediaItem, onClick: () -> Unit) {
    val space = MaterialTheme.spacing
    Column(Modifier.width(space.xxxxxl * 2 + space.lg).clip(MaterialTheme.shapes.medium)
        .clickable(role = Role.Button, onClickLabel = "Open artist ${item.title}", onClick = onClick)) {
        HomeThumbnail(item.thumbnail, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = space.sm))
    }
}

/** Local music playlists and the existing create/import destination. */
@Composable
private fun MyPlaylists(actions: HomeActions) {
    val repo = org.koin.compose.koinInject<com.shslabs.shstube.core.data.LocalPlaylistRepository>()
    val lists by remember(repo) { repo.playlists.map { list -> list.filter { it.isMusic } } }.collectAsStateWithLifecycle(emptyList())
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme
    val size = space.xxxxxl * 2 + space.xxl
    Column(Modifier.padding(top = space.lg)) {
        Row(Modifier.fillMaxWidth().padding(start = space.lg, end = space.sm, bottom = space.sm), verticalAlignment = Alignment.CenterVertically) {
            Text("Your playlists", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            MusicTextAction("See all", "See all music playlists", { actions.openPlaylists(true) })
        }
        LazyRow(contentPadding = PaddingValues(horizontal = space.lg), horizontalArrangement = Arrangement.spacedBy(space.lg)) {
            item(key = "new") {
                Column(Modifier.width(size).clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button, onClickLabel = "Create or import a music playlist", onClick = { actions.openPlaylists(true) })) {
                    Box(Modifier.size(size).clip(MaterialTheme.shapes.medium).border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
                        .background(cs.surfaceContainerLow), contentAlignment = Alignment.Center) {
                        Icon(QtIcons.Add, null, tint = cs.onSurface, modifier = Modifier.size(space.xxxl))
                    }
                    Text(if (lists.isEmpty()) "New playlist" else "New / import", style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = space.sm))
                }
            }
            items(lists, key = { it.id }) { playlist ->
                Column(Modifier.width(size).clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button, onClickLabel = "Open music playlist ${playlist.name}", onClick = { actions.openLocalPlaylist(playlist.id) })) {
                    Box(Modifier.size(size).clip(MaterialTheme.shapes.medium).border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
                        .background(cs.surfaceContainerLow), contentAlignment = Alignment.Center) {
                        val covers = playlist.covers
                        when {
                            covers.isEmpty() -> Icon(QtIcons.LibraryMusic, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(space.xxxl))
                            covers.size < 4 -> coil3.compose.AsyncImage(musicArt(covers.first(), ""), null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else -> Column(Modifier.fillMaxSize()) {
                                for (row in 0..1) Row(Modifier.weight(1f)) {
                                    for (column in 0..1) coil3.compose.AsyncImage(musicArt(covers[row * 2 + column], ""), null,
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxSize())
                                }
                            }
                        }
                    }
                    Text(playlist.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = space.sm))
                    Text(if (playlist.count == 1) "1 song" else "${playlist.count} songs", style = MonoTextStyle, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun MusicTextAction(label: String, description: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = MaterialTheme.spacing.xxxxxl).semantics { contentDescription = description },
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun MusicLoading() {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(MaterialTheme.spacing.xxl))
        Text("Loading music", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MaterialTheme.spacing.md))
    }
}

@Composable
private fun MusicError(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(MaterialTheme.spacing.xxl), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MusicTextAction("Try again", "Retry loading music", onRetry)
    }
}
