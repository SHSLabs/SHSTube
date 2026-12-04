package com.shslabs.shstube.core.download

import java.io.File
import java.net.NetworkInterface
import java.util.Locale

internal class DesktopTorrentPlatform : TorrentPlatform {
    override val stateDirectory = File(System.getProperty("user.home"), ".quicktube/torrents/state")
    override val stagingDirectory = File(System.getProperty("user.home"), ".quicktube/torrents/payload")

    override fun loadNativeLibrary() {
        val os = System.getProperty("os.name").lowercase(Locale.ROOT)
        val architecture = System.getProperty("os.arch").lowercase(Locale.ROOT)
        val arch = when (architecture) {
            "amd64", "x86_64" -> "x86_64"
            "aarch64", "arm64" -> "arm64"
            else -> "arm"
        }
        val name = when {
            "win" in os -> "libtorrent4j.dll"
            "mac" in os -> "libtorrent4j.dylib"
            else -> "libtorrent4j.so"
        }
        val resource = checkNotNull(javaClass.getResourceAsStream("/lib/$arch/$name")) { "No torrent engine for this desktop architecture." }
        val native = File(System.getProperty("java.io.tmpdir"), "quicktube-torrent-2.1.0-38/$arch/$name")
        native.parentFile.mkdirs()
        resource.use { input -> native.outputStream().use { input.copyTo(it) } }
        System.setProperty("libtorrent4j.jni.path", native.absolutePath)
    }
    override fun connected(): Boolean = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().any { it.isUp && !it.isLoopback }
    }.getOrDefault(false)
    override fun mobile() = false
    override fun downloadDirectory(requested: String) = File(requested).apply {
        check((mkdirs() || isDirectory) && canWrite()) { "Downloads directory is unavailable." }
    }
    override fun scan(file: File, mime: String) = Unit
    override fun keepAlive(active: Boolean) = Unit
}
