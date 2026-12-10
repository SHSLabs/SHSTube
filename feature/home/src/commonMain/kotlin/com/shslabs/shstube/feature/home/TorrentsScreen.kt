package com.shslabs.shstube.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.download.TorrentPhase
import com.shslabs.shstube.core.download.TorrentTransfer
import com.shslabs.shstube.core.ui.readableWidth
import com.shslabs.shstube.core.ui.rememberClipboardReader
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun TorrentsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val vm = koinViewModel<TorrentsViewModel>()
    val session by vm.session.collectAsStateWithLifecycle()
    val input by vm.input.collectAsStateWithLifecycle()
    val clipboard = rememberClipboardReader()
    val picker = rememberTorrentFilePicker(vm::addFile)
    var removing by remember { mutableStateOf<TorrentTransfer?>(null) }
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme

    Column(modifier.fillMaxSize().background(cs.background)) {
        Row(
            Modifier.readableWidth().padding(horizontal = space.sm, vertical = space.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space.sm),
        ) {
            HomeIconAction(QtIcons.ArrowBack, "Back from torrents", onBack)
            Text("Torrents", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        HorizontalDivider(thickness = QtDepth.Border, color = cs.outline)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().readableWidth(),
            contentPadding = PaddingValues(start = space.lg, end = space.lg, top = space.lg, bottom = space.xxl + LocalBottomBarHeight.current),
            verticalArrangement = Arrangement.spacedBy(space.lg),
        ) {
            item(key = "add") {
                Column(verticalArrangement = Arrangement.spacedBy(space.sm)) {
                    OutlinedTextField(
                        value = input.magnet, onValueChange = vm::magnet,
                        modifier = Modifier.fillMaxWidth(), label = { Text("Magnet link") },
                        placeholder = { Text("magnet:?xt=urn:btih:…", style = MonoTextStyle) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        maxLines = 3, enabled = !input.busy,
                        trailingIcon = { HomeIconAction(QtIcons.ContentPaste, "Paste magnet link", { clipboard()?.let(vm::magnet) }) },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(space.sm), verticalArrangement = Arrangement.spacedBy(space.sm)) {
                        OutlinedButton(onClick = { vm.addMagnet() }, enabled = input.magnet.isNotBlank() && !input.busy) {
                            Text(if (input.busy) "Adding torrent" else "Add magnet")
                        }
                        OutlinedButton(onClick = picker, enabled = !input.busy) { Text("Open .torrent file") }
                    }
                    Text("Completed files are saved in Downloads. Removing a torrent keeps saved files.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            if (session.offline) item(key = "offline") {
                Text("No network connection. Torrents will continue when the connection returns.",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            }
            val error = input.error ?: session.error
            if (error != null) item(key = "error") {
                Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    Text(error, color = cs.error, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = if (input.error != null) picker else vm::retry) {
                        Text(if (input.error != null) "Choose another .torrent file" else "Retry engine")
                    }
                }
            }
            if (session.starting) item(key = "starting") {
                Text("Starting torrent engine", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = space.sm))
            } else if (session.torrents.isEmpty()) item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(vertical = space.xxl), verticalArrangement = Arrangement.spacedBy(space.sm)) {
                    Text("No torrents yet", style = MaterialTheme.typography.titleMedium)
                    Text("Paste a magnet link or open a .torrent file to start downloading.",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
            }
            items(session.torrents, key = { it.id }) { transfer ->
                TorrentRow(transfer, onPause = { vm.pause(transfer.id) }, onResume = { vm.resume(transfer.id) }, onRemove = { removing = transfer })
            }
        }
    }
    removing?.let { transfer ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove torrent?") },
            text = { Text("Stop ${transfer.name} and remove it from Torrents? Files already saved in Downloads will be kept.") },
            confirmButton = { TextButton(onClick = { vm.remove(transfer.id); removing = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
            tonalElevation = QtDepth.Elevation,
        )
    }
}

@Composable
private fun TorrentRow(transfer: TorrentTransfer, onPause: () -> Unit, onResume: () -> Unit, onRemove: () -> Unit) {
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().border(QtDepth.Border, cs.outline, MaterialTheme.shapes.medium)
            .background(cs.surfaceContainerLow, MaterialTheme.shapes.medium).padding(space.lg),
        verticalArrangement = Arrangement.spacedBy(space.sm),
    ) {
        Text(transfer.name, style = MaterialTheme.typography.titleSmall)
        val phase = when (transfer.phase) {
            TorrentPhase.QUEUED -> "Queued"
            TorrentPhase.METADATA -> "Finding torrent metadata"
            TorrentPhase.CHECKING -> "Checking downloaded pieces"
            TorrentPhase.DOWNLOADING -> "Downloading"
            TorrentPhase.PAUSED -> "Paused"
            TorrentPhase.WAITING_NETWORK -> "Waiting for an allowed network"
            TorrentPhase.SAVING -> "Saving to Downloads"
            TorrentPhase.COMPLETED -> "Saved in Downloads"
            TorrentPhase.ERROR -> "Transfer failed"
        }
        LinearProgressIndicator(progress = { transfer.progress }, modifier = Modifier.fillMaxWidth())
        val progress = if (transfer.totalBytes >= 0) "${(transfer.progress * 100).toInt()}%" else "—"
        val total = if (transfer.totalBytes >= 0) Format.bytes(transfer.totalBytes) else "—"
        Text("$phase · $progress · ${Format.bytes(transfer.downloadedBytes)} / $total · Download ${Format.speed(transfer.downloadBytesPerSecond)} · Upload ${Format.speed(transfer.uploadBytesPerSecond)}",
            style = MonoTextStyle, color = cs.onSurfaceVariant)
        transfer.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.error) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
            if (transfer.phase != TorrentPhase.COMPLETED && transfer.phase != TorrentPhase.SAVING) {
                val resume = transfer.phase == TorrentPhase.PAUSED || transfer.phase == TorrentPhase.ERROR
                OutlinedButton(onClick = if (resume) onResume else onPause) { Text(if (resume) "Resume" else "Pause") }
            }
            TextButton(onClick = onRemove, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) { Text("Remove") }
        }
    }
}
