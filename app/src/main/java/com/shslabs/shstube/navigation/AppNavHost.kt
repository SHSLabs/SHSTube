package com.shslabs.shstube.navigation

import com.shslabs.shstube.core.designsystem.QtTransitions
import com.shslabs.shstube.core.playerui.findActivity
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import androidx.compose.animation.fadeIn
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.shslabs.shstube.core.data.AssistantIdentity
import com.shslabs.shstube.core.designsystem.QtDepth
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.fadeOut
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.toRoute
import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.downloadsheet.DownloadSheetHost
import com.shslabs.shstube.core.ui.isWide
import androidx.compose.foundation.layout.fillMaxHeight
import com.shslabs.shstube.core.model.DownloadStatus
import com.shslabs.shstube.core.model.ItemKind
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.navigation.*
import com.shslabs.shstube.feature.browser.BookmarksScreen
import com.shslabs.shstube.feature.browser.BrowserScreen
import com.shslabs.shstube.feature.browser.HistoryScreen
import com.shslabs.shstube.feature.browser.SitesScreen
import com.shslabs.shstube.feature.home.HomeActions
import com.shslabs.shstube.feature.home.music.MusicDetailsScreen
import com.shslabs.shstube.feature.home.music.MusicLocalPlaylistScreen
import com.shslabs.shstube.feature.search.music.MusicSearchScreen
import com.shslabs.shstube.feature.gallery.AlbumScreen
import com.shslabs.shstube.feature.gallery.GalleryScreen
import com.shslabs.shstube.feature.gallery.ViewerScreen
import com.shslabs.shstube.feature.gallery.editor.PhotoEditorScreen
import com.shslabs.shstube.player.GalleryPlayerActivity
import com.shslabs.shstube.player.FloatingPlayerActivity
import com.shslabs.shstube.core.designsystem.LocalBottomBarHidden
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.designsystem.QtEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import com.shslabs.shstube.feature.settings.AboutScreen
import com.shslabs.shstube.feature.settings.AssistantScreen
import com.shslabs.shstube.feature.settings.MeScreen
import com.shslabs.shstube.feature.settings.DownloadSettingsScreen
import com.shslabs.shstube.feature.settings.NotificationSettingsScreen
import com.shslabs.shstube.feature.settings.PlayerSettingsScreen
import com.shslabs.shstube.feature.settings.RegionScreen
import com.shslabs.shstube.feature.settings.SettingsActions
import com.shslabs.shstube.feature.settings.SettingsScreen
import com.shslabs.shstube.feature.settings.ThemeSettingsScreen
import com.shslabs.shstube.feature.tools.AppManagerScreen
import com.shslabs.shstube.feature.tools.DeletedHistoryScreen
import com.shslabs.shstube.feature.tools.LargeFilesScreen
import com.shslabs.shstube.feature.tools.RecycleBinScreen
import com.shslabs.shstube.feature.tools.StatusSaverScreen
import com.shslabs.shstube.feature.tools.StorageCleanScreen
import com.shslabs.shstube.feature.tools.VaultScreen
import com.shslabs.shstube.feature.home.HomeScreen
import com.shslabs.shstube.feature.home.TorrentsScreen
import com.shslabs.shstube.feature.home.HowToScreen
import com.shslabs.shstube.feature.library.DownloadingScreen
import com.shslabs.shstube.feature.library.LibraryScreen
import com.shslabs.shstube.feature.player.MiniPlayer
import com.shslabs.shstube.feature.player.PlayerScreen
import com.shslabs.shstube.feature.search.SearchResultsScreen
import com.shslabs.shstube.feature.search.SearchScreen
import com.shslabs.shstube.feature.video.ListPageScreen
import com.shslabs.shstube.feature.video.SavedVideosScreen
import com.shslabs.shstube.feature.video.VideoScreen
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject

private val tabs = listOf(
    NavTab(HomeRoute, "Home", QtIcons.Home, QtIcons.Home),
    NavTab(LibraryRoute, "Downloads", QtIcons.Download, QtIcons.Download),
    NavTab(MeRoute, "Me", QtIcons.Person, QtIcons.Person),
    NavTab(SettingsRoute, "Settings", QtIcons.Settings, QtIcons.Settings),
)

