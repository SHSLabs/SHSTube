# Android audit, Round 2

Initial inspection: `main` at `0dd9a3e` vs `16cf7ff` and `bd89b83`. Each row has one verdict. **BROKEN** includes **UNVERIFIED-ON-DEVICE** for every device-dependent row below: JD reports a failure, a specific defect is visible, or execution cannot be established. A shared blocked prerequisite applies to all its child rows. This does not mean each leaf has an independent defect. WORKS requires evidence at the stated boundary. No phone in adb, emulator or crash trace. The earlier local report identifies 1.0.0-dev, not enough to identify JD's 1.4.0-dev binary.

## Upstream key and comparison method

Read outside the checkout under `../refs-r2`; keys in each row identify the upstream files and mechanisms used for comparison and adaptation. The pre-fix checklist is preserved in `58016d2`. Implementation and live evidence below are separate from the end-to-end Android verdict. **Every BROKEN row is UNVERIFIED-ON-DEVICE**, including those where the host verification passed. For OS and UI rows without a reproduced defect, the open issue is verification; no device cause is inferred from an upstream difference.

* **M** MetrolistGroup/Metrolist `287f35b` (GPL-3.0), shared `HomeViewModel.kt` (home sections, snapshots, chip continuations, database-related picks), `SearchViewModel.kt`, Android `MusicService.kt` (queue, single player/session and release). **I** MetrolistGroup/innertubex `e190986` (GPL-3.0), `pages/InnerTubePages.kt`, `PageParser.kt`: WEB_REMIX browse/search/next, typed sections, separate item/section/queue continuations, lyrics browse ID.
* **N** TeamNewPipe/NewPipe `da0f329`, `VideoPlaybackResolver.java`, `ListHelper.java`, `Player.java`, `ExtractorHelper.java`; NewPipeExtractor `def4573` `stream/StreamInfo.java` (GPL-3.0): choose among separate, muxed, audio and live streams; individual field extraction may fail without throwing from the whole request. **Y** yausername/youtubedl-android `d725d5c` and published source archive `~/.cache/shs-sdk/ytdlp-src.jar` `YoutubeDL.kt`: initialize Python and zipapp, execute requests in its environment. It resolves formats; it does not drive SHSTube's HTTP worker.
* **S** androidx/media `c2ad13e` (Apache-2.0): `demos/session/.../PlaybackService.kt`, `PlayerActivity.kt` (service owns session, asynchronous controller, session activity), `ForwardingSimpleBasePlayer.java` (delegate available commands), `DefaultMediaNotificationProvider.java` (session actions, chronometer, small icon and delete intent). **P** Brave `BraveYouTubePictureInPictureController.java` tracks playing and interruption state, distinguishes deliberate pause from screen lock.
* **G** Orang-Studio/InstaDownload `888b94d` (GPL-3.0) `InstagramDownloader.kt` / `tryPostPage`: canonical post route, shortcode-derived ID, scan matching JSON script, product children and ranked variants. No copied client identity.
* **B** brave/brave-core `7acf09c` (MPL-2.0) `ad_block_service.cc` (provider/FilterSet and resource updates), `ad_block_engine.cc`, `cosmetic_filters_js_handler.cc` (network decisions plus renderer selectors/resources), `youtube_script_injector_tab_helper.cc` (site-specific event and media handlers). **R** brave/adblock-rust reference `c69c815`, published 0.14.0 `engine.rs`, `lists.rs`, `request.rs` (`Request::new` compares the parsed source and target domains). **F** BareBrowser/bare-browser `2afb464`, `third_party/ublock_origin/README.md` (bundled GPL uBlock Origin extension with separately updated lists), `patches/0000047.patch`, `0000048.patch` (script-visible visibility and background permission inside Chromium). WebView does not expose those Chromium extension and Blink APIs.
* **L** local product policy, baseline and actual call sites below. No counterpart for SHSTube assistant removal, settings grouping, avatar or backup in the cited upstreams. Do not attribute those to upstream. For transfers S/N/Y are playback/extraction references only; actual scheduling is local or libtorrent.

Additional files used with those keys:

* **N** NewPipe `player/datasource/YoutubeHttpDataSource.java` selects context by client; NewPipeExtractor `YoutubeParsingHelper.java` and `YoutubeStreamHelper.java` supply the client checks and VISIONOS agent. **Y** yt-dlp `2026.12.06`, `7912b5f`, published sources extracted under `../refs-r2/yt-dlp-published`: `yt_dlp/YoutubeDL.py` computes per-format headers; `extractor/youtube/_video.py` specifies finite chunks, `downloader/http.py` validates Content-Range and uses identity encoding; `extractor/instagram.py` parses product variants, DASH and explicit silent tracks. Keep the bundled license. The Android bridge initializes the runtime independently of the desktop CLI.
* **M** `SharedModule.kt`, `DefaultStreamResolver.kt`, `YouTubeLyricsProvider.kt`, `YouTubeLyricsApi.kt`; **I** `extraction/StreamExtractor.kt`, `PageParser.syncedLyrics`, `pages/InnerTubePages.kt`. Use the published client for catalog, watch queue and lyric tabs; SHSTube resolves downloads via Y/N and uses its own Room entities. **S** also `DemoPlaybackService.kt`. No new third-party app source or logo was bundled. The native dependency notices are in `app/src/main/assets/adblock-licenses.txt`.

