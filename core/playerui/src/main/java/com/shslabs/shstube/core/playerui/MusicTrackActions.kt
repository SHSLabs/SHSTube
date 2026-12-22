package com.shslabs.shstube.core.playerui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.data.music.MusicLibraryRepository
import com.shslabs.shstube.core.data.music.MusicRepository
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.download.MusicDownloadCoordinator
import com.shslabs.shstube.core.download.reason
import com.shslabs.shstube.core.media.MusicPlayback
import com.shslabs.shstube.core.media.PlayerController
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Shared Android action surface composed into catalog features by the app, never a feature dependency. */
@Composable
fun MusicTrackActions(track: MusicTrack, onPlaying: () -> Unit = {}) {
    val repository = koinInject<MusicRepository>()
    val library = koinInject<MusicLibraryRepository>()
    val downloads = koinInject<MusicDownloadCoordinator>()
    val controller = koinInject<PlayerController>()
    val localFiles = koinInject<com.shslabs.shstube.core.data.music.MusicLocalFiles>()
    val scope = rememberCoroutineScope()
    val space = MaterialTheme.spacing
    var message by remember(track.key) { mutableStateOf<String?>(null) }
    var busy by remember(track.key) { mutableStateOf(false) }
    var save by remember(track.key) { mutableStateOf(false) }
    var availability by remember(track.key) { mutableStateOf<MusicDownloadAvailability?>(null) }
    val favorite by remember(library, track.key) {
        library.isFavorite(track.key).catch { message = "Saved favorite state could not be read"; emit(false) }
    }.collectAsStateWithLifecycle(false)
    val tasks by remember(track.key) { downloads.tasks(track.key).catch { message = "Download progress could not be read"; emit(emptyList()) } }.collectAsStateWithLifecycle(emptyList())
    var checkingRights by remember(track.key) { mutableStateOf(false) }
    fun action(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { message = error.message ?: "This music action could not be completed" }
            finally { busy = false }
        }
    }
    fun play(mode: Int) = action {
        val current = when (localFiles.lookup(track.key)) {
            is com.shslabs.shstube.core.data.music.MusicLocalFile.Available -> track
            com.shslabs.shstube.core.data.music.MusicLocalFile.Missing -> throw java.io.IOException("The downloaded file is missing; manage it in Downloads before streaming")
            com.shslabs.shstube.core.data.music.MusicLocalFile.None -> MusicPlayback.prepare(repository, track.key)
        }
        val item = MusicPlayback.item(current)
        when (mode) {
            0 -> { controller.play(listOf(item), audioOnly = true); onPlaying() }
            1 -> { controller.addToQueue(listOf(item), next = true); message = "Added to play next" }
            else -> { controller.addToQueue(listOf(item)); message = "Added to queue" }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.xs)) {
        val unavailable = com.shslabs.shstube.core.data.music.musicPlaybackUnavailable(track)
        // Vertical actions remain reachable at large font sizes and in narrow search cards.
        TextButton(onClick = { play(0) }, enabled = !busy && unavailable == null, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Play now") }
        TextButton(onClick = { play(1) }, enabled = !busy && unavailable == null, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Play next") }
        TextButton(onClick = { play(2) }, enabled = !busy && unavailable == null, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Add to queue") }
        TextButton(onClick = { action { library.toggleFavorite(track) } }, enabled = !busy, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text(if (favorite) "Remove from favorites" else "Add to favorites") }
        TextButton(onClick = { save = true }, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Save to playlist") }
        if (track.key.source == MusicSource.YOUTUBE) {
            val sheet = koinInject<com.shslabs.shstube.core.downloadsheet.DownloadSheetController>()
            TextButton({ sheet.openSong(track) }, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Download options") }
        } else {
        val allowed = availability is MusicDownloadAvailability.Allowed && !checkingRights
        TextButton(onClick = { action {
            availability = null
            checkingRights = true
            try { availability = repository.downloadAvailability(track.key) } finally { checkingRights = false }
        } }, enabled = !busy, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text(if (availability == null) "Check download rights" else "Refresh download rights") }
        TextButton(onClick = { action { downloads.enqueue(track); message = "Download added. Progress is also in Downloads." } }, enabled = !busy && allowed,
            shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = space.xxxxxl)) { Text("Download permitted file") }
        Text(availability?.reason() ?: if (checkingRights) "Checking recording download rights" else "Download permission has not been checked", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (unavailable != null) Text(unavailable, style = MaterialTheme.typography.bodySmall)
        tasks.forEach { task ->
            Text("${task.status.name.lowercase().replace('_', ' ')} · ${(task.progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            if (task.status.isActive) LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Download progress for ${track.title}" })
            task.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (busy) CircularProgressIndicator(Modifier.size(space.xxl).semantics { contentDescription = "Completing music action" })
    }
    if (save) SaveMusicToPlaylistSheet(track) { save = false }
}
