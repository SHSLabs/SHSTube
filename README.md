<div align="center">

<img src="docs/screenshots/banner.jpg" alt="SHS Tube: download and play videos and music" width="100%"/>

# SHS Tube

**An all-in-one video and music downloader by SHSLabs, rebuilt from QuickTube.**

Search, browse, download, organize and play media from supported websites in one Android app.

[![CI](https://github.com/shslabs/SHSTube/actions/workflows/ci.yml/badge.svg)](https://github.com/shslabs/SHSTube/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/shslabs/SHSTube?label=download&color=1DD8B8)](https://github.com/shslabs/SHSTube/releases/latest)
[![License: GPL-3.0-or-later](https://img.shields.io/badge/license-GPL--3.0--or--later-6C8CFF)](LICENSE)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)

[**Get SHS Tube**](https://github.com/shslabs/SHSTube/releases/latest) · [Report a bug](https://github.com/shslabs/SHSTube/issues/new/choose) · [Contribute](CONTRIBUTING.md)

</div>

> [!IMPORTANT]
> Download only content you own or have permission to save, and respect the terms and copyright rules of each website. SHS Tube does not bypass DRM and is not affiliated with YouTube, Google, or other media platforms.

## Contents

- [About](#about)
- [Screenshots](#screenshots)
- [Highlights](#highlights)
- [Features](#features)
- [Downloads and storage](#downloads-and-storage)
- [Playback](#playback)
- [Website support](#website-support)
- [Install](#install)
- [Build from source](#build-from-source)
- [Technology](#technology)
- [Privacy and permissions](#privacy-and-permissions)
- [Limitations](#limitations)
- [Contributing](#contributing)
- [Credits](#credits)
- [License](#license)
- [Links](#links)

## About

SHS Tube is SHSLabs' all-in-one video and music downloader for Android. It brings discovery, an ad-filtering browser, downloads, torrents, a media library and playback together instead of sending every task to a separate app. SHS Tube is rebuilt from the QuickTube project, retaining and extending its downloader and player foundations under the SHS Tube name.

The four primary tabs are **Home, Downloads, Me and Settings**. Open the browser, player, gallery, torrent manager and tools from these tabs. For account-free music discovery and your local music library, open **Home → Music**.

SHS Tube is free and open-source software. It supports Android 7.0 (API 24) and newer.

## Screenshots

<table>
  <tr>
    <td><img src="docs/screenshots/01_home.jpg" alt="Home: search, paste a link or share from another app"/></td>
    <td><img src="docs/screenshots/02_formats.jpg" alt="Choose video or audio download formats"/></td>
    <td><img src="docs/screenshots/03_browser.jpg" alt="Built-in browser detecting media on a page"/></td>
    <td><img src="docs/screenshots/04_watch.jpg" alt="Watch page with playback and related media"/></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/05_music.jpg" alt="Music discovery and playback"/></td>
    <td><img src="docs/screenshots/06_themes.jpg" alt="Appearance and theme settings"/></td>
    <td><img src="docs/screenshots/07_light.jpg" alt="SHS Tube in light mode"/></td>
    <td><img src="docs/screenshots/banner.jpg" alt="SHS Tube promotional banner"/></td>
  </tr>
</table>

## Highlights

- Download video and audio from supported sites, playlists and channels.
- Browse pages in the built-in browser, with uBlock-style ad and tracker request filtering.
- Add torrent files or magnet links to the integrated torrent downloader.
- Watch in a floating picture-in-picture window or continue playback in the background.
- Play media with Next, Shuffle and Mix support, live scrubbing and notification controls.
- Keep downloaded files and app data organized, with import support for earlier QuickTube downloads and backups.
- Use a local app uninstaller utility to open Android's uninstall flow for installed apps.

## Features

### Home and discovery

- Search YouTube and supported sites, with suggestions, recent searches and result filters.
- Browse available video, music, playlist and channel pages.
- Open a pasted or shared link directly in the download flow or browser.
- Share a link from another app to SHS Tube and choose a download format.
- Find music and video recommendations, then play an item or queue a collection.
- Access guides for supported services and the torrent manager from Home.

### Music

- In **Discover**, search YouTube Music, browse charts, moods and new releases, or open an artist, album or playlist. No account is required.
- Tap a song to play its collection from that point. Use **Radio** for related tracks and open lyrics in the player when available.
- Keep favorites, playlists, listening history and the playback queue on this device. The player checks for a saved audio file before requesting a stream.
- Use **Download** to choose available audio formats. Supported M4A and MP3 files can include the song title, artist and cover. In **Settings → Music**, choose a lower streaming bitrate, hide lyrics or clear cached catalog data.

### Built-in browser and ad filtering

- Open websites in an in-app browser and sign in to sites when needed.
- Detect media exposed by a page and offer available formats, including audio-only options where available.
- Filter browser requests with Brave's adblock-rust on ARM or a smaller Kotlin matcher elsewhere. The native engine also supplies site and generic CSS selectors and a limited set of bundled scriptlets (`json-prune` literal paths and `remove-class`). WebView cannot run the full uBlock Origin extension. Some ads and unsupported rules remain. Main documents and identified media/download requests are preserved; filtering is browser-scoped and does not alter downloads or player traffic.
- Under **Settings → Browser and ad blocking**, refresh EasyList, EasyPrivacy and uBlock filters, add custom rules, manage site exceptions and control mobile YouTube filtering.
- Continue supported media from regular tabs in the background with Android media controls. Private tabs are excluded.
- Manage sites and browser history, and revisit saved pages.
- Handle supported direct media and streaming page formats through page inspection and media extraction.

### Video and music downloads

- Choose audio or video formats and quality from the available formats for a page.
- Save audio in supported formats such as M4A/AAC or Opus; save video at the qualities offered by the source.
- Download playlists and channels in batches, or select specific items.
- Share links from other apps, paste URLs, or use the browser's detected-media download action.
- Queue downloads for background work, monitor progress and retry interrupted items.
- Set a ceiling of 1–32 parts per download. The app can reduce parallelism for small files, congestion and limited memory. Resumable partial downloads can continue after a pause or interruption.
- Choose manual or automatic captions in multiple languages for supported YouTube videos. The app saves SRT files beside the video and can also embed selectable text in compatible MP4 files. Open **Captions** in the local video player to select a saved track.
- Merge compatible separate audio and video streams locally without re-encoding.
- Receive progress and completion notifications, with download controls available from the notification shade when supported by Android.

### Torrents and magnet links

- Add a `magnet:` link or open a `.torrent` file from the Home torrent screen.
- Track torrent metadata, transfer progress and completion in the torrent manager.
- Completed media is saved with the rest of your downloads. Removing a torrent entry does not remove files already saved.

### Downloads, library and tools

- The Downloads tab shows active tasks and saved media, with search and media-type filters.
- Open, share, rename, move, organize or remove downloaded files.
- Manage local playlists, saved videos, recently played items and playback history.
- Use supported utilities including the recycle bin, deleted-download history, status saver, private vault, storage cleanup, large-file cleanup and the app uninstaller.
- The uninstaller opens Android's standard app removal flow; it does not silently remove other apps.

### Player and listening

- Play local and supported online video or music in the app.
- Use **Next**, **Shuffle** and **Mix** playback/queue actions where a collection provides them.
- Scrub along the playback timeline with live position updates, seek, adjust playback speed and use player gestures.
- Continue audio in the background. **Background play is on by default** and can be changed in player settings.
- Use picture-in-picture (PiP) to keep video visible in a floating window while using other apps.
- Control playback from Android media notifications and lock-screen/media controls, including play/pause and track navigation where supported.
- Resume playback from the previous position and use the queue, repeat and shuffle controls.

### Settings and navigation

The bottom navigation has exactly four primary destinations:

1. **Home** — search, browse, discover media and open torrents.
2. **Downloads** — active downloads and your saved media.
3. **Me** — on-device library totals, shortcuts to saved media and history, app information and project links.
4. **Settings** — downloads, subtitles, playback, notifications, music, browser filtering, storage, backups and privacy.

The app supports dark, AMOLED, light and system theme selection. To view or delete the latest local exception log, open **Settings → Data, backup and diagnostics → Crash log**.

## Downloads and storage

The default public download directory is **`Download/SHSTube`**. You can change the destination in Settings. When files from the older QuickTube installation are present, SHS Tube can import or continue to recognize the legacy `QuickTube` download folder so existing media is not stranded by the folder rename.

SHS Tube also supports exportable app backups. New backup files carry an **`SHSTube`** app marker. Backups marked **`QuickTube`** from the earlier app are recognized for import, allowing compatible saved data to be brought forward. Keep backup files somewhere separate from the device in case it is lost or reset.

## Website support

Media extraction uses a layered approach, selecting the most suitable available source:

1. **NewPipe Extractor** provides native extraction for supported services such as YouTube and other supported platforms.
2. **Page inspection** reads media information exposed by the page running in the built-in browser, including supported player metadata and streaming manifests.
3. **yt-dlp** supplies a broad collection of site extractors for many additional websites.

The available formats depend on the source, the page, region and sign-in requirements. Site owners can change their players at any time, so support can vary. Some sites require signing in through the in-app browser.

To run the on-device site-support test on a connected Android device:

```bash
gradle :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.shslabs.shstube.SiteSupportTest
```

Network-dependent extractor tests are opt-in:

```bash
NETWORK_TESTS=1 gradle :core:extractor:testDebugUnitTest
```

## Install

1. Open [SHS Tube Releases](https://github.com/shslabs/SHSTube/releases/latest) on your Android device.
2. Download the APK that matches your device. The **arm64-v8a** build is suitable for most current Android phones; choose **armeabi-v7a** for compatible 32-bit devices, or use the **universal** APK if you are unsure.
3. Open the downloaded APK. If Android asks, allow your browser or file manager to install unknown apps, then confirm installation.

Releases are signed. For updates to install over an existing copy, that copy must have been signed with the same release key. Download releases only from the official [SHSLabs repository](https://github.com/shslabs/SHSTube).

## Build from source

### Requirements

- JDK 25 for the Gradle daemon (pinned in `gradle/gradle-daemon-jvm.properties`) and JDK 21 for the build toolchain.
- Android SDK with Android API 37 platform/build tools installed and licenses accepted.
- Gradle 9.8.0 available as a direct Gradle binary on your `PATH`.
- Android Studio is optional but useful for SDK management and device deployment.

This project is built with the direct Gradle binary. **Do not invoke `./gradlew`**. The commands below use `gradle` as the executable name; if Gradle is installed elsewhere, use the path to its direct `bin/gradle` executable.

```bash
# Compile and package a debug APK
gradle :app:assembleDebug --console=plain

# Run JVM unit tests
gradle :app:testDebugUnitTest --console=plain

# Run app host tests
gradle :app:testAndroidHostTest --console=plain
```

For a local signed release build, provide the four release signing properties expected by `app/build.gradle.kts` through environment variables or `local.properties`: `RELEASE_KEYSTORE_PATH`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`. Never commit a keystore, signing properties or credentials. Builds without release signing credentials can still produce debug APKs.

The ARM browser filter libraries are checked in. To rebuild them on Linux, install Rust with the `aarch64-linux-android` and `armv7-linux-androideabi` targets, set `ANDROID_NDK_HOME` to your Android NDK directory and run `bash scripts/build-adblock.sh`. This also regenerates the license notices. Other ABIs use the Kotlin matcher.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the module layout and [CONTRIBUTING.md](CONTRIBUTING.md) for the contributor workflow.

## Technology

- **Language and build:** Kotlin, Gradle, Android Gradle Plugin and Kotlin Multiplatform modules.
- **User interface:** Jetpack Compose, Compose Multiplatform and Material 3.
- **Dependency injection:** Koin.
- **Persistence:** Room and DataStore.
- **Playback and media:** AndroidX Media3, ExoPlayer and MediaMuxer-based stream merging/remuxing.
- **Networking and images:** OkHttp and Coil.
- **Extraction:** NewPipe Extractor, yt-dlp through youtubedl-android, and SHS Tube's page media detection.
- **Torrent support:** libtorrent4j.
- **Architecture:** feature modules depend on shared `core` modules; see [the architecture guide](docs/ARCHITECTURE.md).

## Privacy and permissions

SHS Tube does not require an SHS Tube account. Some official builds may include optional anonymous analytics and crash reporting; controls and details are available in the app's privacy settings and [PRIVACY.md](PRIVACY.md). The browser may use site cookies when you sign in. Downloaded media and backups are stored on device or in the destination you select.

Android permissions vary by version and feature. Storage access is used to save or manage media; notification permission is requested on Android 13 and later for download and media notifications; the system folder picker is used where appropriate. Android itself controls unknown-app installation and uninstall confirmation.

## Limitations

- DRM-protected streams are not supported, and SHS Tube does not attempt to bypass DRM.
- Extraction is dependent on each website's current implementation and regional or account restrictions.
- Available formats and quality are determined by the source. Some streams cannot be downloaded or merged by the device.
- Audio is saved in available supported formats; the app does not promise MP3 conversion for every source.
- Subtitle embedding requires an unfragmented MP4 of at most 2 GiB and space for a temporary copy. Saved SRT files remain available if embedding fails. Video clips omit subtitles.
- Browser filters depend on current lists and page behavior. Background playback requires a transferable stream or a supported media page.
- Respect copyright, privacy, platform terms and local law. The user is responsible for having permission to download and use the media they save.

## Contributing

Contributions are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md) before opening a pull request. Report security issues privately as described in [SECURITY.md](SECURITY.md). All changes are reviewed through pull requests to `main`.

## Credits

- **QuickTube** — the original project foundation and codebase from which SHS Tube was rebuilt.
- **Maglev** — a product and feature reference during SHS Tube's development.
- **unslop design rules** by Damir Sokolovsky — the source of design guidance adapted for this project's design system; see [DESIGN_RULES.md](DESIGN_RULES.md).
- **NewPipe Extractor** — extraction support for supported websites.
- [InnerTubeX](https://github.com/MetrolistGroup/innertubex) and **Ktor** — anonymous YouTube Music catalog and lyrics requests.
- [adblock-rust](https://github.com/brave/adblock-rust), **EasyList**, **EasyPrivacy** and **uBlock Origin** — browser network filtering. See the [native dependency notices](app/src/main/assets/adblock-licenses.txt).
- **yt-dlp** and **youtubedl-android** — additional site extraction support.
- **AndroidX, Jetpack Compose, Media3, Room, Navigation, DataStore, Koin, Coil, OkHttp** and **libtorrent4j** — libraries and platform components used by the app.
- **Material Symbols, Simple Icons and the bundled font families** — interface icons, brand marks and typography. Their respective licenses are included with or referenced by the project.

## License

SHS Tube is free software licensed under the **GNU General Public License, version 3 or (at your option) any later version**. See [LICENSE](LICENSE) for the full license text.

## Links

- **YouTube:** [youtube.com/shslabs](https://youtube.com/shslabs)
- **Facebook:** [facebook.com/shslabs](https://facebook.com/shslabs)
- **Instagram:** [instagram.com/shs_shobuj](https://instagram.com/shs_shobuj)
- **GitHub:** [github.com/shslabs](https://github.com/shslabs) · [SHS Tube repository](https://github.com/shslabs/SHSTube)

---

If you find a problem, please [open an issue](https://github.com/shslabs/SHSTube/issues/new/choose) with steps to reproduce it and your Android version. Do not include private URLs, login information, or personal media in a public report.