`git diff bd89b83..0dd9a3e` and `16cf7ff..0dd9a3e` show the same relevant service, provider navigation and torrent changes. Checked changed source/config and searched production for TODOs, samples, fixtures, placeholders, empty clicks and callbacks with no caller. Found a disabled browser label, no production fixture feed. The Android provider callbacks below are a real lost entry point. No basis to label all reported failures introduced in this diff.

## Phase 1

|Item|Verdict|Upstream → Android entry, implementation, failure and action|
|---|---|---|
|Assistant bubble/UI|WORKS|L Home/AppNavHost and overlays have no assistant entry or route; removed by 16cf7ff.|
|Assistant ViewModels|WORKS|L app and feature Koin registrations contain no assistant VM.|
|Assistant repos|WORKS|L dataModule and tracked data sources have no assistant repository.|
|Assistant API|WORKS|L tracked transport/client search has no assistant endpoint.|
|Gist config|WORKS|L tracked workflows and app initialization have no Gist fetch.|
|Assistant BuildConfig|WORKS|L Gradle fields contain no model keys.|
|Assistant dependencies|WORKS|L catalog and module dependencies contain no assistant SDK.|
|Assistant settings|WORKS|L Me → Settings and AppSettings have no assistant preferences.|
|Launch/crashes|BROKEN|S service binding plus L: SHSTubeApplication starts Koin, Room, downloads and observers. SupervisorJob alone allowed child failures to reach Android's fatal handler. Guarded registration, wake-ups, multicast, notifications and optional jobs; empty installs skip torrent JNI. API 35 Robolectric launched MainActivity with production graph and handled denied network/job services. No JD stack.|
|Single Media3 architecture|WORKS|S/M AppNavHost → PlayerController → SessionToken(PlaybackService) → one ExoPlayer via NeighbourPreloader, shared by native sources. PlaybackServiceTest bound the session and played local media. Architecture verdict only.|
|All-source playback|BROKEN|S async connection; PlayerScreen could pop on null current before a queued command ran. Compared with bd89b83: 0dd9a3e posted controller completion to main, eagerly resolved music/settings dependencies in PlaybackService even for local video, filtered empty URIs and changed teardown. Same preloader and forwarder. Now defer music dependencies, keep screens pending, surface failures and retain release order. First-tap WAV played through Media3 in Robolectric. No proof that a single change killed every source.|
|YouTube play/no crash|BROKEN|N Home → YouTube → VideoViewModel.play → OnlineVideo.resolvedItem previously missed split-only results outside 361–720 in auto and silently returned. Shared videoStream now ranks all heights, keeps paired audio, falls back to manifests and exposes Retry. Live split AVC/AAC track load below.|
|YouTube speed|BROKEN|N extractor caches; MediaRepositoryImpl no longer caches unplayable results, coalesces canonical URLs and races Y after 3.5 s with 4/2 worker limits. PlaybackStreamsTest stalled-call check passed. Live watch lookup 2,377 ms and identical object for youtu.be. No matched before/after phone trace.|
|Resolution|BROKEN|N VideoScreen → play(height) → videoStream → SplitStreamSourceFactory; tested auto and selected height with paired audio, live 720p range. Mid-play change needs phone.|
|Seek|BROKEN|S player seek → PlayerController → forwarded bounded handleSeek; 500 ms on a 1,000 ms WAV, plus 450 ms via app controller. Check visual scrub and long files.|
|Rotation|BROKEN|S VideoScreen surface → retained service, Activity configuration changes; verify position after playback repair.|
|PiP|BROKEN|S/P BraveYouTubePictureInPictureController saves mWasPlayingBeforeScreenLock before interruption. Media3 owns playback; Android controls PiP. SHSTube video → FloatingPlayerActivity → Pip.kt pipParams → enterPictureInPictureMode with the service's current video and playing state. Browser handoff excludes a paused page. OS permission, lock and return remain unverified.|
|Native background|BROKEN|S service with mediaPlayback permission needs actual active media; verify lock and resume.|
|Downloaded video|BROKEN|S Downloads → LibraryViewModel.open → playNow → controller → PlayerScreen now waits for startup/error. Production Android queue → DownloadTask.toPlayItem → service parsed a downloaded Instagram AVC file, duration 8,743 ms. No hardware rendering test.|
|Downloaded audio/Listen|BROKEN|S Downloads → Listen used to navigate before validation and could resolve a catalog song online. Shared playNow validates the selected file and dispatches its exact URI first. Special-character file played in Robolectric.|
|Thumbnails|BROKEN|L Downloads row → FileThumb now reads embedded cover when task.thumbnail is absent. Physical offline rendering unverified.|
|Metadata|BROKEN|S task → PlayItem → MediaMetadata; imported audio formerly showed the filename alone. playNow reads available tags on IO. Notification title verified, phone tag/cover display open.|
|Decoder fallback|BROKEN|S DefaultRenderersFactory.setEnableDecoderFallback allows lower-priority decoders on initialization failure. PlaybackService sets it and EXTENSION_RENDERER_MODE_ON on FallbackRenderersFactory. It cannot supply an absent codec. Check optional FFmpeg pack and device codecs.|
|Crash log|BROKEN|L Application installs uncaught handler → noBackupFilesDir/last-crash.txt → Settings crash log read/delete. Native kills/ANR outside scope; need actual trace.|
|NewPipeExtractor|BROKEN|N StreamInfo may be partial. details formerly fell through to Y only on exception. It now validates streams and merges alternatives while keeping native metadata. NewPipeMediaExtractor applies N's VISIONOS/WEB headers only to HTTPS Googlevideo renditions. Two real videos returned paired 206 responses.|
|yt-dlp|BROKEN|Y init → installBundledEngine → extract → YtDlpFormats → fromUniversal formerly dropped format context. Keep safe client headers and explicit absent codecs; prefer HTTP at equal quality. Bundled CLI produced actual YouTube, MDN and Mux formats on Linux. Android Python runtime unverified.|

