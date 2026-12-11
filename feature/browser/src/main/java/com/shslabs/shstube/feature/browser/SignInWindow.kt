package com.shslabs.shstube.feature.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.designsystem.QtIconButton
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing

/** Use the installed Chromium version rather than advertising a newer engine than the device has. */
internal fun browserUserAgent(webViewUa: String): String =
    webViewUa.replace("; wv)", ")").replace(Regex("""Version/\d+(\.\d+)* """), "")

internal fun desktopBrowserUserAgent(mobileUa: String): String {
    val chrome = Regex("""Chrome/[\d.]+""").find(mobileUa)?.value ?: return browserUserAgent(mobileUa)
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
}

/** Settings shared by the page and OAuth windows. Chromium restores its persisted cookie store automatically. */
@SuppressLint("SetJavaScriptEnabled")
internal fun WebView.applyBrowserSettings(privateProfileName: String? = null, userAgent: String? = null) {
    BrowserPrivateSessions.attach(this, privateProfileName)
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.userAgentString = userAgent ?: browserUserAgent(settings.userAgentString)
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    settings.setSupportMultipleWindows(true)
    settings.javaScriptCanOpenWindowsAutomatically = false
    BrowserPrivateSessions.cookies(this, privateProfileName).apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(this@applyBrowserSettings, true)
    }
    // Do not add the app package to requests on providers that expose this compatibility control.
    if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
        WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
    }
    // Do not replay cookies manually or rewrite SameSite/Secure flags; leave redirect semantics to Chromium.
}

/** Used for sign-in help only; a popup's redirect chain must never depend on URL-name heuristics. */
internal fun isSignInUrl(url: String): Boolean {
    val u = url.lowercase()
    val host = Urls.host(u).orEmpty()
    return host.startsWith("accounts.") || host.startsWith("login.") || host.startsWith("auth.") || host.startsWith("sso.") ||
        host == "appleid.apple.com" || (host == "facebook.com" || host.endsWith(".facebook.com")) &&
        ("/dialog/" in u || "/login" in u || "oauth" in u) ||
        listOf("oauth", "/login", "/signin", "/sign-in", "/sign_in", "/auth", "/connect/", "openid").any { it in u } ||
        u.substringAfter(host).let { path -> listOf("google", "facebook", "apple", "twitter", "microsoft").any { it in path } }
}

internal fun isGoogleAccountUrl(url: String): Boolean = runCatching {
    val uri = java.net.URI(url)
    uri.scheme.equals("https", true) && uri.host.equals("accounts.google.com", true)
}.getOrDefault(false)

internal fun isWebNavigation(url: String): Boolean = runCatching {
    val uri = java.net.URI(url)
    (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) && !uri.host.isNullOrBlank()
}.getOrDefault(false)

/** Never transfer an OAuth authorization URL/state to another cookie store; open the original site instead. */
internal fun openBrowserSignInFallback(context: Context, siteUrl: String) {
    val origin = runCatching {
        val uri = java.net.URI(siteUrl)
        if (isWebNavigation(siteUrl)) java.net.URI(uri.scheme, null, uri.host, uri.port, "/", null, null).toString() else null
    }.getOrNull() ?: "https://www.youtube.com/"
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(origin)).addCategory(Intent.CATEGORY_BROWSABLE)
    // Exclude this app so its own deep-link handler cannot loop back into the embedded browser.
    val browserQuery = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/"))
        .addCategory(Intent.CATEGORY_BROWSABLE)
    val browsers = context.packageManager.queryIntentActivities(browserQuery, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        .filter { it.activityInfo.packageName != context.packageName && it.activityInfo.exported }
        .distinctBy { it.activityInfo.packageName }
        .map { Intent(intent).setPackage(it.activityInfo.packageName) }
    if (browsers.isEmpty()) {
        Toast.makeText(context, "No external browser available", Toast.LENGTH_SHORT).show()
        return
    }
    val chooser = Intent.createChooser(browsers.first(), "Open site in browser")
    if (browsers.size > 1) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, browsers.drop(1).toTypedArray())
    runCatching { context.startActivity(chooser) }
        .onFailure { Toast.makeText(context, "Could not open external browser", Toast.LENGTH_SHORT).show() }
}

