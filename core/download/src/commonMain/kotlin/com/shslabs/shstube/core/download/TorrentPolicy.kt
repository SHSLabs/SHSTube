package com.shslabs.shstube.core.download

import org.libtorrent4j.SettingsPack
import org.libtorrent4j.swig.settings_pack

/** Throughput-oriented torrent budgets, independent of the HTTP download queue and speed limit. */
internal object TorrentPolicy {
    const val SESSION_CONNECTIONS = 1_000
    const val TORRENT_CONNECTIONS = 250
    const val MAX_ACTIVE = 50
    const val DISK_QUEUE_BYTES = 32 * 1024 * 1024
    const val CHECKPOINT_MILLIS = 120_000L
    const val SESSION_CHECKPOINT_MILLIS = 300_000L
    const val REANNOUNCE_MILLIS = 60_000L

    // Never fetch remote tracker lists or supplement private torrents.
    val fallbackTrackers = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "https://tracker.tamersunion.org:443/announce",
    )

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
        // Use every supplied tracker and tier in parallel while respecting tracker minimum intervals.
        setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
        setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
        setBoolean(settings_pack.bool_types.prefer_udp_trackers.swigValue(), false)
        // Spread blocks across peers, including within one piece; allow duplicate requests in endgame.
        setBoolean(settings_pack.bool_types.prioritize_partial_pieces.swigValue(), false)
        setBoolean(settings_pack.bool_types.piece_extent_affinity.swigValue(), false)
        setBoolean(settings_pack.bool_types.strict_end_game_mode.swigValue(), false)
        setInteger(settings_pack.int_types.whole_pieces_threshold.swigValue(), 0)
        setInteger(settings_pack.int_types.request_queue_time.swigValue(), 10)
        setInteger(settings_pack.int_types.max_out_request_queue.swigValue(), 2_048)
        setInteger(settings_pack.int_types.max_allowed_in_request_queue.swigValue(), 2_048)
        // Keep slow/high-latency peers useful rather than repeatedly discarding their in-flight work.
        setInteger(settings_pack.int_types.request_timeout.swigValue(), 60)
        setInteger(settings_pack.int_types.piece_timeout.swigValue(), 120)
        setInteger(settings_pack.int_types.peer_timeout.swigValue(), 120)
        setInteger(settings_pack.int_types.peer_connect_timeout.swigValue(), 30)
        setInteger(settings_pack.int_types.handshake_timeout.swigValue(), 30)
        setString(settings_pack.string_types.dht_bootstrap_nodes.swigValue(),
            "dht.libtorrent.org:25401,router.bittorrent.com:6881,router.utorrent.com:6881,dht.transmissionbt.com:6881")
        // Ephemeral listening ports avoid collisions; native NAT mapping follows the chosen ports.
        listenInterfaces("0.0.0.0:0,[::]:0")
        connectionsLimit(SESSION_CONNECTIONS)
        maxPeerlistSize(10_000)
        setInteger(settings_pack.int_types.max_paused_peerlist_size.swigValue(), 1_000)
        setInteger(settings_pack.int_types.max_pex_peers.swigValue(), 1_000)
        setInteger(settings_pack.int_types.connection_speed.swigValue(), 100)
        setInteger(settings_pack.int_types.torrent_connect_boost.swigValue(), 100)
        // Zero rate limits and -1 upload slots mean unlimited in libtorrent; resume data cannot override them.
        downloadRateLimit(0)
        uploadRateLimit(0)
        setInteger(settings_pack.int_types.unchoke_slots_limit.swigValue(), -1)
        setInteger(settings_pack.int_types.active_downloads.swigValue(), MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_seeds.swigValue(), MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_limit.swigValue(), MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_dht_limit.swigValue(), MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_lsd_limit.swigValue(), MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_tracker_limit.swigValue(), MAX_ACTIVE)
        maxQueuedDiskBytes(DISK_QUEUE_BYTES)
        sendBufferWatermark(1024 * 1024)
        setInteger(settings_pack.int_types.send_buffer_low_watermark.swigValue(), 64 * 1024)
        setInteger(settings_pack.int_types.send_buffer_watermark_factor.swigValue(), 150)
        setInteger(settings_pack.int_types.max_peer_recv_buffer_size.swigValue(), 2 * 1024 * 1024)
        setInteger(settings_pack.int_types.max_http_recv_buffer_size.swigValue(), 4 * 1024 * 1024)
        setInteger(settings_pack.int_types.max_web_seed_connections.swigValue(), 16)
        setInteger(settings_pack.int_types.file_pool_size.swigValue(), 256)
        setInteger(settings_pack.int_types.aio_threads.swigValue(), 4)
        setInteger(settings_pack.int_types.hashing_threads.swigValue(), 2)
        setInteger(settings_pack.int_types.checking_mem_usage.swigValue(), 64) // 64 x 16 KiB blocks.
        setInteger(settings_pack.int_types.max_metadata_size.swigValue(), LibtorrentManager.MAX_TORRENT_BYTES)
    }
}
