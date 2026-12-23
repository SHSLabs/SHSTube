# SHS Tube overhaul verification

**Scope:** local changes on `main` after `16cf7ff` (assistant removal), 22 December 2026. No push, tag or release. The existing Media3 service, Room library, download engine and extractors remain in use.

**Device status:** `adb devices -l` returned no devices. No Android crash trace or running emulator was available. The fixes below address specific failure paths found in code. The original crash has not been reproduced or confirmed fixed on a phone.

## Playback and diagnostics

- `PlayerController` dispatches Media3 commands on the application looper, handles synchronous and asynchronous connection failures, drops stale connection callbacks and rebinds the logical queue paused after a service restart. Duplicate queue entries have distinct playback IDs. Queue indices, seeks and playback speed are bounded. Release ordering keeps the playback thread available during player teardown.
- Folder imports retain current and legacy paths, use encoded file URIs, and skip empty files and unfinished conversions. Downloads checks readability before playing and handles locally scanned files without a music-provider lookup. Regression fixtures cover a Bengali filename containing spaces, `#`, `+` and `%`, repeat scans and existing Room paths.
- Notification artwork is sampled into a bounded software bitmap before pixel reads. A decoration error falls back to the system card. The existing MediaSession continues to publish metadata, progress and transport actions. The expanded card includes a white small icon, timestamps, previous/play/pause/next/stop and five seek targets. Android controls the system scrubber and can replace custom views. Paused dismissal and late delete intents need device testing.
- **Settings → Data, backup and diagnostics → Crash log** reads or deletes the latest uncaught Java/Kotlin exception. The private, backup-excluded log keeps date, API level, up to five causes and 32 frames per cause, omits exception messages and chains to the previous handler. Native signals, process kills and ANRs are outside this handler.
- A tracked-source, build configuration and workflow search found no remaining assistant integration, model-provider configuration or Gist-based code. Removal was already in the starting commit.

## Music and downloads

- **Home → Music → Discover** uses InnerTubeX `v0.14.0` with Ktor OkHttp `3.6.2` for account-free browsing, search, charts, moods, releases, artists, albums, playlists, radio and on-demand lyrics. Supported continuations load more results. The five-minute home cache is in memory. Favorites, local playlists, listening history, queue state and chosen track metadata use Room. Old provider recordings retain their original access checks.
- The real InnerTubeX client ran against intercepted fixture responses. Tests check consistent song identity across search, radio and lyrics, rejection of a malformed ID, absence of account/authorization headers and no unsolicited track writes. The only allowed cookie in this fixture is InnerTubeX's locale `PREF`. Live service availability, content restrictions and lyrics coverage vary.
- The shared player looks up completed, readable, non-vault, non-trash audio by canonical YouTube URL before resolving a stream on the loading thread. Retry refreshes failed stream URLs. Streaming quality, lyrics visibility and cache clearing are under **Settings → Music**. Queue editing, repeat, shuffle, background audio and notification commands use the existing player.
- Song actions and saved playlists share audio resolution through the site extractor chain (including yt-dlp) with the normal YouTube details path as fallback. The picker prioritizes native M4A and MP3 conversion. Android tags compatible files with the title, artist and available art. Artwork reads are capped at 8 MiB and downsampled. A missing cover no longer triggers a second tag pass that drops the artist. Conversion depends on device decoding support. Playlist downloads request legacy storage permission on Android 7–10.
- The existing Instagram API, page and fallback readers and format picker were retained. **43 passing Instagram fixtures** cover API responses, post parsing, fetching and format choices, including carousel identity, per-video qualities, standalone or extracted audio and photo selection. Real posts may require a session or expose fewer formats.
- Downloads can retain a per-task choice of manual and automatic YouTube subtitles, preferred language codes or an explicit opt-out. Room schema 12 includes the choice; the 11→12 migration and settings backup/restore were tested. WebVTT inputs are limited to 4 MiB each. Independent UTF-8 SRT sidecars survive individual failures; automatic files carry `-auto`. The Downloads player offers saved tracks and Off, including in full screen. Cuts omit captions.
- Optional soft subtitles use MP4 `tx3g` tracks on a temporary copy. Only compatible unfragmented MP4s up to 2 GiB with room for the copy plus 32 MiB are eligible. The pass accepts up to 16 tracks and at most 1 MiB per SRT. Unsupported layouts retain the original video and sidecars. FFprobe identified English and Bengali `mov_text` tracks; FFmpeg decoded the original video/audio and extracted the Bengali cues at 0.250–1.000 and 2.200–3.950 seconds.
- The parts setting is a **1–32 ceiling**. HTTP uses validated byte ranges, existing progress, reduced concurrency on transient failures and sequential fallback. HLS keeps segment order, halves the window after congestion and recovers one at a time. Low memory reduces concurrency. For torrents the setting limits peer connections (at most eight on low-memory devices); libtorrent schedules pieces. Transfer speed remains server- and device-dependent.

