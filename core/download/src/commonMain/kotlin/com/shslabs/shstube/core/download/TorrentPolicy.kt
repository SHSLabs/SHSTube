package com.shslabs.shstube.core.download

import org.libtorrent4j.SettingsPack
import org.libtorrent4j.swig.settings_pack

/** Conservative session-wide budgets; these are not per-download HTTP settings. */
internal object TorrentPolicy {
    const val SESSION_CONNECTIONS = 80
    const val TORRENT_CONNECTIONS = 40
    const val MAX_ACTIVE_WIFI = 2
    const val MAX_ACTIVE_MOBILE = 1
    const val DISK_QUEUE_BYTES = 4 * 1024 * 1024
    const val CHECKPOINT_MILLIS = 120_000L
    const val SESSION_CHECKPOINT_MILLIS = 300_000L
    const val REANNOUNCE_MILLIS = 60_000L

    // Keep a short, fixed list. Never fetch a remote tracker list or supplement private torrents.
    val fallbackTrackers = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "https://tracker.tamersunion.org:443/announce",
    )

    fun activeLimit(configured: Int, mobile: Boolean): Int =
        configured.coerceIn(1, if (mobile) MAX_ACTIVE_MOBILE else MAX_ACTIVE_WIFI)

    fun mayAddFallback(hasMetadata: Boolean, privateTorrent: Boolean, hasTrackers: Boolean): Boolean =
        hasMetadata && !privateTorrent && !hasTrackers

    fun settings() = SettingsPack().apply {
        setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
        setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
        setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
        setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
        setBoolean(settings_pack.bool_types.enable_incoming_tcp.swigValue(), true)
        setBoolean(settings_pack.bool_types.enable_outgoing_tcp.swigValue(), true)
        setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), true)
        setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), true)
        setBoolean(settings_pack.bool_types.use_dht_as_fallback.swigValue(), false)
        // One tracker per tier, with tiers announced in parallel; retain tracker minimum intervals.
        setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
        setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), false)
        setBoolean(settings_pack.bool_types.prefer_udp_trackers.swigValue(), true)
        setString(settings_pack.string_types.dht_bootstrap_nodes.swigValue(),
            "dht.libtorrent.org:25401,router.bittorrent.com:6881,router.utorrent.com:6881,dht.transmissionbt.com:6881")
        // Ephemeral listening ports avoid collisions; native NAT mapping follows the chosen ports.
        listenInterfaces("0.0.0.0:0,[::]:0")
        connectionsLimit(SESSION_CONNECTIONS)
        maxPeerlistSize(500)
        maxQueuedDiskBytes(DISK_QUEUE_BYTES)
        sendBufferWatermark(128 * 1024)
        setInteger(settings_pack.int_types.send_buffer_low_watermark.swigValue(), 16 * 1024)
        setInteger(settings_pack.int_types.max_peer_recv_buffer_size.swigValue(), 128 * 1024)
        setInteger(settings_pack.int_types.max_http_recv_buffer_size.swigValue(), 512 * 1024)
        setInteger(settings_pack.int_types.max_web_seed_connections.swigValue(), 4)
        setInteger(settings_pack.int_types.max_paused_peerlist_size.swigValue(), 50)
        setInteger(settings_pack.int_types.connection_speed.swigValue(), 10)
        setInteger(settings_pack.int_types.torrent_connect_boost.swigValue(), 10)
        setInteger(settings_pack.int_types.unchoke_slots_limit.swigValue(), 8)
        setInteger(settings_pack.int_types.file_pool_size.swigValue(), 40)
        setInteger(settings_pack.int_types.aio_threads.swigValue(), 2)
        setInteger(settings_pack.int_types.hashing_threads.swigValue(), 1)
        setInteger(settings_pack.int_types.checking_mem_usage.swigValue(), 16) // 16 x 16 KiB blocks.
        setInteger(settings_pack.int_types.max_metadata_size.swigValue(), LibtorrentManager.MAX_TORRENT_BYTES)
    }
}
