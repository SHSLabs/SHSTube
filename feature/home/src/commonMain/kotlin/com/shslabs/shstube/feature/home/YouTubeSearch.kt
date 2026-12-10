package com.shslabs.shstube.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.data.SearchHistoryRepository
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.rememberHideOnScroll
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.ItemKind
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.model.SearchFilter
import com.shslabs.shstube.core.ui.OnNearEnd
import com.shslabs.shstube.core.ui.readableWidth
import com.shslabs.shstube.core.ui.subtitle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/** The YouTube tab's own search: results replace the trending feed in place. */
data class YtSearchUi(
    /** The search being shown; null shows the trending feed. */
    val query: String? = null,
    val filter: SearchFilter = SearchFilter.ALL,
    val items: List<MediaItem> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val nextPage: Any? = null,
)

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class YouTubeSearchViewModel(
    private val media: MediaRepository,
    private val history: SearchHistoryRepository,
) : ViewModel() {
    /** What is typed in the field (suggestions follow it). */
    val typed = MutableStateFlow("")
    val recent = history.recent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val suggestions: StateFlow<List<String>> = typed.debounce(200).distinctUntilChanged().mapLatest { q ->
        if (q.isBlank()) emptyList() else runCatching { media.suggestions(q) }.getOrDefault(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _ui = MutableStateFlow(YtSearchUi())
    val ui: StateFlow<YtSearchUi> = _ui
    private var job: Job? = null
    private var requestId = 0

    fun search(query: String, filter: SearchFilter = _ui.value.filter) {
        val q = query.trim()
        if (q.isEmpty()) return
        typed.value = q
        viewModelScope.launch { history.add(q) }
        val request = ++requestId
        job?.cancel()
        _ui.value = YtSearchUi(query = q, filter = filter, loading = true)
        job = viewModelScope.launch {
            runCatching { media.search(q, filter) }
                .onSuccess { p -> if (requestId == request) _ui.value = YtSearchUi(q, filter, p.items.distinctBy { it.url }, nextPage = p.nextPage) }
                .onFailure { e -> if (requestId == request) _ui.value = YtSearchUi(q, filter, error = e.message ?: "Search failed") }
        }
    }

    fun setFilter(filter: SearchFilter) {
        val q = _ui.value.query ?: return
        if (filter != _ui.value.filter) search(q, filter)
    }

    fun loadMore() {
        val s = _ui.value
        val q = s.query ?: return
        if (s.loading || s.loadingMore || s.nextPage == null) return
        val request = requestId
        _ui.update { it.copy(loadingMore = true) }
        job = viewModelScope.launch {
            runCatching { media.search(q, s.filter, s.nextPage) }
                .onSuccess { p -> if (requestId == request) _ui.update { it.copy(items = (it.items + p.items).distinctBy { i -> i.url }, nextPage = p.nextPage, loadingMore = false) } }
                .onFailure { if (requestId == request) _ui.update { it.copy(loadingMore = false, nextPage = null) } }
        }
    }

    /** Back to the trending feed. */
    fun clear() {
        requestId++
        job?.cancel()
        typed.value = ""
        _ui.value = YtSearchUi()
    }

    fun forget(q: String) = viewModelScope.launch { history.remove(q) }
}

private val filters = listOf(
    SearchFilter.ALL to "All", SearchFilter.VIDEOS to "Videos", SearchFilter.SHORTS to "Shorts",
    SearchFilter.CHANNELS to "Channels", SearchFilter.PLAYLISTS to "Playlists",
)

/** Search and filters stay above the list and return when scrolling up. */
@Composable
internal fun YouTubeTab(
    actions: HomeActions, onDownload: (MediaItem) -> Unit,
    feedChips: @Composable () -> Unit,
    feed: @Composable (top: Dp) -> Unit,
) {
    val vm = koinViewModel<YouTubeSearchViewModel>()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val typed by vm.typed.collectAsStateWithLifecycle()
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val submit = { q: String -> vm.search(q); focus.clearFocus() }
    val asked by com.shslabs.shstube.core.navigation.HomeTabs.search.collectAsStateWithLifecycle()
    LaunchedEffect(asked) { asked?.let { (q, f) -> if (f != null) vm.search(q, f) else vm.search(q); com.shslabs.shstube.core.navigation.HomeTabs.searchConsumed() } }
    com.shslabs.shstube.core.ui.QtBackHandler(focused || ui.query != null) {
        if (focused) focus.clearFocus() else vm.clear()
    }
    val mode = when { focused -> 0; ui.query != null -> 1; else -> 2 }
    val header = rememberHideOnScroll()
    LaunchedEffect(mode, ui.query, ui.filter) { header.show() }
    val density = LocalDensity.current
    val top = with(density) { header.height.toDp() }
    val space = MaterialTheme.spacing

    Box(Modifier.fillMaxSize().clipToBounds().then(if (mode == 0) Modifier else Modifier.nestedScroll(header.connection))) {
        when (mode) {
            0 -> SuggestionList(
                items = if (typed.isBlank()) recent.take(12) else suggestions,
                isRecent = typed.isBlank(), top = top,
                onPick = submit, onFill = { vm.typed.value = it }, onForget = { vm.forget(it) },
            )
            1 -> Results(ui, actions, onDownload, top = top, onMore = vm::loadMore, onRetry = { vm.search(ui.query!!) })
            else -> feed(top)
        }
        Column(
            Modifier.fillMaxWidth().onSizeChanged { header.height = it.height }
                .graphicsLayer { translationY = header.offset }
                .background(MaterialTheme.colorScheme.background),
        ) {
            SearchField(
                text = typed, onText = { vm.typed.value = it }, onSubmit = { submit(typed) },
                onClear = { if (typed.isNotEmpty() && focused) vm.typed.value = "" else { vm.clear(); focus.clearFocus() } },
                showClear = typed.isNotEmpty() || ui.query != null,
                onFocus = { focused = it }, onHistory = actions.openWatchHistory,
                onPlaylists = { actions.openPlaylists(false) }, onSubscriptions = actions.openSubscriptions,
            )
            when (mode) {
                1 -> LazyRow(contentPadding = PaddingValues(horizontal = space.lg, vertical = space.xs), horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                    items(filters) { (f, label) -> HomeFilterChip(label, ui.filter == f, { vm.setFilter(f) }) }
                }
                2 -> feedChips()
            }
        }
    }
}

@Composable
private fun SearchField(
    text: String, onText: (String) -> Unit, onSubmit: () -> Unit, onClear: () -> Unit, showClear: Boolean, onFocus: (Boolean) -> Unit,
    onHistory: () -> Unit, onPlaylists: () -> Unit, onSubscriptions: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val space = MaterialTheme.spacing
    Column(Modifier.readableWidth().padding(horizontal = space.lg, vertical = space.sm)) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                .border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
                .background(cs.surfaceContainerLow).padding(start = space.lg, end = space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(end = space.sm)) {
                BasicTextField(
                    text, onText, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)
                        .onFocusChanged { onFocus(it.isFocused) }.semantics { contentDescription = "Search YouTube" },
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) Text("Search YouTube", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                            field()
                        }
                    },
                )
            }
            if (showClear) HomeIconAction(QtIcons.Close, "Clear YouTube search", onClear)
            Box(
                modifier = Modifier.padding(vertical = space.xs).size(space.xxxxxl)
                    .clip(MaterialTheme.shapes.medium).background(cs.primary)
                    .clickable(role = Role.Button, onClickLabel = "Search YouTube", onClick = onSubmit)
                    .semantics { contentDescription = "Search YouTube" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(QtIcons.Search, null, tint = cs.onPrimary, modifier = Modifier.size(space.xxl))
            }
        }
        if (!showClear) LazyRow(horizontalArrangement = Arrangement.spacedBy(space.sm), contentPadding = PaddingValues(top = space.xs)) {
            item { YouTubeShortcut("Subscriptions", onSubscriptions) }
            item { YouTubeShortcut("Your playlists", onPlaylists) }
            item { YouTubeShortcut("Watch history", onHistory) }
        }
    }
}