## Browser, Me and Settings

- The browser checks EasyList, EasyPrivacy and the uBlock filters and privacy lists at most daily unless manually refreshed. It keeps last-good copies and supports custom network rules, global opt-out and per-site exceptions. Main documents and recognized media/download traffic are exempt. Separate mobile YouTube code filters player ad fields and promoted elements and uses available skip controls. Page changes and server-inserted ads can defeat filtering.
- `native/adblock` pins adblock-rust `0.14.0` and uses JNI for ARM64 and ARMv7. `scripts/build-adblock.sh` builds both libraries and regenerates notices. Other ABIs or unavailable native installs use the Kotlin network-rule subset. The Rust host test, host JNI enabled/disabled checks and fixture loads passed (116,106 native rules and 112,133 Kotlin rules for the sampled lists). The host proxy truncated direct EasyList downloads; full fixtures used the Adblock Plus distribution mirror. The app still uses the EasyList URLs. ELF checks found both JNI exports and 16 KiB load alignment for both ARM libraries.
- JavaScript syntax and Node fixtures covered mobile-site scope, opt-out, repeat injection, initial and later player responses, stream/caption preservation and skip controls. Supported playing, unmuted regular tabs can hand a direct URL or supported media page to Media3 at the current position. Private tabs, an already active native player and unresolvable blob-only media are excluded. Actual WebView lifecycle behavior needs Android testing.
- **Me** shows expandable library totals and shortcuts. Disk totals use distinct readable completed files outside trash and vault. Recent listening time uses retained history. **Settings** groups downloads/subtitles, playback/notifications, music, appearance/content, recovery, storage/apps, browser/filtering, privacy, backups/diagnostics and updates. `PRIVACY.md` describes local logging and network use.

## Verification evidence

The latest Gradle XML from each targeted suite was counted once. **350 passed, 1 skipped, 0 failures or errors.**

| Suite | Passed | Skipped |
| --- | ---: | ---: |
| Desktop JVM: common / data / database / datastore | 27 / 88 / 5 / 10 | 0 |
| Desktop JVM: download / download sheet | 64 / 17 | 0 |
| Desktop JVM: extractor / yt-dlp | 83 / 14 | 1 |
| Desktop JVM: home / search | 4 / 10 | 0 |
| Android browser JVM unit tests | 28 | 0 |

`FacebookReaderTest.realPage` requires an optional private `FB_PAGE` fixture and was skipped. The targeted compiles included Android app Kotlin and the changed library and feature modules. An earlier light-theme error text test failed at 4.43:1; the light error role was corrected and the expanded test passed. Static checks of 63 foreground pairs and 20 outline pairs per scheme gave minimum text/outline ratios of 5.08/3.22 in light and 4.79/4.07 in dark and AMOLED. Spacing, type sizes, shapes, flat depth, motion and the six token files' banned-pattern checks passed. No Detekt setup or repository-wide lint run; screen rendering and TalkBack remain unverified.

All 255 resolved external Android runtime archives passed ZIP integrity checks. The following SHA-256 values identify the local inputs. I did not compare them with independently published checksums.

| Input | SHA-256 |
| --- | --- |
| NewPipeExtractor `v0.27.1` JAR | `154fd5efc333d8fdc9cc60abac12d42cd6bf49c8df2f93c5a850fd60c8d7534a` |
| yt-dlp `2026.12.06` bundled archive, 1,051 entries | `72dc239eb5d7706361f166198753981d5353ef2d44672d0a5034a57ce595b26d` |
| InnerTubeX `v0.14.0` Android AAR | `f196d03313568ffc8673575a001098fa9374be3f4cb3fc1f59ba61dcc9b86a90` |

