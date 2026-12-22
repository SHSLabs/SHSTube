# Android audit, Round 2

Initial inspection: `main` at `0dd9a3e` vs `16cf7ff` and `bd89b83`. Each row has one verdict. **BROKEN** includes **UNVERIFIED-ON-DEVICE** for every device-dependent row below: JD reports a failure, a specific defect is visible, or execution cannot be established. A shared blocked prerequisite applies to all its child rows. This does not mean each leaf has an independent defect. WORKS requires evidence at the stated boundary. No phone in adb, emulator or crash trace. The earlier local report identifies 1.0.0-dev, not enough to identify JD's 1.4.0-dev binary.

## Upstream key and comparison method

Read outside the checkout under `../refs-r2`; keys in the tables identify the upstream and mechanism used for comparison and proposed adaptation. These are design references; no bulk source imports.

* **M** MetrolistGroup/Metrolist `287f35b` (GPL-3.0), shared `HomeViewModel.kt` (home sections, snapshots, chip continuations, database-related picks), `SearchViewModel.kt`, Android `MusicService.kt` (queue, single player/session and release). **I** MetrolistGroup/innertubex `e190986` (GPL-3.0), `pages/InnerTubePages.kt`, `PageParser.kt`: WEB_REMIX browse/search/next, typed sections, separate item/section/queue continuations, lyrics browse ID.
* **N** TeamNewPipe/NewPipe `da0f329`, `VideoPlaybackResolver.java`, `ListHelper.java`, `Player.java`, `ExtractorHelper.java`; NewPipeExtractor `def4573` `stream/StreamInfo.java` (GPL-3.0): choose among separate, muxed, audio and live streams; individual field extraction may fail without throwing from the whole request. **Y** yausername/youtubedl-android `d725d5c` and published source archive `~/.cache/shs-sdk/ytdlp-src.jar` `YoutubeDL.kt`: initialize Python and zipapp, execute requests in its environment. It resolves formats; it does not drive SHSTube's HTTP worker.
* **S** androidx/media `c2ad13e` (Apache-2.0): `demos/session/.../PlaybackService.kt`, `PlayerActivity.kt` (service owns session, asynchronous controller, session activity), `ForwardingSimpleBasePlayer.java` (delegate available commands), `DefaultMediaNotificationProvider.java` (session actions, chronometer, small icon and delete intent). **P** Brave `BraveYouTubePictureInPictureController.java` tracks playing and interruption state, distinguishes deliberate pause from screen lock.
* **G** Orang-Studio/InstaDownload `888b94d` (GPL-3.0) `InstagramDownloader.kt` / `tryPostPage`: canonical post route, shortcode-derived ID, scan matching JSON script, product children and ranked variants. No copied client identity.
* **B** brave/brave-core `7acf09c` (MPL-2.0) `ad_block_service.cc` (provider/FilterSet and resource updates), `ad_block_engine.cc`, `cosmetic_filters_js_handler.cc` (network decisions plus renderer selectors/resources), `youtube_script_injector_tab_helper.cc` (site-specific event and media handlers). **R** brave/adblock-rust published 0.14.0 `engine.rs`, `lists.rs`. **F** BareBrowser/bare-browser `2afb464`, `third_party/ublock_origin/README.md` (bundled GPL uBlock Origin extension with separately updated lists), `patches/0000047.patch`, `0000048.patch` (script-visible visibility and background permission inside Chromium). WebView does not expose those Chromium extension and Blink APIs.
* **L** local product policy, baseline and actual call sites below. No counterpart for SHSTube assistant removal, settings grouping, avatar or backup in the cited upstreams. Do not attribute those to upstream. For transfers S/N/Y are playback/extraction references only; actual scheduling is local or libtorrent.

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
|Launch/crashes|BROKEN|S app binds on startup; SHSTubeApplication starts Koin, Room, import and background collectors; uncaught errors can end process. No stack to identify JD's exception. Isolate optional work and capture diagnostics.|
|Single Media3 architecture|WORKS|S/M AppNavHost → PlayerController → SessionToken(PlaybackService) → one ExoPlayer via NeighbourPreloader, shared by native sources. Architecture only; actual play fails below.|
|All-source playback|BROKEN|S async connection; controller queues commands but PlayerScreen immediately pops on null current; errors without current are invisible. Compared with bd89b83: main.post now adds a turn, service now eagerly resolves local music/settings dependencies even for local video, checks URIs, changes teardown; same preloader/forwarder. Remove unrelated startup dependencies and synchronize navigation, expose failure. No proven single phone cause.|
|YouTube play/no crash|BROKEN|N Home → YouTube → VideoViewModel.play → OnlineVideo.resolvedItem ignores split-only outside 361–720 in auto; null silently returns. Accept available streams and show failures.|
|YouTube speed|BROKEN|N extractor caches; MediaRepositoryImpl caches canonical URLs, but unusable results survive and retries can repeat extraction. Watch code mostly predates overhaul. Measure/avoid duplicate work; no latency trace.|
|Resolution|BROKEN|N VideoScreen → play(height) → HTTP choices; blocked at start. Preserve paired audio on changes.|
|Seek|BROKEN|S player seek → PlayerController → forwarded bounded handleSeek; no running transport to verify.|
|Rotation|BROKEN|S VideoScreen surface → retained service, Activity configuration changes; verify position after playback repair.|
|PiP|BROKEN|S/P video → FloatingPlayerActivity → pipParams; depends on current video and OS permission. Test return/lock.|
|Native background|BROKEN|S service with mediaPlayback permission needs actual active media; verify lock and resume.|
|Downloaded video|BROKEN|S Downloads tap → LibraryViewModel.open → playNow → controller → PlayerScreen; controller can still be connecting. Wait for actual start/error.|
|Downloaded audio/Listen|BROKEN|S Downloads → Listen navigates before async file validation; play swallows errors. Use same completion path as tap.|
|Thumbnails|BROKEN|L Downloads row reads task.thumbnail or local preview; imported audio may have none. Check embedded artwork and offline fallback.|
|Metadata|BROKEN|S task → PlayItem → MediaMetadata title/artwork; rescanned files can have filename only. Read local tags where available.|
|Decoder fallback|BROKEN|S service sets extension mode and decoder fallback; optional FFmpeg video pack/device codecs unverified. Check unsupported format and fallback.|
|Crash log|BROKEN|L Application installs uncaught handler → noBackupFilesDir/last-crash.txt → Settings crash log read/delete. Native kills/ANR outside scope; need actual trace.|
|NewPipeExtractor|BROKEN|N StreamInfo can return partial results. details currently falls through to Y only on exception. Validate streams.|
|yt-dlp|BROKEN|Y init → installBundledEngine → extract; fromUniversal loses page headers; host bundled engine timed out on public YouTube API. Preserve request context and verify real extraction.|

