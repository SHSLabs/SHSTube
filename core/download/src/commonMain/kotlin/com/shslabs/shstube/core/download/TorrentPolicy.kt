package com.shslabs.shstube.core.download

import org.libtorrent4j.SettingsPack
import org.libtorrent4j.swig.settings_pack

/** Throughput-oriented torrent budgets, independent of the HTTP download queue and speed limit. */
internal object TorrentPolicy {
    const val SESSION_CONNECTIONS = 768
    const val TORRENT_CONNECTIONS = 256
    const val LOW_MEMORY_CONNECTIONS = 96
    const val LOW_MEMORY_TORRENT_CONNECTIONS = 48
    const val LOW_MEMORY_ACTIVE = 4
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

    @Volatile private var constrainedProfile = false
    // Do not oscillate admission/peer limits as the heap briefly recovers after a collection.
    fun lowMemory(): Boolean {
        if (TransferBudget.constrained()) constrainedProfile = true
        return constrainedProfile
    }
    fun torrentConnections() = if (lowMemory()) LOW_MEMORY_TORRENT_CONNECTIONS else TORRENT_CONNECTIONS
    fun activeLimit() = if (lowMemory()) LOW_MEMORY_ACTIVE else MAX_ACTIVE
    fun uploadSlots() = if (lowMemory()) 12 else 96

    fun settings() = SettingsPack().apply {
        val constrained = lowMemory()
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
        setInteger(settings_pack.int_types.request_queue_time.swigValue(), 6)
        // These are request descriptors, not eagerly allocated 16 KiB payloads. The disk/peer buffers
        // below bound actual queued data while fast peers can keep a larger bandwidth-delay window.
        setInteger(settings_pack.int_types.max_out_request_queue.swigValue(), if (constrained) 512 else 4_096)
        setInteger(settings_pack.int_types.max_allowed_in_request_queue.swigValue(), if (constrained) 512 else 2_048)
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
        connectionsLimit(if (constrained) LOW_MEMORY_CONNECTIONS else SESSION_CONNECTIONS)
        maxPeerlistSize(if (constrained) 2_000 else 8_000)
        setInteger(settings_pack.int_types.max_paused_peerlist_size.swigValue(), 256)
        setInteger(settings_pack.int_types.max_pex_peers.swigValue(), if (constrained) 128 else 512)
        setInteger(settings_pack.int_types.connection_speed.swigValue(), if (constrained) 20 else 60)
        setInteger(settings_pack.int_types.torrent_connect_boost.swigValue(), if (constrained) 16 else 60)
        // No bandwidth caps. Upload-slot/socket limits are resource budgets, not bytes/sec limits.
        downloadRateLimit(0)
        uploadRateLimit(0)
        setInteger(settings_pack.int_types.unchoke_slots_limit.swigValue(), uploadSlots())
        setInteger(settings_pack.int_types.optimistic_unchoke_interval.swigValue(), 15)
        setInteger(settings_pack.int_types.num_optimistic_unchoke_slots.swigValue(), if (constrained) 4 else 8)
        setInteger(settings_pack.int_types.active_downloads.swigValue(), if (constrained) LOW_MEMORY_ACTIVE else MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_seeds.swigValue(), if (constrained) LOW_MEMORY_ACTIVE else MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_limit.swigValue(), if (constrained) LOW_MEMORY_ACTIVE else MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_dht_limit.swigValue(), if (constrained) LOW_MEMORY_ACTIVE else MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_lsd_limit.swigValue(), if (constrained) LOW_MEMORY_ACTIVE else MAX_ACTIVE)
        setInteger(settings_pack.int_types.active_tracker_limit.swigValue(), if (constrained) LOW_MEMORY_ACTIVE else MAX_ACTIVE)
        maxQueuedDiskBytes(if (constrained) DISK_QUEUE_BYTES / 2 else DISK_QUEUE_BYTES)
        sendBufferWatermark(if (constrained) 256 * 1024 else 512 * 1024)
        setInteger(settings_pack.int_types.send_buffer_low_watermark.swigValue(), 32 * 1024)
        setInteger(settings_pack.int_types.send_buffer_watermark_factor.swigValue(), 100)
        setInteger(settings_pack.int_types.max_peer_recv_buffer_size.swigValue(), if (constrained) 256 * 1024 else 512 * 1024)
        setInteger(settings_pack.int_types.max_http_recv_buffer_size.swigValue(), 1024 * 1024)
        setInteger(settings_pack.int_types.max_web_seed_connections.swigValue(), if (constrained) 4 else 8)
        setInteger(settings_pack.int_types.file_pool_size.swigValue(), if (constrained) 64 else 128)
        setInteger(settings_pack.int_types.aio_threads.swigValue(), 4)
        setInteger(settings_pack.int_types.hashing_threads.swigValue(), 2)
        setInteger(settings_pack.int_types.checking_mem_usage.swigValue(), 64) // 64 x 16 KiB blocks.
        setInteger(settings_pack.int_types.max_metadata_size.swigValue(), LibtorrentManager.MAX_TORRENT_BYTES)
    }
}
