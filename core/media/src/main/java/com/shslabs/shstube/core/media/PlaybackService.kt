package com.shslabs.shstube.core.media

import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegVideoRenderer

/** Hosts the single app-wide player so audio keeps going in the background and on the lock screen. */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var notificationProvider: PlaybackNotificationProvider
    private lateinit var onlineAudio: OnlineAudioResolver
    private val notificationHandler = Handler(Looper.getMainLooper())
    private val notificationTick = object : Runnable {
        override fun run() {
            val current = session ?: return
            if (!PlaybackNotificationProvider.isPlaybackRequested(current.player)) return
            // Position does not emit Player events; refresh the custom timestamps and white thumb.
            onUpdateNotification(current, PlaybackNotificationProvider.isPlaybackRequested(current.player))
            notificationHandler.postDelayed(this, NOTIFICATION_UPDATE_MS)
        }
    }
    private val notificationListener = object : Player.Listener {
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            onlineAudio.invalidate(exo?.currentMediaItem?.localConfiguration?.uri)
        }

        override fun onEvents(player: Player, events: Player.Events) {
            notificationHandler.removeCallbacks(notificationTick)
            if (PlaybackNotificationProvider.isPlaybackRequested(player)) {
                notificationHandler.postDelayed(notificationTick, NOTIFICATION_UPDATE_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationProvider = PlaybackNotificationProvider(this)
        setMediaNotificationProvider(notificationProvider)
        // Use Media3's own foreground bookkeeping, not an independent stopForeground call that
        // would leave its manager believing the service was still foreground when Play is pressed.
        // The default is a ten-minute paused grace period; one millisecond makes pause dismissible.
        setForegroundServiceTimeoutMs(1L)
        setShowNotificationForIdlePlayer(SHOW_NOTIFICATION_FOR_IDLE_PLAYER_NEVER)
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
        // Songs queued by page address get their stream when the player reaches them (see OnlineAudio).
        onlineAudio = OnlineAudioResolver(
            { org.koin.java.KoinJavaComponent.get(com.shslabs.shstube.core.data.music.MusicLocalFiles::class.java) },
            { org.koin.java.KoinJavaComponent.get(com.shslabs.shstube.core.data.SettingsRepository::class.java) },
        ) { org.koin.java.KoinJavaComponent.get(com.shslabs.shstube.core.data.MediaRepository::class.java) }
        val legacyDataSource = ResolvingDataSource.Factory(
            DefaultDataSource.Factory(this, ChunkedHttpDataSource.Factory(http)), onlineAudio,
        )
        val dataSource = MusicDataSourceFactory(legacyDataSource) {
            MusicStreamResolver(
                org.koin.java.KoinJavaComponent.get(com.shslabs.shstube.core.data.music.MusicRepository::class.java),
                org.koin.java.KoinJavaComponent.get(com.shslabs.shstube.core.data.music.ProviderRequestScheduler::class.java),
                org.koin.java.KoinJavaComponent.get(com.shslabs.shstube.core.data.music.MusicMediaHttp::class.java),
                org.koin.java.KoinJavaComponent.get(com.shslabs.shstube.core.data.music.MusicLocalFiles::class.java),
                DefaultDataSource.Factory(this),
            )
        }
        // A downloaded video decoder pack has to be loaded before the first track selection to be used for it.
        VideoDecoderPack.loadIfInstalled(this)
        // Phone decoders first; FFmpeg only for what the phone can't decode: audio (else such files play silently) and
        // video such as 10-bit HEVC, which many phones' hardware and built-in software decoders lack.
        val renderers = FallbackRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val sources = SplitStreamSourceFactory(DefaultMediaSourceFactory(dataSource, LongMp4ExtractorsFactory(this)), dataSource)
        // Files next to the playing one are kept ready, so switching between them (the gallery's strip) is instant.
        val preload = NeighbourPreloader(this, sources, renderers).also { preloader = it }
        val player = preload.buildPlayer(ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK))
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?.putExtra("open", "player")
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        exo = player
        player.addListener(notificationListener)
        // Native queue commands remain available to notification, lock-screen and external controllers.
        // Forward all state (including duration/position for system scrubbing), sharing app skip/stop behavior.
        val sessionPlayer = object : ForwardingSimpleBasePlayer(player) {
            override fun handleStop(): ListenableFuture<*> {
                org.koin.java.KoinJavaComponent.get<PlayerController>(PlayerController::class.java).stop(player)
                return Futures.immediateVoidFuture()
            }

            override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
                if (seekCommand == Player.COMMAND_SEEK_TO_NEXT || seekCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) {
                    org.koin.java.KoinJavaComponent.get<PlayerController>(PlayerController::class.java).next(player)
                    return Futures.immediateVoidFuture()
                }
                if (seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS || seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) {
                    org.koin.java.KoinJavaComponent.get<PlayerController>(PlayerController::class.java)
                        .previous(player, restartCurrent = seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS)
                    return Futures.immediateVoidFuture()
                }
                if (positionMs == C.TIME_UNSET) return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
                val boundedPositionMs = positionMs.coerceAtLeast(0).let { position ->
                    if (mediaItemIndex == player.currentMediaItemIndex) {
                        position.coerceAtMost(player.duration.takeIf { it >= 0 } ?: Long.MAX_VALUE)
                    } else position
                }
                return super.handleSeek(mediaItemIndex, boundedPositionMs, seekCommand)
            }
        }
        session = MediaSession.Builder(this, sessionPlayer)
            .apply { if (launch != null) setSessionActivity(PendingIntent.getActivity(this@PlaybackService, 7, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
            .setMediaButtonPreferences(listOf(
                CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                    .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .setDisplayName("Previous")
                    .setSlots(CommandButton.SLOT_BACK)
                    .build(),
                CommandButton.Builder(CommandButton.ICON_NEXT)
                    .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .setDisplayName("Next")
                    .setSlots(CommandButton.SLOT_FORWARD)
                    .build(),
                CommandButton.Builder(CommandButton.ICON_STOP)
                    .setPlayerCommand(Player.COMMAND_STOP)
                    .setDisplayName(getString(R.string.playback_stop))
                    .setSlots(CommandButton.SLOT_OVERFLOW)
                    .build(),
            ))
            .setCallback(object : MediaSession.Callback {
                // Controllers strip the URI; restore it from request metadata.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.mapNotNull { item ->
                        val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri
                        if (uri == null || uri == Uri.EMPTY) return@mapNotNull null
                        item.buildUpon().setUri(uri).setSubtitleConfigurations(subtitlesOf(item)).build()
                    }.toMutableList(),
                )
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val current = session
        val player = current?.player
        when (intent?.action) {
            PlaybackNotificationProvider.ACTION_PREVIOUS -> player?.let {
                org.koin.java.KoinJavaComponent.get<PlayerController>(PlayerController::class.java).previous(it)
            }
            PlaybackNotificationProvider.ACTION_TOGGLE -> player?.let {
                if (it.playWhenReady) it.pause() else {
                    if (it.playbackState == Player.STATE_IDLE) it.prepare()
                    if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition()
                    it.play()
                }
            }
            PlaybackNotificationProvider.ACTION_NEXT -> player?.let {
                org.koin.java.KoinJavaComponent.get<PlayerController>(PlayerController::class.java).next(it)
            }
            PlaybackNotificationProvider.ACTION_STOP -> stopFromNotification()
            PlaybackNotificationProvider.ACTION_DISMISS -> {
                // A late delete intent must not stop playback that the user has already resumed.
                if (player == null || !PlaybackNotificationProvider.isPlaybackRequested(player)) stopFromNotification()
            }
            PlaybackNotificationProvider.ACTION_EXPAND -> {
                notificationProvider.expanded = !notificationProvider.expanded
                if (current != null) onUpdateNotification(current, PlaybackNotificationProvider.isPlaybackRequested(current.player))
            }
            PlaybackNotificationProvider.ACTION_SEEK -> player?.let {
                val duration = it.duration
                if (it.isCurrentMediaItemSeekable && duration > 0 &&
                    intent.getStringExtra(PlaybackNotificationProvider.EXTRA_MEDIA_ID) == it.currentMediaItem?.mediaId
                ) {
                    it.seekTo(intent.getLongExtra(PlaybackNotificationProvider.EXTRA_POSITION, 0).coerceIn(0, duration))
                    if (current != null) onUpdateNotification(current, PlaybackNotificationProvider.isPlaybackRequested(current.player))
                }
            }
            else -> return super.onStartCommand(intent, flags, startId)
        }
        return START_NOT_STICKY
    }

    private fun stopFromNotification() {
        notificationHandler.removeCallbacks(notificationTick)
        session?.player?.stop()
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !PlaybackNotificationProvider.isPlaybackRequested(player)) {
            stopFromNotification()
        }
    }

    override fun onDestroy() {
        notificationHandler.removeCallbacksAndMessages(null)
        exo?.let { player ->
            org.koin.java.KoinJavaComponent.get<PlayerController>(PlayerController::class.java).serviceClosing(player)
            player.removeListener(notificationListener)
        }
        // ExoPlayer posts its release to the preloader's looper and waits for it.
        // Quitting the looper first can strand the release and its codec surfaces.
        session?.release()
        session = null
        exo?.release()
        exo = null
        preloader?.release()
        preloader = null
        super.onDestroy()
    }

    /** Plays a separate audio URL alongside a video-only URL (high quality online streams). */
    private inner class SplitStreamSourceFactory(
        private val delegate: DefaultMediaSourceFactory,
        private val dataSource: DataSource.Factory,
    ) : MediaSource.Factory {
        override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider) = apply { delegate.setDrmSessionManagerProvider(p) }
        override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy) = apply { delegate.setLoadErrorHandlingPolicy(p) }
        override fun getSupportedTypes() = delegate.supportedTypes

        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            OnlineVideo.pageUrl(checkNotNull(mediaItem.localConfiguration).uri)?.let { page ->
                return OnlineVideoSource(mediaItem, page, this) {
                    org.koin.java.KoinJavaComponent.get(com.shslabs.shstube.core.data.MediaRepository::class.java)
                }
            }
            // Extracted streams can require the same request context as a browser source. Keep
            // split audio and captions attached when the primary video also has HTTP headers.
            val scoped = BrowserPlaybackDataSource.forItem(this@PlaybackService, mediaItem)
            val factory = scoped?.let { DefaultMediaSourceFactory(it, LongMp4ExtractorsFactory(this@PlaybackService)) } ?: delegate
            val audio = mediaItem.requestMetadata.extras?.getString(EXTRA_AUDIO_URI)
            if (audio.isNullOrBlank()) return factory.createMediaSource(mediaItem)
            val progressive = ProgressiveMediaSource.Factory(scoped ?: dataSource)
            // The default factory keeps the item's caption tracks (YouTube plays video and audio as separate streams).
            val video = if (mediaItem.localConfiguration?.subtitleConfigurations.isNullOrEmpty()) progressive.createMediaSource(mediaItem)
            else factory.createMediaSource(mediaItem)
            val audioSource = progressive.createMediaSource(MediaItem.fromUri(Uri.parse(audio)))
            return MergingMediaSource(true, video, audioSource)
        }
    }

    companion object {
        /**
         * The service's player, for the few things a MediaController can't do (pause at the end of each item, side-loaded
         * subtitles, the audio session for an equalizer). Same process only; null while the service isn't running.
         */
        @Volatile
        internal var exo: ExoPlayer? = null
        internal var preloader: NeighbourPreloader? = null

        private const val NOTIFICATION_UPDATE_MS = 1_000L

        const val EXTRA_SOURCE_URI = "source_uri"
        const val EXTRA_AUDIO_URI = "audio_uri"
        const val EXTRA_ID = "item_id"
        const val EXTRA_IS_VIDEO = "is_video"
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

        const val EXTRA_SUBTITLE_URI = "subtitle_uri"

        fun extras(id: String, isVideo: Boolean, audioUri: String?, subtitleUri: String? = null, sourceUri: String? = null) = Bundle().apply {
            putString(EXTRA_ID, id)
            putBoolean(EXTRA_IS_VIDEO, isVideo)
            audioUri?.let { putString(EXTRA_AUDIO_URI, it) }
            subtitleUri?.let { putString(EXTRA_SUBTITLE_URI, it) }
            sourceUri?.let { putString(EXTRA_SOURCE_URI, it) }
        }

        /** Captions an item asked for in its extras (controllers drop subtitle tracks, extras survive). */
        internal fun subtitlesOf(item: MediaItem): List<MediaItem.SubtitleConfiguration> {
            val uri = item.requestMetadata.extras?.getString(EXTRA_SUBTITLE_URI) ?: return emptyList()
            val mime = if (uri.substringBefore('?').endsWith(".srt", ignoreCase = true)) androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
            else androidx.media3.common.MimeTypes.TEXT_VTT
            return listOf(MediaItem.SubtitleConfiguration.Builder(Uri.parse(uri)).setMimeType(mime).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())
        }
    }
}