## Phase 2

Discovery dependency D: Home → Music → DiscoverMusic → TubeCatalog.page uses I anonymous client. On failed request UI shows generic retry, no independent feed. Live POST `FEmusic_home` timed out here; JD reports no fetch. Use bounded requests, another real source where possible and an actionable retry. Playback dependency A: song → saveQueueMetadata → AppNavHost.playSongs → MusicPlayback.item → qtaudio → OnlineAudioResolver → details → shared S transport above. No audio without resolved media.

|Item|Verdict|Comparison / path / action|
|---|---|---|
|B1–B4 provider home|WORKS|L/M regression: 0dd9a3e removed VM and HomeModule binding. Restored 16cf7ff code: MusicHome → Providers → ProviderMusic → MusicViewModel.refresh → MusicRepository.home → Audius/Archive sections. Entry restored; remote results unverified.|
|Provider search and artist/album entry|WORKS|L/M regression: 0dd9a3e removed Android callers. Restored 16cf7ff cards and openMusicSearch/openMusicSourceSearch → AppNavHost MusicSearchRoute/MusicArtistRoute/MusicAlbumRoute → details. Navigation trace only.|
|InnerTubeX home|BROKEN|I/M D → home() with only successful five-minute memory cache; no fallback.|
|Quick Picks|BROKEN|M listens to related history; DiscoverMusic rebrands first twelve home songs if shelf missing. Use actual picks or history-based recommendations.|
|Charts|BROKEN|I D → charts() → FEmusic_charts; blocked by D.|
|Moods & genres|BROKEN|I D → moodsAndGenres → Browse(id,params); blocked by D.|
|New releases|BROKEN|I D → browsePage(FEmusic_new_releases_albums); verify live response.|
|Artists|BROKEN|I D → artistPage.sections, null becomes empty. Expose failed lookup.|
|Albums|BROKEN|I D → albumPage songs + sections → moreItems; same null issue.|
|Online playlists|BROKEN|I D → playlistPage items → moreItems; same null issue.|
|Radio|BROKEN|I song Radio → watchQueue RDAMVM + moreQueue; needs D.|
|Related|BROKEN|I previously missing; song → Related → watchQueue.relatedBrowseId → browsePage and continuation. Needs live ID and endpoint check.|
|Live search|BROKEN|I/M query → 350 ms → searchPage, moreSearchResults. D can leave no results. Add independent search fallback.|
|Lyrics|BROKEN|I expanded player → lyricsForVideo → next/lyrics browse; needs A and provider coverage.|
|HQ audio|BROKEN|N/Y A → highest positive bitrate unless saver. Header loss and details failures affect A.|
|Background audio|BROKEN|M/S A → service wake lock; verify after A.|
|Mini player|BROKEN|M AppNavHost MiniPlayer depends on current; no visibility on failed A.|
|Expanded player|BROKEN|M Mini → PlayerRoute → MusicPlayerScreen backs out if no current. Handle pending/error.|
|Shuffle|BROKEN|M/S expanded → setShuffle → session; blocked A.|
|Repeat|BROKEN|M/S expanded → setRepeat off/all/one → session; blocked A.|
|Queue reorder|BROKEN|M expanded → Move up → moveInQueue → Media3 + queue writer; blocked A.|
|Audio focus|BROKEN|S service setAudioAttributes(handleAudioFocus=true); needs active A and interruption check.|
|Bluetooth|BROKEN|S MediaSession buttons → forwarded seek/play; needs headset test.|
|Headset unplug|BROKEN|S setHandleAudioBecomingNoisy(true); needs route change test.|
|MediaSession|BROKEN|S controller connection → PlaybackService.onGetSession; JD reports no sources play. Check service diagnosis above.|
|Room favorites|BROKEN|M Library → favorites flow; song options depend on D and saved metadata. Verify toggle/relaunch.|
|Room playlists|BROKEN|M Library → Create or import → MusicLocalPlaylistScreen → LocalMusicPlaylistPlay; verify persisted entries and A.|
|Room listening history|BROKEN|M A → listening.sample/flush → MusicLibraryRepository; blocked A.|
|Recent|BROKEN|M Library combines recentPlays, distinct last 20; needs listening writes.|
|Room downloads|BROKEN|L Music Downloads → library tasks → MusicLocalFiles.lookup; JD cannot create task from D.|
|yt-dlp music download|BROKEN|Y song Download → openSong → LinkResolver/audio picker → worker. Blocked by D and site resolution. Provide alternate discovery/format route.|
|Cover|BROKEN|Y Android AudioFinisher → bounded artwork → tags; no successful file from above to inspect.|
|Metadata tags|BROKEN|Y song title/artist → AudioTags; verify converted and native output.|
|Zero account walls|WORKS|I Discover and public search invoke anonymous client without account gate; Library uses Room. This is local UI policy, remote restrictions still possible.|

