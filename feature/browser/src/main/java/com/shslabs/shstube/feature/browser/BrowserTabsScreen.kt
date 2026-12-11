package com.shslabs.shstube.feature.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import kotlinx.coroutines.launch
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
) {
    val vm = koinViewModel<BrowserTabsViewModel>(key = "browser-tabs-$stateKey")
    remember(vm, startUrl) { vm.initialize(startUrl); true }
    var switchingTabs by rememberSaveable { mutableStateOf(false) }
    val handleOpenRequest by rememberUpdatedState(onOpenRequestHandled)
    LaunchedEffect(vm, openInNewTab) {
        openInNewTab?.let { vm.open(it); switchingTabs = false; handleOpenRequest() }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val holder = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showSwitcher = !silent && (switchingTabs || state.tabs.isEmpty())

    fun openTab(url: String = "about:blank") {
        vm.open(url)
        switchingTabs = false
    }
    fun closeTab(id: String) {
        vm.close(id)
        holder.removeState(id)
        if (vm.state.value.tabs.isEmpty()) onClose()
    }
    fun closeAllTabs() {
        val ids = vm.state.value.tabs.map { it.id }
        vm.closeAll()
        ids.forEach(holder::removeState)
        switchingTabs = true
        scope.launch { snackbar.showSnackbar("All tabs closed") }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        state.tabs.forEach { tab ->
            key(tab.id) {
                val active = tab.id == state.selectedId && !showSwitcher
                // Retain navigation for hidden tabs without placing, drawing, or exposing them to input.
                Box(Modifier.fillMaxSize().then(if (active) Modifier else Modifier
                    .clearAndSetSemantics { }
                    .focusProperties { canFocus = false }
                    .layout { measurable, constraints ->
                        val page = measurable.measure(constraints)
                        layout(page.width, page.height) { }
                    })) {
                    BrowserTabPage(
                        tab = tab, active = active, autoDownload = vm.initialTabId == tab.id && autoDownload,
                        silent = silent, tabs = vm, holder = holder, onClose = { closeTab(tab.id) },
                        onOpenVideo = onOpenVideo, onOpenHistory = onOpenHistory, onOpenBookmarks = onOpenBookmarks,
                        onBulk = onBulk, tabCount = state.tabs.size, onNewTab = ::openTab,
                        onShowTabs = { switchingTabs = true }, onCloseAllTabs = ::closeAllTabs,
                    )
                }
            }
        }
        if (showSwitcher) BrowserTabSwitcher(
            state = state,
            onSelect = { vm.select(it); switchingTabs = false },
            onNew = { openTab() },
            onClose = ::closeTab,
            onCloseAll = ::closeAllTabs,
            onDismiss = { if (state.tabs.isEmpty()) onClose() else switchingTabs = false },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(MaterialTheme.spacing.lg)) { data ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
                tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation,
            ) {
                Text(data.visuals.message, Modifier.padding(MaterialTheme.spacing.lg)
                    .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    BackHandler(enabled = showSwitcher) {
        if (state.tabs.isEmpty()) onClose() else switchingTabs = false
    }
}

@Composable
private fun BrowserTabPage(
    tab: BrowserTab,
    active: Boolean,
    autoDownload: Boolean,
    silent: Boolean,
    tabs: BrowserTabsViewModel,
    holder: SaveableStateHolder,
    onClose: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onBulk: ((String, List<String>) -> Unit)?,
    tabCount: Int,
    onNewTab: (String) -> Unit,
    onShowTabs: () -> Unit,
    onCloseAllTabs: () -> Unit,
) {
    val navigation = remember(tab.id) { tabs.navigation(tab.id) }
    holder.SaveableStateProvider(tab.id) {
        BrowserPage(
            startUrl = tab.startUrl, fallbackUrl = tab.url, autoDownload = autoDownload, silent = silent, stateKey = tab.id,
            onClose = onClose, onOpenVideo = onOpenVideo, onOpenHistory = onOpenHistory,
            onOpenBookmarks = onOpenBookmarks, onBulk = onBulk, active = active,
            viewModelOwner = tabs.owner(tab.id), navigationState = navigation,
            onSaveNavigation = { tabs.saveNavigation(tab.id, it) },
            onPageState = { tabs.update(tab.id, it) }, onNewTab = onNewTab,
            tabCount = tabCount, onShowTabs = onShowTabs, onCloseAllTabs = onCloseAllTabs,
        )
    }
}

@Composable
private fun BrowserTabSwitcher(
    state: BrowserTabsState,
    onSelect: (String) -> Unit,
    onNew: () -> Unit,
    onClose: (String) -> Unit,
    onCloseAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = MaterialTheme.spacing
    val listState = rememberLazyListState()
    LaunchedEffect(state.selectedId, state.tabs.size) {
        val selected = state.tabs.indexOfFirst { it.id == state.selectedId }
        if (selected >= 0) listState.scrollToItem(selected)
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text("Tabs (${state.tabs.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            IconButton(onClick = onNew) { Icon(QtIcons.Add, "Open new tab") }
            IconButton(onClick = onDismiss) { Icon(QtIcons.Close, "Close tab switcher") }
        }
        TextButton(onClick = onCloseAll, enabled = state.tabs.isNotEmpty(), shape = MaterialTheme.shapes.medium,
            modifier = Modifier.padding(horizontal = spacing.sm)) {
            Text("Close all tabs")
        }
        if (state.tabs.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(spacing.lg)) {
                Text("No open tabs", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onNew, shape = MaterialTheme.shapes.medium) { Text("New tab") }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().selectableGroup(), state = listState) {
            items(state.tabs, key = { it.id }) { tab ->
                val selected = tab.id == state.selectedId
                val label = tab.title.ifBlank { if (tab.url == "about:blank") "New tab" else tab.url }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = spacing.sm, vertical = spacing.xs)
                        .clip(MaterialTheme.shapes.small)
                        .border(QtDepth.Border, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            MaterialTheme.shapes.small)
                        .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface)
                        .selectable(selected, role = Role.Tab, onClick = { onSelect(tab.id) })
                        .heightIn(min = spacing.xxxxxl),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(spacing.md)) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                        if (tab.url != "about:blank") Text(tab.url, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onClose(tab.id) }) { Icon(QtIcons.Close, "Close tab: $label") }
                }
            }
        }
    }
}
