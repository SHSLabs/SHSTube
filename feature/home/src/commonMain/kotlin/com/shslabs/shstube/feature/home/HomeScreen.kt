package com.shslabs.shstube.feature.home

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.MotionTokens
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.BrandIcons
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.downloadsheet.DownloadSheetController
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.model.MusicKey
import com.shslabs.shstube.core.ui.OnNearEnd
import com.shslabs.shstube.core.ui.isMobilePlatform
import com.shslabs.shstube.core.ui.readableWidth
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** Callbacks the app supplies so this feature never depends on other features. */
class HomeActions(
    val playSongs: (List<com.shslabs.shstube.core.model.MusicTrack>, Int) -> Unit,
    val openSearch: (String) -> Unit,
    val openUrl: (String) -> Unit,
    /** A link the user pasted/copied: go straight to downloading it. */
    val downloadUrl: (String) -> Unit,
    val openItem: (MediaItem) -> Unit,
    val openTorrents: () -> Unit,
    /** Opens the built-in browser at its start page. */
    val openBrowser: (() -> Unit)? = null,
    /** YouTube watch history. */
    val openWatchHistory: () -> Unit = {},
    val openChannel: (String) -> Unit,
    val openHowTo: (String) -> Unit,
    val openSites: () -> Unit,
    val openLibrary: () -> Unit = {},
    val openVault: () -> Unit = {},
    val openBulk: () -> Unit = {},
    val openSubscriptions: () -> Unit = {},
    val openPlaylists: (music: Boolean) -> Unit = {},
    val openLocalPlaylist: (Long) -> Unit = {},
    val openGallery: (() -> Unit)? = null,
    val openMusicSearch: (String) -> Unit = {},
    val openMusicSourceSearch: (com.shslabs.shstube.core.model.MusicSource) -> Unit = {},
    val openMusicLocalPlaylist: (Long) -> Unit = {},
    val openMusicArtist: (MusicKey) -> Unit = {},
    val openMusicAlbum: (MusicKey) -> Unit = {},
    val openMusicTrack: (MusicKey) -> Unit = {},
)

private val tabs = listOf("Search", "YouTube", "Music", "More")

@Composable
fun HomeScreen(actions: HomeActions, modifier: Modifier = Modifier) {
    val vm = koinViewModel<HomeViewModel>()
    val pager = rememberPagerState { tabs.size }
    val scope = rememberCoroutineScope()
    val sheet = koinInject<DownloadSheetController>()
    val selectTab: (Int) -> Unit = { i ->
        scope.launch { pager.animateScrollToPage(i, animationSpec = tween(MotionTokens.Short4, easing = MotionTokens.Easing)) }
    }

    // Another screen asked for a tab (Sites → YouTube).
    val requested by com.shslabs.shstube.core.navigation.HomeTabs.request.collectAsStateWithLifecycle()
    LaunchedEffect(requested) {
        requested?.let { pager.scrollToPage(it); com.shslabs.shstube.core.navigation.HomeTabs.consumed() }
    }
    LaunchedEffect(pager.currentPage) {
        when (pager.currentPage) {
            0 -> { if (vm.showTrending.value) vm.ensureFeed() }
            1 -> vm.ensureFeed()
        }
    }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.readableWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("SHS Tube", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                actions.openBrowser?.let { HomeIconAction(QtIcons.Public, "Open browser", it) }
                actions.openGallery?.let { HomeIconAction(QtIcons.Gallery, "Open gallery", it) }
            }
            HomeTabs(pager.currentPage, selectTab)
        }
        HorizontalDivider(thickness = QtDepth.Border, color = MaterialTheme.colorScheme.outline)
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 0) { page ->
            when (page) {
                0 -> DiscoverTab(vm, actions, onDownload = sheet::open, onSeeTrending = { selectTab(1) })
                1 -> YouTubeTab(actions, onDownload = sheet::open, feedChips = { FeedChips(vm) }) { top ->
                    FeedList(vm, actions, onDownload = sheet::open, top = top)
                }
                2 -> MusicHome(actions)
                else -> MoreTab(actions)
            }
        }
    }
}