## Phase 3

G dependency: paste → DownloadSheet/LinkResolver → InstagramFetcher.read formerly tried only API then captioned embed, cached null 30 seconds. Adapted G's canonical page attempt and requested-product matching to the sheet and browser. Anonymous requests try public HTML first; signed-in requests try the API first. Misses expire in five seconds, explicit sheet loads refresh. API, network and page results still depend on the site. Notification dependency T: S service → PlaybackNotificationProvider decorates default MediaStyle; JD cannot start transport; Android may replace RemoteViews.

|Item|Verdict|Comparison / path / action|
|---|---|---|
|Instagram native|BROKEN|G dependency above; direct public HTML GET returned 200 here, not proof of media.|
|Instagram yt-dlp fallback|BROKEN|Y readVideoFallback requires media options and excludes poster-only reels; no live success. Check after G.|
|Reels|BROKEN|G video permalink → matchesPermalink rejects poster; blocked G.|
|Videos|BROKEN|G item video_versions and manifest variants; blocked G.|
|Carousels|BROKEN|G fromMedia child list → picker; blocked G.|
|Photos|BROKEN|G item image_versions2 → picker; blocked G.|
|All exposed qualities|BROKEN|G ranked variants → format choices; blocked G.|
|Audio-only|BROKEN|G/Y separate audio or extractAudio conversion; blocked G.|
|Max-res photo|BROKEN|G ranked images.take(1); blocked G.|
|Instagram download|BROKEN|G mediaHeaders per CDN → worker; needs actual selected bytes.|
|Manual subtitles|BROKEN|N subtitlesOf → sheet → saveCaptions; needs real caption URLs.|
|Automatic subtitles|BROKEN|N automatic flag → SubtitleFiles -auto; verify same language collision.|
|SRT/UTF-8 cleanup|BROKEN|N VTT → SubtitleFiles → SRT, bounded response; verify Unicode/tags on actual captions.|
|Multi-language picker|BROKEN|N sheet Captions → task selection → selected(); verify multiple stored.|
|Subtitle defaults|BROKEN|L Settings Downloads subtitleLanguages → selected unless explicit opt-out; verify following tasks.|
|Sidecars|BROKEN|S saveCaptions → file → SubtitleSidecars → player configurations; needs playing local file.|
|Soft subs|BROKEN|S Embed MP4 → Mp4Subtitles temporary tx3g copy only compatible MP4s; verify with player.|
|HTTP adaptive 32|BROKEN|L Downloads parts → ParallelHttpDownloader range plan/backoff; verify server 206, fallback and bytes.|
|Stream adaptive 32|BROKEN|L DiskHlsDownloader orders segments and adapts window; verify actual playlist.|
|yt-dlp adaptive 32|BROKEN|Y resolves URLs → same HTTP/HLS workers, no separate Python transfer scheduler. Verify formats.|
|Torrent throughput|BROKEN|L regression in peer budget fixed: bd89b83/16cf7ff LibtorrentManager.attach used TorrentPolicy.torrentConnections() 256/48; changed to downloadParts default 8, maximum 32/8, even 1. Restored original attach for both new and resumed torrents. Actual speed unmeasured.|
|Torrent adaptive 32|BROKEN|L libtorrent schedules blocks; peer count is not parallel pieces. Bound work separately from peer budget.|
|Pause|BROKEN|L task actions → engine cancellation/part state or torrent checkpoint; verify no data loss.|
|Resume|BROKEN|L multipart lengths / torrent resume data; verify process restart and output.|
|Retry|BROKEN|L failed task → requeue, adaptive congestion handling; signed links require fresh resolution.|
|Notification next|BROKEN|S T → ACTION_NEXT → controller.next.|
|Previous|BROKEN|S T → ACTION_PREVIOUS → previous.|
|Play-pause|BROKEN|S T → ACTION_TOGGLE → prepare/play or pause.|
|Stop|BROKEN|S T → ACTION_STOP → stopFromNotification.|
|Seekbar|BROKEN|S T system scrubber depends on known duration/commands; custom view has five seek targets only.|
|Timestamps|BROKEN|S T tick → elapsed/duration; verify paused display.|
|White icon|BROKEN|S T recoverBuilder sets ic_shs_notification only after successful decoration; configure delegate too.|
|Swipe-dismiss|BROKEN|S T delete intent → ACTION_DISMISS when paused; verify OEM behavior.|
|All sources|BROKEN|S T shared by local, music, video and transferred browser media only. Verify each.|

