package com.shslabs.shstube.feature.browser

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.shslabs.shstube.core.designsystem.MotionTokens
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import kotlinx.coroutines.delay

@Composable
internal fun BrowserTabSwitcher(
    state: BrowserTabsState, previews: Map<String, BrowserTabPreview>,
    onSelect: (String) -> Unit, onNew: (String?) -> Unit, onIncognito: () -> Unit, incognitoSupported: Boolean,
    onClose: (String) -> Unit, onCloseSelected: (Set<String>) -> Unit, onCloseAll: () -> Unit,
    onCreateGroup: (String, Set<String>) -> Unit, onRenameGroup: (String, String) -> Unit,
    onUngroup: (String) -> Unit, onCloseGroup: (String) -> Unit, onAssignGroup: (Set<String>, String?) -> Unit,
    onDeleteData: () -> Unit, onSettings: () -> Unit, onRecent: () -> Unit, onRetry: () -> Unit, onDismiss: () -> Unit,
) {
    val spacing = MaterialTheme.spacing
    var groups by rememberSaveable { mutableStateOf(false) }
    var groupId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var checked by remember { mutableStateOf(emptySet<String>()) }
    var creatingGroup by remember { mutableStateOf(false) }
    var assigning by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<BrowserTabGroup?>(null) }
    val grid = rememberLazyGridState()
    val group = state.groups.firstOrNull { it.id == groupId }
    val visibleTabs = state.tabs.filter {
        (groupId == null || it.groupId == groupId) && (query.isBlank() ||
            it.title.contains(query, true) || it.url.contains(query, true) || (it.incognito && "incognito".contains(query, true)))
    }
    val normalChecked = state.tabs.filter { it.id in checked && !it.incognito }.map { it.id }.toSet()
    LaunchedEffect(state.tabs.map { it.id }) { checked = checked.intersect(state.tabs.map { it.id }.toSet()) }
    LaunchedEffect(state.groups, groupId) { if (groupId != null && group == null) groupId = null }
    LaunchedEffect(state.selectedId, groups, groupId) {
        val index = visibleTabs.indexOfFirst { it.id == state.selectedId }
        if (!groups && index >= 0) grid.scrollToItem(index)
    }
    fun toggle(id: String) { checked = if (id in checked) checked - id else checked + id }
    fun finishSelection() { selecting = false; checked = emptySet() }
    BackHandler { when {
        selecting -> finishSelection()
        query.isNotBlank() -> query = ""
        groupId != null -> { groupId = null; groups = true }
        groups -> groups = false
        else -> onDismiss()
    } }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(spacing.sm), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            IconButton(onClick = { onNew(groupId) }, modifier = Modifier
                .background(MaterialTheme.colorScheme.primaryFixed, MaterialTheme.shapes.medium)) {
                Icon(QtIcons.Add, "Open new tab", tint = MaterialTheme.colorScheme.onPrimaryFixed)
            }
            Row(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(spacing.xs).selectableGroup()) {
                SwitcherSegment(!groups, "Open Tabs", Modifier.weight(1f), { groups = false }) {
                    BrowserTabCountIcon(state.tabs.size)
                }
                SwitcherSegment(groups, "Tab Groups", Modifier.weight(1f), { groups = true; groupId = null; finishSelection() }) {
                    Icon(QtIcons.Apps, null)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(QtIcons.MoreVert, "Tab switcher menu") }
                DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.extraLarge,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation,
                    border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline)) {
                    DropdownMenuItem(text = { Text("New tab") }, onClick = { menu = false; onNew(groupId) })
                    DropdownMenuItem(text = { Text(if (incognitoSupported) "New Incognito tab" else "Incognito (unsupported WebView)") },
                        enabled = incognitoSupported, onClick = { menu = false; onIncognito() })
                    DropdownMenuItem(text = { Text("New tab group") }, onClick = { menu = false; creatingGroup = true })
                    DropdownMenuItem(text = { Text("Close all tabs") }, enabled = state.tabs.isNotEmpty(), onClick = { menu = false; finishSelection(); onCloseAll() })
                    DropdownMenuItem(text = { Text("Select tabs") }, enabled = state.tabs.isNotEmpty(), onClick = { menu = false; groups = false; selecting = true })
                    DropdownMenuItem(text = { Text("Recent tabs") }, onClick = { menu = false; onRecent() })
                    DropdownMenuItem(text = { Text("Delete browsing data") }, onClick = { menu = false; onDeleteData() })
                    DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; onSettings() })
                }
            }
        }
        TextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = spacing.lg, vertical = spacing.sm)
            .semantics { contentDescription = "Search your tabs" },
            placeholder = { Text("Search your tabs") }, leadingIcon = { Icon(QtIcons.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(QtIcons.Close, "Clear tab search") } },
            singleLine = true, shape = MaterialTheme.shapes.medium, textStyle = MaterialTheme.typography.bodyMedium,
            colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
        state.storageError?.let {
            Row(Modifier.fillMaxWidth().padding(horizontal = spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                Text(it, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onRetry) { Text("Retry") }
            }
        }
        if (!groups && group != null) Row(Modifier.padding(horizontal = spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { groupId = null; groups = true }) { Icon(QtIcons.ArrowBack, "Back to tab groups") }
            Text(group.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = { groupId = null }) { Text("All tabs") }
        }
        if (selecting) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = spacing.sm),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::finishSelection) { Icon(QtIcons.Close, "Exit tab selection") }
            Text("${checked.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = { assigning = true }, enabled = normalChecked.isNotEmpty()) { Icon(QtIcons.Folder, "Move selected tabs to group") }
            IconButton(onClick = { onCloseSelected(checked); finishSelection() }, enabled = checked.isNotEmpty()) {
                Icon(QtIcons.Delete, "Close selected tabs")
            }
        }
        if (groups) {
            val matchingGroups = state.groups.filter { item -> query.isBlank() || item.title.contains(query, true) ||
                state.tabs.any { it.groupId == item.id && (it.title.contains(query, true) || it.url.contains(query, true)) } }
            if (matchingGroups.isEmpty()) SwitcherEmpty(if (query.isBlank()) "No tab groups" else "No matching groups")
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(spacing.lg),
                verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                items(matchingGroups, key = { it.id }) { item ->
                    BrowserGroupCard(item, state.tabs.filter { it.groupId == item.id }, previews,
                        onOpen = { groupId = item.id; groups = false }, onRename = { rename = item },
                        onUngroup = { onUngroup(item.id) }, onClose = { onCloseGroup(item.id) })
                }
            }
        } else {
            if (visibleTabs.isEmpty()) {
                SwitcherEmpty(when { query.isNotBlank() -> "No matching tabs"; group != null -> "No tabs in this group"; else -> "No open tabs" })
                if (query.isBlank()) TextButton(onClick = { onNew(groupId) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("New tab") }
            }
            LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f).fillMaxWidth(), state = grid,
                contentPadding = PaddingValues(spacing.lg), horizontalArrangement = Arrangement.spacedBy(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                items(visibleTabs, key = { it.id }) { tab ->
                    BrowserPreviewCard(tab, previews[tab.id], tab.id == state.selectedId, selecting, tab.id in checked,
                        onClick = { if (selecting) toggle(tab.id) else onSelect(tab.id) },
                        onLongClick = { selecting = true; toggle(tab.id) }, onClose = { onClose(tab.id) })
                }
            }
        }
    }
    if (creatingGroup) BrowserGroupNameDialog("New tab group", "", { creatingGroup = false }) {
        onCreateGroup(it, if (selecting) normalChecked else emptySet())
        creatingGroup = false; finishSelection(); groups = true; groupId = null
    }
    rename?.let { item -> BrowserGroupNameDialog("Rename tab group", item.title, { rename = null }) {
        onRenameGroup(item.id, it); rename = null
    } }
    if (assigning) AlertDialog(onDismissRequest = { assigning = false }, title = { Text("Move tabs to group") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton(onClick = { assigning = false; creatingGroup = true }) { Text("New tab group") }
            TextButton(onClick = { onAssignGroup(normalChecked, null); assigning = false; finishSelection() }) { Text("Remove from group") }
            state.groups.forEach { item -> TextButton(onClick = {
                onAssignGroup(normalChecked, item.id); assigning = false; finishSelection()
            }) { Text(item.title) } }
        } }, confirmButton = { TextButton(onClick = { assigning = false }) { Text("Cancel") } },
        shape = MaterialTheme.shapes.extraLarge, tonalElevation = QtDepth.Elevation)
}