@Composable
private fun HomeTabs(selected: Int, onSelect: (Int) -> Unit) {
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().selectableGroup().padding(horizontal = space.sm, vertical = space.xs),
        horizontalArrangement = Arrangement.spacedBy(space.xs),
    ) {
        tabs.forEachIndexed { index, title ->
            Box(
                Modifier.weight(1f).heightIn(min = space.xxxxxl).clip(MaterialTheme.shapes.medium)
                    .background(if (selected == index) cs.surfaceContainerHigh else cs.background)
                    .then(if (selected == index) Modifier.border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium) else Modifier)
                    .selectable(selected == index, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(horizontal = space.xs, vertical = space.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = if (selected == index) cs.onSurface else cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DiscoverTab(vm: HomeViewModel, actions: HomeActions, onDownload: (MediaItem) -> Unit, onSeeTrending: () -> Unit) {
    val readClipboard = com.shslabs.shstube.core.ui.rememberClipboardReader()
    val sheet = koinInject<DownloadSheetController>()
    val feed by vm.feed.collectAsStateWithLifecycle()
    val showTrending by vm.showTrending.collectAsStateWithLifecycle()
    var clip by remember { mutableStateOf<String?>(null) }
    // Android permits clipboard reads only after the window gains focus.
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused) clip = Urls.extractUrl(readClipboard())?.takeIf(vm::canDownload) }
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme

    LazyColumn(
        modifier = Modifier.fillMaxSize().readableWidth(),
        contentPadding = PaddingValues(top = space.xxl, bottom = space.xxl + LocalBottomBarHeight.current),
    ) {
        item(key = "search") {
            Column(Modifier.padding(horizontal = space.lg), verticalArrangement = Arrangement.spacedBy(space.lg)) {
                Text("Search, paste a link, or share from any app", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = space.xxxxxl).clip(MaterialTheme.shapes.medium)
                        .background(cs.primary).border(QtDepth.Border, cs.primary, MaterialTheme.shapes.medium)
                        .clickable(role = Role.Button, onClickLabel = "Search or paste link", onClick = { actions.openSearch("") })
                        .padding(space.lg),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(space.md),
                ) {
                    Icon(QtIcons.Search, null, tint = cs.onPrimary, modifier = Modifier.size(space.xxl))
                    Text("Search or paste link", style = MaterialTheme.typography.bodyLarge, color = cs.onPrimary, modifier = Modifier.weight(1f))
                    Icon(QtIcons.ChevronRight, null, tint = cs.onPrimary, modifier = Modifier.size(space.xl))
                }
                clip?.let { url ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(cs.surfaceContainerLow)
                            .border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
                            .clickable(role = Role.Button, onClickLabel = "Download copied link", onClick = { actions.downloadUrl(url) })
                            .padding(start = space.md, end = space.xs, top = space.sm, bottom = space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(QtIcons.ContentPaste, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(space.xxl))
                        Column(Modifier.weight(1f).padding(horizontal = space.md)) {
                            Text("Download copied link", style = MaterialTheme.typography.titleSmall)
                            Text(url, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MonoTextStyle, color = cs.onSurfaceVariant)
                        }
                        HomeIconAction(QtIcons.Download, "Choose download format for copied link", {
                            if (vm.opensInApp(url)) actions.downloadUrl(url) else sheet.open(Urls.normalize(url))
                        })
                    }
                }
                QuickSites(actions, onYouTube = onSeeTrending)
            }
        }
        item(key = "torrents") {
            HomeDestinationRow(
                "Torrents", QtIcons.Link, actions.openTorrents,
                Modifier.padding(start = space.lg, end = space.lg, top = space.lg)
                    .border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
                    .background(cs.surfaceContainerLow, MaterialTheme.shapes.medium),
                actionLabel = "Open torrents",
                subtitle = "Magnet links and .torrent files",
            )
        }
        if (showTrending && (feed.items.isNotEmpty() || feed.loading)) item(key = "trending") {
            HomeSectionHeader("Recommended for you", onSeeTrending)
            TrendingCarousel(feed.items.take(12), loading = feed.items.isEmpty(), onOpen = { item ->
                com.shslabs.shstube.core.navigation.VideoQueue.startFeed("Recommended for you", feed.items, item)
                actions.openItem(item)
            }, onDownload = onDownload)
        }
        item(key = "features") {
            HomeSectionHeader("Do more with SHS Tube")
            HomeToolRow("Bulk download", "Hundreds of links or a .txt file", QtIcons.Checklist, actions.openBulk)
            if (isMobilePlatform) {
                HomeToolRow("Share to download", "From YouTube, Facebook, TikTok…", QtIcons.Share) { actions.openHowTo("YOUTUBE") }
                HomeToolRow("Browse any site", "Videos are detected automatically", QtIcons.Public, actions.openSites)
                HomeToolRow("Private vault", "Hide files behind a PIN", QtIcons.Lock, actions.openVault)
                HomeToolRow("WhatsApp status", "Save statuses you've viewed", QtIcons.Downloading) { actions.openHowTo("WHATSAPP") }
                HomeToolRow("Watch history", "Pick up where you left off", QtIcons.History, actions.openWatchHistory)
            } else {
                HomeToolRow("Paste any link", "1800+ sites: copy a video's link, paste it here", QtIcons.ContentPaste, actions.openSites)
                HomeToolRow("Browse music catalogs", "Provider metadata, sources and rights", QtIcons.LibraryMusic) { actions.openMusicSearch("") }
            }
        }
    }
}

@Composable
private fun HomeToolRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    HomeDestinationRow(title, icon, onClick, subtitle = subtitle)
    HorizontalDivider(Modifier.padding(horizontal = MaterialTheme.spacing.lg), thickness = QtDepth.Border, color = MaterialTheme.colorScheme.outline)
}

