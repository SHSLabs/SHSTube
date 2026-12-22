package com.shslabs.shstube.core.download

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.libtorrent4j.*
import org.libtorrent4j.swig.settings_pack

/** Two native sessions on loopback. No public trackers, DHT, port mapping or peer discovery. */
class NativeTorrentTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun transferPrivateFileBetweenNativeSessions() = runBlocking {
        assumeTrue(System.getenv("SHSTUBE_LIVE") == "1")
        DesktopTorrentPlatform().loadNativeLibrary()
        val seed = SessionManager()
        val receiver = SessionManager()
        val source = tmp.newFolder("seed").resolve("payload.bin")
        val destination = tmp.newFolder("receiver")
        source.writeBytes(kotlin.random.Random(1).nextBytes(4 * 1024 * 1024 + 31))
        val metadata = TorrentBuilder().path(source).flags(TorrentBuilder.V1_ONLY).setPrivate(true)
            .pieceSize(64 * 1024).generate().entry().bencode()
        val info = TorrentInfo(metadata)
        assertTrue(info.isPrivate)
        fun configuration() = SessionParams(TorrentPolicy.settings().apply {
            listenInterfaces("127.0.0.1:0")
            for (flag in listOf(settings_pack.bool_types.enable_dht, settings_pack.bool_types.enable_lsd,
                settings_pack.bool_types.enable_upnp, settings_pack.bool_types.enable_natpmp)) setBoolean(flag.swigValue(), false)
        }).apply { setPosixDiskIO() }
        suspend fun waitFor(condition: () -> Boolean) = withTimeout(25_000) {
            while (!condition()) delay(50)
        }
        try {
            seed.start(configuration())
            receiver.start(configuration())
            assertEquals(0, receiver.downloadRateLimit())
            assertTrue(receiver.maxConnections() >= TorrentPolicy.torrentConnections())
            seed.download(info, source.parentFile)
            waitFor { seed.find(info.infoHash())?.status()?.isSeeding == true && seed.swig().listen_port() > 0 }
            receiver.download(TorrentInfo(metadata), destination)
            waitFor { receiver.find(info.infoHash())?.isValid == true }
            val handle = checkNotNull(receiver.find(info.infoHash()))
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.swig().set_max_connections(TorrentPolicy.torrentConnections())
            handle.pause()
            handle.resume()
            val endpoint = TcpEndpoint("127.0.0.1", seed.swig().listen_port())
            val start = System.nanoTime()
            handle.swig().connect_peer(endpoint.swig())
            waitFor { handle.status().isSeeding }
            println("Native loopback ${source.length()} bytes in ${(System.nanoTime() - start) / 1_000_000} ms; peer limit ${handle.status().connectionsLimit()}")
            assertEquals(TorrentPolicy.torrentConnections(), handle.status().connectionsLimit())
        } finally {
            receiver.stop()
            seed.stop()
        }
        assertArrayEquals(source.readBytes(), destination.resolve(source.name).readBytes())
    }
}