## Phase 4: native verdict and browser

**Genuine Brave network engine, incomplete integration.** `native/adblock/Cargo.toml` pins `adblock = "=0.14.0"`; crates.io Cargo.lock checksum `1422320b57de88fa31bc1ffcecc2ef36cc10ed0b999d233ba9e300dd6ac32b47`. Initial `app/src/main/jniLibs` ARM64 3,200,592 bytes; ARMv7 2,105,376. `readelf -Ws` on both shows `Java_com_shslabs_shstube_core_data_NativeFilter_install` and `_check`; `strings` shows `adblock-0.14.0/src/filters/network.rs`. Android NativeFilter loads shs_adblock; CachedBrowserAdBlockRepository.publish joins downloaded text, JNI `FilterSet.add_filter_list` → `Engine::new_with_filter_set`; check constructs `Request::new` and calls `check_network_request().should_block()`. Kotlin validates, and parses a subset on native install failure. Unlike B/R, initial Rust explicitly sets `NetworkOnly`, never calls `url_cosmetic_resources` or `use_resources`; mobile JS is SHSTube code. F runs an actual extension, which Android WebView cannot load.

|Item|Verdict|Comparison / path / action|
|---|---|---|
|Native ARM64|BROKEN|B/R Browser → shouldInterceptRequest → shouldBlock → JNI above. Library genuine; enforcement on JD device unverified.|
|Native ARMv7|BROKEN|B/R same path and ELF evidence; need 32-bit load check.|
|Fallback|BROKEN|R NativeFilter.compile → BrowserFilterEngine.parse on link/install failure; subset only, verify on x86.|
|EasyList|BROKEN|B refreshIfDue → easylist.to truncated here after 236809 bytes; mirror delivered 2207121. Add alternate distribution.|
|EasyPrivacy|BROKEN|B same origin truncated at 222662 bytes. Keep last good and use mirror.|
|uBlock lists|BROKEN|F only filters/privacy subscribed; missing badware, quick fixes, resource abuse and unbreak. Live GETs all six 200 but header validator rejects some. Expand and validate.|
|Full uBO enforcement|MISSING|F Chromium extension API unavailable in WebView. Implement supported rules and document remaining gaps.|
|Cosmetics|MISSING|B/R no native selector delivery, only hard-coded mobile CSS. Compile all and apply scoped selectors.|
|Scriptlets|MISSING|B/R no resource catalog or injection from native engine. Use reviewed bundled resources only.|
|m.youtube.com ad removal|BROKEN|B MobileVideoFilter covers initial and Response.json only, misses other response paths; JD still sees ads. Extend scoped coverage.|
|Playback preservation|BROKEN|B mobile code must leave content/captions intact; check real site with filters on/off.|
|Per-site toggle|BROKEN|B browser menu → setAllowed → enabledFor; injected scripts can outlive switch until reload. Test reload.|
|Allowlist|BROKEN|B allowedHosts persists via store; check parent/subdomains and restart.|
|Media/download exemption|BROKEN|B local shouldBlock bypasses recognized MEDIA/DOCUMENT; unknown signed URLs need check. Download workers outside WebView.|
|YouTube browser background|BROKEN|F/P BrowserScreen visibility hooks + continueInBackground require fresh playing report; onPause/visibility and failed native lookup risk silence. Preserve live page until handoff ready.|
|Browser MediaSession|BROKEN|S handoff → OnlineVideo or direct PlayItem → service; unsupported/private pages excluded. Verify position and single audio.|