## Android build

**The single `:app:assembleDebug` invocation succeeded in 7m 54s** (404 actionable tasks: 235 executed, 169 up-to-date). The source and documentation revision at build time was `452bfb6`. The build used the direct Gradle 9.8.0 binary, JDK 25 daemon, JDK 21 toolchain, one worker, no parallel execution and a 1,792 MiB heap. The shared Android environment was sourced before Gradle. A local init script routed Maven requests through a curl-backed localhost mirror. These environment workarounds are outside the repository. No release build or second assembly was run.

`app/build/outputs/apk/debug/` contains the following **debug-signed** outputs for `com.shslabs.shstube` version `1.0.0-dev` (code 1), minSdk 24, compileSdk/targetSdk 37. These are local build products and are excluded from Git.

| APK | Bytes | SHA-256 |
| --- | ---: | --- |
| `app-universal-debug.apk` | 125,070,900 | `0fcc96bfb281d30fd775ee46d34bb8e16784a986e4699acda8f35549b0966167` |
| `app-arm64-v8a-debug.apk` | 60,350,959 | `8350189995071e567b57462c0cfdd140e80a9f40607bec07d19cd68979485284` |
| `app-armeabi-v7a-debug.apk` | 57,744,135 | `0e1b8764c5a27d39bb5bbe299e929217639c302fe90d48f4dff32d26689989ef` |
| `app-x86-debug.apk` | 58,824,252 | `24b33b5523ecc9df81a876fa70aa8ffedfe8da4da9b3aca23b77b01c79d43ee1` |
| `app-x86_64-debug.apk` | 59,057,889 | `06022cdf7c5517ad8c82a3606b64ce04c450b16b30e5f076779771d47969c3a8` |

All five passed `apksigner verify` (v2), `zipalign -c -P 16 4`, ZIP CRC checks and ABI checks. The bundled yt-dlp resource, license asset and both ARM matcher libraries matched the repository bytes. Python, QuickJS, libtorrent and the FFmpeg audio decoder were present for each expected ABI. All four nested Python ZIPs passed CRC checks. The universal APK manifest contains the playback foreground service, MediaSession action, wake lock and media playback permission. Its 29 DEX files contain 49,594 distinct class definitions including NewPipe, InnerTubeX, YoutubeDL and the app's player and filter classes.

**Build warnings and residual risk:**

- D8 reported Kotlin metadata rewrite errors for 901 InnerTubeX classes and 989 Kotlin standard library classes. The dependency graph resolves Kotlin stdlib 2.5.0; the project plugin is 2.4.10. All 1,890 affected classes were found in the APK's DEX class definitions. This does not verify metadata-dependent behavior on Android or R8 shrinking. Check toolchain compatibility before a release build. Gradle also warned about deprecated features ahead of Gradle 10.
- The shared NDK contained text files in place of tool symlinks. The JNI cross-compilation used a repaired private copy of NDK `27.3.13750724`. During APK assembly the local NDK override resolved under `/root` instead of `/home/hatch`, and AGP packaged native inputs without an additional stripping pass. Both ARM filter libraries have 16 KiB ELF load alignment and the expected JNI exports. Existing 32-bit Python, QuickJS and libtorrent binaries have 4 KiB ELF alignment. ZIP alignment and ELF alignment are separate checks. Device loading remains untested.

## Remaining device verification

1. Upgrade an existing installation, check Room migration, rescan both folders, and open audio/video including special-character filenames. Exercise missing files, rapid queue edits, pause, reconnect and seek. Check the crash viewer and deletion after a controlled debug exception.
2. Stream a public song, open radio and lyrics, queue duplicates, lock the screen, use Bluetooth/notification controls, download M4A and MP3, inspect tags and replay offline. Check API 29 storage denial and Android 13+ notification behavior.
3. Exercise a permitted Instagram carousel, a multi-language YouTube MP4, range resume and a throttled HLS playlist. Select and disable saved captions and confirm embedded tracks in a second player.
4. On both ARM ABIs verify the native engine label and refresh; on x86 verify fallback. Check regular versus private handoff, site exceptions and reloads in a real WebView. Check Me, Settings and caption controls with large fonts, TalkBack and reduced animation in both themes.

