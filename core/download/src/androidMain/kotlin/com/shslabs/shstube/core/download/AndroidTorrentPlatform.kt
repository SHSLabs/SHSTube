package com.shslabs.shstube.core.download

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.wifi.WifiManager
import android.os.Environment
import androidx.core.content.ContextCompat
import java.io.File

internal class AndroidTorrentPlatform(private val context: Context, private val network: NetworkMonitor) : TorrentPlatform {
    init { configureTransferBudget(context) }
    override val stateDirectory = File(context.noBackupFilesDir, "torrents/state")
    override val stagingDirectory = File(context.noBackupFilesDir, "torrents/payload")
    private var foreground = false
    private var multicastLock: WifiManager.MulticastLock? = null

    override fun loadNativeLibrary() { System.loadLibrary("torrent4j") }

    override fun setDiscoveryActive(active: Boolean) {
        // Release as soon as the session is idle, blocked or leaves Wi-Fi; never hold for paused jobs.
        val wifiActive = active && network.currentType() == NetworkType.WIFI
        if (wifiActive && multicastLock == null) {
            // Losing local peer discovery must not abort the DHT/tracker and download work.
            multicastLock = try {
                val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wifi?.createMulticastLock("torrent-lsd")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            } catch (_: SecurityException) { null }
        } else if (!wifiActive) {
            try { multicastLock?.let { if (it.isHeld) it.release() } } catch (_: SecurityException) { /* revoked */ }
            multicastLock = null
        }
    }
    override fun connected() = network.currentType() != NetworkType.NONE
    override fun mobile() = network.currentType() == NetworkType.CELLULAR
    override fun downloadDirectory(requested: String): File {
        val configured = File(requested)
        if ((configured.mkdirs() || configured.isDirectory) && configured.canWrite()) return configured
        return File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "SHSTube").apply {
            check((mkdirs() || isDirectory) && canWrite()) { "Downloads directory is unavailable." }
        }
    }
    override fun scan(file: File, mime: String) {
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mime), null)
    }
    override fun keepAlive(active: Boolean) {
        if (foreground == active) return
        val intent = Intent(context, TorrentService::class.java)
        if (active) {
            // Background service starts can be refused on Android 12+; keep publishing transfer state
            // and retry on the next session update rather than breaking the Downloads progress feed.
            TorrentService.startRequested()
            foreground = runCatching { ContextCompat.startForegroundService(context, intent) }.isSuccess
        } else {
            TorrentService.requestStop()
            foreground = false
        }
    }
}
