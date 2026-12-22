package com.shslabs.shstube.core.media

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.text.CueGroup
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.shslabs.shstube.core.data.PlaybackHistoryRepository
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.model.AppSettings
import java.util.concurrent.ConcurrentHashMap
import com.shslabs.shstube.core.data.music.MusicLibraryRepository
import com.shslabs.shstube.core.data.music.MusicListeningCounter
import com.shslabs.shstube.core.data.music.MusicRepository
import com.shslabs.shstube.core.model.MusicTrack
import com.shslabs.shstube.core.model.MusicQueueEntry
import com.shslabs.shstube.core.model.MusicQueueSnapshot

/** Something the shared player can play: a downloaded file or an online stream. */
data class PlayItem(
    val id: String,
    val uri: String,
    val title: String,
    val artist: String = "",
    val artwork: String? = null,
    val isVideo: Boolean = true,
    /** Separate audio stream to merge (video-only online streams). */
    val audioUri: String? = null,
    val startPositionMs: Long = 0,
    /** Key in the playback history (file path, page URL); defaults to [id]. */
    val historyKey: String? = null,
    /** Captions to show from the start (WebVTT, or SRT for a ".srt" address). */
    val subtitleUri: String? = null,
    /** Browser request context, scoped to this item's HTTP source rather than global player defaults. */
    val httpHeaders: Map<String, String> = emptyMap(),
    val musicTrack: MusicTrack? = null,
    val occurrenceId: String = java.util.UUID.randomUUID().toString(),
    val sourcePage: String? = null,
) {
    val resumeKey: String get() = historyKey ?: id
}

data class PlaybackState(
    val starting: Boolean = false,
    val current: PlayItem? = null,
    val queue: List<PlayItem> = emptyList(),
    val index: Int = 0,
    val isPlaying: Boolean = false,
    /** Playback is requested, including while buffering or temporarily interrupted by audio focus. */
    val playWhenReady: Boolean = false,
    val isBuffering: Boolean = false,
    /** Played to the end and stopped there (not repeating). */
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val speed: Float = 1f,
    val audioOnly: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val error: String? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    /** The error is the phone not handling this file's format (container or codec), not a temporary failure. */
    val unsupported: Boolean = false,
    /** The file has video but this phone can't decode it (e.g. MPEG-2 on some phones): only the sound would play. */
    val videoUnsupported: Boolean = false,
    /** The error came from the video decoder (e.g. 10-bit HEVC the phone's decoder claims but can't play). */
    val videoDecodeFailed: Boolean = false,
    /** MIME type of the video that couldn't be decoded ([videoUnsupported] or [videoDecodeFailed]), e.g. video/hevc. */
    val videoMimeType: String? = null,
)

