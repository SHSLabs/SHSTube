package com.shslabs.shstube.feature.browser

import com.shslabs.shstube.core.designsystem.QtIconButton
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.saveable.rememberSaveable
import com.shslabs.shstube.core.designsystem.spacing
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.shslabs.shstube.core.model.isBuiltInYouTubeUrl
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.ui.BrandTile
import com.shslabs.shstube.core.ui.brandFor
import com.shslabs.shstube.core.designsystem.QtTopBar
import com.shslabs.shstube.core.ui.ConfirmDialog
import com.shslabs.shstube.core.ui.EmptyBox
import org.koin.compose.viewmodel.koinViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun SiteIcon(name: String, url: String = name) {
    BrandTile(if (brandFor(name) != null) name else url, size = MaterialTheme.spacing.xxxxxl, label = name)
}

@Composable
fun SitesScreen(onBack: () -> Unit, onOpen: (String) -> Unit, onHistory: () -> Unit, onBookmarks: () -> Unit) {
    val vm = koinViewModel<SitesViewModel>()
    val sites by vm.sites.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<Set<Long>?>(null) }
    var adding by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        val d = deleting
        if (d == null) QtTopBar("Sites", onBack) {
            QtIconButton(QtIcons.Bookmark, "Bookmarks", onBookmarks)
            QtIconButton(QtIcons.History, "History", onHistory)
            QtIconButton(QtIcons.Delete, "Delete", { deleting = emptySet() })
            QtIconButton(QtIcons.Add, "Add", { adding = true })
        } else QtTopBar("${d.size} selected", { deleting = null }) {
            TextButton(enabled = d.isNotEmpty(), onClick = { vm.delete(d.toList()); deleting = null }) { Text("Delete") }
        }
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            items(sites.size) { i ->
                val s = sites[i]
                Row(
                    Modifier.fillMaxWidth().clickable {
                        val d = deleting
                        if (d != null) deleting = if (s.id in d) d - s.id else d + s.id else onOpen(s.url)
                    }.heightIn(min = MaterialTheme.spacing.xxxxxl)
                        .padding(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteIcon(s.name, s.url)
                    Column(Modifier.weight(1f).padding(horizontal = MaterialTheme.spacing.lg)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.name, style = MaterialTheme.typography.bodyLarge)
                            // The app's own YouTube is the one to use; the website ("YouTube Web") is there for signing in.
                            if (isBuiltInYouTubeUrl(s.url)) SiteTag("Recommended", MaterialTheme.colorScheme.primary)
                        }
                        Text(when {
                            isBuiltInYouTubeUrl(s.url) -> "Built into SHS Tube"
                            s.url.startsWith("shstube://") || s.url.startsWith("quicktube://") -> "Built-in tool"
                            else -> s.url
                        }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    deleting?.let { d -> Checkbox(s.id in d, { _ -> deleting = if (s.id in d) d - s.id else d + s.id }) }
                }
            }
        }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add site") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(url, { url = it }, label = { Text("Address") }, singleLine = true, modifier = Modifier.padding(top = MaterialTheme.spacing.sm))
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && Urls.looksLikeUrl(url), onClick = {
                    vm.add(name.trim(), Urls.normalize(url)); adding = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun HistoryScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val vm = koinViewModel<SitesViewModel>()
    val library by vm.libraryState.collectAsStateWithLifecycle()
    val history = library.history
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(history, query) {
        val search = query.trim()
        history.filter { it.title.contains(search, ignoreCase = true) || it.url.contains(search, ignoreCase = true) }
    }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val spacing = MaterialTheme.spacing
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Scaffold(topBar = {
        QtTopBar("History", onBack) {
            if (history.isNotEmpty()) TextButton(onClick = { confirm = true }) { Text("Clear all") }
        }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, label = { Text("Search history") },
                singleLine = true, leadingIcon = { Icon(QtIcons.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(QtIcons.Close, "Clear history search") }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.lg, vertical = spacing.sm),
            )
            BrowserLibraryFeedback(library, vm::reloadLibrary)
            when {
                library.loading -> Unit
                history.isEmpty() && library.error == null -> EmptyBox("No browsing history", modifier = Modifier.fillMaxSize(), icon = QtIcons.History)
                matches.isEmpty() && history.isNotEmpty() -> EmptyBox("No matching history", "Search by page title or address", Modifier.fillMaxSize(), icon = QtIcons.Search)
                else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(matches, key = { it.id }) { entry ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = spacing.xxxxxl).clickable { onOpen(entry.url) }.padding(start = spacing.lg),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(vertical = spacing.md)) {
                                Text(entry.title.ifBlank { entry.url }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(entry.url, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(dateFormat.format(Date(entry.visitedAt)), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { vm.deleteHistory(entry.id) }) { Icon(QtIcons.Close, "Remove history entry: ${entry.title}") }
                        }
                    }
                }
            }
        }
    }
    if (confirm) ConfirmDialog("Clear history?", "All browsing history will be removed.", "Clear", { vm.clearHistory() }, { confirm = false })
}

@Composable
fun BookmarksScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val vm = koinViewModel<SitesViewModel>()
    val library by vm.libraryState.collectAsStateWithLifecycle()
    val spacing = MaterialTheme.spacing
    Scaffold(topBar = { QtTopBar("Bookmarks", onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            BrowserLibraryFeedback(library, vm::reloadLibrary)
            when {
                library.loading -> Unit
                library.bookmarks.isEmpty() && library.error == null -> EmptyBox(
                    "No bookmarks", "Use “Bookmark page” in the browser to save the current page", Modifier.fillMaxSize(), icon = QtIcons.BookmarkBorder)
                else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(library.bookmarks, key = { it.id }) { bookmark ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = spacing.xxxxxl).clickable { onOpen(bookmark.url) }.padding(start = spacing.lg),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(vertical = spacing.md)) {
                                Text(bookmark.title.ifBlank { bookmark.url }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(bookmark.url, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { vm.removeBookmark(bookmark.url) }) { Icon(QtIcons.Close, "Delete bookmark: ${bookmark.title}") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserLibraryFeedback(state: BrowserLibraryState, onRetry: () -> Unit) {
    if (state.loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Loading bookmarks and history…", Modifier.padding(MaterialTheme.spacing.lg), style = MaterialTheme.typography.bodyMedium)
    }
    state.error?.let { error ->
        Row(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

/** A small label next to a site's name ("Recommended", "Web"). */
@Composable
private fun SiteTag(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = color,
        modifier = Modifier.padding(start = MaterialTheme.spacing.sm).clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = MaterialTheme.spacing.sm, vertical = MaterialTheme.spacing.xs),
    )
}