## Phase 2

Discovery dependency D: Home → Music → DiscoverMusic → TubeCatalog.page uses I's anonymous client. A failed POST formerly stranded discovery; `FEmusic_home` initially timed out here. Now bounded with NewPipe then public video search fallback on Home/Search, and retry for missing detail pages. Counts below are from a later live run through TubeCatalog, outside the checkout; service inventory varies. Playback dependency A: song → saveQueueMetadata → AppNavHost.playSongs → MusicPlayback.item → qtaudio → OnlineAudioResolver → local file or details → shared S transport. The first Android-host online test loaded Opus for `hK-dNogts54` (6,388,381 ms). Device output remains open.

|Item|Verdict|Comparison / path / action|
|---|---|---|
|B1–B4 provider home|WORKS|L/M regression: 0dd9a3e removed VM and HomeModule binding. Restored 16cf7ff code: MusicHome → Providers → ProviderMusic → MusicViewModel.refresh → MusicRepository.home → Audius/Archive sections. Entry restored; remote results unverified.|
|Provider search and artist/album entry|WORKS|L/M regression: 0dd9a3e removed Android callers. Restored 16cf7ff cards and openMusicSearch/openMusicSourceSearch → AppNavHost MusicSearchRoute/MusicArtistRoute/MusicAlbumRoute → details. Navigation trace only.|
|InnerTubeX home|BROKEN|I/M D → home(), five-minute cache and fallback; live 3 shelves, 20 songs and 20 playlists.|
|Quick Picks|BROKEN|M uses listening history. DiscoverMusic had relabeled arbitrary home songs. Now uses service picks or ranks real recent listening and favorites. Needs history on JD's install.|
|Charts|BROKEN|I D → charts() → FEmusic_charts; live 12 playlists, 50 albums, 40 artists.|
|Moods & genres|BROKEN|I D → moodsAndGenres → Browse(id,params); 39 live links.|
|New releases|BROKEN|I D → browsePage(FEmusic_new_releases_albums); 124 live albums.|
|Artists|BROKEN|I D → artistPage.sections; null previously became an empty page. Now retryable; live 8 shelves including 18 songs.|
|Albums|BROKEN|I D → albumPage songs + sections → moreItems; same retry change. 16 live songs.|
|Online playlists|BROKEN|I D → playlistPage items → moreItems; same retry change. 89 live songs.|
|Radio|BROKEN|I song → Radio → watchQueue RDAMVM + moreQueue; 50 live songs.|
|Related|BROKEN|I previously missing; song → Related → watchQueue.relatedBrowseId → browsePage and continuation. 28 live songs across a response with 5 shelves.|
|Live search|BROKEN|I/M query → 350 ms → searchPage, moreSearchResults. Independent fallback on D failures. Live search saved eight songs into Room.|
|Lyrics|BROKEN|I/M expanded player → TubeCatalog.lyrics formerly queried just plain text. One watchQueue lyric ID, try syncedLyrics then plain lyrics within 15 s. Live fRyhqobl0sk returned 1,851 characters.|
|HQ audio|BROKEN|N/Y A → highest positive HTTP bitrate unless saver; restored request context. Real Opus track loaded, no physical audio test.|
|Background audio|BROKEN|M/S ExoPlaybackPlayer.kt uses WAKE_MODE_LOCAL. A → PlaybackService uses WAKE_MODE_NETWORK for streams. Both depend on actual playback. Verify uninterrupted lock-screen audio after A.|
|Mini player|BROKEN|M AppNavHost MiniPlayer depends on current; now exposes failure even before a current item exists. Check tap after cold start.|
|Expanded player|BROKEN|M Mini → PlayerRoute → MusicPlayerScreen used to back out with no current. Handles pending/error now. Check return to mini.|
|Shuffle|BROKEN|M/S expanded → setShuffle → session; PlaybackServiceTest toggled shuffle on and off.|
|Repeat|BROKEN|M/S expanded → setRepeat off/all/one → session; repeat-all verified on controller.|
|Queue reorder|BROKEN|M expanded → Move up → moveInQueue → Media3 + queue writer; two-item reorder verified, cold restart open.|
|Audio focus|BROKEN|S/M Media3 demos/main PlayerActivity.java sets handleAudioFocus=true; Metrolist ExoPlaybackPlayer.kt gates it by role. SHSTube has one player and passes true in PlaybackService.setAudioAttributes. No reproduced focus defect; needs active A and interruption check.|
|Bluetooth|BROKEN|S MediaSession buttons → forwarded seek/play; needs headset test.|
|Headset unplug|BROKEN|S/M ExoPlaybackPlayer.kt and SHSTube PlaybackService both setHandleAudioBecomingNoisy(true); needs a real route change during A.|
|MediaSession|BROKEN|S controller connection → PlaybackService.onGetSession; Robolectric real MediaController connected and played. OS routing unverified.|
|Room favorites|BROKEN|M Library → favorites flow; ApplicationPlaybackTest toggled, exported, removed and restored a favorite.|
|Room playlists|BROKEN|M Library → Create or import → MusicLocalPlaylistScreen → LocalMusicPlaylistPlay; test restored playlist binding and played the restored track offline.|
|Room listening history|BROKEN|M A → listening.sample/flush → MusicLibraryRepository; Room write/read of 9 seconds verified; phone sampling open.|
|Recent|BROKEN|M Library combines recentPlays, distinct last 20; most recent written track returned by production flow.|
|Room downloads|BROKEN|L Music Downloads → library tasks → MusicLocalFiles.lookup; registered completed WAV resolved via qtaudio, duration 120,000 ms.|
|yt-dlp music download|BROKEN|Y song Download → openSong → LinkResolver.resolveSong → songDetails → audio picker → worker. Avoid repeated site calls on misses; fallback to N. Desktop PublicSongTest returned 13 choices including M4A and MP3; 65,536-byte HTTP 206 M4A. Android-host queue completed a shorter song (see below). Initial 103 MB transfer timed out at 100 s. Android Python execution unverified.|
|Cover|BROKEN|Y Android AudioFinisher → bounded artwork → tags. PublicTransferTest downloaded actual YouTube art, AudioTags wrote attached_pic=1 per FFprobe. Android-host queue saved a local cover for fRyhqobl0sk. Phone rendering open.|
|Metadata tags|BROKEN|Y song title/artist → AudioTags; FFprobe confirmed AAC, title and artist in real tagged M4A. Android MP3 encode still open.|
|Zero account walls|WORKS|I Discover and public search invoke anonymous client without account gate; Library uses Room. This is local UI policy, remote restrictions still possible.|

