# Browser sign-in and assistant build configuration

## Google and YouTube in the browser

The Android browser and its transport-backed popup windows share the selected WebView profile, JavaScript, DOM storage, and third-party cookies. Normal-profile cookies are flushed after page loads and when the app pauses/stops; Chromium restores its own cookie database on subsequent starts. Incognito uses its separate profile and is never copied to native extraction.

The user agent follows the installed Chromium version without WebView-specific UA tokens. Desktop mode keeps that same Chromium version, and a popup inherits its opener's exact user agent. Update Android System WebView to get current browser capabilities; advertising a newer engine would not add them. The app disables the package-name `X-Requested-With` header where the installed WebView supports that control. Older providers may not expose it.

User-initiated `window.open` / `target=_blank` flows use `WebViewTransport` so opener messages, POST requests, and cross-origin redirects are not replaced with manual GET loads. The popup may traverse arbitrary HTTP(S) consent/callback URLs; URL naming heuristics do not close it. Nested windows are bounded. Non-gesture popups and external app launches from popups remain blocked. File pickers complete or cancel their callbacks without replacing the OAuth navigation.

YouTube watch pages stay in the browser by default, retaining the website's personalized home, subscriptions, playlists, and account playback when a WebView sign-in succeeds. **Open native player** is an explicit menu action. Native NewPipe HTML-document GET requests may read normal-profile cookies for HTTPS `youtube.com` URLs only. Innertube/mobile/TV API requests retain the extractor's existing authentication behavior. Cookies are refreshed per network hop and are not forwarded to Google account origins, media CDNs, lookalike domains, or HTTP URLs. Extraction-specific cookie values are preserved unless the browser has a value for the same name. Cookie reuse does not implement a personalized native home feed or guarantee authenticated NewPipe playback; those remain subject to the extractor and YouTube protocols. The existing page fetcher continues to use in-page `credentials: 'include'` requests.

**Google can reject embedded WebViews regardless of the user agent.** No Google SDK, Firebase sign-in configuration, API key, or paid service is used for this browser flow. Sign-in help is available on login pages, popup windows, and in Site controls. The external-browser fallback opens the site's origin, not a partially completed OAuth authorization URL. It explicitly warns that external-browser cookies do not transfer into the app, and that external browsing is outside Incognito. There is no simulated success or cookie import from another browser.

## Assistant key flow

1. A maintainer sets `SHSTUBE_ASSISTANT_KEY` in the build environment, or stores `assistant.api.key` in the root `local.properties`. A nonblank environment value takes precedence. There is no default credential.
2. Alternatively, with `GH_TOKEN` already supplied securely in the environment, run `bash scripts/fetch-assistant-key.sh`. It reads the designated gist's `Agnes.txt` through the authenticated GitHub API. It refuses redirects and truncated/invalid content, never prints the response or credential, and emits only a character-count confirmation on success. Do not supply secret values as command-line arguments or enable credential logging in the calling environment.
3. The script preserves unrelated local properties and atomically replaces `local.properties` with owner-only permissions. Both that file and temporary replacement files are ignored. No network fetch is run implicitly by Gradle.
4. The app's Gradle configuration validates the injected value without including it in diagnostics, escapes it as a Java string, and generates `BuildConfig.ASSISTANT_API_KEY`. If absent, the field is `null`. Treat build outputs and Gradle caches/reports as sensitive; do not publish build scans or diagnostic dumps containing generated configuration.
5. Android dependency injection passes that field to `AssistantApiConfig`. A dedicated OkHttp client has no logging interceptors, browser cookies, or cache. Requests do not follow redirects or automatically retry. Configuration diagnostics redact the credential, raw errors never reach UI, and a response echoing the credential is rejected.
6. The floating bubble and Settings assistant entry open chat directly. There is no user key screen, dialog, storage setting, or setup requirement. A build without a key shows only the existing unavailable-service error when sending. The legacy device-key migration remains in place.

The system prompt locks the assistant to **SHS Tube Assistant by SHS Lab**, and reply filtering also blocks known backend identifiers, including common spacing/punctuation obfuscations. These are defense-in-depth guardrails, not a proof against every possible model-generated encoding or prompt injection.

**Build-time injection prevents source-control and settings exposure; it does not make a bundled Android credential secret from someone inspecting the APK or runtime.** Use a scoped/revocable credential and provider-side usage limits. Full credential secrecy requires a server-side broker, which this local build-time integration does not introduce.

## Verification scope

Changes were reviewed statically, including the browser page, module registrations, toolbar/menu actions, tab host callbacks, and private-profile ownership. No Gradle build, compilation, or tests were run. Added regression tests are not evidence of a successful device sign-in. Device checks still needed: Google account/consent redirects and multi-factor challenges, third-party OAuth popup completion, upload cancellation, YouTube account pages/playback, restart persistence, Incognito isolation, and light/dark accessibility.
