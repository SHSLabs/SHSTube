# Privacy

SHS Tube does not require an account. Your downloads, history, vault, music library, playback queue and settings are stored on your device. Exporting a backup writes a copy of selected data to the location you choose.

## What the official releases collect

Builds configured with Google Firebase can use:

- **Crashlytics**: crash reports (stack trace, device model, Android version, app version) so we can fix crashes.
- **Analytics**: anonymous usage counts, for example "a download started" (video or audio, HTTP or HLS) or "a screen was opened".

We **never** send the URLs you visit or download, video titles, search terms, file names or anything you type to analytics or crash reporting. For downloads we count only the site's domain (for example "tiktok.com"), the country and a short reason code when one fails, so we can see which sites need fixing.

You can turn both off at any time in **Settings → Privacy**. Builds made from source without a Firebase configuration omit these services.

The app also keeps a local record of the most recent uncaught exception, including the date, Android API level, exception classes and stack frames. It omits exception messages. This file stays in private app storage, excluded from Android backups. View or delete it under **Settings → Data, backup and diagnostics → Crash log**.

## Network requests

The app contacts the sites you use, their media and artwork servers, and GitHub for app and yt-dlp updates. Music discovery sends queries and selected catalog or video IDs to YouTube Music without account credentials or browser cookies. When its home or search is unavailable, the app can search YouTube for popular music or the entered query. Lyrics and related tracks are requested when you open them. Playing or downloading a stream may also contact YouTube or a previously saved recording's provider.

Browser filtering starts with bundled filter lists and checks for updates to EasyList and EasyPrivacy from Adblock Plus or EasyList, and uBlock filters from the uAssets GitHub repository. The browser matches requests and, on supported devices, page element IDs and classes on your device. Site exceptions and custom rules are stored locally. Background playback can pass supported media from regular browser tabs to the app player. Private tabs are excluded from this handoff.