## Phase 3

G dependency: paste → DownloadSheet/LinkResolver → InstagramFetcher.read formerly tried only API then captioned embed, cached null 30 seconds. Adapted G's canonical page attempt and requested-product matching to the sheet and browser. Anonymous requests try public HTML first; signed-in requests try the API first. Misses expire in five seconds, explicit sheet loads refresh. API, network and page results still depend on the site. Notification dependency T: S service → PlaybackNotificationProvider decorates default MediaStyle; JD cannot start transport; Android may replace RemoteViews.

|Item|Verdict|Comparison / path / action|
|---|---|---|
|Instagram native|BROKEN|G dependency above. Live InstagramFetcher recovered public carousel and movie via the native flow. No guarantee for restricted posts.|
|Instagram yt-dlp fallback|BROKEN|Y readVideoFallback requires actual media options, excluding poster-only reels. The site can return a login or restricted page to both readers. No successful live fallback for a failed native reel here.|
|Reels|BROKEN|G video permalink → matchesPermalink rejects poster-only replies. Sample Chunk8-jurw exposed copyright_blocked and no usable video. No working live reel verified.|
|Videos|BROKEN|G item video_versions and manifest variants; live aye83DjauH → MP4 → Media3 AVC, 8,743 ms.|
|Carousels|BROKEN|G fromMedia → requested product's children only → picker. CG0UU3ylXnv returned 10 independent photo choices. Mixed media tested with fixtures.|
|Photos|BROKEN|G image_versions2 or embed image → photo choice → JPEG; actual desktop worker decoded 1440 × 1440.|
|All exposed qualities|BROKEN|G/Y ranked variants → InstagramOptions keeps alternatives per video, deduplicates identical URLs. Multiple variants checked with fixtures only. A public embed may expose just one.|
|Audio-only|BROKEN|G/Y separate audio or extractAudio. Embed URLs with no track metadata could falsely offer audio. Check up to 96 KiB of CDN MP4, bounded to 3 s and 3 probes at once. Suppress extraction for confirmed silent video; unknown remains eligible. Live silent sample verified with FFprobe; audible extraction open.|
|Max-res photo|BROKEN|G ranked images.take(1) per child; 10 choices on actual embed and first JPEG 1440 × 1440.|
|Instagram download|BROKEN|G mediaHeaders per CDN → worker. ApplicationPlaybackTest used LinkResolver → enqueue → production Android engine → Room completed image 348,383 bytes and movie 1,018,102 bytes. CDN encodings can vary.|
|Manual subtitles|BROKEN|N StreamInfo subtitlesOf → sheet → saveCaptions. Real Media3 WebVTT test asset via HTTPS produced 123-byte SRT; manual YouTube language still to verify.|
|Automatic subtitles|BROKEN|N automatic flag → SubtitleFiles -auto. Actual aqz-KE-bpKQ English auto track wrote 80-byte SRT with cues; same-language separation tested in ParallelHttpDownloaderTest.|
|SRT/UTF-8 cleanup|BROKEN|N tracks → L bounded VTT conversion → UTF-8. SubtitleFilesTest covers tags, fillers and repetitions; live output above. Check multilingual render.|
|Multi-language picker|BROKEN|N sheet Captions → task selection → selected(); explicitTracksOverridePreferences and per-file writes tested, UI unchecked.|
|Subtitle defaults|BROKEN|L Settings → Downloads → subtitleLanguages → selected unless explicit opt-out; bn,en restored in production graph and opt-out skips lookup in worker test.|
|Sidecars|BROKEN|S saveCaptions → file → SubtitleSidecars → player configurations; live files above. Confirm phone playback and Off.|
|Soft subs|BROKEN|S/L Embed MP4 → Mp4Subtitles temporary tx3g copy. Real MDN MP4 plus Media3 VTT produced 1,133,131-byte MP4 with H.264 and mov_text per FFprobe. Unsupported layouts retain sidecars.|
|HTTP adaptive 32|BROKEN|L/Y Downloads parts → ParallelHttpDownloader validated ranges and fallback. MDN MP4 1,128,375 bytes. YouTube audio 10,271,496 bytes; also saw intermittent 403 on parallel parts. Retry unfinished ranges once serially after good probe, propagate persistent refusal for refresh.|
|Stream adaptive 32|BROKEN|L DiskHlsDownloader orders segments, halves window on rate limit and recovers gradually. Mux 64 segments → 22,418,060 bytes with verified TS sync. 32 is a ceiling, not a measured simultaneous count.|
|yt-dlp adaptive 32|BROKEN|Y resolves URLs → same HTTP/HLS workers. Actual bundled CLI → YtDlpFormats produced MDN HTTP and Mux HLS 184/288/480/720/1080 heights. Android process path open.|
|Torrent throughput|BROKEN|L regression: bd89b83/16cf7ff LibtorrentManager.attach used TorrentPolicy.torrentConnections() 256/48; 0dd9a3e used downloadParts default 8, maximum 32/8, even 1. Restored original attach on new and resumed torrents. NativeTorrentTest transferred 4,194,335 matching bytes between real loopback sessions with 256 peer limit. Public swarm speed unmeasured.|
|Torrent adaptive 32|MISSING|L libtorrent schedules blocks. There is no 32-part torrent scheduler or mapping to HTTP parts. Reducing the peer budget to imitate this hurt connectivity. Retained native piece scheduling.|
|Pause|BROKEN|L task actions → engine cancellation/part state or torrent checkpoint. Native loopback paused and resumed. Android task interruption open.|
|Resume|BROKEN|L ParallelHttpDownloaderTest confirms completed parts reused and changed resources reset. SegmentedDownloadTest reopens state. Force-stop on phone untested.|
|Retry|BROKEN|L failed task → requeue, adaptive congestion handling. HLS status preserved for link refresh. Intermittent signed URL refusal still a risk.|
|Notification next|BROKEN|S T → ACTION_NEXT → controller.next; PlaybackServiceTest moved One → Two.|
|Previous|BROKEN|S T → ACTION_PREVIOUS → previous; test returned Two → One.|
|Play-pause|BROKEN|S T → ACTION_TOGGLE → prepare/play or pause; test paused a playing WAV.|
|Stop|BROKEN|S T → ACTION_STOP → stopFromNotification → forwarded stop; test emptied queue.|
|Seekbar|BROKEN|S T system scrubber depends on known duration/commands; RemoteViews allows five tap targets, no draggable thumb. Applied paused view, clicked middle target and delivered its service intent: position 60,000 ms. Check system UI.|
|Timestamps|BROKEN|S T tick → elapsed/duration; applied paused view showed 02:00 for 120 s WAV. Check lock-screen updates.|
|White icon|BROKEN|S T recoverBuilder previously set ic_shs_notification only after successful decoration. Set delegate too; posted notification icon and applied title verified.|
|Swipe-dismiss|BROKEN|S/M DefaultMediaNotificationProvider sets a dismissal intent; Metrolist MusicService.onMediaButtonEvent can save the position before ending playback. T uses a custom delete intent → ACTION_DISMISS ignored while playing, cleared queue when paused in the host test. Check Android swipe gesture.|
|All sources|BROKEN|S T shared by local, music, video and transferred browser media. WAV RemoteViews applied; phone controls open for each.|

