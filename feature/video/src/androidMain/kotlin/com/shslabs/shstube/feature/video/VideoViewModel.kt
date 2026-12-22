package com.shslabs.shstube.feature.video

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.common.LoadState
import com.shslabs.shstube.core.common.loadCatching
import com.shslabs.shstube.core.data.SavedVideosRepository
import com.shslabs.shstube.core.model.SavedVideo
import com.shslabs.shstube.core.data.MediaRepository
import com.shslabs.shstube.core.media.PlayItem
import com.shslabs.shstube.core.media.OnlineVideo
import com.shslabs.shstube.core.media.PlayerController
import com.shslabs.shstube.core.navigation.VideoQueue
import com.shslabs.shstube.core.model.Comment
import com.shslabs.shstube.core.model.FormatKind
import com.shslabs.shstube.core.model.ItemKind
import com.shslabs.shstube.core.model.VideoDetails
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CommentsUi(val items: List<Comment> = emptyList(), val loading: Boolean = false, val next: Any? = null, val error: String? = null)

private const val AUTO = "Auto"

/** The caption language last chosen on any video (this app run); null = captions off. */
private var captionLanguage: String? = null

class VideoViewModel(
    private val media: MediaRepository,
    val player: PlayerController,
    private val savedVideos: SavedVideosRepository,
    private val sponsorBlock: com.shslabs.shstube.core.extractor.SponsorBlockClient,
    private val settings: com.shslabs.shstube.core.data.SettingsRepository,
) : ViewModel() {
    /** SponsorBlock parts of this video still to skip, and the note shown when one was skipped. */
    private var skips: List<com.shslabs.shstube.core.model.SkipSegment> = emptyList()
    private val _skipped = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    val skipped: kotlinx.coroutines.flow.SharedFlow<String> = _skipped
    private var skipWatch: kotlinx.coroutines.Job? = null

    /** Jumps over sponsor / intro / … parts while this video plays (each once, so seeking back into one is allowed). */
    private fun watchSkips(videoUrl: String) {
        skipWatch?.cancel()
        skips = emptyList()
        val id = com.shslabs.shstube.core.common.Urls.youtubeVideoId(videoUrl) ?: return
        skipWatch = viewModelScope.launch {
            if (!settings.current().sponsorBlock) return@launch
            skips = sponsorBlock.segments(id)
            if (skips.isEmpty()) return@launch
            while (true) {
                kotlinx.coroutines.delay(400)
                val s = player.state.value
                if (com.shslabs.shstube.core.common.Urls.youtubeVideoId(s.current?.historyKey ?: s.current?.id) != id) continue
                val pos = player.currentPositionMs
                val hit = skips.firstOrNull { pos >= it.startMs && pos < it.endMs - 500 } ?: continue
                skips = skips - hit
                player.seekTo(hit.endMs)
                _skipped.tryEmit(com.shslabs.shstube.core.extractor.SponsorBlock.label(hit.category))
            }
        }
    }
    private val _details = MutableStateFlow<LoadState<VideoDetails>>(LoadState.Loading)
    val details: StateFlow<LoadState<VideoDetails>> = _details
    private val _comments = MutableStateFlow(CommentsUi())
    val comments: StateFlow<CommentsUi> = _comments
    private var url: String? = null
    var backgroundMode = false
        private set
    private val pageUrl = MutableStateFlow<String?>(null)
    /** Whether this video is in Watch later. One flow for the screen's lifetime, following the loaded URL. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val savedFlow: StateFlow<Boolean> = pageUrl.flatMapLatest { u -> if (u == null) flowOf(false) else savedVideos.isSaved(u) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private var loadJob: kotlinx.coroutines.Job? = null
    private var commentsJob: kotlinx.coroutines.Job? = null

    /** A restored back-stack entry may already be showing a later item from this session. */
    fun loadInitial(url: String) {
        if (this.url == null) load(url)
        else player.state.value.current?.let(::followCurrent)
    }

    fun load(url: String, force: Boolean = false, startPlayback: Boolean = true) {
        if (this.url == url && !force && _details.value !is LoadState.Error) return
        loadJob?.cancel()
        commentsJob?.cancel()
        skipWatch?.cancel()
        this.url = url
        _quality.value = AUTO
        _details.value = LoadState.Loading
        _comments.value = CommentsUi()
        loadJob = viewModelScope.launch {
            val r = loadCatching { media.details(url, force) }
            _details.value = r
            if (r is LoadState.Success) {
                // The video's own URL, not the link it was opened from (youtu.be/…?si=…), so it matches what was saved.
                pageUrl.value = r.data.item.url
                // Captions stay on from video to video in the language last chosen (the video's own track first).
                _caption.value = captionLanguage?.let { lang ->
                    r.data.subtitles.filter { it.language.substringBefore('-') == lang.substringBefore('-') }.minByOrNull { if (it.autoGenerated) 1 else 0 }
                }
                val current = player.state.value.current
                val alreadyPlaying = current?.id?.startsWith("web:") == true &&
                    sameVideo(current.historyKey ?: current.id.removePrefix("web:"), r.data.item.url)
                // Expanding the mini-player or following a service transition must not restart the stream/queue.
                if (startPlayback && (force || !alreadyPlaying)) {
                    play(
                        r.data, audioOnly = force && alreadyPlaying && player.state.value.audioOnly,
                        at = if (force && alreadyPlaying) player.currentPositionMs else 0,
                        replaceCurrent = force && alreadyPlaying,
                    )
                }
                watchSkips(r.data.item.url)
                loadComments()
            }
        }
    }

    fun retry() = url?.let { load(it, force = true) }

    /** Captions showing on this video; null = off. */
    private val _caption = MutableStateFlow<com.shslabs.shstube.core.model.SubtitleTrack?>(null)
    val caption: StateFlow<com.shslabs.shstube.core.model.SubtitleTrack?> = _caption

    /** Turns captions on in [track]'s language (remembered for the next videos, like YouTube) or off. */
    fun setCaption(track: com.shslabs.shstube.core.model.SubtitleTrack?) {
        val d = (details.value as? LoadState.Success)?.data ?: return
        _caption.value = track
        captionLanguage = track?.language
        // The stream restarts at the same moment with the captions as part of it (like a quality change).
        val speed = player.state.value.speed
        play(d, audioOnly = player.state.value.audioOnly, at = player.currentPositionMs, replaceCurrent = true)
        player.setSpeed(speed)
    }

    /** "Auto" or a height like "720p"; the player's Quality menu. */
    private val _quality = MutableStateFlow(AUTO)
    val quality: StateFlow<String> = _quality

    /** Heights the player can switch to (video streams with sound, or with a separate audio stream), best first. */
    fun qualities(): List<String> {
        val d = (details.value as? LoadState.Success)?.data ?: return emptyList()
        return d.options.filter { it.kind == FormatKind.VIDEO && it.height > 0 && it.protocol == com.shslabs.shstube.core.model.StreamProtocol.HTTP }
            .map { it.height }.distinct().sortedDescending().map { "${it}p" }
    }

    /** Switches the stream and carries on from the same moment. */
    fun setQuality(label: String) {
        val d = (details.value as? LoadState.Success)?.data ?: return
        _quality.value = label
        val speed = player.state.value.speed
        play(d, audioOnly = player.state.value.audioOnly, at = player.currentPositionMs, replaceCurrent = true)
        player.setSpeed(speed)
    }

    private fun play(d: VideoDetails, audioOnly: Boolean, at: Long = 0, replaceCurrent: Boolean = false) {
        val item = OnlineVideo.resolvedItem(
            d, quality = _quality.value.removeSuffix("p").toIntOrNull(), audioOnly = audioOnly,
            at = at, subtitleUri = _caption.value?.url,
        ) ?: run {
            _details.value = LoadState.Error("No playable video stream was returned. Retry to refresh the available formats.")
            return
        }
        if (replaceCurrent) {
            val current = player.state.value.current ?: return
            if (!current.id.startsWith("web:") || !sameVideo(current.historyKey ?: current.id.removePrefix("web:"), d.item.url)) return
            player.replaceCurrent(item.copy(id = current.id, historyKey = current.historyKey), audioOnly)
            return
        }
        val playlist = VideoQueue.snapshotFor(url ?: d.item.url)
        val entries = playlist ?: (listOf(d.item) + d.related.filter { it.kind == ItemKind.VIDEO && !it.isLive })
            .distinctBy { com.shslabs.shstube.core.common.Urls.youtubeVideoId(it.url) ?: it.url }
        val startIndex = playlist?.indexOfFirst { sameVideo(it.url, d.item.url) || sameVideo(it.url, url ?: d.item.url) }
            ?.coerceAtLeast(0) ?: 0
        val queue = entries.mapIndexed { index, video -> if (index == startIndex) item else OnlineVideo.item(video) }
        player.play(queue, startIndex = startIndex, audioOnly = audioOnly,
            followAutoplayPreference = playlist == null || !VideoQueue.autoplayLocked)
    }

    private fun sameVideo(a: String, b: String) = a == b ||
        com.shslabs.shstube.core.common.Urls.youtubeVideoId(a)?.let {
            it == com.shslabs.shstube.core.common.Urls.youtubeVideoId(b)
        } == true

    /** Update page metadata when Media3 advances, without issuing another play request. */
    fun followCurrent(item: PlayItem) {
        if (!item.id.startsWith("web:")) return
        val page = item.historyKey ?: item.id.removePrefix("web:")
        if (this.url == page) return
        load(page, startPlayback = false)
    }

    /** Selects audio-only decoding; background continuation does not depend on this option. */
    fun playInBackground() {
        val d = (details.value as? LoadState.Success)?.data ?: return
        backgroundMode = true
        val current = player.state.value.current
        if (current?.id?.startsWith("web:") == true && sameVideo(current.historyKey ?: current.id.removePrefix("web:"), d.item.url)) {
            player.setAudioOnly(true)
        } else play(d, audioOnly = true)
    }

    /** The quality the Auto choice is playing, e.g. "Auto (720p)". */
    fun autoLabel(): String {
        val d = (details.value as? LoadState.Success)?.data ?: return AUTO
        val h = d.options.filter { it.kind == FormatKind.VIDEO && it.audioUrl != null && it.height in 361..720 }.maxOfOrNull { it.height }
        return if (h != null) "$AUTO (${h}p)" else AUTO
    }

    /** One page of a comment's replies ([page] from [Comment.replies] or the last page's next). */
    suspend fun loadReplies(page: Any): com.shslabs.shstube.core.model.Page<com.shslabs.shstube.core.model.Comment> =
        media.comments(url ?: error("No video"), page)

    fun loadComments() {
        val u = url ?: return
        val s = _comments.value
        if (s.loading || (s.items.isNotEmpty() && s.next == null)) return
        _comments.update { it.copy(loading = true) }
        commentsJob = viewModelScope.launch {
            try {
                val p = media.comments(u, s.next)
                if (url == u) _comments.update { it.copy(items = it.items + p.items, next = p.nextPage, loading = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (url == u) _comments.update { it.copy(loading = false, error = e.message, next = null) }
            }
        }
    }

    /** Watch later: saves the video (or removes it) for the Saved screen. */
    fun toggleSaved() {
        val i = (details.value as? LoadState.Success)?.data?.item ?: return
        viewModelScope.launch {
            if (savedFlow.value) savedVideos.remove(listOf(i.url))
            else savedVideos.save(SavedVideo(i.url, i.title, i.thumbnail, i.uploader, i.durationSec))
        }
    }

    // Playback belongs to the service and continues independently of this page's lifecycle.
}