---

## Round 2 — Android failure investigation

Started at `0dd9a3e` on `main`, compared with both `bd89b83` (v1.3.0) and `16cf7ff`. Initial audit `58016d2` precedes the repairs. [AUDIT-CHECKLIST.md](AUDIT-CHECKLIST.md) traces 128 items to UI entry points, code, upstream files, evidence and JD's device checks. The original repositories are outside the checkout in `../refs-r2`. No push, tag or release.

**Device verdict: unresolved.** JD reported crashes and no playback from any source. `adb devices -l` was empty; no emulator, original installed APK or crash stack was available. The Round 1 local output above was labeled `1.0.0-dev`, while JD reported `1.4.0-dev`. There is no evidence these were byte-identical. The shared Media3 path and queue have now been exercised in an Android host environment. A service binding on Robolectric, a selected track and audible or visible output on JD's device are separate checks.

### Corrections to Round 1

* **Regressions omitted:** the overhaul removed provider discovery and the Android callers for Audius/Archive search, artists and albums. It also replaced libtorrent's 256/48 peer budget with the HTTP parts preference (default 8). Calling the latter an adaptive torrent improvement was wrong. `87f4b3f` restored both entry points and the independent peer limits. Swarm speed still needs a matched comparison.
* **Playback:** the earlier description overstated first-tap reliability and local playback. On a pending connection the player could exit before the command ran. Listen could navigate before validating the file, and a local recording linked to a song could trigger online resolution. The prior player also accepted partial extraction as a complete success and could silently reject valid split formats. The six media files changed by Round 1 include controller dispatch, music resolution, preloading, artwork and service initialization/teardown. The service, forwarder and preloader already existed at baseline. No evidence isolates one change as the cause of every reported failure.
* **Music and Instagram:** intercepted responses and parser fixtures did not establish live availability or downloads. Quick picks could simply relabel home songs. Related was missing. Having an Instagram page parser did not mean the sheet fetched the canonical page. A long embed could exhaust the regex stack. Some public MP4s were silent yet eligible for audio extraction.
* **Filtering and background play:** Brave's pinned Rust network engine was genuine. Its old `NetworkOnly` setting excluded list cosmetics and scriptlets. Four subscriptions and a separate mobile-site script did not deliver full uBlock Origin. The browser could load its first page before any rules were available and could silence playback during an unsuccessful transfer to Media3. The Round 1 Me tab also lacked an independent Reduce motion preference.

### Evidence from the repairs

