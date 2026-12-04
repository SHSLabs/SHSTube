# QuickTube redesign implementation plan

Read-only baseline survey; no application code was changed and no Gradle tasks were run. Paths and line numbers below refer to the current checkout.

## 1. Module and package map

- `app/` — Android entry points, `MainActivity`, share flow, navigation host and Koin wiring. It depends on the shared `core:*` and `feature:*` modules (`docs/ARCHITECTURE.md:6-8,37-44`; module includes in `settings.gradle.kts:32-60`).
- `core:model` — shared data models, no Android dependencies; `core:common` — formatting, URL handling, load-state and platform permissions/utilities.
- `core:designsystem` — cross-platform theme, fonts, icons and reusable controls; `core:ui` — shared media cards, thumbnails, and common state/dialog UI.
- `core:navigation` — serializable shared route definitions (`core/navigation/src/commonMain/kotlin/com/edureminder/quicktube/core/navigation/Routes.kt:5-72`).
- `core:database` — Room persistence; `core:datastore` — settings persistence; `core:data` — repository interfaces and platform implementations including library, browser and MediaStore gallery access.
- `core:extractor` — media extraction and web media parsing; `core:ytdlp` — yt-dlp integration; `core:update` — updater; `core:analytics` — coarse anonymous analytics.
- `core:download` — download queue/engine, merge/remux and foreground download work; `core:downloadsheet` — shared format-selection/download sheet; `core:media` — Media3 playback service/controller; `core:playerui` — shared player UI and PiP helpers.
- `feature:home` — Download tab and home/how-to/bulk screens; `feature:search` — search; `feature:video` — online video/channel/playlist pages; `feature:library` — Play tab and downloading screen; `feature:player` — full and mini players; `feature:browser` — WebView, media detection, sites, history and bookmarks; `feature:settings` — settings, appearance and About; `feature:tools` — app uninstaller and utility screens; `feature:gallery` — photos, albums, audio, viewer, editor and gallery player.
- Repository rule: features do not depend on one another; shared behavior belongs in `core:*`, and cross-feature links go through routes wired in the app (`AGENTS.md:30-43`, `docs/ARCHITECTURE.md:35-44`). Core and some features are Kotlin Multiplatform with Android/desktop source sets.

## 2. Theme and design tokens

- Main theme implementation: `core/designsystem/src/commonMain/kotlin/com/edureminder/quicktube/core/designsystem/Theme.kt:37-118,120-158,168-201`. It defines configurable accent palettes, light/dark schemes, optional AMOLED black, optional wallpaper colors, app colors (`QtColors`), typography and shapes.
- Typography uses bundled Plus Jakarta Sans weights 400–800; Material typography styles are customized at `Theme.kt:120-149`. Rounded shapes are 8/12/16/22/28dp at `Theme.kt:152-158`.
- There is no centralized spacing scale in `Theme.kt`; common component dimensions and helpers are in `core/designsystem/.../Components.kt` (e.g. 48dp touch targets, cards, buttons and `VSpace`/`HSpace`), while screen-specific spacing is generally expressed as inline dp values. `LocalBottomBarHeight` is a layout composition local in `Components.kt` (line 203).
- Android uses AndroidX Material 3 through the Compose BOM `2026.02.01` (`gradle/libs.versions.toml:15,59,66`); the catalog does not independently pin AndroidX Material3. Compose Multiplatform Material3 is separately versioned `1.9.0` (`libs.versions.toml:38-40,119`).
- No `DESIGN_RULES.md` exists in the repository; the only `AGENTS.md` is the root one.

## 3. Navigation graph

- Bottom tabs are **Download**, **Play**, **Gallery**, **Settings**, bound to `HomeRoute`, `LibraryRoute`, `GalleryRoute`, `SettingsRoute` in `AppNavHost.kt:104-109`; wide layouts use a nav rail and narrow layouts use the floating bar (`:170-187,442-444`).
- `AppNavHost` starts at `HomeRoute`, applies shared transitions and registers typed `composable<Route>` destinations (`app/src/main/java/com/edureminder/quicktube/navigation/AppNavHost.kt:198-216`). Route declarations and grouping are in `Routes.kt:5-72`.
- Main tab wiring: Home `HomeScreen` and its callbacks `AppNavHost.kt:213-246`; Play/Library `LibraryScreen` `:248-258`; Gallery `GalleryScreen` and album/viewer/editor routes `:260-306`; Settings and its subroutes `:308-341`.
- Other feature wiring includes search/results `:342-359`, video/channel/playlist pages `:360-375`, player and browser/history/bookmarks `:412-431`, plus downloading and tools. The graph is app-owned; features receive callbacks rather than navigating to other feature implementations directly.

## 4. Player and picture-in-picture