## Phase 5

|Item|Verdict|Comparison / path / action|
|---|---|---|
|Avatar glow|MISSING|L MeScreen static jd_avatar. Design bans blur, gradients, infinite animation; use token accent outline feedback.|
|Motion|BROKEN|L Me LibrarySummary toggle rotates arrow and expands; verify device transitions.|
|Stats cards|BROKEN|L Me → LibrarySummary → Room and readable files → shortcuts. Check against disk.|
|Design|BROKEN|L token theme and outline; light/dark, TalkBack and large font unverified.|
|60fps|BROKEN|L no frame measurements. Profile on phone.|
|Reduce Motion|BROKEN|L Compose follows system animator scale; no independent switch. Verify scale zero.|
|Grouped Settings|BROKEN|L Me → SettingsScreen GroupLabel + NavRow → subroutes. Device navigation unverified.|
|Appearance|BROKEN|L appearance route → settings → app theme. Verify persistence.|
|Playback|BROKEN|L PlayerSettingsScreen → prefs → controller; transport blocked.|
|Downloads slider|BROKEN|L Downloads → Parts per download 1..32 step 1 → settings → worker. Verify new task.|
|Subtitles|BROKEN|L Downloads → Subtitles → save/embed/languages → saveCaptions. Verify actual files.|
|Browser & AdBlock|BROKEN|L BrowserPreferences → configure/refresh → repository; list failures above.|
|Music settings|BROKEN|L Settings Music → saver and lyrics → OnlineAudioResolver/MusicPlayerScreen; blocked A.|
|Data/backup/diagnostics|BROKEN|L Settings group → SAF and private crash dialog; verify permissions.|
|JSON backup|BROKEN|L CreateDocument → BackupManager.export; verify written JSON on device.|
|JSON restore|BROKEN|L OpenDocument → BackupManager.import; verify persisted settings and music rows.|
|Cache cleaner|BROKEN|L Free up space → storageClean, Music cache → clearMetadataCache; verify no downloaded files lost.|
|Crash logs|BROKEN|L Crash log → read/delete last-crash.txt; needs real uncaught trace.|

