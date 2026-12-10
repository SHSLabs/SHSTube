package com.shslabs.shstube.core.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** A torrent session must not depend on whether the torrent screen is still composed. */
class TorrentService : Service() {
    private val manager: TorrentManager by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var inForeground = false
    private var lastStartId = 0

    private fun showForegroundNotification() {
        val notifications = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Torrent downloads", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Torrent downloads")
            .setContentText("Downloading files. Open Torrents to pause or remove transfers.")
            .setOngoing(true).setSilent(true)
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            launch.putExtra("open", "torrents").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            builder.setContentIntent(PendingIntent.getActivity(this, 4103, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        ServiceCompat.startForeground(this, 4103, builder.build(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        lastStartId = startId
        try {
            showForegroundNotification()
            inForeground = true
        } catch (error: Exception) {
            Log.w("TorrentService", "Can't run in the foreground now", error)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (stopRequested) {
            stopRequested = false
            stopNow()
            return START_NOT_STICKY
        }
        scope.launch { manager.start() }
        return START_NOT_STICKY
    }

    private fun stopNow() {
        inForeground = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStartId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        scope.launch { manager.pauseAll(); stopSelf() }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        inForeground = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "torrent_downloads"
        @Volatile private var instance: TorrentService? = null
        @Volatile private var stopRequested = false
        private val main = Handler(Looper.getMainLooper())

        internal fun startRequested() = main.post { stopRequested = false }

        // Never stop a queued startForegroundService() before it has posted its notification.
        internal fun requestStop() = main.post {
            val service = instance
            if (service?.inForeground == true) service.stopNow() else stopRequested = true
        }
    }
}
