package com.shslabs.shstube.core.extractor

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings

internal actual fun instagramSession(scope: org.koin.core.scope.Scope): InstagramSession {
    val context = scope.get<Context>()
    return object : InstagramSession {
        private val userAgent by lazy {
            WebSettings.getDefaultUserAgent(context).replace("; wv)", ")")
                .replace(Regex("""Version/\d+(\.\d+)* """), "")
        }

        override fun headersFor(url: String): Map<String, String> = buildMap {
            put("User-Agent", userAgent)
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        }
    }
}