## Repair evidence (device verdicts still open)

* G: InstagramFetcherTest, InstagramApiTest and InstagramReaderTest: 39 tests passed, including selection of only the requested carousel, resolution, session scoping, a long embed and explicit retry. The original embed regex could overflow the Java stack on a long `contextJSON`; possessive matching avoids that recursion. Public post/reel HTML samples HTTP 200, but one showed only Open Graph preview data, one embed had null context and others lacked the requested product. No successful live Instagram file confirmed.

* I/M: Discover bounds initial InnerTubeX requests, falls back on home/search misses to NewPipe then public YouTube results with canonical song IDs and the same queue/download actions. Album, playlist and artist lookup failures now offer retry. Local Quick picks ranks recent listening time and favorites when no service picks exist. Android yt-dlp no longer waits 45 seconds for an engine update then repeats extraction on an unchanged failure.

* S/M: PlayerController.play marks pending before connecting; PlayerScreen displays progress or the rejected request; AppNavHost surfaces connection errors even without a current item. PlaybackService defers unrelated audio dependencies, sets the delegate icon and keeps split audio/captions with scoped headers. Optional application coroutines no longer take down the process on an uncaught failure. This does not identify the original crash.
* Downloads → Listen and open now share validation and only navigate after play dispatch. DownloadTask.toPlayItem supplies the exact local URI even for tracks linked to a catalog. Selected audio reads embedded tags and FileThumb tries embedded cover art on IO.
* N/Y: partial NewPipe results now consult yt-dlp and preserve metadata. VideoDetails.videoStream handles out-of-band split heights, paired audio, live manifests and per-option safe headers for watch and service queues. Null selection surfaces Retry. `ytd-ref` clone completed at `d725d5c`; verified upstream YoutubeDL.kt initPython and execute/ProcessBuilder against the published source.

## JD device test

For the restored catalog: Music → Providers → Search, then Search source on an Audius or Archive shelf. Open track, artist and album cards and refresh. Switch to Library without losing saved entries.

1. Record version/ABI and Android version. Upgrade preserving data. Cold start twice. Me → Settings → Data, backup and diagnostics → Crash log; capture stack before deleting if any. Check no assistant overlay/settings.
2. Downloads → downloaded MP4 → seek → rotate → PiP → return → lock/unlock. Repeat with audio and a video menu → Listen, including immediately after launch, offline and after moving a file. Check title, cover, error and retry. Try a decoder-pack file.
3. Home → YouTube → search a public video → play → change quality → seek → rotate → PiP → lock. Compare launch time twice with same URL/network. Repeat next/previous, pause/resume, scrub, stop, paused swipe and white icon for local, YouTube, music and browser. Test Bluetooth and unplug.
4. Home → Music → Discover → Home, Charts, Moods & genres, New releases. Search a song → artist, album, playlist → Load more → song → Radio. Mini player → Lyrics → shuffle/repeat → Move up. Song options → favorite and add to playlist. Relaunch → Library → check favorites, recent, playlist; play. Download M4A and MP3 → inspect tags → airplane mode → replay.
5. Paste permitted public reel, video, photo and mixed carousel separately → inspect variants → download picture, audio and video → verify content and dimensions. Paste captioned YouTube MP4 → choose two languages including auto → download → inspect UTF-8 sidecars, select/off in player and inspect embedded tracks externally.
6. Settings → Downloads → Parts per download → 32. Download known HTTP file, HLS, site-engine extraction and permitted Linux torrent → pause, restart, resume → compare bytes; interrupt network and retry. Compare peers and speed on same swarm.
7. Browser settings → refresh lists → record engine, count and time on both ARM ABIs and x86. Browser → ad-supported page → site exception → reload → remove exception → reload. Repeat m.youtube.com → play → Home → lock 60 s → notification → resume. Verify pause stays paused, private tab isolation, captions and download.
8. Me → expand/collapse → compare totals and open shortcuts. Repeat light/dark, large text, TalkBack, system animations off. Record frame timings. Settings → change playback, music, subtitle and appearance → save JSON → change → restore → restart. Clear cache → confirm downloads retained.