## Phase 4: native verdict and browser

**Genuine Brave network engine, incomplete integration.** `native/adblock/Cargo.toml` pins `adblock = "=0.14.0"`; crates.io Cargo.lock checksum `1422320b57de88fa31bc1ffcecc2ef36cc10ed0b999d233ba9e300dd6ac32b47`. Initial `app/src/main/jniLibs` ARM64 3,200,592 bytes; ARMv7 2,105,376. `readelf -Ws` on both shows `Java_com_shslabs_shstube_core_data_NativeFilter_install` and `_check`; `strings` shows `adblock-0.14.0/src/filters/network.rs`. Android NativeFilter loads shs_adblock; CachedBrowserAdBlockRepository.publish joins downloaded text, JNI `FilterSet.add_filter_list` → `Engine::new_with_filter_set`; check constructs `Request::new` and calls `check_network_request().should_block()`. Kotlin validates, and parses a subset on native install failure. Unlike B/R, initial Rust explicitly sets `NetworkOnly`, never calls `url_cosmetic_resources` or `use_resources`; mobile JS is SHSTube code. F runs an actual extension, which Android WebView cannot load.

Round 2: `native/adblock/src/lib.rs` now uses default `ParseOptions`, `Engine::use_resources`, `url_cosmetic_resources` and `hidden_class_id_selectors` with exceptions. `readelf -lWs` on both rebuilt ARM binaries shows `_install`, `_check`, `_cosmetics` and 0x4000 LOAD alignment. JNI decisions were exercised on Linux with the same bridge, not an ARM runtime. BrowserSubscriptionsTest with all 18 downloaded texts compiled **127,095** network rules through JNI and **116,426** through the separate Kotlin fallback. The test blocked a real DoubleClick script URL and exempted media and an allowed page. Counts are from a particular snapshot and do not measure ad-removal rates.