/** Real WebViewTransport windows preserve window.opener, postMessage, and POST/redirect consent flows. */
internal class SignInWindows(
    private val context: Context,
    private val privateProfileName: String? = null,
    private val fileChooser: BrowserFileChooser,
    private val onClosed: () -> Unit,
    private val onChange: (WebView?) -> Unit,
) {
    private val windows = mutableListOf<WebView>()
    private var active = true
    var current: WebView? = null
        private set
    var currentUrl by mutableStateOf("")
        private set

    fun open(opener: WebView, resultMsg: Message?): Boolean {
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        if (!active || windows.size >= 4) return false
        val window = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            applyBrowserSettings(privateProfileName, opener.settings.userAgentString)
            webChromeClient = object : WebChromeClient() {
                override fun onCloseWindow(window: WebView) { closeWindow(window) }
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean =
                    isUserGesture && open(view, resultMsg)
                override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                    if (!active) { callback.onReceiveValue(null); return true }
                    return fileChooser.open(view, callback, params)
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    fileChooser.cancelFor(view)
                    if (current === view) currentUrl = url
                }
                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    if (current === view) currentUrl = url
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    // Never re-load an HTTP redirect with loadUrl: doing so loses POST bodies and OAuth state.
                    val url = request.url.toString()
                    return !(isWebNavigation(url) || url == "about:blank")
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (current === view) currentUrl = url
                    if (privateProfileName == null) CookieManager.getInstance().flush()
                }
            }
        }
        windows += window
        current = window
        currentUrl = ""
        onChange(window)
        transport.webView = window
        resultMsg.sendToTarget()
        return true
    }

    private fun closeWindow(window: WebView) {
        if (!windows.remove(window)) return
        fileChooser.cancelFor(window)
        if (privateProfileName == null) CookieManager.getInstance().flush()
        current = windows.lastOrNull()
        currentUrl = current?.url.orEmpty()
        onChange(current)
        // Give the opener's queued message/close handlers a turn before destroying the child window.
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            window.stopLoading()
            (window.parent as? ViewGroup)?.removeView(window)
            try { window.destroy() } finally { BrowserPrivateSessions.release(privateProfileName) }
        }
        if (windows.isEmpty()) onClosed()
    }

    fun setActive(value: Boolean) {
        active = value
        windows.forEach { window ->
            if (value) window.onResume() else window.onPause()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(window, !value)
        }
    }

    fun closeTop() { current?.let(::closeWindow) }
    fun close() { windows.toList().asReversed().forEach(::closeWindow) }
}

/** Back traverses the popup before closing it. External sign-in help never promises cookie transfer. */
@Composable
internal fun SignInOverlay(window: WebView, url: String, onHelp: () -> Unit, onClose: () -> Unit) {
    BackHandler { if (window.canGoBack()) window.goBack() else onClose() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.xs, vertical = MaterialTheme.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            QtIconButton(QtIcons.Close, "Close browser window", onClose)
            Column(Modifier.weight(1f).padding(start = MaterialTheme.spacing.xs)) {
                Text("Browser window", style = MaterialTheme.typography.titleMedium)
                Text(Urls.host(url).orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onHelp) { Text("Sign-in help") }
        }
        if (isGoogleAccountUrl(url)) Text(
            "Google may reject sign-in in embedded browsers. Sign-in help explains the external-browser option.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(MaterialTheme.spacing.md),
        )
        androidx.compose.runtime.key(window) {
            AndroidView(factory = {
                // Retained windows can be reattached after tab switches or a nested popup closes.
                (window.parent as? ViewGroup)?.removeView(window)
                window
            }, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
}
