package com.shslabs.shstube.feature.browser

import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.spacing
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun BrowserScreen(
    startUrl: String,
    autoDownload: Boolean = false,
    onClose: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenBookmarks: () -> Unit,
    silent: Boolean = false,
    stateKey: String = startUrl,
    onBulk: ((name: String, links: List<String>) -> Unit)? = null,
    openInNewTab: String? = null,
    onOpenRequestHandled: () -> Unit = {},
    onOpenDownloads: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onOpenHelp: (() -> Unit)? = null,
    sessionOwner: ViewModelStoreOwner? = null,
) {
    val vm = if (sessionOwner == null) koinViewModel<BrowserTabsViewModel>(key = "browser-tabs-$stateKey")
        else koinViewModel<BrowserTabsViewModel>(key = "browser-tabs-main", viewModelStoreOwner = sessionOwner)
    remember(vm, stateKey) { vm.initialize(startUrl, persistent = !silent, requestKey = stateKey.takeIf { sessionOwner != null }); true }
    val state by vm.state.collectAsStateWithLifecycle()
    var switchingTabs by remember { mutableStateOf(false) }
    val handleOpenRequest by rememberUpdatedState(onOpenRequestHandled)
    val holder = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val library = koinInject<BrowserLibraryStore>()
    val context = LocalContext.current
    val pageViews = remember { mutableMapOf<String, WebView>() }
    var deletingData by remember { mutableStateOf(false) }
    var groupingTab by remember { mutableStateOf<String?>(null) }
    var recentTabs by remember { mutableStateOf(false) }
    val ownsScreen = vm.ownsScreen(stateKey)
    val showSwitcher = ownsScreen && !silent && !state.loading && (switchingTabs || state.tabs.isEmpty())
    val incognitoSupported = remember { BrowserPrivateSessions.supported }
    var sessionVisible by remember { mutableStateOf(false) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm, stateKey) {
        vm.attachScreen(stateKey)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) vm.attachScreen(stateKey)
            sessionVisible = lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) scope.launch {
                try { vm.flush() } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { snackbar.showSnackbar("Could not save tabs and groups") }
            }
        }
        sessionVisible = lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); vm.detachScreen(stateKey) }
    }
    LaunchedEffect(Unit) { BrowserPrivateSessions.removeAbandonedProfiles() }

    fun message(text: String) { scope.launch { snackbar.showSnackbar(text) } }
    val downloadsAction = { onOpenDownloads?.invoke() ?: message("Downloads navigation isn't available here") }
    val settingsAction = { onOpenSettings?.invoke() ?: message("Settings navigation isn't available here") }
    val helpAction = { onOpenHelp?.invoke() ?: message("Help navigation isn't available here") }
    fun captureTabs() {
        pageViews.forEach { (id, view) ->
            if (vm.state.value.tabs.any { it.id == id }) vm.previews[id] = captureBrowserPreview(view)
        }
    }
    fun openTab(url: String = "about:blank", incognito: Boolean = false, group: String? = null) {
        captureTabs()
        vm.open(url, incognito, group)
        switchingTabs = false
    }
    fun openPrivateTab() {
        if (incognitoSupported) openTab(incognito = true)
    }
    fun showTabs() { captureTabs(); switchingTabs = true }
    fun closeTabs(ids: Set<String>, rememberClosed: Boolean = true) {
        // Close before disposal, but stop reports and playback while the tab still owns its ViewModel.
        ids.forEach { id -> pageViews[id]?.let { view ->
            view.stopLoading()
            view.evaluateJavascript("window.__qtPauseMedia && window.__qtPauseMedia();", null)
        } }
        vm.closeTabs(ids, rememberClosed)
        ids.forEach(holder::removeState)
        if (vm.state.value.tabs.isEmpty()) switchingTabs = true
    }
    fun closeAllTabs() {
        closeTabs(vm.state.value.tabs.map { it.id }.toSet())
        switchingTabs = true
        message("All tabs closed")
    }
    LaunchedEffect(state.tabs.map { it.id to it.url }, showSwitcher) {
        if (showSwitcher) {
            // Some retained pages finish loading while the switcher is visible.
            kotlinx.coroutines.delay(400)
            captureTabs()
        }
    }
    LaunchedEffect(vm, openInNewTab, state.loading, ownsScreen) {
        if (ownsScreen && !state.loading) openInNewTab?.let { vm.open(it); switchingTabs = false; handleOpenRequest() }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        if (ownsScreen) state.tabs.forEach { tab ->
            key(tab.id) {
                val active = tab.id == state.selectedId && !showSwitcher && !state.loading && sessionVisible
                // Hidden tabs retain navigation, without drawing or receiving focus and accessibility input.
                Box(Modifier.fillMaxSize().then(if (active) Modifier else Modifier
                    .clearAndSetSemantics { }
                    .focusProperties { canFocus = false }
                    .layout { measurable, constraints ->
                        val page = measurable.measure(constraints)
                        layout(page.width, page.height) { }
                    })) {
                    BrowserTabPage(
                        tab = tab, pageKey = stateKey, active = active, autoDownload = vm.initialTabId == tab.id && autoDownload,
                        silent = silent, tabs = vm, holder = holder, onClose = { closeTabs(setOf(tab.id)) },
                        onOpenVideo = onOpenVideo, onOpenHistory = onOpenHistory, onOpenBookmarks = onOpenBookmarks,
                        onBulk = onBulk, tabCount = state.tabs.size,
                        onNewTab = { openTab(it, incognito = tab.incognito, group = tab.groupId) },
                        onShowTabs = ::showTabs,
                        onOpenDownloads = downloadsAction, onOpenSettings = settingsAction, onOpenHelp = helpAction,
                        onIncognito = ::openPrivateTab, incognitoSupported = incognitoSupported,
                        onGroup = { groupingTab = tab.id }, onRecentTabs = { recentTabs = true },
                        onDeleteData = { deletingData = true },
                        onWebView = { if (it == null) pageViews.remove(tab.id) else pageViews[tab.id] = it },
                    )
                }
            }
        }
        if (state.loading) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        if (showSwitcher) BrowserTabSwitcher(
            state = state, previews = vm.previews,
            onSelect = { captureTabs(); vm.select(it); switchingTabs = false },
            onNew = { group -> openTab(group = group) }, onIncognito = ::openPrivateTab,
            incognitoSupported = incognitoSupported,
            onClose = { closeTabs(setOf(it)) }, onCloseSelected = { closeTabs(it) }, onCloseAll = ::closeAllTabs,
            onCreateGroup = { title, ids -> vm.createGroup(title, ids) },
            onRenameGroup = vm::renameGroup, onUngroup = vm::ungroup,
            onCloseGroup = { id ->
                val ids = state.tabs.filter { it.groupId == id }.map { it.id }.toSet()
                closeTabs(ids)
                vm.ungroup(id)
            },
            onAssignGroup = vm::assignGroup, onDeleteData = { deletingData = true }, onSettings = settingsAction,
            onRecent = { recentTabs = true }, onRetry = vm::retryStorage,
            onDismiss = { if (state.tabs.isEmpty()) onClose() else switchingTabs = false },
        )
        groupingTab?.let { id -> BrowserGroupNameDialog("New tab group", "", { groupingTab = null }) { title ->
            if (vm.state.value.tabs.any { it.id == id && !it.incognito }) vm.createGroup(title, setOf(id))
            groupingTab = null
        } }
        if (recentTabs) BrowserRecentTabsDialog(state.closedTabs, { recentTabs = false }) { id ->
            if (vm.reopen(id) != null) { switchingTabs = false; recentTabs = false }
        }
        if (deletingData) BrowserDeleteDataDialog(
            onDismiss = { deletingData = false },
            onDelete = {
                // A default-profile view is needed even after all normal tabs have closed.
                val cacheView = WebView(context)
                try { cacheView.clearCache(true) } finally { cacheView.destroy() }
                pageViews.values.toList().forEach { view ->
                    view.stopLoading(); view.clearCache(true); view.clearHistory(); view.clearFormData()
                }
                closeTabs(vm.state.value.tabs.map { it.id }.toSet(), rememberClosed = false)
                vm.clearRecovery()
                vm.persistClearedSession()
                androidx.compose.runtime.withFrameNanos { }
                if (!library.deleteBrowsingHistory()) error("Could not delete browsing history")
                kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
                    android.webkit.CookieManager.getInstance().removeAllCookies {
                        if (continuation.isActive) continuation.resumeWith(Result.success(Unit))
                    }
                }
                android.webkit.CookieManager.getInstance().flush()
                android.webkit.WebStorage.getInstance().deleteAllData()
                deletingData = false
            },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(MaterialTheme.spacing.lg)) { data ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
                tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation,
            ) {
                Text(data.visuals.message, Modifier.padding(MaterialTheme.spacing.lg)
                    .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun BrowserTabPage(
    tab: BrowserTab, pageKey: String, active: Boolean, autoDownload: Boolean, silent: Boolean,
    tabs: BrowserTabsViewModel, holder: SaveableStateHolder, onClose: () -> Unit,
    onOpenVideo: (String) -> Unit, onOpenHistory: () -> Unit, onOpenBookmarks: () -> Unit,
    onBulk: ((String, List<String>) -> Unit)?, tabCount: Int, onNewTab: (String) -> Unit,
    onShowTabs: () -> Unit, onOpenDownloads: () -> Unit, onOpenSettings: () -> Unit, onOpenHelp: () -> Unit,
    onIncognito: () -> Unit, incognitoSupported: Boolean, onGroup: () -> Unit, onRecentTabs: () -> Unit,
    onDeleteData: () -> Unit, onWebView: (WebView?) -> Unit,
) {
    val navigation = remember(tab.id) { tabs.navigation(tab.id) }
    // Private UI state, like the navigation bundle, must not enter the Activity's saved-state registry.
    val page: @Composable () -> Unit = {
        BrowserPage(
            startUrl = tab.startUrl, fallbackUrl = tab.url, autoDownload = autoDownload, silent = silent, stateKey = tab.id,
            onClose = onClose, onOpenVideo = onOpenVideo, onOpenHistory = onOpenHistory,
            onOpenBookmarks = onOpenBookmarks, onBulk = onBulk, active = active,
            viewModelOwner = tabs.owner(tab.id, pageKey), navigationState = navigation,
            onSaveNavigation = { tabs.saveNavigation(tab.id, it) }, onPageState = { tabs.update(tab.id, it) },
            onNewTab = onNewTab, tabCount = tabCount, onShowTabs = onShowTabs,
            onOpenDownloads = onOpenDownloads, onOpenSettings = onOpenSettings, onOpenHelp = onOpenHelp,
            onIncognito = onIncognito, incognitoSupported = incognitoSupported, onGroup = onGroup, onRecentTabs = onRecentTabs,
            onDeleteData = onDeleteData, onWebView = onWebView,
            isTabOpen = { tabs.state.value.tabs.any { it.id == tab.id } },
            privateProfileName = tabs.privateProfileName.takeIf { tab.incognito },
        )
    }
    if (tab.incognito) CompositionLocalProvider(LocalSaveableStateRegistry provides null) { page() }
    else holder.SaveableStateProvider(tab.id) { page() }
}