/**
 * The default renderers plus an FFmpeg video renderer after the phone's decoders. Track selection prefers a renderer
 * that fully supports the format, so FFmpeg only plays video the phone's decoders report as unsupported.
 */
@UnstableApi
private class FallbackRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        super.buildVideoRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener,
            allowedVideoJoiningTimeMs, out,
        )
        // The phone's decoders, with frames a little late shown rather than dropped (same settings as the default).
        val i = out.indexOfFirst { it.javaClass == MediaCodecVideoRenderer::class.java }
        if (i >= 0) out[i] = LenientVideoRenderer(
            MediaCodecVideoRenderer.Builder(context)
                .setMediaCodecSelector(mediaCodecSelector)
                .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                .setEnableDecoderFallback(enableDecoderFallback)
                .setEventHandler(eventHandler)
                .setEventListener(eventListener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
        )
        out += FfmpegVideoRenderer(allowedVideoJoiningTimeMs, eventHandler, eventListener, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
    }
}

/**
 * Shows a decoded frame up to [LATE_LIMIT_US] late instead of dropping it after Media3's 30 ms. A decoder working at
 * its limit (1080p60 on a budget phone) delivers many frames slightly late; dropping all of them halved the frame
 * rate (28 fps shown against 45 in the phone's own VLC-based player, which shows late frames too). Frames later than
 * that are still dropped, and Media3 still skips ahead to the next key frame when video falls far behind.
 */
@UnstableApi
private class LenientVideoRenderer(builder: MediaCodecVideoRenderer.Builder) : MediaCodecVideoRenderer(builder) {
    override fun shouldDropFrame(earlyUs: Long, elapsedSinceLastReleaseUs: Long, isLastFrame: Boolean) =
        earlyUs < -LATE_LIMIT_US && !isLastFrame

    private companion object {
        const val LATE_LIMIT_US = 100_000L
    }
}