|Item|Verdict|Comparison / path / action|
|---|---|---|
|Native ARM64|BROKEN|B/R Browser → shouldInterceptRequest → BrowserRequestFilter → shouldBlock → JNI above. ARM64 rebuilt 3,291,832 bytes. Genuine library; enforcement on phone unverified.|
|Native ARMv7|BROKEN|B/R same path; ARMv7 rebuilt 2,165,648 bytes. Need 32-bit load check.|
|Fallback|BROKEN|R NativeFilter.compile → BrowserFilterEngine.parse on link/install failure. Kotlin network subset verified above. No general cosmetics on x86.|
|EasyList|BROKEN|B/F refreshIfDue → easylist.to truncated at 236,809 bytes. Use Adblock Plus distribution (2,207,121 bytes), original as fallback, retain validated cache and ship GPL snapshot.|
|EasyPrivacy|BROKEN|B/F same origin truncated at 222,662 bytes. Same change; alternate served 1,458,472 bytes.|
|uBlock lists|BROKEN|F had only filters/privacy; old validator rejected some headers. Now supports badware, quick fixes, resource abuse, unbreak and fixed include files (general, mobile, link shorteners, 2020–26), handles known mobile/Chromium branches. Validated 16 uAssets files plus both Easy lists.|
|Full uBO enforcement|MISSING|F bundles uBO 1.75.0 CRX and updates it via Chromium. Android WebView lacks its extension runtime. SHSTube enforces supported network and CSS rules and two scriptlet families. No full procedural filtering, redirect catalog, HTML filtering or zero-ad guarantee.|
|Cosmetics|BROKEN|B/R formerly hard-coded mobile CSS only. NativeFilter.cosmetics → pageRules → BrowserScreen.applyFilters → scoped DOM CSS, up to 4,096 class/ID tokens. Rust tests verified exceptions and host JNI returned mobile selectors. Actual WebView timing open.|
|Scriptlets|BROKEN|B/R formerly no resource catalog. Engine resolves reviewed local json-prune (literal paths) and remove-class/rc; missing scripts stay unavailable. BrowserSubscriptionsTest found adPlacements in mobile resources. Live execution open.|
|m.youtube.com ad removal|BROKEN|B MobileVideoFilter formerly handled initial and Response.json only. Also filter recognized nested player JSON and hide promoted elements. Node tested actual YouTube watch HTML with injected ad fields. Live advertisements unverified.|
|Playback preservation|BROKEN|B scope filter to mobile player, leave streams and captions intact. Node checked both, site scope, repeat injection and switches. Need actual playback with filters on/off.|
|Per-site toggle|BROKEN|B browser menu → setAllowed → enabledFor. Mobile code and native selectors respect exceptions; previously installed page scripts need reload. BrowserOptionsTest changed settings during refresh.|
|Allowlist|BROKEN|B allowedHosts → AndroidBrowserFilterStore SharedPreferences, exact host only. Host test applied exception to script and cosmetics; restart on device open.|
|Media/download exemption|BROKEN|B BrowserRequestFilter bypasses main frame, detected media, Range, known file types and MIME. Workers run outside WebView. Unknown opaque URLs without identifying metadata remain uncertain.|
|YouTube browser background|BROKEN|F/P Bare patches script-visible Document.hidden/visibilityState and WebMediaPlayer permission, Brave tracks playing versus deliberate pause. BrowserScreen previously risked silencing WebView before native lookup. Keep active regular page visible, hand off on leave/stop, pause it only after matching native playback. Inactive/disposed views can still pause or be destroyed.|
|Browser MediaSession|BROKEN|S continueInBackground → audio-only OnlineAudio for YouTube, OnlineVideo for fullscreen PiP or PlayItem for direct sources → service. MediaControllerImplBase.stop() sets STATE_IDLE and can leave playWhenReady set. This blocked handoff even after clearing the queue. Now require a current item for that guard and preserve pending, paused-page, private, muted and active-playback exclusions. Host test verified one handoff; real WebView lifecycle and single audio remain open.|

## Phase 5

