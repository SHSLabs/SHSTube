package com.shslabs.shstube.core.extractor

import android.webkit.CookieManager

internal actual fun youtubeSession(scope: org.koin.core.scope.Scope): YouTubeSession = YouTubeSession { url ->
    // Chromium loads persisted normal-profile cookies lazily. Do not export or duplicate its database.
    CookieManager.getInstance().getCookie(url)
}
