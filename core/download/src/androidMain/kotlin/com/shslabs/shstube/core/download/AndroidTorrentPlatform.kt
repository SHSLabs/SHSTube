package com.shslabs.shstube.core.download

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Environment
import androidx.core.content.ContextCompat
import java.io.File

internal class AndroidTorrentPlatform(private val context: Context, private val network: NetworkMonitor) : TorrentPlatform {
    override val stateDirectory = File(context.noBackupFilesDir, "torrents/state")
    override val stagingDirectory = File(context.noBackupFilesDir, "torrents/payload")
    private var foreground = false

    override fun loadNativeLibrary() { System.loadLibrary("torrent4j") }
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
        if (active) ContextCompat.startForegroundService(context, intent) else context.stopService(intent)
        foreground = active
    }
}
