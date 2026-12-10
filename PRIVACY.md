# Privacy

QuickTube has no accounts and no servers of its own. Your downloads, history, vault and settings stay on your device.

## What the official releases collect

Builds published on the [Releases page](https://github.com/devgalib/QuickTube/releases) include Google Firebase:

- **Crashlytics**: crash reports (stack trace, device model, Android version, app version) so we can fix crashes.
- **Analytics**: anonymous usage counts, for example "a download started" (video or audio, HTTP or HLS) or "a screen was opened".

We **never** send the URLs you visit or download, video titles, search terms, file names or anything you type to analytics or crash reporting. For downloads we count only the site's domain (for example "tiktok.com"), the country and a short reason code when one fails, so we can see which sites need fixing. The optional Assistant sends messages to its external chat service only when you send or retry, as described below.

You can turn both off at any time in **Settings → Privacy**. Builds made from source without a Firebase configuration collect nothing.

## Network requests

To work, the app talks directly to the sites you use (YouTube, the pages you open in the browser, the media servers they point to)
and to GitHub to update the yt-dlp engine and to check for new app versions (this request only reveals your IP address to GitHub). These requests go from your device to those services; they are not routed through us.

## Optional in-app Assistant

**Settings → SHS Tube Assistant** opens SHS Tube Assistant by SHS Lab. Chat is optional and requires your own API key, entered in **API key settings**. Sending or retrying a message sends the current conversation and the Assistant's instructions directly to `https://apihub.agnes-ai.com/v1/chat/completions`. The service receives your IP address and your API key for authentication and may retain or process requests under its own policies. Do not send credentials or sensitive personal information in chat.

The app keeps conversation history only in process memory, not in files, exported backups, analytics, or an account. History is cleared by **New chat** or when the app process ends. There is no account or cloud synchronization. The Assistant cannot inspect or control your downloads, browser, player, library, or device.

Your API key is stored in the existing private Preferences DataStore on this device. It is not encrypted separately from the app's other settings. It is excluded from app-exported backups; the settings DataStore directory is also excluded from Android cloud backups and device transfers. Clear the key field and save to remove it.