@Composable
fun AppNavHost(nav: NavHostController) {
    val router = koinInject<UrlRouter>()
    val context = androidx.compose.ui.platform.LocalContext.current
    val library = koinInject<LibraryRepository>()
    val backStack by nav.currentBackStackEntryAsState()
    val dest = backStack?.destination
    val onTab = tabs.any { t -> dest?.hierarchy?.any { it.hasRoute(t.route::class) } == true }
    // Gallery playback shares the mini-player whenever its separate video activity is no longer visible.
    val player = koinInject<com.shslabs.shstube.core.media.PlayerController>()
    val playHistory = koinInject<com.shslabs.shstube.core.data.PlaybackHistoryRepository>()
    val watchProgress by remember(playHistory) {
        playHistory.entries.map { list ->
            list.mapNotNull { e -> com.shslabs.shstube.core.common.Urls.youtubeVideoId(e.pageUrl)?.let { it to e.progress } }.toMap()
        }
    }.collectAsStateWithLifecycle(emptyMap())
    val playing by player.state.collectAsStateWithLifecycle()
    val galleryId = playing.current?.id?.takeIf { it.startsWith("gallery:") }?.removePrefix("gallery:")?.toLongOrNull()
    val galleryVisible by com.shslabs.shstube.core.playerui.PipState.galleryVisible.collectAsStateWithLifecycle()
    val galleryVideo = galleryId != null && !playing.audioOnly && galleryVisible
    // The floating window is showing the video instead.
    val floating by com.shslabs.shstube.core.playerui.PipState.floating.collectAsStateWithLifecycle()
    val inPip = com.shslabs.shstube.core.playerui.LocalPipMode.current
    val showMini = !galleryVideo && !floating && !inPip && dest?.let { d ->
        !d.hasRoute(PlayerRoute::class) && !d.hasRoute(VideoRoute::class) && !d.hasRoute(GalleryViewerRoute::class)
    } == true
    // Gallery selection actions temporarily replace the playback bar as well as navigation.
    val barHidden = remember { mutableStateOf(false) }
    // Loaded includes playing, buffering, paused and ended; closing clears the item and its space.
    val miniVisible = showMini && !barHidden.value && playing.current != null
    val activeCount by remember(library) {
        library.downloads.map { l -> l.count { it.status != DownloadStatus.COMPLETED && !it.inVault && it.deletedAt == 0L } }
    }.collectAsStateWithLifecycle(0)

    fun openUrl(url: String) {
        // The built-in YouTube (Sites list) is the Home screen's YouTube tab, not a web page.
        if (com.shslabs.shstube.core.model.isBuiltInYouTubeUrl(url)) {
            com.shslabs.shstube.core.navigation.HomeTabs.show(com.shslabs.shstube.core.navigation.HomeTabs.YOUTUBE)
            if (!nav.popBackStack<HomeRoute>(inclusive = false)) nav.navigate(HomeRoute) { launchSingleTop = true }
            return
        }
        nav.navigate(router.routeFor(url))
    }
    fun downloadUrl(url: String) = nav.navigate(router.routeForPasted(url))
    fun openBrowserLibraryPage(url: String) {
        val browser = nav.previousBackStackEntry?.takeIf { it.destination.hasRoute(BrowserRoute::class) }
        if (browser != null) {
            browser.savedStateHandle["browser-new-tab"] = url
            nav.popBackStack()
        } else nav.navigate(BrowserRoute(url))
    }
    fun openItem(item: MediaItem) = nav.navigate(
        when (item.kind) {
            ItemKind.VIDEO -> VideoRoute(item.url, item.title.ifBlank { null }, item.thumbnail)
            ItemKind.CHANNEL -> ChannelRoute(item.url)
            ItemKind.PLAYLIST -> PlaylistRoute(item.url)
        },
    )
    fun expandPlayer() {
        val current = player.state.value.current ?: return
        val galleryMediaId = current.id.takeIf { it.startsWith("gallery:") }?.removePrefix("gallery:")?.toLongOrNull()
        when {
            galleryMediaId != null -> GalleryPlayerActivity.start(context, galleryMediaId)
            current.isVideo && current.id.startsWith("web:") -> {
                val pageUrl = current.historyKey?.takeIf { it.isNotBlank() } ?: current.id.removePrefix("web:")
                // Reopen the current video's page without replacing the service-owned queue.
                nav.navigate(VideoRoute(pageUrl, current.title.ifBlank { null }, current.artwork)) { launchSingleTop = true }
            }
            else -> nav.navigate(PlayerRoute) { launchSingleTop = true }
        }
    }

    val analytics = koinInject<com.shslabs.shstube.core.analytics.Analytics>()
    // Screen views by route type only (e.g. "VideoRoute"), never the URL inside it.
    androidx.compose.runtime.LaunchedEffect(dest?.route) {
        dest?.route?.substringBefore('/')?.substringBefore('?')?.substringAfterLast('.')?.let(analytics::screen)
    }
    val density = LocalDensity.current
    var overlayHeight by remember { mutableStateOf(0.dp) }
    // The phone's own navigation bar (gesture pill or buttons), which content must also clear.
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Surface (not a plain Box) so screens get the theme's content colour, like Scaffold provided before.
    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
    // Tablets, foldables and phones in landscape: the tabs move to a side rail instead of the floating bottom bar.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val widthClass = com.shslabs.shstube.core.ui.WidthClass.of(maxWidth)
    val rail = widthClass.isWide && onTab && !barHidden.value
    val selectedTab = tabs.indexOfFirst { t -> dest?.hierarchy?.any { it.hasRoute(t.route::class) } == true }
    val selectTab = { i: Int ->
        nav.navigate(tabs[i].route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    CompositionLocalProvider(com.shslabs.shstube.core.ui.LocalWidthClass provides widthClass) {
    Row(Modifier.fillMaxSize()) {
    if (rail) com.shslabs.shstube.core.ui.QtNavRail(
        tabs.map { com.shslabs.shstube.core.ui.QtNavItem(it.label, it.icon, it.selectedIcon) }, selectedTab.coerceAtLeast(0), { selectTab(it) },
        badges = mapOf(1 to activeCount), expanded = widthClass == com.shslabs.shstube.core.ui.WidthClass.EXPANDED,
    )
    Box(Modifier.weight(1f).fillMaxHeight().imePadding()) {
        val spacing = MaterialTheme.spacing
        // Reserve a lane for the persistent assistant above navigation and playback controls. Screen actions
        // (including the chat composer and browser toolbar) stay above it instead of being covered by a FAB.
        val bottomControlsHeight = maxOf(overlayHeight, navBar)
        val contentBottom = bottomControlsHeight + spacing.xxxxxl + spacing.lg + spacing.lg
        CompositionLocalProvider(
            com.shslabs.shstube.core.ui.LocalMusicPlaylistPlay provides { entries, bindings ->
                val repository = org.koin.java.KoinJavaComponent.get<com.shslabs.shstube.core.data.music.MusicRepository>(com.shslabs.shstube.core.data.music.MusicRepository::class.java)
                val files = org.koin.java.KoinJavaComponent.get<com.shslabs.shstube.core.data.music.MusicLocalFiles>(com.shslabs.shstube.core.data.music.MusicLocalFiles::class.java)
                val items = entries.map { entry ->
                    val saved = bindings[entry.id]
                    if (saved == null) com.shslabs.shstube.core.media.OnlineAudio.item(entry.item.url, entry.item.title, entry.item.uploader, entry.item.thumbnail)
                    else {
                        val current = when (files.lookup(saved.key)) {
                            is com.shslabs.shstube.core.data.music.MusicLocalFile.Available -> saved
                            com.shslabs.shstube.core.data.music.MusicLocalFile.Missing -> throw java.io.IOException("A downloaded playlist file is missing; manage it in Downloads")
                            com.shslabs.shstube.core.data.music.MusicLocalFile.None -> com.shslabs.shstube.core.media.MusicPlayback.prepare(repository, saved.key)
                        }
                        com.shslabs.shstube.core.media.MusicPlayback.item(current)
                    }
                }
                player.play(items, audioOnly = true)
                nav.navigate(PlayerRoute) { launchSingleTop = true }
            },
            com.shslabs.shstube.core.ui.LocalMusicTrackActions provides { track ->
                com.shslabs.shstube.core.playerui.MusicTrackActions(track) { nav.navigate(PlayerRoute) { launchSingleTop = true } }
            },
            // The root now reserves and consumes bottom-control space for every destination.
            LocalBottomBarHeight provides 0.dp, LocalBottomBarHidden provides barHidden,
            // Red "watched" bars on YouTube thumbnails everywhere, from the watch history.
            com.shslabs.shstube.core.ui.LocalWatchProgress provides watchProgress,
        ) {
        NavHost(
            nav, startDestination = HomeRoute,
            modifier = Modifier.fillMaxSize().padding(bottom = contentBottom)
                .consumeWindowInsets(PaddingValues(bottom = contentBottom)),
            enterTransition = QtTransitions.push,
            exitTransition = QtTransitions.pushExit,
            popEnterTransition = QtTransitions.popEnter,
            popExitTransition = QtTransitions.popExit,
            // No predictive back. Android 16 ignores the app's opt-out for apps targeting it, so the gesture's progress
            // must not drive any animation here: the screen stays still while the finger moves, then simply goes back.
            predictivePopEnterTransition = { EnterTransition.None },
            predictivePopExitTransition = { ExitTransition.None },
        ) {
            composable<HomeRoute>(
                enterTransition = QtTransitions.tabEnter, exitTransition = QtTransitions.tabExit,
                popEnterTransition = QtTransitions.tabEnter, popExitTransition = QtTransitions.tabExit,
            ) {
                HomeScreen(
                    HomeActions(
                        openSearch = { nav.navigate(SearchRoute(it)) },
                        openUrl = ::openUrl,
                        downloadUrl = ::downloadUrl,
                        openItem = ::openItem,
                        openWatchHistory = { nav.navigate(com.shslabs.shstube.core.navigation.WatchHistoryRoute) },
                        openChannel = { nav.navigate(ChannelRoute(it)) },
                        openHowTo = { nav.navigate(HowToRoute(it)) },
                        openSites = { nav.navigate(SitesRoute) },
                        openBrowser = { nav.navigate(BrowserRoute("https://www.google.com/")) },
                        openLibrary = {
                            nav.navigate(LibraryRoute) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        openVault = { nav.navigate(VaultRoute) },
                        openBulk = { nav.navigate(BulkRoute()) },
                        openSubscriptions = { nav.navigate(SubscriptionsRoute) },
                        openMusicSearch = { nav.navigate(MusicSearchRoute(it)) },
                        openMusicSourceSearch = { nav.navigate(MusicSearchRoute(source = it.name)) },
                        openMusicArtist = { nav.navigate(MusicArtistRoute(it.encoded())) },
                        openMusicAlbum = { nav.navigate(MusicAlbumRoute(it.encoded())) },
                        openMusicTrack = { nav.navigate(MusicTrackRoute(it.encoded())) },
                        openMusicLocalPlaylist = { nav.navigate(MusicLocalPlaylistRoute(it)) },
                        openPlaylists = { music -> nav.navigate(LocalPlaylistsRoute(music)) },
                        openLocalPlaylist = { id -> nav.navigate(LocalPlaylistRoute(id)) },
                        openGallery = { nav.navigate(GalleryRoute) },
                        openTorrents = { nav.navigate(TorrentsRoute) },
                    ),
                    Modifier.statusBarsPadding(),
                )
            }
            composable<TorrentsRoute> {
                TorrentsScreen(onBack = { nav.popBackStack() }, modifier = Modifier.statusBarsPadding())
            }
            composable<LibraryRoute>(
                enterTransition = QtTransitions.tabEnter, exitTransition = QtTransitions.tabExit,
                popEnterTransition = QtTransitions.tabEnter, popExitTransition = QtTransitions.tabExit,
            ) {
                LibraryScreen(
                    onOpenDownloading = { nav.navigate(DownloadingRoute) },
                    onOpenPlayer = { nav.navigate(PlayerRoute) { launchSingleTop = true } },
                    onOpenMedia = { GalleryPlayerActivity.start(context, it) },
                    onOpenImage = { nav.navigate(GalleryViewerRoute(it)) },
                    onOpenSource = ::openUrl,
                    onOpenSaved = { nav.navigate(SavedVideosRoute) },
                )
            }
            composable<GalleryRoute>(
                enterTransition = QtTransitions.tabEnter, exitTransition = QtTransitions.tabExit,
                popEnterTransition = QtTransitions.tabEnter, popExitTransition = QtTransitions.tabExit,
            ) {
                GalleryScreen(
                    onOpenAlbum = { nav.navigate(GalleryAlbumRoute(it.bucketId, it.name)) },
                    onOpenViewer = { nav.navigate(GalleryViewerRoute(it.id)) },
                    onOpenVideo = { GalleryPlayerActivity.start(context, it.id) },
                    onOpenAudioFolder = { nav.navigate(GalleryAlbumRoute(it.bucketId, it.name, audio = true)) },
                    onPickAudios = { add -> nav.navigate(GalleryAudioPickRoute(add)) },
                    onCollage = { nav.navigate(GalleryCollageRoute(it.joinToString(",") { m -> m.id.toString() })) },
                )
            }
            composable<GalleryAlbumRoute> { e ->
                val r = e.toRoute<GalleryAlbumRoute>()
                AlbumScreen(
                    r.bucketId, r.name, onBack = nav::popBackStack,
                    onOpenViewer = { nav.navigate(GalleryViewerRoute(it.id, r.bucketId)) },
                    onOpenVideo = { GalleryPlayerActivity.start(context, it.id) },
                    audio = r.audio,
                    onCollage = { nav.navigate(GalleryCollageRoute(it.joinToString(",") { m -> m.id.toString() })) },
                )
            }
            composable<GalleryAudioPickRoute> { e ->
                com.shslabs.shstube.feature.gallery.AudioPickerScreen(
                    e.toRoute<GalleryAudioPickRoute>().add, onBack = nav::popBackStack,
                    onOpenPlayer = { nav.popBackStack(); GalleryPlayerActivity.start(context, it.id) },
                )
            }
            composable<GalleryViewerRoute>(
                enterTransition = { fadeIn(tween(220)) + scaleIn(tween(260, easing = QtEasing.EmphasizedDecelerate), initialScale = 0.92f) },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(160)) },
                popExitTransition = { fadeOut(tween(200)) + scaleOut(tween(220), targetScale = 0.94f) },
            ) { e ->
                val r = e.toRoute<GalleryViewerRoute>()
                ViewerScreen(r.mediaId, r.bucketId, onBack = nav::popBackStack, onOpenVideo = { GalleryPlayerActivity.start(context, it.id) },
                    onEditPhoto = { nav.navigate(PhotoEditorRoute(it.id)) })
            }
            composable<PhotoEditorRoute> { e ->
                val id = e.toRoute<PhotoEditorRoute>().mediaId
                PhotoEditorScreen(id, onBack = nav::popBackStack, onCollage = { nav.navigate(GalleryCollageRoute("$id")) })
            }
            composable<GalleryCollageRoute> { e ->
                com.shslabs.shstube.feature.gallery.editor.CollageScreen(
                    e.toRoute<GalleryCollageRoute>().ids.split(',').mapNotNull { it.trim().toLongOrNull() }, onBack = nav::popBackStack,
                )
            }
            composable<SettingsRoute>(
                enterTransition = QtTransitions.tabEnter, exitTransition = QtTransitions.tabExit,
                popEnterTransition = QtTransitions.tabEnter, popExitTransition = QtTransitions.tabExit,
            ) {
                SettingsScreen(
                    SettingsActions(
                        downloadSettings = { nav.navigate(DownloadSettingsRoute) },
                        playerSettings = { nav.navigate(PlayerSettingsRoute) },
                        notificationSettings = { nav.navigate(NotificationSettingsRoute) },
                        theme = { nav.navigate(ThemeSettingsRoute) },
                        recycleBin = { nav.navigate(RecycleBinRoute) },
                        deletedHistory = { nav.navigate(DeletedHistoryRoute) },
                        statusSaver = { nav.navigate(StatusSaverRoute) },
                        vault = { nav.navigate(VaultRoute) },
                        storageClean = { nav.navigate(StorageCleanRoute) },
                        largeFiles = { nav.navigate(LargeFilesRoute) },
                        appManager = { nav.navigate(AppManagerRoute) },
                        region = { nav.navigate(LanguageRoute) },
                        about = { nav.navigate(AboutRoute) },
                        assistant = { nav.navigate(AssistantRoute) { launchSingleTop = true } },
                    ),
                )
            }
            composable<MeRoute>(
                enterTransition = QtTransitions.tabEnter, exitTransition = QtTransitions.tabExit,
                popEnterTransition = QtTransitions.tabEnter, popExitTransition = QtTransitions.tabExit,
            ) {
                MeScreen()
            }
            composable<AssistantRoute> {
                AssistantScreen(onBack = { nav.popBackStack() })
            }
            composable<DownloadSettingsRoute> { DownloadSettingsScreen(nav::popBackStack) }
            composable<PlayerSettingsRoute> { PlayerSettingsScreen(nav::popBackStack) }
            composable<NotificationSettingsRoute> { NotificationSettingsScreen(nav::popBackStack) }
            composable<ThemeSettingsRoute> { ThemeSettingsScreen(nav::popBackStack) }
            composable<LanguageRoute> { RegionScreen(nav::popBackStack) }
            composable<AboutRoute> { AboutScreen(nav::popBackStack) }
            composable<RecycleBinRoute> { RecycleBinScreen(nav::popBackStack, onHistory = { nav.navigate(DeletedHistoryRoute) }) }
            composable<DeletedHistoryRoute> { DeletedHistoryScreen(nav::popBackStack) }
            composable<VaultRoute> { VaultScreen(nav::popBackStack, onOpenPlayer = { nav.navigate(PlayerRoute) { launchSingleTop = true } }) }
            composable<StorageCleanRoute> { StorageCleanScreen(nav::popBackStack) }
            composable<LargeFilesRoute> { LargeFilesScreen(nav::popBackStack) }
            composable<AppManagerRoute> { AppManagerScreen(nav::popBackStack) }
            composable<MusicSearchRoute> { e ->
                val route = e.toRoute<MusicSearchRoute>()
                MusicSearchScreen(
                    initial = route.initial, source = route.source, onBack = nav::popBackStack,
                    onOpenTrack = { nav.navigate(MusicTrackRoute(it.encoded())) },
                    onOpenAlbum = { nav.navigate(MusicAlbumRoute(it.encoded())) },
                    onOpenArtist = { nav.navigate(MusicArtistRoute(it.encoded())) },
                    modifier = Modifier.statusBarsPadding(),
                )
            }
            composable<MusicArtistRoute> { e ->
                MusicDetailsScreen(
                    key = e.toRoute<MusicArtistRoute>().key, kind = "artist", onBack = nav::popBackStack,
                    onOpenArtist = { nav.navigate(MusicArtistRoute(it.encoded())) },
                    onOpenAlbum = { nav.navigate(MusicAlbumRoute(it.encoded())) },
                    onOpenTrack = { nav.navigate(MusicTrackRoute(it.encoded())) },
                    // Source/license links are browser reads, not extractor/download dispatch.
                    onOpenSource = { nav.navigate(BrowserRoute(it)) }, modifier = Modifier.statusBarsPadding(),
                )
            }
            composable<MusicAlbumRoute> { e ->
                MusicDetailsScreen(
                    key = e.toRoute<MusicAlbumRoute>().key, kind = "album", onBack = nav::popBackStack,
                    onOpenArtist = { nav.navigate(MusicArtistRoute(it.encoded())) },
                    onOpenAlbum = { nav.navigate(MusicAlbumRoute(it.encoded())) },
                    onOpenTrack = { nav.navigate(MusicTrackRoute(it.encoded())) },
                    onOpenSource = { nav.navigate(BrowserRoute(it)) }, modifier = Modifier.statusBarsPadding(),
                )
            }
            composable<MusicTrackRoute> { e ->
                MusicDetailsScreen(
                    key = e.toRoute<MusicTrackRoute>().key, kind = "track", onBack = nav::popBackStack,
                    onOpenArtist = { nav.navigate(MusicArtistRoute(it.encoded())) },
                    onOpenAlbum = { nav.navigate(MusicAlbumRoute(it.encoded())) },
                    onOpenTrack = { nav.navigate(MusicTrackRoute(it.encoded())) },
                    onOpenSource = { nav.navigate(BrowserRoute(it)) }, modifier = Modifier.statusBarsPadding(),
                )
            }
            composable<MusicLocalPlaylistRoute> { e ->
                MusicLocalPlaylistScreen(
                    id = e.toRoute<MusicLocalPlaylistRoute>().id, onBack = nav::popBackStack,
                    onOpenTrack = { nav.navigate(MusicTrackRoute(it.encoded())) }, modifier = Modifier.statusBarsPadding(),
                )
            }
            composable<SearchRoute> { e ->
                SearchScreen(
                    e.toRoute<SearchRoute>().initial,
                    onBack = nav::popBackStack,
                    onSearch = { q -> nav.navigate(SearchResultsRoute(q)) { popUpTo<SearchRoute> { inclusive = true } } },
                    onOpenUrl = { u -> nav.navigate(router.routeFor(u)) { popUpTo<SearchRoute> { inclusive = true } } },
                    onViewSites = { nav.navigate(SitesRoute) },
                    onDownloadUrl = { u -> nav.navigate(router.routeForPasted(u)) { popUpTo<SearchRoute> { inclusive = true } } },
                )
            }
            composable<SearchResultsRoute> { e ->
                val q = e.toRoute<SearchResultsRoute>().query
                SearchResultsScreen(
                    q, onBack = nav::popBackStack,
                    onEditQuery = { nav.navigate(SearchRoute(q)) },
                    onOpen = ::openItem, onOpenUrl = ::openUrl,
                )
            }
            composable<VideoRoute> { e ->
                val r = e.toRoute<VideoRoute>()
                VideoScreen(r.url, previewTitle = r.title, previewThumbnail = r.thumbnail, onBack = nav::popBackStack, onOpen = ::openItem,
                    onChannel = { nav.navigate(ChannelRoute(it)) },
                    onPip = { FloatingPlayerActivity.start(context) })
            }
            composable<SubscriptionsRoute> {
                com.shslabs.shstube.feature.video.SubscriptionsScreen(nav::popBackStack, onOpen = ::openItem, onChannel = { nav.navigate(ChannelRoute(it)) })
            }
            composable<SavedVideosRoute> { SavedVideosScreen(nav::popBackStack, onOpen = ::openItem) }
            composable<com.shslabs.shstube.core.navigation.WatchHistoryRoute> {
                com.shslabs.shstube.feature.video.WatchHistoryScreen(nav::popBackStack, onOpen = ::openItem)
            }
            composable<ChannelRoute> { e -> ListPageScreen(e.toRoute<ChannelRoute>().url, true, nav::popBackStack, ::openItem) }
            composable<PlaylistRoute> { e -> ListPageScreen(e.toRoute<PlaylistRoute>().url, false, nav::popBackStack, ::openItem) }
            composable<BulkRoute> { e ->
                val r = e.toRoute<BulkRoute>()
                com.shslabs.shstube.feature.home.BulkScreen(r.text, r.name, nav::popBackStack,
                    onOpenJob = { id -> nav.navigate(BulkJobRoute(id)) { popUpTo<BulkRoute> { inclusive = false } } })
            }
            composable<LocalPlaylistsRoute> { e ->
                val music = e.toRoute<LocalPlaylistsRoute>().music
                com.shslabs.shstube.feature.video.LocalPlaylistsScreen(music, nav::popBackStack,
                    onOpen = { id -> if (music) nav.navigate(MusicLocalPlaylistRoute(id)) else nav.navigate(LocalPlaylistRoute(id)) })
            }
            composable<LocalPlaylistRoute> { e ->
                val playlistId = e.toRoute<LocalPlaylistRoute>().id
                val playlists = koinInject<com.shslabs.shstube.core.data.LocalPlaylistRepository>()
                val playlist by remember(playlists, playlistId) { playlists.playlist(playlistId) }.collectAsStateWithLifecycle(null)
                if (playlist?.isMusic == true) {
                    // Old back-stack/restored routes must use the same provider-aware surface too.
                    MusicLocalPlaylistScreen(playlistId, nav::popBackStack,
                        onOpenTrack = { nav.navigate(MusicTrackRoute(it.encoded())) }, modifier = Modifier.statusBarsPadding())
                } else com.shslabs.shstube.feature.video.LocalPlaylistScreen(
                    playlistId, nav::popBackStack,
                    onPlay = { list, items, index ->
                        if (list.isMusic) {
                            nav.navigate(MusicLocalPlaylistRoute(list.id)) { launchSingleTop = true }
                        } else {
                            // The video page plays the rest of the playlist one after another.
                            com.shslabs.shstube.core.navigation.VideoQueue.start(list.name, items)
                            val v = items[index]
                            nav.navigate(VideoRoute(v.url, v.title.ifBlank { null }, v.thumbnail))
                        }
                    },
                    onDownloadAll = { name, links ->
                        if (playlist?.isMusic == false) nav.navigate(BulkRoute(links.joinToString("\n"), name))
                        else nav.navigate(MusicLocalPlaylistRoute(playlistId)) { launchSingleTop = true }
                    },
                )
            }
            composable<BulkJobRoute> { e ->
                com.shslabs.shstube.feature.home.BulkJobScreen(e.toRoute<BulkJobRoute>().id, nav::popBackStack,
                    onOpenLink = ::openUrl, onOpenDownloads = { nav.navigate(DownloadingRoute) })
            }
            composable<HowToRoute> { e ->
                HowToScreen(e.toRoute<HowToRoute>().platform, nav::popBackStack, openInBrowser = ::openUrl,
                    openStatusSaver = { nav.navigate(StatusSaverRoute) })
            }
            composable<DownloadingRoute> { DownloadingScreen(nav::popBackStack) }
            composable<PlayerRoute> {
                // Songs get the music player; videos and files the video player.
                if (playing.current?.musicTrack != null || playing.current?.uri?.startsWith("qtaudio:") == true || com.shslabs.shstube.core.media.OnlineAudio.isMusic(playing.current)) com.shslabs.shstube.feature.player.MusicPlayerScreen(onBack = nav::popBackStack)
                else PlayerScreen(onBack = nav::popBackStack, onPip = { FloatingPlayerActivity.start(context) })
            }
            composable<BrowserRoute> { e ->
                val r = e.toRoute<BrowserRoute>()
                val newTab by e.savedStateHandle.getStateFlow<String?>("browser-new-tab", null).collectAsStateWithLifecycle()
                BrowserScreen(
                    r.url,
                    autoDownload = r.autoDownload,
                    stateKey = e.id,
                    sessionOwner = context.findActivity() as? androidx.lifecycle.ViewModelStoreOwner,
                    onClose = nav::popBackStack,
                    onOpenVideo = { nav.navigate(VideoRoute(it)) },
                    onOpenHistory = { nav.navigate(BrowserHistoryRoute) },
                    onOpenBookmarks = { nav.navigate(BookmarksRoute) },
                    onOpenDownloads = { nav.navigate(LibraryRoute) { launchSingleTop = true } },
                    onOpenSettings = { nav.navigate(SettingsRoute) { launchSingleTop = true } },
                    onOpenHelp = { nav.navigate(AboutRoute) },
                    onBulk = { name, links -> nav.navigate(BulkRoute(links.joinToString("\n"), name)) },
                    openInNewTab = newTab,
                    onOpenRequestHandled = { e.savedStateHandle["browser-new-tab"] = null },
                )
            }
            composable<SitesRoute> { SitesScreen(nav::popBackStack, onOpen = ::openUrl,
                onHistory = { nav.navigate(BrowserHistoryRoute) }, onBookmarks = { nav.navigate(BookmarksRoute) }) }
            composable<BrowserHistoryRoute> { HistoryScreen(nav::popBackStack, onOpen = ::openBrowserLibraryPage) }
            composable<BookmarksRoute> { BookmarksScreen(nav::popBackStack, onOpen = ::openBrowserLibraryPage) }
            composable<StatusSaverRoute> { StatusSaverScreen(nav::popBackStack) }
        }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .onSizeChanged { overlayHeight = with(density) { it.height.toDp() } },
        ) {
            if (miniVisible) MiniPlayer(onExpand = ::expandPlayer)
            if (onTab && !barHidden.value && !rail) {
                FloatingNavBar(tabs, selectedTab, onSelect = { selectTab(it) }, badges = mapOf(1 to activeCount))
            } else if (miniVisible) Spacer(Modifier.navigationBarsPadding().height(MaterialTheme.spacing.sm))
        }
        Surface(
            onClick = {
                if (dest?.hasRoute(AssistantRoute::class) != true) {
                    // Reuse the existing chat destination and its draft rather than stacking copies.
                    if (!nav.popBackStack<AssistantRoute>(inclusive = false)) {
                        nav.navigate(AssistantRoute) { launchSingleTop = true }
                    }
                }
            },
            modifier = Modifier.align(AbsoluteAlignment.BottomRight)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(start = spacing.lg, end = spacing.lg, bottom = bottomControlsHeight + spacing.lg)
                .size(spacing.xxxxxl)
                .semantics { contentDescription = "Open ${AssistantIdentity.NAME}" },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
            tonalElevation = QtDepth.Elevation,
            shadowElevation = QtDepth.Elevation,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(QtIcons.HeadsetMic, contentDescription = null, modifier = Modifier.size(spacing.xxl))
            }
        }
    }
    }
    }
    }
    }
    DownloadSheetHost(onOpenInBrowser = ::openUrl, onOpenExisting = { task ->
        val done = task.status == com.shslabs.shstube.core.model.DownloadStatus.COMPLETED
        nav.navigate(if (done) LibraryRoute else DownloadingRoute) { launchSingleTop = true }
    })
}
