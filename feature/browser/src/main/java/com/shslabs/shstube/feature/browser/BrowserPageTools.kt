package com.shslabs.shstube.feature.browser

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon as AndroidIcon
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing

internal const val DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

@Composable
internal fun BrowserAddressBar(editing: Boolean, address: TextFieldValue, url: String,
    focusRequester: FocusRequester, onAddress: (TextFieldValue) -> Unit, onEdit: () -> Unit,
    onCancel: () -> Unit, onGo: () -> Unit, onBack: () -> Unit, onSiteControls: () -> Unit, onShare: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(MaterialTheme.spacing.sm)
        .clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraLarge),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(QtIcons.ArrowBack, "Go back") }
        if (!editing) IconButton(onSiteControls) { Icon(QtIcons.Tune, "Site controls") }
        if (editing) {
            TextField(address, onAddress, Modifier.weight(1f).focusRequester(focusRequester)
                .semantics { contentDescription = "Search or enter web address" }, singleLine = true,
                placeholder = { Text("Search or enter address", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                textStyle = MonoTextStyle, shape = MaterialTheme.shapes.extraLarge,
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onGo() }))
            IconButton(onCancel) { Icon(QtIcons.Close, "Cancel address editing") }
        } else {
            BoxAddress(url, Modifier.weight(1f), onEdit)
            IconButton(onShare) { Icon(QtIcons.Share, "Share page") }
        }
    }
}

@Composable
private fun BoxAddress(url: String, modifier: Modifier, onEdit: () -> Unit) {
    androidx.compose.foundation.layout.Box(modifier.clickable(onClickLabel = "Search or edit address", onClick = onEdit)
        .heightIn(min = MaterialTheme.spacing.xxxxxl), contentAlignment = Alignment.CenterStart) {
        Text(if (url == "about:blank" || url.isBlank()) "Search or enter address"
            else url.removePrefix("https://").removePrefix("http://").trimEnd('/'),
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MonoTextStyle,
            color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun BrowserFindBar(query: String, result: String, onQuery: (String) -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(query, onQuery, Modifier.weight(1f).semantics { contentDescription = "Find in page" },
                placeholder = { Text("Find in page") }, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onNext() }))
            IconButton(onPrevious, enabled = query.isNotBlank()) { Icon(QtIcons.ExpandMore, "Previous match", Modifier.rotate(180f)) }
            IconButton(onNext, enabled = query.isNotBlank()) { Icon(QtIcons.ExpandMore, "Next match") }
            IconButton(onClose) { Icon(QtIcons.Close, "Close find in page") }
        }
        if (result.isNotBlank()) Text(result, Modifier.padding(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.xs)
            .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun BrowserReadingPane(title: String, text: String, onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
        tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(QtIcons.ArrowBack, "Close Reading mode") }
                Text("Reading mode", style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(MaterialTheme.spacing.lg)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = MaterialTheme.spacing.lg))
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun BrowserInfoDialog(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { TextButton(onClose) { Text("Done") } },
        shape = MaterialTheme.shapes.extraLarge, tonalElevation = QtDepth.Elevation)
}

@Composable
internal fun BrowserDeleteDataDialog(onDismiss: () -> Unit, onDelete: suspend () -> Unit) {
    var deleting by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text("Delete browsing data?") },
        text = {
            Column {
                Text("Deletes browser history, cookies, cached pages, and site storage. All browser tabs will close and websites will sign out. Bookmarks and downloaded files are kept.")
                if (deleting) Text("Deleting browsing data…", Modifier.padding(top = MaterialTheme.spacing.md)
                    .semantics { liveRegion = LiveRegionMode.Polite })
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = MaterialTheme.spacing.md).semantics { liveRegion = LiveRegionMode.Polite }) }
            }
        },
        confirmButton = {
            TextButton(enabled = !deleting, onClick = {
                deleting = true
                failure = null
                scope.launch {
                    try { onDelete() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { failure = "Could not delete all browsing data. Try again." }
                    finally { deleting = false }
                }
            }) { Text(if (deleting) "Deleting…" else "Delete data") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !deleting) { Text("Cancel") } },
        shape = MaterialTheme.shapes.extraLarge, tonalElevation = QtDepth.Elevation)
}

internal fun createBrowserShortcut(context: Context, url: String, title: String) {
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    if (!BrowserLibraryStore.isWebPage(url)) { message("Open a web page before creating a shortcut"); return }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) { message("Home-screen shortcuts require Android 8 or later"); return }
    val manager = context.getSystemService(ShortcutManager::class.java)
    if (manager?.isRequestPinShortcutSupported != true) { message("This launcher doesn't support pinned shortcuts"); return }
    runCatching {
        // Target this app's exported launcher; the existing deep-link handling opens the URL in-app.
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: error("Launcher unavailable")
        intent.action = Intent.ACTION_VIEW
        intent.data = Uri.parse(url)
        val shortcut = ShortcutInfo.Builder(context, "browser-${url.hashCode()}")
            .setShortLabel(title.ifBlank { Uri.parse(url).host ?: "Web page" }.take(40))
            .setIcon(AndroidIcon.createWithResource(context, context.applicationInfo.icon))
            .setIntent(intent).build()
        if (!manager.requestPinShortcut(shortcut, null)) message("Could not request shortcut")
    }.onFailure { message("Could not create shortcut") }
}