/** App-side handle to [PlaybackService]; UI observes [state] and renders [player]. */
@OptIn(UnstableApi::class)
class PlayerController(
    private val context: Context,
    private val history: PlaybackHistoryRepository? = null,
    settingsRepo: SettingsRepository? = null,
    private val musicLibrary: MusicLibraryRepository? = null,
    private val musicRepository: MusicRepository? = null,
    private val musicHistory: com.shslabs.shstube.core.data.music.MusicHistoryBoundary? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + kotlinx.coroutines.CoroutineExceptionHandler { _, failure ->
        android.util.Log.e("PlayerController", "Playback observer failed: ${failure.javaClass.name}")
    })
    /** Settings → Player, kept current for synchronous reads. */
    @Volatile var prefs = AppSettings()
        private set
    /** Last saved position per history key, so [play] can resume without waiting for the database. */
    private val positions = ConcurrentHashMap<String, Long>()

    init {
        musicHistory?.let { boundary -> scope.launch {
            boundary.resets.collect {
                listeningItem = null
                listening = MusicListeningCounter()
            }
        } }
        settingsRepo?.let { repo -> scope.launch { repo.settings.collect { prefs = it; updatePauseAtEnd() } } }
        // Follows the database, so clearing the history (Settings → Player) also stops resuming.
        history?.let { h ->
            scope.launch { h.entries.collect { list -> positions.keys.retainAll(list.mapTo(HashSet()) { it.key }); list.forEach { positions[it.key] = it.positionMs } } }
        }
    }
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()
    private val _player = MutableStateFlow<Player?>(null)
    val player: StateFlow<Player?> = _player.asStateFlow()
    private var queue: List<PlayItem> = emptyList()
    private var followsAutoplayPreference = false
    private var pauseAtEndOfItems = false
    private var connecting = false
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private val _cues = MutableStateFlow("")
    /** Subtitle text on screen right now (side-loaded or embedded captions), empty when none. */
    val cues: StateFlow<String> = _cues.asStateFlow()

    /** Called by the library so it can remember playback positions. */
    var onPositionSave: ((id: String, positionMs: Long) -> Unit)? = null

    private var connectionGeneration = 0L
    private val main = Handler(Looper.getMainLooper())
    private fun connectionFailed() {
        connecting = false
        pending.clear()
        restoreStarted = false
        _state.update { it.copy(error = "Could not connect to playback service", starting = false, isBuffering = false) }
    }

    private fun dispatch(controller: MediaController, action: (MediaController) -> Unit) {
        try { action(controller) } catch (failure: RuntimeException) {
            android.util.Log.e("PlayerController", "Playback request failed", failure)
            _state.update { it.copy(error = "The player request could not be completed", starting = false, isBuffering = false) }
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        if (Looper.myLooper() != main.looper) {
            main.post { withController(block) }
            return
        }
        val c = _player.value as? MediaController
        if (c != null) {
            dispatch(c, block)
            return
        }
        pending += block
        if (connecting) return
        connecting = true
        val generation = ++connectionGeneration
        val future = try {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            MediaController.Builder(context, token).setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (_player.value !== controller) return
                    flushListening()
                    listeningItem = null
                    listening.discontinuity()
                    controller.removeListener(listener)
                    _player.value = null
                    ticker?.cancel()
                    ticker = null
                    connecting = false
                    connectionGeneration++
                    pending.clear()
                    restoreJob?.cancel()
                    restoreStarted = false
                    _state.update { it.copy(isPlaying = false, playWhenReady = false, isBuffering = false) }
                    controller.release()
                }
            }).buildAsync()
        } catch (failure: RuntimeException) {
            android.util.Log.e("PlayerController", "Playback service unavailable", failure)
            connectionFailed()
            return
        }
        future.addListener({
            if (generation != connectionGeneration) {
                runCatching { future.get() }.getOrNull()?.release()
                return@addListener
            }
            connecting = false
            val controller = runCatching { future.get() }.onFailure {
                android.util.Log.e("PlayerController", "MediaSession connection failed", it)
            }.getOrNull()
            if (controller == null || !controller.isConnected) {
                controller?.release()
                connectionFailed()
                return@addListener
            }
            controller.addListener(listener)
            _player.value = controller
            // A recreated service has no timeline, but this process may still own the logical queue.
            // Rebind it paused before applying new user commands; never restart background audio implicitly.
            if (controller.mediaItemCount == 0 && queue.isNotEmpty()) dispatch(controller) {
                val saved = _state.value
                val index = queue.indexOfFirst { it.occurrenceId == saved.current?.occurrenceId }.coerceAtLeast(0)
                controller.setMediaItems(queue.map { it.toMediaItem() }, index, saved.positionMs.coerceAtLeast(0))
                controller.repeatMode = saved.repeatMode
                controller.shuffleModeEnabled = saved.shuffle
                controller.playbackParameters = PlaybackParameters(saved.speed.takeIf { it.isFinite() }?.coerceIn(0.25f, 3f) ?: 1f)
                setAudioOnlyInternal(controller, saved.audioOnly)
                controller.pause()
                sync(controller)
            }
            pending.toList().also { pending.clear() }.forEach { action -> dispatch(controller, action) }
            startTicker()
        }, java.util.concurrent.Executor { main.post(it) })
    }

    fun connect() {
        withController { }
        restoreMusicQueue()
    }

    private var restoreStarted = false
    private val queueEpoch = com.shslabs.shstube.core.data.music.MusicQueueEpoch()
    private val queueWriter by lazy {
        com.shslabs.shstube.core.data.music.MusicQueueWriter(scope,
            save = { musicLibrary?.saveQueue(it) },
            onError = { _state.update { it.copy(error = "The music queue could not be saved") } })
    }
    private var listeningItem: PlayItem? = null
    private var listening = MusicListeningCounter()
    private var listeningToken = ""
    private var listeningStarted = 0L
    private var historyEnabled = prefs.playHistory

    private var restoreJob: kotlinx.coroutines.Job? = null
    private fun restoreMusicQueue() {
        if (restoreStarted || queueEpoch.revision != 0L || musicLibrary == null || musicRepository == null) return
        restoreStarted = true
        val revision = queueEpoch.beginRestore()
        restoreJob = scope.launch {
            try {
                val saved = musicLibrary.queue() ?: return@launch
                if (saved.entries.isEmpty()) return@launch
                val restored = saved.entries.mapNotNull { entry ->
                    val key = entry.trackKey
                    if (key == null) {
                        val uri = entry.legacyUri?.takeIf { com.shslabs.shstube.core.data.music.safeLegacyMusicQueueUri(it) }
                            ?: return@mapNotNull null
                        PlayItem(id = uri, uri = uri, title = entry.title.orEmpty(), isVideo = false, occurrenceId = entry.occurrenceId)
                    } else try {
                        musicRepository.savedTrack(key)?.takeIf { it.key == key }?.let { MusicPlayback.item(it, entry.occurrenceId) }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                }
                if (!queueEpoch.isCurrent(revision) || queue.isNotEmpty() || restored.isEmpty()) return@launch
                withController { c ->
                    if (!queueEpoch.isCurrent(revision) || queue.isNotEmpty() || c.mediaItemCount > 0) return@withController
                    queue = restored
                    val matched = restored.indexOfFirst { it.occurrenceId == saved.currentOccurrenceId }
                    val index = matched.coerceAtLeast(0)
                    c.setMediaItems(restored.map { it.toMediaItem() }, index, if (matched >= 0) saved.positionMs.coerceAtLeast(0) else 0)
                    c.repeatMode = saved.repeatMode.coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)
                    c.shuffleModeEnabled = saved.shuffle
                    c.playbackParameters = PlaybackParameters(saved.speed.coerceIn(0.25f, 3f))
                    setAudioOnlyInternal(c, true)
                    c.pause()
                    queueEpoch.finishRestore(revision)
                    sync(c)
                    persistMusicQueue()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (queueEpoch.isCurrent(revision)) _state.update { it.copy(error = "The saved music queue could not be restored") }
            }
            finally { queueEpoch.finishRestore(revision) }
        }
    }

    private fun persistMusicQueue() {
        if (musicLibrary == null) return
        if (queueEpoch.suppressPersistence || queue.isEmpty() && queueEpoch.revision == 0L) return
        val st = state.value
        // Mixed music queues retain safe local/logical entries, never browser sessions or signed URLs.
        val entries = if (queue.any { it.musicTrack != null }) queue.mapNotNull {
            if (it.musicTrack != null) MusicQueueEntry(it.occurrenceId, trackKey = it.musicTrack.key)
            else if (!it.isVideo && com.shslabs.shstube.core.data.music.safeLegacyMusicQueueUri(it.uri))
                MusicQueueEntry(it.occurrenceId, legacyUri = it.uri, title = it.title)
            else null
        } else emptyList()
        val current = st.current?.occurrenceId
        val matched = entries.indexOfFirst { it.occurrenceId == current }
        val index = if (entries.isEmpty()) -1 else matched.coerceAtLeast(0)
        val snapshot = MusicQueueSnapshot(entries = entries, currentOccurrenceId = entries.getOrNull(index)?.occurrenceId,
            currentIndex = index, positionMs = if (matched < 0) 0 else st.positionMs.coerceAtLeast(0),
            shuffle = st.shuffle, repeatMode = st.repeatMode, speed = st.speed, updatedAt = System.currentTimeMillis())
        queueWriter.offer(snapshot)
    }

    private fun flushListening(completed: Boolean = false) {
        if (completed) listening.complete()
        val item = listeningItem?.musicTrack ?: return
        val library = musicLibrary ?: return
        if (!prefs.playHistory || listening.listenedMs < 5_000) return
        val token = listeningToken
        val started = listeningStarted
        val total = listening.listenedMs
        val finished = listening.completed
        scope.launch {
            try { library.recordListening(item, token, started, maxOf(started, System.currentTimeMillis()), total, finished) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { _state.update { it.copy(error = "Listening history could not be saved") } }
        }
    }

    private fun sampleListening(p: Player) {
        val item = queue.getOrNull(p.currentMediaItemIndex)
        if (historyEnabled != prefs.playHistory) {
            listeningItem = null
            historyEnabled = prefs.playHistory
        }
        if (item?.occurrenceId != listeningItem?.occurrenceId) {
            flushListening()
            listeningItem = item
            listening = MusicListeningCounter()
            listeningToken = java.util.UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            listeningStarted = musicHistory?.sessionStartedAt(now) ?: now
        }
        listening.sample(p.currentPosition.coerceAtLeast(0), android.os.SystemClock.elapsedRealtime(),
            p.isPlaying && prefs.playHistory, p.playbackParameters.speed)
    }

    fun play(
        items: List<PlayItem>,
        startIndex: Int = 0,
        audioOnly: Boolean = false,
        followAutoplayPreference: Boolean = false,
    ) {
        if (startIndex !in items.indices) return
        _state.update { it.copy(starting = true, error = null) }
        withController { c -> startQueue(c, items, startIndex, audioOnly, followAutoplayPreference) }
    }

    private fun startQueue(c: MediaController, items: List<PlayItem>, startIndex: Int, audioOnly: Boolean, followAutoplayPreference: Boolean) {
        saveCurrentPosition()
        flushListening()
        listeningItem = null
        queueEpoch.changed()
        queue = uniqueOccurrences(items)
        followsAutoplayPreference = followAutoplayPreference
        pauseAtEndOfItems = false
        val first = items.getOrNull(startIndex)
        // Each player sets its own modes after this (the gallery's "repeat the video"): never carry them into the next one.
        c.repeatMode = Player.REPEAT_MODE_OFF
        c.shuffleModeEnabled = false
        if (_sleep.value == SLEEP_STOPPED) _sleep.value = SLEEP_OFF
        updatePauseAtEnd()
        val start = first?.let(::startPosition) ?: 0
        if (start > 0) resumeAtKeyframe(startSeek = true)
        // The preloader ranks items by queue position and preloads each where it will start.
        PlaybackService.preloader?.run {
            newQueue(queue.withIndex().associate { (i, item) -> item.occurrenceId to i })
            startOf = { id -> queue.firstOrNull { it.occurrenceId == id }?.let(::startPosition) ?: 0 }
        }
        c.setMediaItems(queue.map { it.toMediaItem() }, startIndex, start)
        c.playbackParameters = PlaybackParameters(prefs.playbackSpeed.takeIf { it.isFinite() }?.coerceIn(0.25f, 3f) ?: 1f)
        first?.let { markOpened(it) }
        setAudioOnlyInternal(c, audioOnly || items.getOrNull(startIndex)?.isVideo == false)
        c.prepare()
        c.play()
        sync(c)
        _state.update { it.copy(starting = false, error = if (c.mediaItemCount == 0) "The playback queue was rejected" else it.error) }
        persistMusicQueue()
    }

    private fun uniqueOccurrences(items: List<PlayItem>, existing: List<PlayItem> = emptyList()): List<PlayItem> {
        val seen = existing.mapTo(HashSet()) { it.occurrenceId }
        return items.map { item ->
            if (item.occurrenceId.isNotBlank() && seen.add(item.occurrenceId)) item
            else item.copy(occurrenceId = java.util.UUID.randomUUID().toString()).also { seen.add(it.occurrenceId) }
        }
    }

    /** Changes quality/captions without replacing the queue or its autoplay policy. */
    fun replaceCurrent(item: PlayItem, audioOnly: Boolean = state.value.audioOnly) = withController { c ->
        val index = c.currentMediaItemIndex
        if (index !in queue.indices || queue[index].id != item.id) return@withController
        val replacement = item.copy(occurrenceId = queue[index].occurrenceId)
        queue = queue.toMutableList().apply { set(index, replacement) }
        // Inserting then removing forces a source reload even if only caption configuration changed.
        c.addMediaItem(index + 1, replacement.toMediaItem())
        c.seekTo(index + 1, item.startPositionMs)
        c.removeMediaItem(index)
        setAudioOnlyInternal(c, audioOnly)
        recover(c)
        sync(c)
    }

    /**
     * Adds [items] to the playing queue: at the end, or right after the current one ([next]). Nothing playing yet:
     * they become the queue (paused at the first).
     */
    fun addToQueue(items: List<PlayItem>, next: Boolean = false) = withController { c ->
        if (items.isEmpty()) return@withController
        queueEpoch.changed()
        val additions = uniqueOccurrences(items, queue)
        if (queue.isEmpty() || c.mediaItemCount == 0) {
            queue = additions
            followsAutoplayPreference = false
            pauseAtEndOfItems = false
            updatePauseAtEnd()
            c.setMediaItems(additions.map { it.toMediaItem() }, 0, 0)
            c.prepare()
        } else {
            val at = if (next) (c.currentMediaItemIndex + 1).coerceAtMost(queue.size) else queue.size
            queue = queue.subList(0, at) + additions + queue.subList(at, queue.size)
            c.addMediaItems(at, additions.map { it.toMediaItem() })
        }
        setAudioOnlyInternal(c, queue.getOrNull(c.currentMediaItemIndex)?.isVideo == false)
        sync(c)
        persistMusicQueue()
    }

    /** Takes the [index]th item out of the queue (the playing one too: the next one plays). */
    fun removeFromQueue(index: Int) = withController { c ->
        if (index !in queue.indices) return@withController
        queueEpoch.changed()
        queue = queue.filterIndexed { i, _ -> i != index }
        c.removeMediaItem(index)
        sync(c)
    }

    /** Moves the queue item at [from] to [to]. */
    fun moveInQueue(from: Int, to: Int) = withController { c ->
        if (from !in queue.indices || to !in queue.indices || from == to) return@withController
        queueEpoch.changed()
        queue = queue.toMutableList().apply { add(to, removeAt(from)) }
        c.moveMediaItem(from, to)
        sync(c)
    }

    /** Empties the queue and stops (an empty queue to fill with [addToQueue]). */
    fun clearQueue() {
        queueEpoch.changed()
        saveCurrentPosition()
        flushListening()
        listeningItem = null
        queue = emptyList()
        _cues.value = ""
        _state.value = PlaybackState()
        // Save immediately, even if the controller connection/restore is still pending.
        persistMusicQueue()
        withController { c ->
            queue = emptyList()
            c.stop()
            c.clearMediaItems()
            _state.value = PlaybackState()
            persistMusicQueue()
        }
    }

    fun togglePlay() = withController {
        if (it.playWhenReady && it.playbackState != Player.STATE_ENDED) it.pause() else {
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            if (it.playbackState == Player.STATE_ENDED) it.seekTo(0)
            it.play()
        }
    }
    fun pause() = withController { it.pause() }
    fun resume() = withController { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() }
    fun seekTo(ms: Long) = withController { c ->
        val target = ms.coerceIn(0, c.duration.takeIf { it >= 0 } ?: Long.MAX_VALUE)
        c.seekTo(target)
        _state.update { it.copy(positionMs = target) }
    }
    fun seekBy(deltaMs: Long) = withController { c ->
        val position = c.currentPosition.coerceAtLeast(0)
        seekTo(position + deltaMs.coerceIn(-position, Long.MAX_VALUE - position))
    }
    fun next() = withController { next(it) }

    /** Shared by the in-app Next button and the session's native notification/lock-screen action. */
    internal fun next(player: Player) {
        if (!player.hasNextMediaItem()) return
        switchTo(player, player.nextMediaItemIndex)
        recover(player)
        player.play()
    }

    fun previous() = withController { previous(it) }

    /** Native Previous-item controls skip back; the in-app Previous button can also restart the current item. */
    internal fun previous(player: Player, restartCurrent: Boolean = true) {
        if ((restartCurrent && player.currentPosition > 3000) || !player.hasPreviousMediaItem()) player.seekTo(0)
        else switchTo(player, player.previousMediaItemIndex)
        recover(player)
    }
    fun skipTo(index: Int) = withController { switchTo(it, index); recover(it); it.play() }

    /**
     * Goes straight to where [index] resumes, in one seek: going to its start and then on to the saved spot would
     * load it twice, and the preloader's buffered copy only matches the exact spot it was preloaded at.
     */
    private fun switchTo(c: Player, index: Int) {
        if (index !in 0 until c.mediaItemCount) return
        val item = queue.getOrNull(index)
        val at = item?.let { PlaybackService.preloader?.startFor(it.occurrenceId) ?: startPosition(it) } ?: 0
        if (at > 0) resumeAtKeyframe(startSeek = false)
        c.seekTo(index, at)
    }

    /**
     * Plays the current item again from where it was, choosing its tracks afresh: after [VideoDecoderPack] is installed,
     * video the phone couldn't decode now goes to the FFmpeg renderer.
     */
    fun reloadCurrent() = withController {
        val player = PlaybackService.exo ?: return@withController
        _state.update { it.copy(error = null, videoDecodeFailed = false) }
        // Session Stop dismisses the queue; a source reload must stop only the underlying player.
        player.stop()
        player.prepare()
        player.play()
    }

    /** After a file failed to play the player sits idle; moving to another item has to prepare it again. */
    private fun recover(c: Player) {
        if (c.playbackState == Player.STATE_IDLE) { _state.update { it.copy(error = null) }; c.prepare() }
    }
    fun setSpeed(speed: Float) = withController { it.playbackParameters = PlaybackParameters(speed) }
    fun setRepeat(mode: Int) = withController { it.repeatMode = mode }
    fun setShuffle(on: Boolean) = withController { it.shuffleModeEnabled = on; sync(it) }

    /** Starts playback at the first item in Media3's shuffled queue, preserving the queue's item indexes. */
    fun shufflePlay() = withController { c ->
        val first = c.currentTimeline.getFirstWindowIndex(true)
        if (first == C.INDEX_UNSET) return@withController
        c.shuffleModeEnabled = true
        switchTo(c, first)
        recover(c)
        c.play()
        sync(c)
    }
    fun setAudioOnly(on: Boolean) = withController { setAudioOnlyInternal(it, on) }
    /** Player volume (0 = muted), independent of the device volume. */
    fun setVolume(volume: Float) = withController { it.volume = volume }

    /** Live position for smooth progress bars (the controller extrapolates it between updates). */
    val currentPositionMs: Long get() = _player.value?.currentPosition?.coerceAtLeast(0) ?: 0

    /** Stop at the end of each item instead of moving on (gallery end modes). */
    fun setPauseAtEndOfItems(on: Boolean) {
        pauseAtEndOfItems = on
        updatePauseAtEnd()
    }

    private fun updatePauseAtEnd() {
        PlaybackService.exo?.pauseAtEndOfMediaItems = pauseAtEndOfItems ||
            (followsAutoplayPreference && !prefs.autoplayNext) || _sleep.value == SLEEP_END_OF_ITEM
    }

    /** For an [android.media.audiofx.Equalizer]; 0 when unknown. */
    val audioSessionId: Int get() = PlaybackService.exo?.audioSessionId ?: 0

    /** Adds a subtitle file (SRT, VTT, SSA…) to the current item and keeps the position. */
    fun addSubtitle(uri: Uri, mimeType: String) = setSubtitle(uri, mimeType)

    /**
     * Shows the captions at [uri] (WebVTT by default) on the current item, or none when null. The item is rebuilt
     * with them and continues where it was.
     */
    fun setSubtitle(uri: Uri?, mimeType: String = androidx.media3.common.MimeTypes.TEXT_VTT) {
        val exo = PlaybackService.exo ?: return
        val item = exo.currentMediaItem ?: return
        val configs = uri?.let {
            listOf(MediaItem.SubtitleConfiguration.Builder(it).setMimeType(mimeType).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())
        }.orEmpty()
        if (item.localConfiguration?.subtitleConfigurations.orEmpty().map { it.uri } == configs.map { it.uri }) return
        val index = exo.currentMediaItemIndex
        val position = exo.currentPosition
        // Not replaceMediaItem: for the same address it updates the item in place and ignores new caption tracks.
        exo.addMediaItem(index + 1, item.buildUpon().setSubtitleConfigurations(configs).build())
        exo.seekTo(index + 1, position)
        exo.removeMediaItem(index)
        _cues.value = ""
    }

    data class AudioTrack(val label: String, val group: Int, val track: Int, val selected: Boolean)

    fun audioTracks(): List<AudioTrack> {
        val p = _player.value ?: return emptyList()
        return p.currentTracks.groups.withIndex().filter { it.value.type == C.TRACK_TYPE_AUDIO }.flatMap { (g, group) ->
            (0 until group.length).map { t ->
                val f = group.getTrackFormat(t)
                val name = listOfNotNull(f.label, f.language?.let { java.util.Locale.forLanguageTag(it).displayLanguage })
                    .firstOrNull { it.isNotBlank() } ?: "Track ${g + 1}"
                val channels = if (f.channelCount > 0) " · ${f.channelCount}ch" else ""
                AudioTrack(name + channels, g, t, group.isTrackSelected(t))
            }
        }
    }

    fun selectAudioTrack(track: AudioTrack) = withController { c ->
        val group = c.currentTracks.groups.getOrNull(track.group) ?: return@withController
        c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track.track))
            .build()
    }

    fun stop() = withController { stop(it) }

    /** Direct service dispatch avoids calling back through MediaController for a native session Stop. */
    internal fun stop(player: Player) {
        saveCurrentPosition()
        flushListening()
        listeningItem = null
        queueEpoch.changed()
        queue = emptyList()
        player.stop()
        player.clearMediaItems()
        _cues.value = ""
        _state.value = PlaybackState()
        persistMusicQueue()
    }

    private fun setAudioOnlyInternal(c: MediaController, on: Boolean) {
        c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, on)
            .build()
        _state.update { it.copy(audioOnly = on) }
    }

    /** Capture before Media3 releases its timeline; reconnect/restore must not observe an empty released player. */
    internal fun serviceClosing(player: Player) {
        if (queue.isNotEmpty() && player.mediaItemCount > 0) {
            sampleListening(player)
            sync(player)
            saveCurrentPosition()
            flushListening()
            persistMusicQueue()
        }
        // Release events must not replace the saved queue with an empty released timeline.
        _player.value?.removeListener(listener)
        ticker?.cancel()
        ticker = null
        listeningItem = null
        listening.discontinuity()
    }

    private fun saveCurrentPosition() {
        val c = _player.value ?: return
        val cur = _state.value.current ?: return
        if (c.duration > 0) {
            val pos = if (c.currentPosition >= c.duration - 2000) 0 else c.currentPosition
            onPositionSave?.invoke(cur.id, pos)
            record(cur, pos, c.duration)
        }
    }

    /**
     * Resuming starts at the key frame before the saved spot, not exactly on it: an exact start has to decode
     * everything from that key frame first, and a long 1080p video's key frames can be 7 s apart (seconds of black).
     * Seek parameters only apply to seeks, so a start position from [play] is sought again ([startSeek]) as soon as
     * the file's length is known, before anything is decoded. Back to exact seeking (±10 s, the seek bar) once ready.
     */
    private fun resumeAtKeyframe(startSeek: Boolean) {
        val exo = PlaybackService.exo ?: return
        keyframeResume?.let { exo.removeListener(it) }
        exo.setSeekParameters(SeekParameters.PREVIOUS_SYNC)
        var sought = !startSeek
        keyframeResume = object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (!sought && exo.isCurrentMediaItemSeekable && exo.duration != C.TIME_UNSET) { sought = true; exo.seekTo(exo.currentPosition) }
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) done() }
            override fun onRenderedFirstFrame() = done()
            private fun done() {
                if (!sought || keyframeResume !== this) return
                exo.setSeekParameters(SeekParameters.DEFAULT)
                exo.removeListener(this)
                keyframeResume = null
            }
        }.also { exo.addListener(it) }
    }
    private var keyframeResume: Player.Listener? = null

    /** Where [item] starts: its own start position, else where it was left last time (Settings → Player → Resume). */
    private fun startPosition(item: PlayItem): Long = when {
        item.startPositionMs > 0 -> item.startPositionMs
        prefs.playHistory && prefs.resumePlayback -> positions[item.resumeKey]?.takeIf { it > RESUME_MIN_MS } ?: 0
        else -> 0
    }

    private fun record(item: PlayItem, positionMs: Long, durationMs: Long, opened: Boolean = false) {
        if (!prefs.playHistory) return
        positions[item.resumeKey] = positionMs
        val h = history ?: return
        // Online videos and songs keep their picture and channel for the watch history.
        val online = !item.resumeKey.startsWith("/")
        val now = System.currentTimeMillis()
        val requestedAt = musicHistory?.sessionStartedAt(now) ?: now
        scope.launch {
            try {
                val write: suspend () -> Unit = { h.save(item.resumeKey, item.title, positionMs, durationMs, opened, item.artwork.takeIf { online }, item.artist.takeIf { online }) }
                if (item.musicTrack != null && musicHistory != null) musicHistory.record(requestedAt, write) else write()
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { _state.update { it.copy(error = "Playback position could not be saved") } }
        }
    }

    private fun markOpened(item: PlayItem) = record(item, positions[item.resumeKey] ?: 0, 0, opened = true)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sampleListening(player)
            sync(player)
            persistMusicQueue()
        }
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            listening.discontinuity()
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            flushListening(reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
            listeningItem = null
            val prev = _state.value.current
            if (prev != null) onPositionSave?.invoke(prev.id, 0)
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) return
            // Played to the end: start over next time. Skipped away: remember where it was.
            if (prev != null && prev.occurrenceId != mediaItem?.mediaId) {
                val st = _state.value
                val finished = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || st.positionMs >= st.durationMs - 2000
                record(prev, if (finished) 0 else st.positionMs, st.durationMs)
            }
            val next = queue.firstOrNull { it.occurrenceId == mediaItem?.mediaId } ?: return
            markOpened(next)
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                val at = PlaybackService.preloader?.startFor(next.occurrenceId) ?: startPosition(next)
                // The service's player directly (same process): seeking through the session could land after it's ready.
                // Skips from here already start there ([switchTo]); this covers the rest (playing on, notification buttons).
                val exo = PlaybackService.exo
                val there = exo != null && kotlin.math.abs(exo.currentPosition - at) < 1_500
                if (at > 0 && !there) { resumeAtKeyframe(startSeek = false); exo?.seekTo(at) ?: _player.value?.seekTo(at) }
            }
        }
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) flushListening(completed = true)
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) { saveCurrentPosition(); flushListening() }
        }
        override fun onCues(cueGroup: CueGroup) {
            _cues.value = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n")
        }
        override fun onPlayerError(error: PlaybackException) {
            // The controller only gets a copy of the error; the service's player (same process) knows which renderer failed.
            val videoFormat = (PlaybackService.exo?.playerError)
                ?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }?.rendererFormat
                ?.takeIf { MimeTypes.isVideo(it.sampleMimeType) }
            // Reading a file too big for the player's memory (an index of tens of millions of samples) ends in an
            // "io unspecified" error that says nothing; say what to do instead.
            val outOfMemory = generateSequence<Throwable>(PlaybackService.exo?.playerError ?: error) { it.cause }.take(10)
                .any { it is OutOfMemoryError }
            _state.update {
                it.copy(
                    error = if (outOfMemory) "this video is too long for SHS Tube's player. Use Open with in its ⋮ menu to play it in another app"
                    else error.errorCodeName.removePrefix("ERROR_CODE_").replace('_', ' ').lowercase(),
                    unsupported = error.errorCode in UNSUPPORTED,
                    videoDecodeFailed = videoFormat != null,
                    videoMimeType = videoFormat?.sampleMimeType ?: it.videoMimeType,
                )
            }
        }
    }

    private fun sync(p: Player) {
        val idx = p.currentMediaItemIndex
        val vs = p.videoSize
        val videoGroups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        // (isSupported(true): a video above the decoder's rated size, like 4K, still plays.)
        val videoUnsupported = videoGroups.isNotEmpty() && videoGroups.none { it.isSupported(true) }
        val unsupportedMime = videoGroups.firstOrNull()?.getTrackFormat(0)?.sampleMimeType
        _state.update {
            it.copy(
                current = queue.getOrNull(idx).takeIf { p.mediaItemCount > 0 },
                index = idx,
                queue = queue,
                isPlaying = p.isPlaying,
                playWhenReady = p.playWhenReady,
                isBuffering = p.playbackState == Player.STATE_BUFFERING,
                ended = p.playbackState == Player.STATE_ENDED,
                positionMs = p.currentPosition.coerceAtLeast(0),
                durationMs = p.duration.takeIf { d -> d != C.TIME_UNSET } ?: 0,
                bufferedMs = p.bufferedPosition,
                speed = p.playbackParameters.speed,
                repeatMode = p.repeatMode,
                shuffle = p.shuffleModeEnabled,
                videoWidth = vs.width,
                videoHeight = vs.height,
                error = if (p.playerError == null) null else it.error,
                unsupported = p.playerError != null && it.unsupported,
                videoDecodeFailed = p.playerError != null && it.videoDecodeFailed,
                videoUnsupported = videoUnsupported,
                videoMimeType = if (videoUnsupported) unsupportedMime else if (p.playerError != null) it.videoMimeType else null,
            )
        }
    }

    private var ticker: kotlinx.coroutines.Job? = null
    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            var ticks = 0
            while (isActive) {
                _player.value?.let { p ->
                    sampleListening(p)
                    if (p.isPlaying) sync(p)
                    if (p.isPlaying && ++ticks % 20 == 0) { saveCurrentPosition(); flushListening(); persistMusicQueue() }
                    checkSleep(p)
                }
                delay(500)
            }
        }
    }

    private val _sleep = MutableStateFlow(SLEEP_OFF)

    /**
     * The sleep timer, kept here so it goes on when the player's screen is left (mini player, background audio):
     * [SLEEP_OFF], [SLEEP_END_OF_ITEM], [SLEEP_STOPPED] (it paused at the end; nothing autoplays), or when to pause (epoch ms).
     */
    val sleep: StateFlow<Long> = _sleep

    fun setSleep(at: Long) {
        _sleep.value = at
        // "End of video": stop when this one ends, wherever the queue or repeat would go next.
        updatePauseAtEnd()
    }

    private fun checkSleep(p: Player) {
        val at = _sleep.value
        when {
            at > 0 && System.currentTimeMillis() >= at -> { p.pause(); _sleep.value = SLEEP_OFF }
            at == SLEEP_END_OF_ITEM -> {
                val atEnd = p.playbackState == Player.STATE_ENDED ||
                    (!p.isPlaying && p.duration > 0 && p.currentPosition >= p.duration - 600)
                if (atEnd) {
                    p.pause()
                    _sleep.value = SLEEP_STOPPED
                    updatePauseAtEnd()
                }
            }
        }
    }

    private fun PlayItem.toMediaItem(): MediaItem {
        val uri = if (uri.startsWith('/')) Uri.fromFile(java.io.File(uri)) else Uri.parse(uri)
        return MediaItem.Builder()
            .setMediaId(occurrenceId)
            .setUri(uri)
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setMediaUri(uri)
                    .setExtras(PlaybackService.extras(id, isVideo, audioUri, subtitleUri, sourceUri = sourcePage ?: historyKey ?: this.uri).apply {
                        if (httpHeaders.isNotEmpty()) putString(BrowserPlaybackDataSource.EXTRA_HTTP_HEADERS,
                            BrowserPlaybackDataSource.rememberHeaders(this@toMediaItem.uri, httpHeaders))
                    })
                    .build(),
            )
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(artwork?.let { a -> if (a.startsWith("/")) Uri.fromFile(java.io.File(a)) else Uri.parse(a) })
                    .setMediaType(if (isVideo) MediaMetadata.MEDIA_TYPE_VIDEO else MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }

    companion object {
        const val SLEEP_OFF = 0L
        const val SLEEP_END_OF_ITEM = -1L
        const val SLEEP_STOPPED = -2L

        /** Positions this close to the start aren't worth resuming. */
        private const val RESUME_MIN_MS = 3_000L
        private val UNSUPPORTED = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )
    }
}