@Composable
private fun TrendingCarousel(items: List<MediaItem>, loading: Boolean, onOpen: (MediaItem) -> Unit, onDownload: (MediaItem) -> Unit) {
    val space = MaterialTheme.spacing
    androidx.compose.foundation.layout.BoxWithConstraints {
        val tileWidth = minOf(maxWidth - space.xxxl, space.xxxxxl * 6)
        LazyRow(contentPadding = PaddingValues(horizontal = space.lg), horizontalArrangement = Arrangement.spacedBy(space.lg)) {
            if (loading) item {
                Text(
                    "Loading recommendations", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = space.xxl),
                )
            }
            items(items, key = { it.url }) { item ->
                HomeMediaCard(
                    item, { onOpen(item) }, onDownload = if (item.isLive) null else ({ onDownload(item) }),
                    modifier = Modifier.width(tileWidth),
                )
            }
        }
    }
}

@Composable
private fun QuickSites(actions: HomeActions, onYouTube: () -> Unit) {
    val space = MaterialTheme.spacing
    LazyRow(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
        val sites = listOf(
            Triple("YouTube", "https://m.youtube.com/", BrandIcons.YouTube),
            Triple("Instagram", "https://www.instagram.com/", BrandIcons.Instagram),
            Triple("Facebook", "https://m.facebook.com/", BrandIcons.Facebook),
            Triple("TikTok", "https://www.tiktok.com/", BrandIcons.TikTok),
        )
        items(sites, key = { it.first }) { (name, url, icon) ->
            QuickSite(name, icon) { if (name == "YouTube") onYouTube() else actions.openUrl(url) }
        }
        item { QuickSite("Sites", QtIcons.Apps, actions.openSites) }
    }
}

@Composable
private fun QuickSite(name: String, icon: ImageVector, onClick: () -> Unit) {
    val space = MaterialTheme.spacing
    Row(
        Modifier.heightIn(min = space.xxxxxl).clip(MaterialTheme.shapes.medium)
            .border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = "Open $name", onClick = onClick)
            .padding(horizontal = space.md, vertical = space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(space.sm),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(space.xl))
        Text(name, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun FeedChips(vm: HomeViewModel) {
    val category by vm.category.collectAsStateWithLifecycle()
    LazyRow(
        modifier = Modifier.selectableGroup(),
        contentPadding = PaddingValues(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm),
    ) {
        items(com.shslabs.shstube.core.data.FeedCategory.entries, key = { it.name }) { c ->
            HomeFilterChip(c.label, c == category, { vm.selectCategory(c) })
        }
    }
}

/** The feed under the YouTube tab's header, which covers its top [top]. */
@Composable
private fun FeedList(vm: HomeViewModel, actions: HomeActions, onDownload: (MediaItem) -> Unit, top: Dp) {
    val ui by vm.feed.collectAsStateWithLifecycle()
    val space = MaterialTheme.spacing
    when {
        ui.loading && ui.items.isEmpty() -> HomeLoadingState(Modifier.fillMaxSize().padding(top = top))
        ui.error != null && ui.items.isEmpty() -> HomeMessageState("Something went wrong", ui.error!!, Modifier.fillMaxSize().padding(top = top), onRetry = { vm.loadFeed(false) })
        else -> {
            val pull = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
            PullToRefreshBox(
                ui.refreshing, onRefresh = { vm.loadFeed(true) }, Modifier.fillMaxSize(), state = pull,
                indicator = {
                    androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                        pull, ui.refreshing, Modifier.align(Alignment.TopCenter).padding(top = top),
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
            ) {
                val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                state.OnNearEnd { vm.loadMoreFeed() }
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    androidx.compose.foundation.lazy.grid.GridCells.Adaptive(space.xxxxxl * 7), state = state,
                    contentPadding = PaddingValues(start = space.lg, end = space.lg, top = top + space.md, bottom = space.xxl + LocalBottomBarHeight.current),
                    horizontalArrangement = Arrangement.spacedBy(space.lg), verticalArrangement = Arrangement.spacedBy(space.xxl),
                ) {
                    items(ui.items.size, key = { ui.items[it].url }) { i ->
                        val item = ui.items[i]
                        HomeMediaCard(
                            item, onOpen = {
                                com.shslabs.shstube.core.navigation.VideoQueue.startFeed("YouTube", ui.items, item)
                                actions.openItem(item)
                            }, onDownload = { onDownload(item) },
                            onChannel = item.uploaderUrl?.let { u -> { actions.openChannel(u) } },
                        )
                    }
                    if (ui.loadingMore) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { HomeFooterLoading() }
                }
            }
        }
    }
}