|Item|Verdict|Comparison / path / action|
|---|---|---|
|Avatar glow|MISSING|L literal glow conflicts with DESIGN_RULES.md prohibiting decorative blur, shadows and gradients. Implemented accent outline transition when tapping Developer avatar to show/hide links.|
|Motion|BROKEN|L Me LibrarySummary rotates arrow and expands; Developer opens links with short token transitions. Verify device transitions.|
|Stats cards|BROKEN|L Me → LibrarySummary → Room and readable files → shortcuts. Check against disk.|
|Design|BROKEN|L token theme and outline; light/dark, TalkBack and large font unverified.|
|60fps|BROKEN|L no frame measurements. Profile on phone.|
|Reduce Motion|BROKEN|L previously system scale only. Settings → Appearance and content → Reduce motion → reduceMeMotion → Details/LibrarySummary and avatar use no transition/snap. DataStore and JSON restore passed in the Android app graph. Check system scale zero too.|
|Grouped Settings|BROKEN|L Me → SettingsScreen GroupLabel + NavRow → subroutes. Device navigation unverified.|
|Appearance|BROKEN|L appearance route → settings → app theme. Verify persistence.|
|Playback|BROKEN|L PlayerSettingsScreen → prefs → controller; session tests exercised start/seek/queue, phone settings effect open.|
|Downloads slider|BROKEN|L Downloads → Parts per download 1..32 step 1 → settings → worker. Verify new task.|
|Subtitles|BROKEN|L Downloads → Subtitles → save/embed/languages → saveCaptions. Verify actual files.|
|Browser & AdBlock|BROKEN|B/L BrowserPreferences → configure/refresh → repository. Verify engine name, count, toggles and exceptions on device.|
|Music settings|BROKEN|M/L Settings Music → saver and lyrics → OnlineAudioResolver/MusicPlayerScreen; saver restored through JSON. Check stream preference and button visibility.|
|Data/backup/diagnostics|BROKEN|L Settings group → SAF and private crash dialog; verify permissions.|
|JSON backup|BROKEN|L CreateDocument → BackupManager.export; actual graph exported JSON from Room and settings. Verify system file picker.|
|JSON restore|BROKEN|L OpenDocument → BackupManager.import; restored a removed playlist, favorite, 32 parts, bn,en and music saver. Verify file picker and restart.|
|Cache cleaner|BROKEN|L Free up space → storageClean, Music cache → clearMetadataCache; verify no downloaded files lost.|
|Crash logs|BROKEN|L Crash log → read/delete last-crash.txt; needs real uncaught trace.|

## Repair evidence (device verdicts still open)