* **Playback and launch:** queued starts remain visible, including errors without a current item. The service defers song dependencies for local media. Optional startup and queue jobs isolate failures; network, scheduled-job, notification and multicast operations handle rejection. Empty installs avoid starting torrent JNI. API 35 Robolectric launched the production Application, Koin graph and MainActivity, exercised denied system services and played a local WAV with Bengali text and `#`, `+`, `%` in its path. The real service/controller test applied posted RemoteViews, checked the icon, title and 02:00 duration, clicked the 60-second target, verified next, previous, pause, stop, shuffle, repeat, reorder and the paused versus playing delete-intent behavior. Android can replace these controls.
* **Video:** retained NewPipe metadata and client-specific stream headers, preserved paired audio, added yt-dlp fallback on missing formats and a bounded race after 3.5 seconds on slow lookups. One live `aqz-KE-bpKQ` resolution took 2,377 ms, returned 11 choices and one caption and reused the same result for the short link. Media3 loaded real formats 298 and 140 as AVC/AAC, duration 634,566 ms. This is not a phone latency benchmark.
* **Music:** live TubeCatalog/InnerTubeX calls returned home, charts, moods, releases, search, artist, album, playlist, radio, Related and 1,851 lyric characters on one song. Search saved eight songs. Added bounded home/search fallbacks, listening-based picks and synced/plain lyrics. Room favorites, playlist membership, listening history, JSON export/import and offline qtaudio lookup ran in the app graph. Desktop LinkResolver returned 13 choices and fetched an M4A range. The Android host loaded online Opus for `hK-dNogts54`; its subsequent 103,390,110-byte download timed out at 100 seconds.
* **Instagram:** adapted InstaDownload's requested-product matching, kept session-specific API/embed and yt-dlp fallback, shortened negative caching, bounded MP4 inspection and prevented confirmed silent audio choices. `CG0UU3ylXnv` yielded ten photos and a decoded 1440 × 1440 JPEG. `aye83DjauH` yielded silent video. Both went through the Android queue and Room on the host; the downloaded file exposed AVC and 8,743 ms in Media3. Restricted or login-dependent posts, mixed live carousels and audio-bearing reel conversion remain open.
* **Transfers:** an actual YouTube audio download produced 10,271,496 bytes and an automatic SRT. FFprobe found AAC, title, artist and attached artwork after tagging. Some attempts received HTTP 403; the worker now retries unfinished parallel Googlevideo ranges serially once after a valid probe. A real MDN MP4 and Media3 WebVTT yielded sidecar SRT and `mov_text` in a playable container. Mux HLS yielded 64 segments, 22,418,060 bytes and synchronized TS packets. Two native libtorrent sessions transferred a byte-identical 4,194,335-byte private file over loopback. The Linux worker used the JDK signal-chaining library because libtorrent replaced JVM signal handlers. That finding does not diagnose JD's Android crash.
* **Browser:** rebuilt ARM64 and ARMv7 with Brave adblock 0.14.0, native selectors and reviewed local scriptlets. Downloaded 18 lists, verified 127,095 network rules with host JNI and 116,426 in Kotlin, and packaged the original text compressed with GPL v3 license and attribution. New navigation waits up to five seconds for local filters. Node checked mobile player data, captions and site scope using real watch HTML with added test ad fields. Regular active YouTube pages can hand audio to the service at the playing position. The live WebView, physical ARM loading, ad incidence and lock-screen behavior still require device checks.
* **Me:** added expandable developer links, an accent outline and a backed-up Reduce motion switch. Literal blur/glow conflicts with the repository design rules. No screen-reader, physical light/dark or 60 fps measurement was made.

### What the final integration checks caught

* The initial offline implementation in this round loaded **zero** rules. Android expands `.txt.gz` to `.txt` while merging assets. `32913b9` reads the actual packaged names. All 18 merged lists matched the decompressed source files. The host also threw on an uninitialized OkHttp public-suffix lookup. Brave already computes third-party status in `Request::new`, so native requests skip that lookup. The fallback explicitly initializes the OkHttp context. Offline `ApplicationPlaybackTest` runs compiled 116,426 rules in Kotlin and 127,095 through Linux JNI. Both blocked the ad script, exempted media and honored the site exception.
* **Reproduced browser handoff failure:** after Stop, Media3 kept `playWhenReady=true` on an empty timeline. The browser guard treated that as active playback. `6d039ff` checks for a current item as well. From that exact state, a supplied `PageVideo` event now starts one audio-only item with a requested start of 12.5 s, loading live Opus (241,121 ms). Paused, private and repeated reports did not launch another item. A separate Node test ran the injected visibility and media-report scripts with controlled events. Actual WebView delivery, output and locking the phone remain unverified.
* **Live music and file replay:** on `fRyhqobl0sk`, the production Android resolver, queue and Room completed the selected 3,904,094-byte M4A. The saved file was 3,970,057 bytes after tagging, with a local cover. Opening that download in Media3 exposed AAC, 241,106 ms. The earlier 103 MB timeout is still unexplained. The same run downloaded the Instagram JPEG and MP4, opened the video, exercised offline Room playback and restored Reduce motion from JSON.
* **Test accounting:** across 14 other Gradle test targets, 422 cases passed and one optional `FacebookReaderTest.realPage` skipped without `FB_PAGE`. These are results from separate targeted runs. The last Gradle app XML shows the pre-fix zero-rule failure. After runtime restarts interrupted Gradle, direct JUnit 4.13.2 on its app test classpath, with the changed Android filter, common filter, browser ViewModel and app test recompiled, passed `ApplicationPlaybackTest` in 49.669 s with real transfers enabled. The resulting 423 passing cases span multiple revisions. Rust engine tests passed 2/2 and both Node checks passed separately. Host checks cannot confirm the phone's crash, playback or ad-removal behavior.