@Composable
private fun SwitcherSegment(active: Boolean, label: String, modifier: Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val fill by animateColorAsState(if (active) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
        tween(MotionTokens.Short2, easing = MotionTokens.Easing), label = "Tab segment")
    Column(modifier.clip(MaterialTheme.shapes.medium).background(fill).selectable(active, role = Role.Tab, onClick = onClick)
        .heightIn(min = MaterialTheme.spacing.xxxxxl).padding(vertical = MaterialTheme.spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
        icon()
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun BrowserPreviewCard(tab: BrowserTab, preview: BrowserTabPreview?, active: Boolean, selecting: Boolean,
    checked: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = tab.title.ifBlank { if (tab.url == "about:blank") "New tab" else tab.url }
    val header by animateColorAsState(if (active) colors.primaryFixed else colors.surfaceContainerHigh,
        tween(MotionTokens.Short2, easing = MotionTokens.Easing), label = "Tab header")
    val foreground = if (active) colors.onPrimaryFixed else colors.onSurface
    OutlinedCard(Modifier.fillMaxWidth().semantics { selected = if (selecting) checked else active }
        .combinedClickable(onClick = onClick, onLongClick = onLongClick, onClickLabel = if (selecting) "Select tab" else "Open tab"),
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(QtDepth.Border, if (active || checked) colors.primary else colors.outlineVariant),
        colors = CardDefaults.outlinedCardColors(containerColor = colors.surfaceContainer),
        elevation = CardDefaults.outlinedCardElevation(defaultElevation = QtDepth.Elevation, pressedElevation = QtDepth.Elevation,
            focusedElevation = QtDepth.Elevation, hoveredElevation = QtDepth.Elevation, draggedElevation = QtDepth.Elevation,
            disabledElevation = QtDepth.Elevation)) {
        Row(Modifier.fillMaxWidth().background(header).padding(start = MaterialTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) Checkbox(checked, { onClick() }) else BrowserFavicon(tab, preview, foreground)
            Text(label, Modifier.weight(1f).padding(start = MaterialTheme.spacing.sm), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, color = foreground)
            IconButton(onClose) { Icon(QtIcons.Close, "Close tab: $label", tint = foreground) }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(0.8f).background(colors.surfaceContainerLow), contentAlignment = Alignment.Center) {
            preview?.image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) }
                ?: Column(Modifier.padding(MaterialTheme.spacing.md), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
                    Icon(if (tab.incognito) QtIcons.Shield else QtIcons.Public, null)
                    Text(if (tab.url == "about:blank") "New tab" else "Page preview appears after viewing", style = MaterialTheme.typography.bodySmall)
                }
            if (tab.incognito) Text("Incognito", Modifier.align(Alignment.BottomStart)
                .background(colors.surfaceContainer).padding(MaterialTheme.spacing.sm), style = MaterialTheme.typography.labelSmall)
            else if (active) Icon(QtIcons.CheckCircle, "Active tab", Modifier.align(Alignment.BottomEnd)
                .background(colors.primaryFixed, MaterialTheme.shapes.medium).padding(MaterialTheme.spacing.xs), tint = colors.onPrimaryFixed)
        }
    }
}

@Composable
private fun BrowserFavicon(tab: BrowserTab?, preview: BrowserTabPreview?, tint: Color = MaterialTheme.colorScheme.onSurface) {
    val modifier = Modifier.size(MaterialTheme.spacing.xl)
    if (tab?.incognito == true) Icon(QtIcons.Shield, null, modifier, tint)
    else preview?.favicon?.let { Image(it.asImageBitmap(), null, modifier) } ?: Icon(QtIcons.Public, null, modifier, tint)
}

@Composable
private fun BrowserGroupCard(group: BrowserTabGroup, tabs: List<BrowserTab>, previews: Map<String, BrowserTabPreview>,
    onOpen: () -> Unit, onRename: () -> Unit, onUngroup: () -> Unit, onClose: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(group.updatedAt) { while (true) { now = System.currentTimeMillis(); delay(DateUtils.MINUTE_IN_MILLIS) } }
    OutlinedCard(onClick = onOpen, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(MaterialTheme.spacing.md), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)) {
            Box {
                Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium)
                    .padding(MaterialTheme.spacing.sm), verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
                    repeat(2) { row -> Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
                        repeat(2) { col ->
                            val tab = tabs.getOrNull(row * 2 + col)
                            BrowserFavicon(tab, tab?.let { previews[it.id] })
                        }
                    } }
                }
                if (tabs.size > 4) Text("+${tabs.size - 4}", Modifier.align(Alignment.BottomEnd)
                    .background(MaterialTheme.colorScheme.primaryFixed, MaterialTheme.shapes.extraSmall).padding(MaterialTheme.spacing.xs),
                    color = MaterialTheme.colorScheme.onPrimaryFixed, style = MaterialTheme.typography.labelSmall)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
                    Box(Modifier.size(MaterialTheme.spacing.sm).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium))
                    Text("${tabs.size} tabs · ${group.title}", fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("Updated ${DateUtils.getRelativeTimeSpanString(group.updatedAt, now, DateUtils.MINUTE_IN_MILLIS)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(QtIcons.MoreVert, "Group menu: ${group.title}") }
                DropdownMenu(menu, { menu = false }, containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation,
                    border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline)) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Ungroup") }, onClick = { menu = false; onUngroup() })
                    DropdownMenuItem(text = { Text("Close group") }, onClick = { menu = false; onClose() })
                }
            }
        }
    }
}

@Composable
private fun SwitcherEmpty(label: String) {
    Text(label, Modifier.fillMaxWidth().padding(MaterialTheme.spacing.lg), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun BrowserGroupNameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { TextField(name, { name = it.take(80) }, label = { Text("Group name") }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        shape = MaterialTheme.shapes.extraLarge, tonalElevation = QtDepth.Elevation)
}

@Composable
internal fun BrowserRecentTabsDialog(tabs: List<BrowserTab>, onDismiss: () -> Unit, onReopen: (String) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Recently closed tabs") }, text = {
        if (tabs.isEmpty()) Text("No recently closed tabs") else LazyColumn {
            items(tabs, key = { it.id }) { tab -> TextButton(onClick = { onReopen(tab.id) }) {
                Column(Modifier.fillMaxWidth()) {
                    Text(tab.title.ifBlank { if (tab.url == "about:blank") "New tab" else tab.url }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tab.url != "about:blank") Text(tab.url, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } }
        }
    }, confirmButton = { TextButton(onDismiss) { Text("Done") } },
        shape = MaterialTheme.shapes.extraLarge, tonalElevation = QtDepth.Elevation)
}
