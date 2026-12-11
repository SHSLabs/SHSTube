package com.shslabs.shstube.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing

/** The number is inside the outline, not a separate notification badge. */
@Composable
internal fun BrowserTabCountIcon(count: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(MaterialTheme.spacing.xxl)
        .border(QtDepth.Border, androidx.compose.material3.LocalContentColor.current, MaterialTheme.shapes.extraSmall),
        contentAlignment = Alignment.Center) {
        Text(count.toString(), style = MonoTextStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize), maxLines = 1)
    }
}

internal enum class BrowserAction {
    Back, Forward, Bookmark, Download, Reload, NewTab, Incognito, Group, History, DeleteData,
    SiteControls, Downloads, Bookmarks, RecentTabs, Share, Find, Translate, Reading, Shortcut,
    Desktop, Settings, Help, BulkDownload, NativePlayer, CloseTab,
}

@Composable
internal fun BrowserBottomBar(tabCount: Int, onHome: () -> Unit, onNew: () -> Unit,
    onTabs: () -> Unit, menu: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(vertical = MaterialTheme.spacing.xs),
            horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onHome) { Icon(QtIcons.Home, "Browser home") }
            IconButton(onNew) { Icon(QtIcons.Add, "Open new tab") }
            IconButton(onTabs, modifier = Modifier.semantics { contentDescription = "Switch tabs, $tabCount open tabs" }) {
                BrowserTabCountIcon(tabCount, Modifier.clearAndSetSemantics { })
            }
            menu()
        }
    }
}

@Composable
internal fun BrowserOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    page: BrowserUi,
    bookmarked: Boolean,
    canDownload: Boolean,
    desktop: Boolean,
    canBulk: Boolean,
    incognitoSupported: Boolean,
    privateTab: Boolean,
    onAction: (BrowserAction) -> Unit,
) {
    val spacing = MaterialTheme.spacing
    fun act(action: BrowserAction) { onDismiss(); onAction(action) }
    DropdownMenu(expanded, onDismiss, modifier = Modifier.width(spacing.xxxxxl * 6)
        .heightIn(max = spacing.xxxxxl * 10), shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation,
        border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = spacing.sm, vertical = spacing.xs),
            horizontalArrangement = Arrangement.SpaceBetween) {
            QuickAction(QtIcons.ArrowBack, "Go back", page.canGoBack) { act(BrowserAction.Back) }
            QuickAction(QtIcons.ArrowBack, "Go forward", page.canGoForward, forward = true) { act(BrowserAction.Forward) }
            QuickAction(if (bookmarked) QtIcons.Bookmark else QtIcons.BookmarkBorder,
                if (bookmarked) "Remove bookmark" else "Bookmark page", !privateTab && BrowserLibraryStore.isWebPage(page.url)) { act(BrowserAction.Bookmark) }
            QuickAction(QtIcons.Download, "Download page media", canDownload) { act(BrowserAction.Download) }
            QuickAction(QtIcons.Refresh, "Reload page", page.url.isNotBlank()) { act(BrowserAction.Reload) }
        }
        MenuDivider()
        BrowserMenuItem("New tab", QtIcons.Add) { act(BrowserAction.NewTab) }
        DropdownMenuItem(text = { Text(if (incognitoSupported) "New Incognito tab" else "Incognito (unsupported WebView)") },
            leadingIcon = { Icon(QtIcons.Shield, null) }, enabled = incognitoSupported, onClick = { act(BrowserAction.Incognito) })
        DropdownMenuItem(text = { Text("Add tab to new group") }, leadingIcon = { Icon(QtIcons.Folder, null) },
            enabled = !privateTab, onClick = { act(BrowserAction.Group) })
        MenuDivider()
        BrowserMenuItem("History", QtIcons.History) { act(BrowserAction.History) }
        BrowserMenuItem("Delete browsing data", QtIcons.DeleteSweep) { act(BrowserAction.DeleteData) }
        BrowserMenuItem("Site controls", QtIcons.Tune) { act(BrowserAction.SiteControls) }
        MenuDivider()
        BrowserMenuItem("Downloads", QtIcons.Download) { act(BrowserAction.Downloads) }
        BrowserMenuItem("Bookmarks", QtIcons.BookmarkBorder) { act(BrowserAction.Bookmarks) }
        BrowserMenuItem("Recent tabs", QtIcons.Restore) { act(BrowserAction.RecentTabs) }
        MenuDivider()
        BrowserMenuItem("Share…", QtIcons.Share) { act(BrowserAction.Share) }
        BrowserMenuItem("Find in page", QtIcons.Search) { act(BrowserAction.Find) }
        // WebView has no built-in translation engine; do not send page content to an unconfigured service.
        DropdownMenuItem(text = { Text("Translate (unavailable)") },
            leadingIcon = { Icon(QtIcons.Language, null) }, enabled = false, onClick = {})
        BrowserMenuItem("Show Reading mode", QtIcons.Subtitles) { act(BrowserAction.Reading) }
        DropdownMenuItem(text = { Text("Create shortcut") }, leadingIcon = { Icon(QtIcons.Add, null) },
            enabled = !privateTab, onClick = { act(BrowserAction.Shortcut) })
        DropdownMenuItem(text = { Text("Desktop site") }, leadingIcon = { Icon(QtIcons.FitScreen, null) },
            trailingIcon = { Checkbox(desktop, null) }, onClick = { act(BrowserAction.Desktop) },
            modifier = Modifier.semantics(mergeDescendants = true) {
                role = Role.Checkbox; toggleableState = ToggleableState(desktop)
            })
        MenuDivider()
        BrowserMenuItem("Settings", QtIcons.Settings) { act(BrowserAction.Settings) }
        BrowserMenuItem("Help & feedback", QtIcons.Help) { act(BrowserAction.Help) }
        // YouTube stays in the signed-in WebView unless the user explicitly chooses native playback.
        if (!privateTab && com.shslabs.shstube.core.common.Urls.youtubeVideoId(page.url) != null) {
            BrowserMenuItem("Open native player", QtIcons.FitScreen) { act(BrowserAction.NativePlayer) }
        }
        // Keep the existing bulk extraction and explicit close action reachable.
        if (canBulk) BrowserMenuItem("Download all on this page", QtIcons.Checklist) { act(BrowserAction.BulkDownload) }
        BrowserMenuItem("Close tab", QtIcons.Close) { act(BrowserAction.CloseTab) }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, enabled: Boolean, forward: Boolean = false, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled, modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium)) {
        Icon(icon, label, if (forward) Modifier.rotate(180f) else Modifier)
    }
}

@Composable
private fun BrowserMenuItem(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
private fun MenuDivider() {
    HorizontalDivider(Modifier.padding(vertical = MaterialTheme.spacing.xs), color = MaterialTheme.colorScheme.outlineVariant)
}