@Composable
private fun YouTubeShortcut(label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick, modifier = Modifier.heightIn(min = MaterialTheme.spacing.xxxxxl),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun SuggestionList(items: List<String>, isRecent: Boolean, top: Dp, onPick: (String) -> Unit, onFill: (String) -> Unit, onForget: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val space = MaterialTheme.spacing
    LazyColumn(Modifier.fillMaxSize().readableWidth(), contentPadding = PaddingValues(top = top, bottom = space.xxl + LocalBottomBarHeight.current)) {
        items(items, key = { it }) { suggestion ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)
                    .clickable(role = Role.Button, onClickLabel = "Search for $suggestion", onClick = { onPick(suggestion) })
                    .padding(start = space.lg, end = space.sm, top = space.xs, bottom = space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (isRecent) QtIcons.History else QtIcons.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(space.xl))
                Text(suggestion, Modifier.weight(1f).padding(horizontal = space.lg, vertical = space.sm), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                HomeIconAction(
                    if (isRecent) QtIcons.Close else QtIcons.NorthWest,
                    if (isRecent) "Remove $suggestion from recent searches" else "Fill search with $suggestion",
                    { if (isRecent) onForget(suggestion) else onFill(suggestion) },
                )
            }
        }
    }
}

@Composable
private fun Results(
    ui: YtSearchUi, actions: HomeActions, onDownload: (MediaItem) -> Unit,
    top: Dp, onMore: () -> Unit, onRetry: () -> Unit,
) {
    val space = MaterialTheme.spacing
    val bottom = space.xxl + LocalBottomBarHeight.current
    when {
        ui.loading -> YouTubeLoading(Modifier.fillMaxSize().padding(top = top))
        ui.error != null -> YouTubeMessage("Something went wrong", ui.error, onRetry, Modifier.fillMaxSize().padding(top = top))
        ui.items.isEmpty() -> YouTubeMessage("No results", "Try different keywords", null, Modifier.fillMaxSize().padding(top = top))
        ui.filter == SearchFilter.SHORTS -> {
            val grid = rememberLazyGridState()
            LaunchedEffect(grid) {
                snapshotFlow { grid.layoutInfo.let { it.visibleItemsInfo.lastOrNull()?.index ?: 0 >= it.totalItemsCount - 6 } }
                    .distinctUntilChanged().collect { if (it) onMore() }
            }
            LazyVerticalGrid(
                GridCells.Adaptive(space.xxxxxl * 3 + space.xxxl), state = grid,
                contentPadding = PaddingValues(start = space.lg, end = space.lg, top = top + space.sm, bottom = bottom),
                horizontalArrangement = Arrangement.spacedBy(space.md), verticalArrangement = Arrangement.spacedBy(space.lg),
            ) {
                items(ui.items, key = { it.url }) { ShortTile(it, onClick = {
                    com.shslabs.shstube.core.navigation.VideoQueue.startFeed("Search results", ui.items, it)
                    actions.openItem(it)
                }, onDownload = { onDownload(it) }) }
                if (ui.loadingMore) item(span = { GridItemSpan(maxLineSpan) }) { HomeFooterLoading() }
            }
        }
        else -> {
            val state = rememberLazyGridState()
            state.OnNearEnd { onMore() }
            LazyVerticalGrid(
                GridCells.Adaptive(space.xxxxxl * 7), state = state,
                contentPadding = PaddingValues(start = space.lg, end = space.lg, top = top + space.sm, bottom = bottom),
                horizontalArrangement = Arrangement.spacedBy(space.lg), verticalArrangement = Arrangement.spacedBy(space.lg),
            ) {
                items(ui.items, key = { it.url }, span = { if (it.kind == ItemKind.VIDEO) GridItemSpan(1) else GridItemSpan(maxLineSpan) }) { item ->
                    if (item.kind == ItemKind.VIDEO) HomeMediaCard(
                        item, onOpen = {
                            com.shslabs.shstube.core.navigation.VideoQueue.startFeed("Search results", ui.items, item)
                            actions.openItem(item)
                        }, onDownload = { onDownload(item) },
                        onChannel = item.uploaderUrl?.let { url -> { actions.openChannel(url) } },
                    ) else YouTubeResultRow(item, onOpen = { actions.openItem(item) })
                }
                if (ui.loadingMore) item(span = { GridItemSpan(maxLineSpan) }) { HomeFooterLoading() }
            }
        }
    }
}

