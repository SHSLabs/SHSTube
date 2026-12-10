# Torrent transfer policy and verification

## Audit basis

`AUDIT_REPORT.md` §4 confirms that libtorrent4j is already a real native engine. It does **not** establish that DHT/PEX were disabled, identify a measured network bottleneck, or recommend replacing/upgrading the engine. This implementation retains `2.1.0-38` and its documented API-24 compatibility constraint.

The changes use the audit's session/discovery, admission, checkpoint, and publication hooks:

- Explicit DHT bootstrap nodes and persisted session routing state; retain the wrapper's default `ut_metadata`/`ut_pex` plugins and remove per-torrent discovery-disable flags. Native private-torrent restrictions still apply.
- LSD enabled while work is admitted; Android holds a non-reference-counted multicast lock only while discovery is active on Wi-Fi. TCP/uTP and native UPnP/NAT-PMP are enabled for active work. Native reachability still depends on the network/router.
- Preserve supplied trackers. Only **metadata-confirmed public, trackerless** inputs receive a short fallback list. Unknown magnets first discover metadata using DHT/PEX, so a private magnet is never sent to arbitrary fallback trackers. Use normal tracker tier/interval/backoff handling; request announces on admission/resume/network recovery, rate-limited to at most once per minute. No polling announce loop or remote tracker-list download.
- **80 session connections, 40 per torrent, 8 session upload slots, 4 per torrent.** At most two admitted torrents on Wi-Fi and one on mobile, respecting lower user task limits. HTTP and torrent admission remain separate; the Downloads store/UI is shared, not a single combined bandwidth scheduler.
- **4 MiB queued disk writes**, 128 KiB peer send/receive watermarks, 512 KiB web-seed receive buffers, four web-seed connections, bounded peer lists/file handles. libtorrent 2.x has no old `cache_size` piece-cache setting. The POSIX backend avoids an application mmap piece cache; payload caching is reclaimable OS page cache, **not** a hard bound on whole-process RSS or total memory.
- Routine resume checkpoints every two minutes only for admitted, changed torrents, without `FLUSH_DISK_CACHE`. Explicit pauses/completion retain durable saves. Session/DHT state saves every five minutes while discovery is active and before it stops.
- Validate metadata paths once per attachment, retaining canonical-path checks at publication. Publish with a single background copy worker outside the control mutex, using bounded copy buffers and hidden atomic temporary files. Destination commit/library registration takes the mutex; whole-file copy does not.
- Active torrent aggregates use the ordinary `DownloadDao`. An internal page-URL tag distinguishes aggregates from HTTP tasks and completed torrent files; HTTP engines never schedule those aggregates as HTTP requests. Completed payload files enter the existing library and replace the aggregate. Unified controls route to the owning engine.
- Native artifacts and APK ABI filters/splits cover `armeabi-v7a`, `arm64-v8a`, `x86`, and `x86_64`; retain the existing native version.

## Verification performed without Gradle

- Inspected the pinned wrapper's actual bytecode/source signatures for settings, tracker controls, resume flags, default plugins, session-state serialization, and the POSIX backend.
- Confirmed the pinned x86 and x86_64 Maven artifacts exist and contain `lib/x86/libtorrent4j.so` and `lib/x86_64/libtorrent4j.so`; inspected the existing ARM artifacts too.
- Added policy/store/routing regression tests for the separate compile/test verification environment.
- Ran patch whitespace/static consistency checks. No Gradle command, application build, runtime torrent download, or speed benchmark was run in this sandbox.

## Device/reference-client checklist (still required)

Use a known healthy, authorized torrent and identical network/settings in a reference client. Do not use a dead swarm to infer an engine regression.

1. On each packaged ABI, verify JNI load; add a public `.torrent` and trackerless public magnet. Compare metadata, checking, download and saving durations separately. Observe peers/seeds, DHT nodes, availability, listen endpoints and tracker errors; diagnostics must not expose private tracker passkeys.
2. Verify supplied trackers announce and recover after Wi-Fi/mobile/offline transitions without excessive reannouncing. Check private `.torrent`/magnet behavior: no public fallback tracker injection, native DHT/PEX/LSD restrictions retained. Test a UDP-blocked network separately from an unrestricted one.
3. Queue several torrents. Verify two/one active limits, lower user limits, speed cap, mobile-data block, pause/resume/remove, and immediate next-torrent admission. Confirm LSD multicast lock release when idle, blocked, paused or off Wi-Fi.
4. Exercise 2 GB RAM phones and large multifile torrents. Measure native+managed RSS, sockets, disk queueing, battery and checkpoint I/O; the settings are budgets, not measured throughput or total-RAM certification.
5. Background/foreground and process restart: unfinished rows restore once, stay out of the HTTP scheduler, and remain controllable from Downloads. Native load/storage failures must not turn torrent rows into HTTP jobs.
6. Complete a large torrent while another downloads. The saving phase must keep progress/controls responsive; verify file lengths/hashes, one library row per payload file, aggregate removal, retries after low space, and remove during a copy keeping already committed files.

## Deliberate remaining limits

- Publication still copies across filesystems and retains staged data for native resume verification. Staging reclamation/native storage migration requires its own durable recovery design; it is not silently implemented as destructive cleanup.
- No incomplete-file playback, automatic seeding policy, tracker editor, global HTTP+torrent bandwidth budget, OEM process-restart guarantee, or measured speed improvement is claimed.
