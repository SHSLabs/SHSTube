# Browser sign-in

## Google and YouTube in the browser

The Android browser and its transport-backed popup windows share the selected WebView profile, JavaScript, DOM storage, and third-party cookies. Normal-profile cookies are flushed after page loads and when the app pauses/stops; Chromium restores its own cookie database on subsequent starts. Incognito uses its separate profile and is never copied to native extraction.

The user agent follows the installed Chromium version without WebView-specific UA tokens. Desktop mode keeps that same Chromium version, and a popup inherits its opener's exact user agent. Update Android System WebView to get current browser capabilities; advertising a newer engine would not add them. The app disables the package-name `X-Requested-With` header where the installed WebView supports that control. Older providers may not expose it.

User-initiated `window.open` / `target=_blank` flows use `WebViewTransport` so opener messages, POST requests, and cross-origin redirects are not replaced with manual GET loads. The popup may traverse arbitrary HTTP(S) consent/callback URLs; URL naming heuristics do not close it. Nested windows are bounded. Non-gesture popups and external app launches from popups remain blocked. File pickers complete or cancel their callbacks without replacing the OAuth navigation.

YouTube watch pages stay in the browser by default, retaining the website's personalized home, subscriptions, playlists, and account playback when a WebView sign-in succeeds. **Open native player** is an explicit menu action. Native NewPipe HTML-document GET requests may read normal-profile cookies for HTTPS `youtube.com` URLs only. Innertube/mobile/TV API requests retain the extractor's existing authentication behavior. Cookies are refreshed per network hop and are not forwarded to Google account origins, media CDNs, lookalike domains, or HTTP URLs. Extraction-specific cookie values are preserved unless the browser has a value for the same name. Cookie reuse does not implement a personalized native home feed or guarantee authenticated NewPipe playback; those remain subject to the extractor and YouTube protocols. The existing page fetcher continues to use in-page `credentials: 'include'` requests.

**Google can reject embedded WebViews regardless of the user agent.** No Google SDK, Firebase sign-in configuration, API key, or paid service is used for this browser flow. Sign-in help is available on login pages, popup windows, and in Site controls. The external-browser fallback opens the site's origin, not a partially completed OAuth authorization URL. It explicitly warns that external-browser cookies do not transfer into the app, and that external browsing is outside Incognito. There is no simulated success or cookie import from another browser.

## Verification scope

Changes were reviewed statically, including the browser page, module registrations, toolbar/menu actions, tab host callbacks, and private-profile ownership. No Gradle build, compilation, or tests were run. Added regression tests are not evidence of a successful device sign-in. Device checks still needed: Google account/consent redirects and multi-factor challenges, third-party OAuth popup completion, upload cancellation, YouTube account pages/playback, restart persistence, Incognito isolation, and light/dark accessibility.
