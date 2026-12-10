package com.shslabs.shstube.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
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
    val handleOpenRequest by rememberUpdatedState(onOpenRequestHandled)
    LaunchedEffect(vm, openInNewTab) {
        openInNewTab?.let { vm.open(it); handleOpenRequest() }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val holder = rememberSaveableStateHolder()
    fun closeTab(id: String) {
        vm.close(id)
        holder.removeState(id)
        if (vm.state.value.tabs.isEmpty()) onClose()
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        if (!silent) BrowserTabBar(state, onSelect = vm::select, onNew = { vm.open() }, onClose = ::closeTab)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            state.tabs.forEach { tab ->
                key(tab.id) {
                    val active = tab.id == state.selectedId
                    // Keep each WebView composed; hidden tabs are not placed, drawn, or touchable.
                    Box(Modifier.fillMaxSize().then(if (active) Modifier else Modifier
                        .clearAndSetSemantics { }
                        .focusProperties { canFocus = false }
                        .layout { measurable, constraints ->
                            val page = measurable.measure(constraints)
                            layout(page.width, page.height) { }
                        })) {
                        BrowserTabPage(tab, active, vm.initialTabId == tab.id && autoDownload,
                            silent, vm, holder, { closeTab(tab.id) }, onOpenVideo, onOpenHistory, onOpenBookmarks, onBulk)
                    }
                }
            }
        }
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
) {
    val navigation = remember(tab.id) { tabs.navigation(tab.id) }
    holder.SaveableStateProvider(tab.id) {
        BrowserPage(
            startUrl = tab.startUrl, fallbackUrl = tab.url, autoDownload = autoDownload, silent = silent, stateKey = tab.id,
            onClose = onClose, onOpenVideo = onOpenVideo, onOpenHistory = onOpenHistory,
            onOpenBookmarks = onOpenBookmarks, onBulk = onBulk, active = active,
            viewModelOwner = tabs.owner(tab.id), navigationState = navigation,
            onSaveNavigation = { tabs.saveNavigation(tab.id, it) },
            onPageState = { tabs.update(tab.id, it) }, onNewTab = { tabs.open(it) },
        )
    }
}

@Composable
private fun BrowserTabBar(state: BrowserTabsState, onSelect: (String) -> Unit, onNew: () -> Unit, onClose: (String) -> Unit) {
    val spacing = MaterialTheme.spacing
    val listState = rememberLazyListState()
    LaunchedEffect(state.selectedId, state.tabs.size) {
        val selected = state.tabs.indexOfFirst { it.id == state.selectedId }
        if (selected >= 0) listState.scrollToItem(selected)
    }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f).selectableGroup(), state = listState, verticalAlignment = Alignment.CenterVertically) {
            items(state.tabs, key = { it.id }) { tab ->
                val selected = tab.id == state.selectedId
                val label = tab.title.ifBlank { if (tab.url == "about:blank") "New tab" else tab.url }
                Row(
                    Modifier.padding(spacing.xs).clip(MaterialTheme.shapes.small)
                        .border(QtDepth.Border, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            MaterialTheme.shapes.small)
                        .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface)
                        .selectable(selected, role = Role.Tab, onClick = { onSelect(tab.id) })
                        .semantics { contentDescription = label }
                        .heightIn(min = spacing.xxxxxl),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Bound text by characters rather than a fixed tab width so font scaling remains usable.
                    Text(label.take(32), Modifier.padding(start = spacing.md, end = spacing.xs),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = { onClose(tab.id) }) { Icon(QtIcons.Close, "Close tab: $label") }
                }
            }
        }
        IconButton(onClick = onNew) { Icon(QtIcons.Add, "Open new tab") }
    }
}
