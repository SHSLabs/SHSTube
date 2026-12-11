package com.shslabs.shstube.feature.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** Never emulate privacy by toggling the process-wide CookieManager or clearing the normal profile. */
internal object BrowserPrivateSessions {
    val supported: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    private val references = mutableMapOf<String, Int>()
    private var swept = false

    fun removeAbandonedProfiles() {
        if (swept || !supported) return
        // Profiles from a killed process have no live WebViews and must not be reused.
        val store = ProfileStore.getInstance()
        swept = store.allProfileNames.filter { it.startsWith("qt-private-") && it !in references }
            .all { runCatching { store.deleteProfile(it) }.getOrDefault(false) }
    }

    fun retain(name: String) {
        references[name] = (references[name] ?: 0) + 1
    }

    fun attach(view: WebView, name: String?) {
        if (name == null) return
        check(supported) { "This WebView provider does not support isolated profiles" }
        WebViewCompat.setProfile(view, name)
        references[name] = (references[name] ?: 0) + 1
    }

    fun cookies(view: WebView, name: String?): CookieManager = if (name == null) CookieManager.getInstance()
        else WebViewCompat.getProfile(view).cookieManager

    fun release(name: String?) {
        if (name == null) return
        val remaining = (references[name] ?: 1) - 1
        if (remaining > 0) { references[name] = remaining; return }
        references.remove(name)
        // Delete only after every page and sign-in window using the profile has been destroyed.
        Handler(Looper.getMainLooper()).post {
            if (name !in references && supported && !runCatching { ProfileStore.getInstance().deleteProfile(name) }.getOrDefault(false)) {
                // Let the startup sweep retry provider failures instead of reusing the profile.
                swept = false
            }
        }
    }
}

/** Bounded, memory-only screenshots; no page image or favicon is written to disk. */
internal fun captureBrowserPreview(view: WebView): BrowserTabPreview {
    val favicon = view.favicon
    if (view.width <= 0 || view.height <= 0) return BrowserTabPreview(favicon = favicon)
    val image = runCatching {
        val width = minOf(view.width / 2, 512).coerceAtLeast(1)
        val scale = width.toFloat() / view.width
        val height = (view.height * scale).toInt().coerceAtLeast(1)
        Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565).also {
            val canvas = Canvas(it)
            canvas.scale(scale, scale)
            view.draw(canvas)
        }
    }.getOrNull()
    return BrowserTabPreview(image, favicon)
}