* B/R/Y/S: [Round 2 APK checks and hashes](MISSION-REPORT.md#round-2-debug-apks). Both packaged ARM libraries matched the NDK-stripped repository inputs (ARM64 3,291,824 bytes, ARMv7 2,165,644), with all three JNI exports and 16 KiB LOAD alignment. All five APKs contained all 18 filter texts, notices and the expected bundled yt-dlp. Their signer differs from the previous local build. Follow step 1 before attempting to install.
* M/N/S: `ApplicationPlaybackTest` on Robolectric API 35 with the production Android graph loaded live Opus for `fRyhqobl0sk` (241,121 ms). After `stop()`, the test observed an empty queue with `playWhenReady=true`; the previous code rejected `continueInBackground`. With `6d039ff`, a supplied regular-tab `PageVideo` event produced one audio item with start position 12,500 ms and loaded Opus. Paused, private, duplicate and later active-player reports produced no item. The real download queue wrote the selected 3,904,094-byte M4A as 3,970,057 bytes after tagging with a local cover. `DownloadTask.toPlayItem` reopened it as AAC, 241,106 ms. This used the host's available extractor path and Android components under Robolectric. Audio output and Android's bundled Python are unverified.
* B/R: The same host run compiled 127,095 network rules from merged app assets through Linux JNI with refresh suppressed. It verified script blocking, the media bypass and allowlisting. Direct JUnit used the app's Gradle test classpath with the changed Kotlin files compiled first. A repeat with the final assembly's data and browser class directories passed the full live test in 83.125 s. The older Gradle app XML records the failure before these changes.
* G: InstagramFetcherTest, InstagramApiTest and InstagramReaderTest cover product selection, resolution, session scoping, a long embed and explicit retry. The original embed regex could overflow the Java stack on a long `contextJSON`; possessive matching avoids that recursion. Several 200 responses had only preview metadata or null context. Other live posts yielded JPEG and H.264 bytes as recorded above.
* F/B: Bare ships enabled filtering from install. SHSTube used to start the WebView with an empty matcher while fetching lists. `AndroidBrowserAdBlockRepository` now prefers validated disk copies, then 18 original gzip-compressed lists in `app/src/main/assets/browser-filters/`. Each decompressed file matched the downloaded source. `NOTICE.txt` credits The EasyList authors (https://easylist.to/) and uBlock Origin uAssets contributors; both distributed under GPL v3 with license included. The first visible page waits up to 5 seconds for local compilation, independent of downloads. Very slow devices can exceed that limit. A later update only recompiles changed contents.
* F/B/R: The first offline test of these new assets found **zero** rules. Android's asset merger expands `.txt.gz` to `.txt`. Opening the packaged name fixed this; all 18 merged texts matched the decompressed originals. Robolectric also threw `IllegalStateException` in `topPrivateDomain` when the OkHttp startup initializer had not set the application context. Native requests now rely on `Request::new` for third-party status. The Kotlin fallback initializes the OkHttp asset context and can fall back to comparing hosts. A direct JUnit run of `ApplicationPlaybackTest` without the native library loaded 116,426 packaged network rules, blocked the script and exempted media and the allowed site. AndroidX Startup is present in the manifest; the host exception does not establish the cause of JD's crash.
* F/P: `node scripts/test-browser-playback.mjs` ran the actual visibility and media-report scripts against controlled DOM events. It reported playback at 12.5 seconds, left it running when hidden with background enabled and reported a pause on explicit handoff or when disabled. No WebView lifecycle was simulated by Node.
* N/Y: `YouTubeSessionTest.streamClientContextIsLimitedToHttpsVideoHosts` and `ParallelHttpDownloaderTest.refusedCdnPartRetriesOnceSeriallyAndStillReportsAnExpiredLink` passed. A second actual 10,271,496-byte transfer followed CDN redirects and received 206 on all four ranges. The simulated 403 tests exercise the retry path separately.

* I/M: Discover bounds initial InnerTubeX requests, falls back on home/search misses to NewPipe then public YouTube results with canonical song IDs and the same queue/download actions. Album, playlist and artist lookup failures now offer retry. Local Quick picks ranks recent listening time and favorites when no service picks exist. Android yt-dlp no longer waits 45 seconds for an engine update then repeats extraction on an unchanged failure.

* S/M: PlayerController.play marks pending before connecting; PlayerScreen displays progress or the rejected request; AppNavHost surfaces connection errors even without a current item. PlaybackService defers unrelated audio dependencies, sets the delegate icon and keeps split audio/captions with scoped headers. Optional application coroutines no longer take down the process on an uncaught failure. This does not identify the original crash.
* Downloads → Listen and open now share validation and only navigate after play dispatch. DownloadTask.toPlayItem supplies the exact local URI even for tracks linked to a catalog. Selected audio reads embedded tags and FileThumb tries embedded cover art on IO.
* N/Y: partial NewPipe results now consult yt-dlp and preserve metadata. VideoDetails.videoStream handles out-of-band split heights, paired audio, live manifests and per-option safe headers for watch and service queues. Null selection surfaces Retry. `ytd-ref` clone completed at `d725d5c`; verified upstream YoutubeDL.kt initPython and execute/ProcessBuilder against the published source.

## JD device test

For the restored catalog: Music → Providers → Search, then Search source on an Audius or Archive shelf. Open track, artist and album cards and refresh. Switch to Library without losing saved entries.

1. Record the installed version, ABI and Android version. Before upgrading, if the app opens: Me → Settings → Data, backup and diagnostics → Crash log → save any trace, then Back up to a file. Keep downloads separately. Install the matching debug APK only if Android accepts an in-place update. If Android refuses it, keep the installed app and data; use a separate test device or emulator. Confirm the new version is `1.4.0-dev-round2` (2). Cold start twice. Check Crash log again and confirm no assistant overlay/settings.
2. Downloads → downloaded MP4 → seek → rotate → PiP → return → lock/unlock. Repeat with audio and a video menu → Listen, including immediately after launch, offline and after moving a file. Check title, cover, error and retry. Try a decoder-pack file.
3. Home → YouTube → search a public video → play → change quality → seek → rotate → PiP → lock. Compare launch time twice with same URL/network. Repeat next/previous, pause/resume, scrub, stop, paused swipe and white icon for local, YouTube, music and browser. Test Bluetooth and unplug.
4. Home → Music → Discover → Home, Charts, Moods & genres, New releases. Search a song → artist, album, playlist → Load more → song → Radio and Related separately. Mini player → Lyrics → shuffle/repeat → Move up. Song options → favorite and add to playlist. Play for 10 seconds and skip. Relaunch → Library → check favorites, recent, playlist; play. Return to Discover → Quick picks. Download M4A and MP3 → inspect tags → airplane mode → replay from Library and Downloads.
5. Paste permitted public reel, video, photo and mixed carousel separately → inspect variants → download picture, audio and video → verify content and dimensions. Paste captioned YouTube MP4 → choose two languages including auto → download → inspect UTF-8 sidecars, select/off in player and inspect embedded tracks externally.
6. Settings → Downloads → Parts per download → 32. Download known HTTP file, HLS, site-engine extraction and permitted Linux torrent → pause, restart, resume → compare bytes; interrupt network and retry. Compare peers and speed on same swarm.
7. Start offline → Me → Settings → Browser and ad blocking. Check nonzero adblock-rust count on each ARM ABI or Kotlin filter engine on x86. Go online → tap engine to refresh. Enable Block ads and trackers, YouTube ad filtering and Browser background playback. Browser → ad-supported page → site controls → change blocking → reload → reverse it → reload. Play a downloaded song, then tap Stop in the notification. Browser → m.youtube.com → play past 12 seconds → Android Home → lock 60 s → notification → resume. Check single audio and position. Repeat after manually pausing, with background disabled and in a private tab. Confirm captions and download survive filtering.
8. Me → expand/collapse Library and Developer → compare totals and open shortcuts. Settings → Appearance and content → Reduce motion → return to Me and repeat. Repeat light/dark, large text, TalkBack, system animations off. Record frame timings. Settings → change Player, Use less data, Lyrics, Downloads subtitles and Appearance → Data, backup and diagnostics → Back up to a file → change → Restore from a file → restart. Clear music catalog cache and Free up space → confirm downloads retained.
