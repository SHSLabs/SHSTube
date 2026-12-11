package com.shslabs.shstube.feature.browser

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember

/** One outstanding chooser shared by a tab and its OAuth windows; cancellation always completes the callback. */
internal class BrowserFileChooser(private val launch: (Intent) -> Unit) {
    private var pending: ValueCallback<Array<Uri>>? = null
    private var owner: WebView? = null
    private var resultInFlight = false

    fun open(view: WebView, callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        // Do not reuse an outstanding activity result for a different page/window.
        if (resultInFlight) {
            callback.onReceiveValue(null)
            return true
        }
        pending = callback
        owner = view
        resultInFlight = true
        try {
            launch(params.createIntent())
        } catch (_: ActivityNotFoundException) {
            complete(null)
        } catch (_: SecurityException) {
            complete(null)
        }
        return true
    }

    fun complete(uris: Array<Uri>?) {
        val callback = pending
        pending = null
        owner = null
        resultInFlight = false
        callback?.onReceiveValue(uris)
    }

    fun cancelFor(view: WebView) {
        if (owner === view) {
            val callback = pending
            pending = null
            owner = null
            // The activity result still belongs to the old page; reject new requests until it returns.
            callback?.onReceiveValue(null)
        }
    }
}

@Composable
internal fun rememberBrowserFileChooser(): BrowserFileChooser {
    var chooser: BrowserFileChooser? = null
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        chooser?.complete(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
    }
    val remembered = remember(launcher) { BrowserFileChooser { launcher.launch(it) } }
    chooser = remembered
    DisposableEffect(remembered) { onDispose { remembered.complete(null) } }
    return remembered
}