@Composable
private fun YouTubeResultRow(item: MediaItem, onOpen: () -> Unit) {
    val space = MaterialTheme.spacing
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = "Open ${item.title}", onClick = onOpen)
            .padding(vertical = space.sm), verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeThumbnail(item.thumbnail, Modifier.size(space.xxxxxl + space.lg))
        Column(Modifier.weight(1f).padding(horizontal = space.md)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle(), style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(QtIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(space.xl))
    }
}

/** Shorts keep their portrait media without placing text over the image. */
@Composable
private fun ShortTile(item: MediaItem, onClick: () -> Unit, onDownload: () -> Unit) {
    val space = MaterialTheme.spacing
    Column(
        Modifier.clip(MaterialTheme.shapes.medium)
            .border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open ${item.title}", onClick = onClick),
        ) {
            HomeThumbnail(item.thumbnail, Modifier.fillMaxWidth().aspectRatio(9f / 16f))
            Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = space.md, end = space.md, top = space.md))
        }
        Row(Modifier.fillMaxWidth().padding(start = space.md, end = space.xs), verticalAlignment = Alignment.CenterVertically) {
            if (item.viewCount >= 0) Text(
                "${Format.count(item.viewCount)} views", style = MonoTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            ) else Box(Modifier.weight(1f))
            HomeIconAction(QtIcons.Download, "Download ${item.title}", onDownload)
        }
    }
}

@Composable
private fun YouTubeLoading(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(MaterialTheme.spacing.xxl))
        Text("Loading videos", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MaterialTheme.spacing.md))
    }
}

@Composable
private fun YouTubeMessage(title: String, message: String, onRetry: (() -> Unit)?, modifier: Modifier) {
    Column(modifier.padding(MaterialTheme.spacing.xxl), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MaterialTheme.spacing.sm))
        if (onRetry != null) YouTubeShortcut("Try again", onRetry)
    }
}
