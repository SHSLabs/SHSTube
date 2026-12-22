package com.shslabs.shstube.core.media

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import java.util.Locale

/** Keeps Media3's session token/actions while replacing the expanded card's platform views. */
@UnstableApi
internal class PlaybackNotificationProvider(private val context: Context) : MediaNotification.Provider {
    private val delegate = DefaultMediaNotificationProvider.Builder(context)
        .setNotificationId(NOTIFICATION_ID)
        .setChannelId("media_playback")
        .setChannelName(R.string.playback_notification_channel)
        .build().apply { setSmallIcon(R.drawable.ic_shs_notification) }
    var expanded = true
    private var lastArtwork: Bitmap? = null
    private var blendedArtwork: Bitmap? = null
    private var artworkBackground = context.getColor(R.color.playback_canvas)

    override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo =
        delegate.getNotificationChannelInfo()

    override fun createNotification(
        mediaSession: MediaSession,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback,
    ): MediaNotification = decorate(
        mediaSession,
        delegate.createNotification(mediaSession, mediaButtonPreferences, actionFactory) { updated ->
            onNotificationChangedCallback.onNotificationChanged(decorate(mediaSession, updated))
        },
    )

    override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean =
        delegate.handleCustomCommand(session, action, extras)

    private fun decorate(session: MediaSession, original: MediaNotification): MediaNotification = try {
        decorateExpanded(session, original)
    } catch (error: RuntimeException) {
        // An unavailable artwork URI or OEM RemoteViews failure must not end playback.
        android.util.Log.w("PlaybackNotification", "Using system media controls", error)
        original
    }

    private fun decorateExpanded(session: MediaSession, original: MediaNotification): MediaNotification {
        val player = session.player
        val position = player.currentPosition.coerceAtLeast(0)
        val duration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET }
        val artwork = (original.notification.getLargeIcon()?.loadDrawable(context) as? BitmapDrawable)?.bitmap?.takeUnless { it.isRecycled }
        if (artwork !== lastArtwork) {
            // Hardware bitmaps reject getPixel(s). Scale before making a bounded software copy.
            val size = logicalDimension(R.dimen.playback_artwork_width).toInt().coerceAtLeast(1)
            val sample = artwork?.let { Bitmap.createScaledBitmap(it, size, size, true) }?.let {
                if (Build.VERSION.SDK_INT >= 26 && it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it
            }
            blendedArtwork = sample?.let(::fadeArtwork)
            artworkBackground = artworkTint(sample)
            lastArtwork = artwork
        }
        val background = artworkBackground
        val views = RemoteViews(context.packageName, R.layout.notification_playback).apply {
            setInt(R.id.playback_card, "setBackgroundColor", background)
            setTextViewText(R.id.playback_header, context.getString(R.string.playback_notification_header, timestamp(position)))
            setTextViewText(R.id.playback_title, player.mediaMetadata.title ?: player.currentMediaItem?.mediaId.orEmpty())
            setTextViewText(R.id.playback_subtitle, sourceOf(player))
            setTextViewText(R.id.playback_elapsed, timestamp(position))
            setTextViewText(R.id.playback_duration, duration?.let(::timestamp) ?: context.getString(R.string.playback_unknown_duration))
            setImageViewBitmap(R.id.playback_artwork, blendedArtwork)
            setViewVisibility(R.id.playback_artwork, if (artwork == null) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.playback_details, if (expanded) View.VISIBLE else View.GONE)
            setImageViewResource(R.id.playback_expand, if (expanded) R.drawable.ic_playback_collapse else R.drawable.ic_playback_expand)
            setContentDescription(R.id.playback_expand, context.getString(if (expanded) R.string.playback_collapse else R.string.playback_expand))
            setOnClickPendingIntent(R.id.playback_expand, action(ACTION_EXPAND))
            setOnClickPendingIntent(R.id.playback_previous, action(ACTION_PREVIOUS))
            setOnClickPendingIntent(R.id.playback_toggle, action(ACTION_TOGGLE))
            setOnClickPendingIntent(R.id.playback_next, action(ACTION_NEXT))
            setOnClickPendingIntent(R.id.playback_stop, action(ACTION_STOP))
            setImageViewResource(R.id.playback_toggle, if (player.playWhenReady) androidx.media3.session.R.drawable.media3_icon_pause else androidx.media3.session.R.drawable.media3_icon_play)
            setContentDescription(R.id.playback_toggle, context.getString(if (player.playWhenReady) R.string.playback_pause else R.string.playback_play))
            setFloat(R.id.playback_next, "setAlpha", if (player.hasNextMediaItem()) 1f else 0.5f)
            setViewVisibility(R.id.playback_seek_container, if (duration == null) View.GONE else View.VISIBLE)
            if (duration != null) {
                setImageViewBitmap(R.id.playback_seek_image, seekBitmap(position.toDouble() / duration))
                SEEK_TARGETS.forEachIndexed { index, id ->
                    val target = duration * index / (SEEK_TARGETS.size - 1)
                    setOnClickPendingIntent(id, action(ACTION_SEEK, index, target, player.currentMediaItem?.mediaId))
                    setContentDescription(id, context.getString(R.string.playback_seek_to, timestamp(target)))
                }
            }
        }
        // Recovering retains MediaStyle, the session token and all of Media3's system actions.
        // Android 13+ and OEMs may render their own media controls instead of custom views.
        val builder = Notification.Builder.recoverBuilder(context, original.notification)
            .setSmallIcon(R.drawable.ic_shs_notification)
            .setColor(background)
            .setOngoing(isPlaybackRequested(player))
            .setOnlyAlertOnce(true)
            .setDeleteIntent(action(ACTION_DISMISS))
            .setCustomBigContentView(views)
        if (Build.VERSION.SDK_INT >= 26) builder.setColorized(true)
        // Leave the compact system MediaStyle intact: custom collapsed views have a platform height
        // limit and cannot fit four accessible transport actions plus metadata and a seek display.
        return MediaNotification(original.notificationId, builder.build())
    }