- `PlaybackService` (`core/media/src/main/java/com/edureminder/quicktube/core/media/PlaybackService.kt:36-90`) owns the singleton ExoPlayer/Media3 `MediaSession`; it configures stream resolution, decoders, preloading, background playback and session callback. Service registration is in `core/media/src/main/AndroidManifest.xml:7-16`.
- `PlayerController` (`core/media/src/main/java/com/edureminder/quicktube/core/media/PlayerController.kt:56-82,84-164`) connects UI to the session, holds playback state/queue, manages play/seek/skip/shuffle/repeat, history/resume, settings and sleep behavior. Core queue operations are at `:167-218`; shuffle at `:247-250`.
- PiP state is shared in `core/playerui/src/main/java/com/edureminder/quicktube/core/playerui/Pip.kt:23-65`: `wanted`, `videoOnScreen`, ratio, `floating` and `recall`. `shouldPip` checks playback, video/audio-only state, preference, error and API level (`:43-46`). PiP remote actions and receiver are `:67-107`.
- `FloatingPlayerActivity` is a separate-task PiP host (`app/src/main/java/com/edureminder/quicktube/player/FloatingPlayerActivity.kt:36-43`). The PiP button on video and player routes calls `FloatingPlayerActivity.start` from `AppNavHost.kt:360-365,412-416`; leaving the app also starts it when `PipState.wanted` (`MainActivity.kt:101-106`). Gallery has a distinct activity/entry path; see `GalleryPlayerActivity.kt` and `GalleryPlayerScreen.kt`.
- While floating, `VideoPlayerBox` renders a black/artwork placeholder and a **“Show here”** control that increments `PipState.recall` (`core/playerui/src/main/java/com/edureminder/quicktube/core/playerui/VideoPlayerBox.kt:163-169,276-294`). The floating activity observes recall and closes so the video returns to the app (`FloatingPlayerActivity.kt:79-82`).

## 5. Media controls, notification and paused queue behavior

- **Next** appears in the full player and shared video controls (`feature/player/.../PlayerScreen.kt:132-142`; `core/playerui/.../VideoPlayerBox.kt:226-242`). **Shuffle** is on the full player and music player (`PlayerScreen.kt:153-166`; `MusicPlayerScreen.kt:140-142,272-278`). No queue command named **Mix** was found. Gallery audio separately offers Play all/Shuffle (`feature/gallery/.../GalleryScreen.kt:197-208`).
- The service builds a Media3 `MediaSession` but contains no app-authored media notification builder or custom notification actions (`PlaybackService.kt:72-87`). Android/Media3 supplies the session notification and standard transport controls from the player/session state; exact rendering may vary by Android version and device.
- Paused behavior worth preserving/testing: `PlayerController.next()` switches to the next queue item and recovers an idle player but does not call `play()` (`PlayerController.kt:209-218,243-246`), so skipping while paused leaves the new item paused. Position is saved on pause (`:403-405`). No separate custom notification pause branch was found; actual notification interaction should be tested on-device rather than inferred from UI code.

## 6. APK uninstaller (`feature:tools`)

- `AppManagerViewModel` gets installed applications, excludes system apps and QuickTube, maps label/version/install date/APK size, and sorts alphabetically (`feature/tools/src/main/java/com/edureminder/quicktube/feature/tools/ToolsViewModels.kt:187-207`).
- `AppManagerScreen` is a plain scrolling list showing name and metadata with a delete icon; there are no app icons or multi-selection. Tapping the icon launches Android’s `ACTION_DELETE` confirmation; returning reloads the list (`feature/tools/src/main/java/com/edureminder/quicktube/feature/tools/CleanerScreens.kt:154-184`).
- Package visibility on Android 11+ may limit results: this query uses `getInstalledApplications(0)` and I found no `QUERY_ALL_PACKAGES` declaration in the main manifest. Confirm expected scope and Play policy before broadening it.

## 7. Gallery and downloaded images

- Android `GalleryRepository` is `MediaStoreGalleryRepository` bound in `core/data/src/androidMain/kotlin/com/edureminder/quicktube/core/data/AndroidDataModule.kt:9-27`. It queries external MediaStore Files for non-empty image/video/audio rows, pages newest first (120 then 600), observes changes, and uses a media scanner path lookup (`core/data/src/androidMain/kotlin/com/edureminder/quicktube/core/data/MediaStoreGalleryRepository.kt:33-85,87-161,163-180,186-204`).
- `GalleryViewModel` filters the repository list by virtual album/folder and constructs month sections/albums/audio lists on a background dispatcher (`feature/gallery/src/main/java/com/edureminder/quicktube/feature/gallery/GalleryViewModel.kt:30-56`). Grid thumbnails use MediaStore cached thumbnails with an LRU and fallback frame extraction for video (`GalleryThumbnails.kt:58-94`).
- Gallery screen requests full or partial media permissions, loads after access is granted, and explicitly reports partial access (`GalleryChrome.kt:56-86,108-126`; `GalleryScreen.kt:121-123,165-177`).
- Downloaded image options use image MIME/extensions; Android download completion scans the saved file (`core/download/src/androidMain/kotlin/com/edureminder/quicktube/core/download/DownloadEngine.kt:158-172,365-368`). Destination is the configured download directory, with an app-specific fallback if the configured directory is unwritable (`:158-164`). Images can be absent from the gallery if Android does not index/classify the file as an image, the saved location is not exposed through MediaStore, or gallery access is partial/denied. The actual device/path/permission state cannot be established from source alone.