The checklist retains 12 WORKS at their stated scope, 113 BROKEN including UNVERIFIED-ON-DEVICE and 3 MISSING: full uBlock Origin enforcement, a separate 32-part torrent scheduler and literal avatar glow. JD's tap-by-tap device checks are in [AUDIT-CHECKLIST.md](AUDIT-CHECKLIST.md#jd-device-test).

### Round 2 debug APKs

The single `:app:assembleDebug` succeeded in 4m 35s (57 tasks executed, 347 up to date). I used `-PappVersionName=1.4.0-dev-round2 -PappVersionCode=2` to distinguish these local debug builds from the prior outputs. Package `com.shslabs.shstube`, minimum API 24, target API 37. The files below are in `app/build/outputs/apk/debug/` and excluded from Git.

**Update warning:** all five share the signing certificate SHA-256 `5f596d2faafca31d2bc3896b2de2f91ba96abb1cc7c5c71233236d130d9ae863`. The prior local universal APK had `21352d19a632d5631d87513c28d642e18d6d64f63aef41161cc8b64ccf50aeb4`. Android will reject a direct update over that build. JD's installed certificate and version code are unknown. Save the crash trace, export a backup and copy downloads separately if possible. If the update is rejected, keep the existing installation and use another device or emulator. No upgrade or data migration has been verified.

|APK|Bytes|SHA-256|
|---|---:|---|
|`app-arm64-v8a-debug.apk`|62,929,060|`021ee9cb725c02171d2678d7e1159f8d75e20db2b017dc0797446b06844daa33`|
|`app-armeabi-v7a-debug.apk`|60,317,780|`36c59c3192e8ad0ea21d750ea0fc41140ca003729209a6761bc54f4efcabb8b5`|
|`app-universal-debug.apk`|127,654,785|`ae83c9dfe1ceefb8753295ade99ee2eef6e6e1748923a4d37aef5c2858d90fd7`|
|`app-x86-debug.apk`|61,362,217|`d1d432b783b8697e03a0748d6aa043c64a069bf1c84263d74e61503bfc971eec`|
|`app-x86_64-debug.apk`|61,595,158|`2bef6a545bf27b216e80927d950927aa44285a4a25290b7a587521fd0d5e13ea`|

* Each passed APK v2 signature verification, `zipalign -c -P 16 4`, ZIP CRC, package/version, ABI and runtime-file checks. All 18 packaged lists matched the decompressed source assets. Notices, licenses and the bundled yt-dlp executable matched the repository files. The universal manifest includes the playback service, media foreground-service and wake-lock permissions and OkHttp initializer. DEX checks found the browser, player, Instagram and filter classes and the Providers and Reduce motion labels.
* The packaged ARM matchers matched the repository binaries after NDK `llvm-strip --strip-unneeded` (ARM64 3,291,824 bytes; ARMv7 2,165,644). Both exported the install, check and cosmetics JNI methods and had 16 KiB ELF LOAD alignment. x86 and x86_64 use the Kotlin fallback. The 32-bit Python, QuickJS and libtorrent binaries retain 4 KiB LOAD alignment. The build could not strip `libpython.zip.so` on any ABI because it is a ZIP archive; each nested archive passed CRC validation.
* Other warnings: local Android 37 SDK directory name, two unresolved Compose opt-in markers, redundant Kotlin null checks and Gradle 10 deprecations. This incremental debug assembly did not repeat Round 1's D8 warnings. It provides no release-shrinker or physical-device evidence.
* **Cross-check against the build:** direct JUnit reran `ApplicationPlaybackTest` in 83.125 s with the final assembly's `core/data` and `feature/browser` runtime class directories first on the production classpath. Only the test classes came from the separately compiled test archive. This repeated the 127,095-rule Linux JNI result, both Instagram transfers, Opus handoff after Stop, M4A download with cover and local AAC track selection. It counts once in the 423 cases. Robolectric ran the JVM classes; the APK itself has not run on Android hardware.
