package com.shslabs.shstube.feature.tools

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.designsystem.PillButton
import com.shslabs.shstube.core.designsystem.QtIconButton
import com.shslabs.shstube.core.designsystem.QtTopBar
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.designsystem.pressable
import com.shslabs.shstube.core.download.DownloadManager
import com.shslabs.shstube.core.model.DeletedDownload
import com.shslabs.shstube.core.model.DownloadRequest
import com.shslabs.shstube.core.model.FormatKind
import com.shslabs.shstube.core.model.ItemKind
import com.shslabs.shstube.core.ui.ConfirmDialog
import com.shslabs.shstube.core.ui.EmptyBox
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.downloadsheet.DownloadSheetController
import com.shslabs.shstube.core.model.DownloadStatus
import org.koin.compose.koinInject
import java.io.File
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DeletedHistoryViewModel(
    private val library: LibraryRepository,
    private val media: MediaRepository,
    private val downloads: DownloadManager,
    private val musicDownloads: com.shslabs.shstube.core.download.MusicDownloadCoordinator,
) : ViewModel() {
    val error = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Everything downloaded that is no longer on the device, minus what has been downloaded again since. */
    val items = combine(library.deletedHistory, library.downloads) { deleted, downloads ->
        val back = downloads.filter { it.status != DownloadStatus.COMPLETED || File(it.filePath).exists() }
            .mapNotNullTo(HashSet()) { d -> d.pageUrl?.let { it to d.quality } }
        deleted.filter { it.pageUrl == null || (it.pageUrl to it.quality) !in back }
    }.flowOn(Dispatchers.IO).catch { failure ->
        if (failure is kotlinx.coroutines.CancellationException) throw failure
        error.value = "Deleted-download history could not be read. Reopen this screen to try again."
        emit(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        // Files deleted outside QuickTube (another app, a file manager) count as deleted downloads too.
        viewModelScope.launch {
            try { library.archiveMissing() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { error.value = "Missing downloads could not be checked. Reopen this screen to try again." }
        }
    }

    /** A download with no page to go back to: queue its saved file link again. */
    fun downloadLink(d: DeletedDownload, done: (Boolean) -> Unit) = viewModelScope.launch {
        val ext = d.url.substringBefore('?').substringAfterLast('.', "").takeIf { it.length in 2..4 }
            ?: if (d.mimeType.startsWith("audio")) "m4a" else "mp4"
        val ok = try {
            downloads.enqueue(
                DownloadRequest(
                    title = d.title, url = d.url, ext = ext, mimeType = d.mimeType, thumbnail = d.thumbnail, quality = d.quality,
                    durationSec = d.durationSec,
                ),
            )
            library.removeDeletedHistory(listOf(d.id))
            true
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        done(ok)
    }

    fun downloadOne(d: DeletedDownload, legacy: () -> Unit, done: (Boolean) -> Unit) = viewModelScope.launch {
        try {
            if (musicDownloads.enqueueDeleted(d.id)) { library.removeDeletedHistory(listOf(d.id)); done(true) }
            else legacy()
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { done(false) }
    }

    fun clear(ids: List<Long>) = viewModelScope.launch {
        error.value = null
        try { library.removeDeletedHistory(ids) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { error.value = "Deleted-download history could not be cleared. Try again." }
    }

    /** Re-queues the files; YouTube & co. get fresh links in the same quality, other sites reuse the saved link. */
    fun downloadAgain(list: List<DeletedDownload>, done: (Int) -> Unit) = viewModelScope.launch {
        error.value = null
        var ok = 0
        list.forEach { d ->
            if (!d.hasDownloadableSource()) return@forEach
            val queued = try {
                val providerHandled = musicDownloads.enqueueDeleted(d.id)
                val page = d.pageUrl
                if (providerHandled) Unit
                else if (page != null && media.linkKind(page) == ItemKind.VIDEO) {
                    val details = media.details(page, forceRefresh = true)
                    val height = d.quality?.removeSuffix("p")?.toIntOrNull()
                    val wantAudio = d.mimeType.startsWith("audio")
                    val option = details.options.firstOrNull { height != null && it.height == height }
                        ?: details.options.firstOrNull { (it.kind == FormatKind.AUDIO) == wantAudio }
                        ?: details.options.first()
                    downloads.enqueue(
                        DownloadRequest(
                            title = d.title, url = option.url, audioUrl = option.audioUrl, ext = option.ext, mimeType = option.mimeType,
                            pageUrl = page, thumbnail = d.thumbnail, quality = d.quality, sizeBytes = option.sizeBytes,
                            audioSizeBytes = option.audioSizeBytes, durationSec = d.durationSec, protocol = option.protocol,
                        ),
                    )
                } else {
                    val ext = d.url.substringBefore('?').substringAfterLast('.', "").takeIf { it.length in 2..4 }
                        ?: if (d.mimeType.startsWith("audio")) "m4a" else "mp4"
                    downloads.enqueue(
                        DownloadRequest(
                            title = d.title, url = d.url, ext = ext, mimeType = d.mimeType, pageUrl = page, thumbnail = d.thumbnail,
                            quality = d.quality, durationSec = d.durationSec,
                        ),
                    )
                }
                library.removeDeletedHistory(listOf(d.id))
                true
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { false }
            if (queued) ok++
        }
        if (ok < list.size) error.value = "${list.size - ok} downloads were not queued. Current recording rights, source access, or device storage may prevent them."
        done(ok)
    }
}

private fun DeletedDownload.hasDownloadableSource(): Boolean = pageUrl != null || url.startsWith("http", ignoreCase = true)

private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

@Composable
fun DeletedHistoryScreen(onBack: () -> Unit) {
    val vm = koinViewModel<DeletedHistoryViewModel>()
    val items by vm.items.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val sheet = koinInject<DownloadSheetController>()
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var confirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // The files are gone, so are their thumbnails: drop any cached copy and show them only from the web while online.
    LaunchedEffect(items) {
        val cache = SingletonImageLoader.get(context).diskCache ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { items.forEach { d -> d.thumbnail?.takeIf { it.startsWith("http") }?.let { cache.remove(it) } } }
    }
    fun downloadAgain(d: DeletedDownload) {
        val page = d.pageUrl
        // Back to the page it came from, for a fresh link in any quality; the saved link only when there's no page.
        vm.downloadOne(d, legacy = {
            if (page != null) sheet.open(page)
            else vm.downloadLink(d) { ok -> Toast.makeText(context, if (ok) "Added to downloads" else "Couldn't download", Toast.LENGTH_SHORT).show() }
        }, done = { ok -> Toast.makeText(context, if (ok) "Added to downloads" else "Download could not be queued. Check current recording rights, source access, or device storage.", Toast.LENGTH_SHORT).show() })
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            QtTopBar(
                if (selected.isEmpty()) "Deleted downloads" else "${selected.size} selected", onBack,
                subtitle = if (selected.isEmpty() && items.isNotEmpty()) "${items.size} file${if (items.size == 1) "" else "s"} no longer on this phone" else null,
            ) {
                if (items.isNotEmpty()) {
                    if (selected.isNotEmpty()) QtIconButton(QtIcons.SelectAll, "Select all", {
                        val eligibleIds = items.filter { it.hasDownloadableSource() }.map { it.id }
                        selected = if (eligibleIds.all { it in selected } && selected.size == eligibleIds.size) emptySet() else eligibleIds.toSet()
                    })
                    QtIconButton(QtIcons.DeleteSweep, "Clear history", { confirm = true })
                }
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacing.lg))
            }
            if (items.isEmpty() && error == null) EmptyBox("No deleted downloads", "Downloads that are deleted from this phone show up here so you can get them back", icon = QtIcons.History)
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
                items.groupBy { dayFormat.format(Date(it.deletedAt)) }.forEach { (day, list) ->
                    item(key = "h$day") {
                        Text(day, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp))
                    }
                    items(list, key = { it.id }) { d ->
                        val on = d.id in selected
                        val downloadable = d.hasDownloadableSource()
                        Row(
                            Modifier.animateItem().fillMaxWidth().pressable(
                                enabled = downloadable, scaleDown = 0.985f,
                                onClick = { selected = if (on) selected - d.id else selected + d.id },
                            )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(24.dp).clip(CircleShape)
                                    .border(2.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background),
                                contentAlignment = Alignment.Center,
                            ) { if (on) Icon(QtIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp)) }
                            Box(
                                Modifier.padding(start = 14.dp).width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(if (d.mimeType.startsWith("audio")) QtIcons.MusicNote else QtIcons.PlayCircle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (d.thumbnail?.startsWith("http") == true) AsyncImage(
                                    ImageRequest.Builder(context).data(d.thumbnail).diskCachePolicy(CachePolicy.DISABLED).build(),
                                    null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(d.title + (d.quality?.let { " ($it)" } ?: ""), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    listOfNotNull(Format.duration(d.durationSec), Format.bytes(d.sizeBytes), Urls.host(d.pageUrl ?: d.url))
                                        .filter { it.isNotBlank() && it != "--" }.joinToString("  ·  "),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                                )
                                // Files found on the phone (not downloaded here) have no web address to fetch again.
                                if (downloadable) Row(
                                    Modifier.padding(top = 8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f))
                                        .pressable(scaleDown = 0.94f, onClick = { downloadAgain(d) }).padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(QtIcons.Download, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Text("Download again", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(start = 6.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            selected.isNotEmpty(), modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it }, exit = slideOutVertically { it },
        ) {
            PillButton(
                "Download again" + if (selected.isNotEmpty()) " (${selected.size})" else "",
                onClick = {
                    val list = items.filter { it.id in selected }
                    vm.downloadAgain(list) { n -> Toast.makeText(context, "$n added to downloads", Toast.LENGTH_SHORT).show() }
                    selected = emptySet()
                },
                enabled = selected.isNotEmpty(), icon = QtIcons.Download,
                modifier = Modifier.navigationBarsPadding().padding(20.dp).fillMaxWidth(),
            )
        }
    }
    if (confirm) ConfirmDialog(
        "Clear history?", if (selected.isEmpty()) "All deleted-download records will be removed." else "${selected.size} records will be removed.",
        "Clear", onConfirm = { vm.clear(if (selected.isEmpty()) items.map { it.id } else selected.toList()); selected = emptySet() },
        onDismiss = { confirm = false },
    )
}