    private fun action(name: String, index: Int = 0, position: Long = 0, mediaId: String? = null): PendingIntent {
        val intent = Intent(context, PlaybackService::class.java)
            .setAction(name)
            .setData(Uri.parse("shstube-playback://notification/${name.substringAfterLast('.')}/$index"))
            .putExtra(EXTRA_POSITION, position)
            .putExtra(EXTRA_MEDIA_ID, mediaId)
        return PendingIntent.getService(context, index, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun sourceOf(player: Player): String {
        val item = player.currentMediaItem
        val source = item?.requestMetadata?.extras?.getString(PlaybackService.EXTRA_SOURCE_URI)
            ?: item?.requestMetadata?.mediaUri?.toString()
            ?: item?.localConfiguration?.uri?.toString()
        val uri = source?.let(Uri::parse)
        return uri?.host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
            ?: player.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.playback_local_source)
    }

    private fun seekBitmap(fraction: Double): Bitmap {
        // Five 48dp targets retain usable touch widths on a narrow notification. The bitmap itself
        // is a visual progress indicator, not a draggable RemoteViews widget (Android has none).
        val width = logicalDimension(R.dimen.playback_touch_target).toInt() * SEEK_TARGETS.size
        val height = logicalDimension(R.dimen.playback_touch_target).toInt()
        val radius = logicalDimension(R.dimen.playback_seek_thumb) / 2
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getColor(R.color.playback_foreground)
            strokeWidth = logicalDimension(R.dimen.playback_seek_track)
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(radius, height / 2f, width - radius, height / 2f, paint)
        canvas.drawCircle(radius + ((width - 2 * radius) * fraction.coerceIn(0.0, 1.0)).toFloat(), height / 2f, radius, paint)
        return bitmap
    }

    private fun artworkTint(bitmap: Bitmap?): Int {
        val base = context.getColor(R.color.playback_canvas)
        if (bitmap == null) return base
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0
        for (y in 0 until bitmap.height step maxOf(1, bitmap.height / 8)) {
            for (x in 0 until bitmap.width step maxOf(1, bitmap.width / 8)) {
                val pixel = bitmap.getPixel(x, y)
                red += Color.red(pixel)
                green += Color.green(pixel)
                blue += Color.blue(pixel)
                count++
            }
        }
        fun channel(baseChannel: Int, sum: Long) = (baseChannel * 0.9 + sum.toDouble() / count * 0.1).toInt()
        return Color.rgb(channel(Color.red(base), red), channel(Color.green(base), green), channel(Color.blue(base), blue))
    }

    /** Artwork alpha, not a decorative background: keep the text side opaque and high contrast. */
    private fun fadeArtwork(source: Bitmap): Bitmap {
        val size = logicalDimension(R.dimen.playback_artwork_width).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, size, size, true)
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        for (y in 0 until size) for (x in 0 until size) {
            val i = y * size + x
            val alpha = (Color.alpha(pixels[i]) * (x.toFloat() / size) * ARTWORK_OPACITY).toInt()
            pixels[i] = (pixels[i] and 0x00ffffff) or (alpha shl 24)
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun logicalDimension(id: Int) = context.resources.getDimension(id) / context.resources.displayMetrics.density

    companion object {
        const val NOTIFICATION_ID = -4104
        const val ACTION_PREVIOUS = "com.shslabs.shstube.playback.PREVIOUS"
        const val ACTION_TOGGLE = "com.shslabs.shstube.playback.TOGGLE"
        const val ACTION_NEXT = "com.shslabs.shstube.playback.NEXT"
        const val ACTION_STOP = "com.shslabs.shstube.playback.STOP"
        const val ACTION_DISMISS = "com.shslabs.shstube.playback.DISMISS"
        const val ACTION_EXPAND = "com.shslabs.shstube.playback.EXPAND"
        const val ACTION_SEEK = "com.shslabs.shstube.playback.SEEK"
        const val EXTRA_POSITION = "notification_position_ms"
        const val EXTRA_MEDIA_ID = "notification_media_id"
        private const val ARTWORK_OPACITY = 0.18f
        private val SEEK_TARGETS = intArrayOf(R.id.playback_seek_0, R.id.playback_seek_1, R.id.playback_seek_2, R.id.playback_seek_3, R.id.playback_seek_4)

        fun isPlaybackRequested(player: Player) = player.playWhenReady &&
            (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)

        private fun timestamp(milliseconds: Long): String {
            val seconds = milliseconds.coerceAtLeast(0) / 1000
            return if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
        }
    }
}