## 8. Browser (`feature:browser`)

- `BrowserScreen` embeds Android WebView, supports address entry, back/reload, JavaScript, media playback, cookies/sign-in, downloads, share/copy/open externally, full-screen video and bulk links (`feature/browser/src/main/java/com/edureminder/quicktube/feature/browser/BrowserScreen.kt:201-263,265-357,436-519`). YouTube video links may be handed to the native video page (`:424-433`).
- Media detection includes page-script video scanning, HTML parsing/native extractors, and network-request sniffing for likely media extensions. Sniffed requests are collected as candidates, not blocked (`BrowserViewModel.kt:164-191,210-217,245-309`; `BrowserScreen.kt:436-444`).
- No ad-blocking/filter list or request-blocking response logic found: `shouldInterceptRequest` observes candidate URLs then returns `null` (`BrowserScreen.kt:436-444`). Popup behavior is restricted, but that is not general ad blocking (`:348-352,449-457`).
- Browser history and bookmarks exist via `BrowserRepository`, `BrowserViewModel`, and `HistoryScreen`/`BookmarksScreen`; sites are also persisted (`BrowserViewModel.kt:77-78,109-117,243-244,325-334`; `Repositories.kt:67-79`).

## 9. Torrent / magnet support

- Repository-wide case-insensitive search for `torrent`, `magnet`, and `libtorrent` returned no matches. No torrent or magnet support is present in this checkout.

## 10. Branding locations

- App label **QuickTube** and share-sheet label are in `app/src/main/res/values/strings.xml:1-4`; QA changes the label to **QuickTube QA** in `app/src/qa/res/values/strings.xml:4`. Manifest obtains app/launcher labels and icons via resources (`app/src/main/AndroidManifest.xml:7-18`).
- Main application ID and namespace: `com.edureminder.quicktube` in `app/build.gradle.kts:21-22,40-41`; QA suffix `.qa` at `:64-70`.
- Launcher assets: adaptive icons reference foreground/background/monochrome drawables at `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml:1-6` (round icon sibling), layered source drawables under `app/src/main/res/drawable/`, and legacy density PNGs under `mipmap-*`.
- About is reached from Settings and implemented in `feature/settings/src/main/java/com/edureminder/quicktube/feature/settings/SubSettingsScreens.kt:192-226`; it shows app name, version, product description, open-source dependencies and a download-rights notice. No developer-name credit or separate “Me” route/screen was found.
- Updater’s default latest-release endpoint is `https://api.github.com/repos/devgalib/QuickTube/releases/latest` (`app/build.gradle.kts:46-50`); FFmpeg pack release base URL is `https://github.com/devgalib/QuickTube/releases/download` (`core/media/build.gradle.kts:91-98`).

## 11. Build configuration

- Debug APK task: `./gradlew :app:assembleDebug` (not run); standard output is under `app/build/outputs/apk/debug/`, with ABI split outputs and a universal APK configured in `app/build.gradle.kts:74-83`.
- ABI filters are `arm64-v8a` and `armeabi-v7a` (`app/build.gradle.kts:51-52`); ABI splits enable those two and a universal APK (`:74-83`).
- SDK values are centrally defined: compileSdk 37, targetSdk 37, minSdk 24 (`build-logic/convention/src/main/kotlin/KotlinAndroid.kt:9-12`; app target is applied by `AndroidApplicationConventionPlugin.kt`).
- No explicit `buildToolsVersion` pin was found in app or build-logic Gradle files.

## 12. Five riskiest redesign unknowns

1. No redesign brief, reference screens, acceptance criteria, or prioritized scope were provided; the intended visual language and what should remain functionally unchanged are unknown.
2. Media notification layouts and PiP lifecycle differ across Android releases/OEMs; source inspection cannot confirm actual device behavior, particularly paused next/notification controls or gallery-player task interactions.
3. The downloaded-image visibility issue is not reproducible from source alone; actual MediaStore rows, MIME classification, selected-media permission state, configured folder and Android version are unknown.
4. Installed-app visibility and uninstall success depend on package visibility, Android confirmation UI and device policy; no device-side test has established whether the current list is complete.
5. Browser requirements are underspecified: ad blocking is absent, but the desired block scope, privacy constraints and site-compatibility expectations are unknown; WebView behavior cannot be verified for every site by reading source.
