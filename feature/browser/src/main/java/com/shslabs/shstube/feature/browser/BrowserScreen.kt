package com.shslabs.shstube.feature.browser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.designsystem.MotionTokens
import com.shslabs.shstube.core.designsystem.PillButton
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.playerui.PipState
import com.shslabs.shstube.core.playerui.findActivity
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private val YT_WATCH = Regex("""youtube\.com/(watch\?|shorts/)|youtu\.be/""")

/** Keep site visibility handlers from pausing playback; installed in every frame, including embedded players. */
private const val BACKGROUND_PLAY_JS = """
(function(){try{
 if(window.__qtPauseMedia)return;
 function enabled(){return QtPlayback.enabled();}
 var focused=document.hasFocus.bind(document);
 document.hasFocus=function(){return enabled()||focused();};
 function pause(root){
  root.querySelectorAll('video,audio').forEach(function(v){v.pause();});
  root.querySelectorAll('*').forEach(function(el){try{
   if(el.shadowRoot)pause(el.shadowRoot);
   if(el.tagName==='IFRAME'&&el.contentDocument)pause(el.contentDocument);
  }catch(e){}});
 }
 window.__qtPauseMedia=function(){pause(document);};
 [['hidden',false],['visibilityState','visible'],['webkitHidden',false],['webkitVisibilityState','visible']].forEach(function(p){
  var d=Object.getOwnPropertyDescriptor(Document.prototype,p[0]);
  if(d&&d.get)Object.defineProperty(document,p[0],{configurable:true,get:function(){return enabled()?p[1]:d.get.call(document);}});
 });
 ['visibilitychange','webkitvisibilitychange'].forEach(function(name){document.addEventListener(name,function(e){
  if(enabled())e.stopImmediatePropagation();else if(document.hidden)pause(document);
 },true);});
 ['blur','pagehide'].forEach(function(name){window.addEventListener(name,function(e){
  if(enabled()&&(e.target===window||e.target===document))e.stopImmediatePropagation();
 },true);});
 document.addEventListener('play',function(e){if(!enabled()&&document.hidden&&e.target.pause)e.target.pause();},true);
}catch(e){}})();
"""

/**
 * Reports every <video> on the page (playing state, size, duration, sources) plus the page title/image.
 * Also hooks play events so a video is reported the moment it starts.
 */
private const val SNIFF_JS = """
(function(){try{
 if(!window.__qtHooked){window.__qtHooked=true; window.__qtId=Math.random().toString(36).slice(2); window.__qtTouch=0;
  ['touchstart','pointerdown','click','keydown'].forEach(function(e){document.addEventListener(e,function(ev){window.__qtTouch=Date.now();
   // A tap on a video (or its controls overlay) means the user picked that video.
   var t=ev.touches&&ev.touches[0]?ev.touches[0]:ev; if(t.clientX==null||!window.__qtSeen)return;
   window.__qtSeen.forEach(function(v){var r=v.getBoundingClientRect();
    if(t.clientX>=r.left&&t.clientX<=r.right&&t.clientY>=r.top&&t.clientY<=r.bottom)v.__qtUser=true;});},true);});
  window.__qtSeen=new Set();
  function mark(v){try{window.__qtSeen.add(v);var ua=navigator.userActivation;
   if((ua&&ua.isActive)||Date.now()-window.__qtTouch<5000)v.__qtUser=true;}catch(x){}}
  document.addEventListener('play',function(e){mark(e.target);},true);
  // Players inside shadow DOM don't send events to the document; catch them when they call play().
  try{var op=HTMLMediaElement.prototype.play;HTMLMediaElement.prototype.play=function(){mark(this);setTimeout(function(){window.__qtScan&&window.__qtScan();},300);return op.apply(this,arguments);};}catch(x){}
  ['play','playing','pause','ended','loadedmetadata'].forEach(function(e){document.addEventListener(e,function(){window.__qtScan&&window.__qtScan();},true);});
  setInterval(function(){window.__qtScan&&window.__qtScan();},2000);}
 window.__qtScan=function(){try{
  var vw=window.innerWidth||document.documentElement.clientWidth||0, vids=[], all=new Set();
  function walk(root){root.querySelectorAll('video,audio').forEach(function(v){all.add(v);});
   root.querySelectorAll('*').forEach(function(el){if(el.shadowRoot)walk(el.shadowRoot);});}
  walk(document);
  if(window.__qtSeen)window.__qtSeen.forEach(function(v){if(v.isConnected&&/^(VIDEO|AUDIO)$/.test(v.tagName))all.add(v);});
  // The video's own page (feeds and profiles show many videos under one address): the one post link around it.
  var POST='a[href*="/video/"],a[href*="/photo/"],a[href*="/reel/"],a[href*="/reels/"],a[href*="/p/"],a[href*="/status/"]';
  function link(v){try{var e=v;for(var i=0;i<12&&e;i++){if(e.tagName==='A'&&e.matches(POST))return e.href;
   if(e.querySelectorAll){var a=e.querySelectorAll(POST),h=new Set();a.forEach(function(x){h.add(x.href.split('?')[0]);});
    if(h.size===1)return a[0].href; if(h.size>1)return '';}
   e=e.parentElement;}}catch(x){}return '';}
  all.forEach(function(v){ if(window.__qtSeen)window.__qtSeen.add(v);
   var r=v.getBoundingClientRect(), s=[];
   if(v.currentSrc)s.push(v.currentSrc); if(v.src)s.push(v.src);
   v.querySelectorAll('source').forEach(function(x){if(x.src)s.push(x.src);});
   vids.push({s:s,u:!!v.__qtUser,p:!v.paused&&!v.ended,t:v.currentTime||0,d:isFinite(v.duration)?v.duration:-1,m:!!v.muted,l:!!v.loop,w:r.width||0,vw:vw,po:v.poster||'',k:link(v),a:v.tagName==='AUDIO'});
  });
  function meta(p){var m=document.querySelector('meta[property="'+p+'"],meta[name="'+p+'"]');return m?m.content:null;}
  if(!vids.length&&window!==window.top)return;
  QtSniffer.report(JSON.stringify({f:window.__qtId,top:window===window.top,v:vids,t:meta('og:title')||document.title,i:meta('og:image')}));
 }catch(e){}};
 window.__qtScan();
}catch(e){}})();
"""

/**
 * For the invisible browser behind the share sheet: every video plays at volume 0 (nothing is heard) and counts
 * as started by the user, so the page's main video is detected exactly as when the user taps play.
 */
private const val SILENT_JS = """
(function(){try{
 if(window.__qtSilent)return; window.__qtSilent=true;
 function hush(v){try{v.__qtUser=true; if(v.volume!==0)v.volume=0;}catch(x){}}
 ['play','playing','volumechange','loadedmetadata'].forEach(function(e){document.addEventListener(e,function(ev){
  if(ev.target&&ev.target.tagName&&/^(VIDEO|AUDIO)$/.test(ev.target.tagName))hush(ev.target);},true);});
 try{var op=HTMLMediaElement.prototype.play;HTMLMediaElement.prototype.play=function(){hush(this);return op.apply(this,arguments);};}catch(x){}
 document.querySelectorAll('video,audio').forEach(hush);
 // Nobody can tap play on an invisible page, so start the player like the user would (silently). Many players
 // (e.g. Vimeo's) only load the video once play is pressed.
 function kick(){try{
  var vs=document.querySelectorAll('video'), playing=false;
  vs.forEach(function(v){if(!v.paused&&!v.ended)playing=true;});
  if(playing)return;
  vs.forEach(function(v){hush(v);var p=v.play();if(p&&p.catch)p.catch(function(){});});
  var b=document.querySelector('[aria-label="Play"],[aria-label^="Play video"],[data-play-button],.vp-big-play-button,.vjs-big-play-button,.ytp-large-play-button,.jw-display-icon-display,.plyr__control--overlaid');
  if(b)b.click();
 }catch(x){}}
 setTimeout(kick,800); setInterval(kick,2500);
}catch(e){}})();
"""

/** Hands the rendered page (after scripts, with the user's session) to the page parser. */
private fun grabHtml(view: WebView, vm: BrowserViewModel) {
    val url = view.url ?: return
    view.evaluateJavascript("document.documentElement.outerHTML") { quoted ->
        val html = runCatching { org.json.JSONArray("[$quoted]").getString(0) }.getOrNull() ?: return@evaluateJavascript
        vm.onPageHtml(url, html)
    }
}

/** Links to single posts / videos anywhere on the page (JSON array of strings). */
private const val COLLECT_LINKS_JS = """(function(){var s=[],seen={};document.querySelectorAll('a[href]').forEach(function(a){
var h=a.href;if(!/^https?:/.test(h))return;
var one=/\/(video|photo)\/\d+|\/(p|reel|reels|tv)\/[A-Za-z0-9_-]{5,}|\/status\/\d+|\/shorts\/[A-Za-z0-9_-]{11}|[?&]v=[A-Za-z0-9_-]{11}|\/videos?\/\d+|\/video\/x[a-z0-9]+/.test(h);
if(!one)return;var k=/[?&]v=/.test(h)?h:h.split('#')[0].split('?')[0];if(!seen[k]){seen[k]=1;s.push(k);}});return JSON.stringify(s);})()"""

/**
 * Runs fetch() inside the page so requests carry the page's own cookies, origin and TLS session —
 * used for quality lists and playlists that refuse requests from outside the browser.
 */
private class PageFetcher {
    private val pending = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<String?>>()
    var webView: WebView? = null

    @JavascriptInterface
    fun fetchResult(id: String, text: String?) {
        pending.remove(id)?.complete(text)
    }

    suspend fun fetch(url: String): String? = fetchWith(url, emptyMap())

    /** [fetch] with request headers (an API that only answers its own web app). */
    suspend fun fetchWith(url: String, headers: Map<String, String>): String? {
        val view = webView ?: return null
        val id = java.util.UUID.randomUUID().toString()
        val d = kotlinx.coroutines.CompletableDeferred<String?>()
        pending[id] = d
        val instagram = com.shslabs.shstube.core.extractor.InstagramReader.isSupportedUrl(url) ||
            runCatching { java.net.URI(url).host == "www.instagram.com" }.getOrDefault(false)
        val timeout = if (instagram) 6_000L else 15_000L
        val js = "(function(){var c=new AbortController(),timer=setTimeout(function(){c.abort()}," + timeout + ");" +
            "fetch(" + org.json.JSONObject.quote(url) + ",{credentials:'include',signal:c.signal,headers:" + org.json.JSONObject(headers) + "})" +
            ".then(function(r){return r.ok?r.text():null})" +
            ".then(function(t){QtFetch.fetchResult('" + id + "',t)}).catch(function(){QtFetch.fetchResult('" + id + "',null)})" +
            ".finally(function(){clearTimeout(timer)});})();"
        return try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { view.evaluateJavascript(js, null) }
            kotlinx.coroutines.withTimeoutOrNull(timeout + 500) { d.await() }
        } finally {
            pending.remove(id)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun BrowserPage(
    startUrl: String,
    fallbackUrl: String = startUrl,
    autoDownload: Boolean = false,
    onClose: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenBookmarks: () -> Unit,
    /** Invisible and muted (behind the share sheet): no sound, no history. */
    silent: Boolean = false,
    /** Separates browser states that open the same URL (each share gets a fresh one). */
    stateKey: String = startUrl,
    /** "Download all on this page": a bulk download of these links, in a folder of this name. */
    onBulk: ((name: String, links: List<String>) -> Unit)? = null,
    active: Boolean = true,
    viewModelOwner: androidx.lifecycle.ViewModelStoreOwner,
    navigationState: Bundle,
    onSaveNavigation: (Bundle) -> Unit,
    onPageState: (BrowserUi) -> Unit,
    onNewTab: (String) -> Unit,
    tabCount: Int,
    onShowTabs: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHelp: () -> Unit,
    onIncognito: () -> Unit,
    incognitoSupported: Boolean,
    onGroup: () -> Unit,
    onRecentTabs: () -> Unit,
    onDeleteData: () -> Unit,
    onWebView: (WebView?) -> Unit,
    isTabOpen: () -> Boolean,
    privateProfileName: String? = null,
) {
    val vm = koinViewModel<BrowserViewModel>(key = stateKey, viewModelStoreOwner = viewModelOwner)
    val fetcher = remember { PageFetcher() }
    remember(vm, fetcher) {
        vm.autoDownload = autoDownload
        vm.pageFetch = fetcher::fetch
        vm.apiFetch = fetcher::fetchWith
        vm.recordHistory = !silent && privateProfileName == null
        vm.privateSession = privateProfileName != null
        vm.active = active
        true
    }
    SideEffect { vm.active = active }
    val context = LocalContext.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pageState by rememberUpdatedState(onPageState)
    LaunchedEffect(ui) { pageState(ui) }
    val libraryError by vm.libraryError.collectAsStateWithLifecycle()
    LaunchedEffect(libraryError, active) {
        if (active) libraryError?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }
    val saved by vm.bookmarked.collectAsStateWithLifecycle()
    val adBlock by vm.adBlockState.collectAsStateWithLifecycle()
    val adBlockEnabled = adBlock.enabledFor(ui.url)
    val canAllowSite = runCatching { java.net.URI(ui.url).let { uri ->
        (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) && !uri.host.isNullOrBlank()
    } }.getOrDefault(false)
    val scope = rememberCoroutineScope()
    val koinPlayer = koinInject<com.shslabs.shstube.core.media.PlayerController>()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var editing by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    // Tapping the address edits it at once: keyboard up, the old address selected so typing replaces it.
    val addressFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(editing, active) {
        if (active) {
            androidx.compose.runtime.withFrameNanos { }
            if (editing) runCatching { addressFocus.requestFocus() }
            else focusManager.clearFocus()
        }
    }
    var menu by remember { mutableStateOf(false) }
    var siteControls by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findResult by remember { mutableStateOf("") }
    var readingText by remember { mutableStateOf<String?>(null) }
    var documentVersion by remember { mutableStateOf(0L) }
    var readingRequest by remember { mutableStateOf(0L) }
    var desktop by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var mobileUserAgent by remember { mutableStateOf<String?>(null) }
    val webViewCallback by rememberUpdatedState(onWebView)
    var savingSiteAllowance by remember { mutableStateOf(false) }
    var customView by remember { mutableStateOf<View?>(null) }
    val fileChooser = rememberBrowserFileChooser()
    var signInHelp by remember { mutableStateOf(false) }
    // Transport-backed windows keep the opener relationship throughout cross-origin consent redirects.
    var signIn by remember { mutableStateOf<WebView?>(null) }
    val signInWindows = remember(privateProfileName, fileChooser) {
        SignInWindows(context, privateProfileName, fileChooser,
            onClosed = {
                // Do not reload the opener before its postMessage/close handlers have consumed the result.
                webView?.post { webView?.evaluateJavascript("window.__qtScan && window.__qtScan();", null) }
            },
            onChange = { signIn = it })
    }
    val isActive by rememberUpdatedState(active)
    val saveNavigation by rememberUpdatedState(onSaveNavigation)
    val tabStillOpen by rememberUpdatedState(isTabOpen)
    fun handoffPlayback(videoRequired: Boolean = false): Boolean {
        if (!tabStillOpen() || silent || privateProfileName != null) return false
        val version = documentVersion
        val id = vm.continueInBackground(videoRequired) ?: return false
        // The page can keep playing during a slow or unsuccessful native lookup. Never mute a new
        // document or another tab as a result of a delayed MediaController connection.
        scope.launch {
            val result = koinPlayer.state.first { state ->
                !state.starting && (state.current?.occurrenceId != id || state.error != null || state.isPlaying || !state.playWhenReady)
            }
            if (documentVersion == version && result.isPlaying && result.current?.occurrenceId == id) {
                webView?.evaluateJavascript("window.__qtPauseMedia && window.__qtPauseMedia();", null)
            }
        }
        return true
    }
    DisposableEffect(customView, vm, active) {
        val handoff: (() -> Boolean)? = if (customView != null && !silent && active) ({ handoffPlayback(videoRequired = true) }) else null
        if (handoff != null) PipState.browserHandoff = handoff
        val activity = context.findActivity() as? androidx.activity.ComponentActivity
        val leaving = Runnable {
            if (active && !silent && (customView == null || !koinPlayer.prefs.autoPip)) handoffPlayback()
        }
        activity?.addOnUserLeaveHintListener(leaving)
        onDispose {
            activity?.removeOnUserLeaveHintListener(leaving)
            if (PipState.browserHandoff === handoff) PipState.browserHandoff = null
        }
    }

    fun applyFilters(view: WebView, url: String, scan: Boolean) {
        if (silent || !vm.adBlockState.value.native || !vm.adBlockState.value.filterPage(url) || isGoogleAccountUrl(url)) return
        val version = documentVersion
        fun install(tokens: String) {
            scope.launch {
                val script = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    vm.pageRules(url, tokens)?.let { cosmeticScript(url, it) }
                } ?: return@launch
                if (version == documentVersion && view === webView && view.url == url && vm.adBlockState.value.filterPage(url)) {
                    view.evaluateJavascript(script, null)
                }
            }
        }
        if (!scan) install("") else view.evaluateJavascript(PAGE_TOKENS) { result ->
            if (version == documentVersion && result != null && result.length <= 131072) {
                install(runCatching { org.json.JSONArray("[$result]").optString(0) }.getOrDefault(""))
            }
        }
    }
    LaunchedEffect(adBlock.native, adBlock.ruleCount, adBlock.lastUpdated, adBlock.updating, active) {
        if (active && !adBlock.updating) webView?.let { view -> view.url?.let { applyFilters(view, it, true) } }
    }

    LaunchedEffect(active, webView) {
        if (!active) handoffPlayback()
        vm.active = active
        webView?.let { view ->
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view, silent || !active)
        }
        if (active) {
            signInWindows.setActive(true)
            webView?.onResume()
        }
        else {
            editing = false
            menu = false
            siteControls = false
            signInHelp = false
            finding = false
            readingRequest++
            readingText = null
            // A file chooser, external auth app, or tab switch must not destroy the pending OAuth window.
            signInWindows.setActive(false)
            webView?.webChromeClient?.onHideCustomView()
            webView?.evaluateJavascript("window.__qtPauseMedia && window.__qtPauseMedia();", null)
            webView?.onPause()
        }
    }

    fun openBlankTab() {
        editing = false
        focusManager.clearFocus()
        onNewTab("about:blank")
    }

    fun updateNavigation(view: WebView) {
        vm.onProgress(view.progress, view.canGoBack(), view.canGoForward())
        view.saveState(navigationState)
        saveNavigation(Bundle(navigationState))
    }

    // Pages whose address names one video that a native reader can read by itself (Dailymotion covers its
    // player with a sign-up wall in the WebView, so nothing ever plays there; Bilibili's player waits for a tap).
    val isNative = YT_WATCH.containsMatchIn(ui.url) || com.shslabs.shstube.core.extractor.DailymotionReader.videoId(ui.url) != null ||
        com.shslabs.shstube.core.extractor.VimeoReader.videoId(ui.url) != null ||
        com.shslabs.shstube.core.extractor.BilibiliReader.videoId(ui.url) != null
    // Only when the user is on a video and it is playing — never on listing/home pages.
    // Instagram posts offer their photos too, so the button shows before (or without) any video playing.
    val canDownload = privateProfileName == null && (isNative ||
        com.shslabs.shstube.core.extractor.InstagramReader.isSupportedUrl(ui.url) || ui.mainVideo != null || ui.pageMedia != null)

    BackHandler(enabled = active) {
        when {
            customView != null -> webView?.webChromeClient?.onHideCustomView()
            readingText != null -> readingText = null
            finding -> { finding = false; webView?.clearMatches() }
            editing -> editing = false
            webView?.canGoBack() == true -> { handoffPlayback(); webView?.goBack() }
            else -> { handoffPlayback(); onClose() }
        }
    }

    // Periodically re-scan the page for players that load lazily.
    LaunchedEffect(webView, ui.url, active) {
        while (active) {
            delay(2500)
            if (silent) webView?.evaluateJavascript(SILENT_JS, null)
            webView?.evaluateJavascript(SNIFF_JS, null)
        }
    }

    fun sharePage() {
        if (!BrowserLibraryStore.isWebPage(ui.url)) {
            Toast.makeText(context, "Open a web page before sharing", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, ui.url), "Share page"))
        }.onFailure { Toast.makeText(context, "No sharing app available", Toast.LENGTH_SHORT).show() }
    }

    fun handleAction(action: BrowserAction) {
        when (action) {
            BrowserAction.Back -> { handoffPlayback(); webView?.goBack() }
            BrowserAction.Forward -> webView?.goForward()
            BrowserAction.Bookmark -> vm.toggleBookmark()
            BrowserAction.Download -> vm.download(isNative)
            BrowserAction.Reload -> webView?.reload()
            BrowserAction.NewTab -> openBlankTab()
            BrowserAction.Incognito -> onIncognito()
            BrowserAction.Group -> onGroup()
            BrowserAction.History -> onOpenHistory()
            BrowserAction.DeleteData -> onDeleteData()
            BrowserAction.SiteControls -> siteControls = true
            BrowserAction.Downloads -> onOpenDownloads()
            BrowserAction.Bookmarks -> onOpenBookmarks()
            BrowserAction.RecentTabs -> onRecentTabs()
            BrowserAction.Share -> sharePage()
            BrowserAction.Find -> { finding = true; findQuery = ""; findResult = "" }
            BrowserAction.Translate -> Unit
            BrowserAction.Reading -> webView?.let { view ->
                val requestedUrl = view.url
                val requestedDocument = documentVersion
                val request = ++readingRequest
                view.evaluateJavascript(
                    "(function(){var n=document.querySelector('article,main,[role=main]')||document.body;return n?n.innerText.slice(0,150000):'';})()"
                ) { quoted ->
                    if (isActive && tabStillOpen() && webView === view && view.url == requestedUrl &&
                        documentVersion == requestedDocument && readingRequest == request) {
                        val text = runCatching { org.json.JSONArray("[$quoted]").getString(0) }.getOrDefault("")
                        if (text.isBlank()) Toast.makeText(context, "No readable text on this page", Toast.LENGTH_SHORT).show()
                        else readingText = text
                    }
                }
            }
            BrowserAction.Shortcut -> createBrowserShortcut(context, ui.url, ui.title)
            BrowserAction.Desktop -> {
                desktop = !desktop
                webView?.let { view ->
                    view.settings.userAgentString = mobileUserAgent?.let { if (desktop) desktopBrowserUserAgent(it) else it }
                    vm.userAgent = view.settings.userAgentString
                    view.reload()
                }
            }
            BrowserAction.Settings -> onOpenSettings()
            BrowserAction.Help -> onOpenHelp()
            BrowserAction.NativePlayer -> {
                webView?.evaluateJavascript("window.__qtPauseMedia && window.__qtPauseMedia();", null)
                onOpenVideo(ui.url)
            }
            BrowserAction.CloseTab -> onClose()
            BrowserAction.BulkDownload -> if (privateProfileName == null) webView?.evaluateJavascript(COLLECT_LINKS_JS) { result ->
                val links = runCatching {
                    val arr = org.json.JSONArray(org.json.JSONTokener(result).nextValue() as String)
                    (0 until arr.length()).map { arr.getString(it) }
                }.getOrDefault(emptyList()).filter { Urls.namesOneMedia(it) }.distinct()
                if (links.isEmpty()) Toast.makeText(context, "No videos or posts found on this page", Toast.LENGTH_SHORT).show()
                else onBulk?.invoke(ui.title.substringBefore(" | ").substringBefore(" - ").trim().take(60), links)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            if (privateProfileName != null) Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(QtIcons.Shield, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("Incognito · cleared when all private tabs close", Modifier.padding(start = MaterialTheme.spacing.sm),
                    color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelMedium)
            }
            BrowserAddressBar(editing = editing, address = address, url = ui.url, focusRequester = addressFocus,
                onAddress = { address = it }, onEdit = {
                    val current = ui.url.takeUnless { it == "about:blank" }.orEmpty()
                    address = androidx.compose.ui.text.input.TextFieldValue(current, androidx.compose.ui.text.TextRange(0, current.length))
                    editing = true
                }, onCancel = { editing = false }, onGo = {
                    val text = address.text.trim()
                    if (text.isNotEmpty()) {
                        handoffPlayback()
                        webView?.loadUrl(if (Urls.looksLikeUrl(text)) Urls.normalize(text) else Urls.googleSearch(text))
                    }
                    editing = false
                }, onBack = { handoffPlayback(); if (ui.canGoBack) webView?.goBack() else onClose() },
                onSiteControls = { siteControls = true }, onShare = ::sharePage)
            if (finding) BrowserFindBar(findQuery, findResult,
                onQuery = { findQuery = it; if (it.isBlank()) { webView?.clearMatches(); findResult = "" } else webView?.findAllAsync(it) },
                onPrevious = { webView?.findNext(false) }, onNext = { webView?.findNext(true) },
                onClose = { finding = false; webView?.clearMatches() })
            if (adBlock.loading && adBlock.options.enabled && !silent && ui.url.isBlank()) {
                Text("Loading filter lists…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(MaterialTheme.spacing.lg))
            } else if (ui.progress in 1..99 && ui.pageError == null) LinearProgressIndicator(progress = { ui.progress / 100f }, modifier = Modifier.fillMaxWidth())
            ui.pageError?.let { error ->
                Column(Modifier.fillMaxWidth().padding(MaterialTheme.spacing.lg)) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    TextButton(onClick = { webView?.reload() }, shape = MaterialTheme.shapes.medium) { Text("Retry page") }
                }
            }
            if (isSignInUrl(ui.url) && !silent) TextButton(onClick = { signInHelp = true }) { Text("Sign-in help") }
            if (ui.url == "about:blank" && !silent) {
                Text("Tap the address bar to search or enter a web address", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacing.lg))
            }
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    object : WebView(ctx) {
                        override fun onWindowVisibilityChanged(visibility: Int) {
                            // WebView otherwise suspends media when Android hides its window.
                            val keepPlaying = isActive && !silent && privateProfileName == null && vm.adBlockState.value.options.background
                            super.onWindowVisibilityChanged(if (keepPlaying) View.VISIBLE else visibility)
                        }
                    }.apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        applyBrowserSettings(privateProfileName)
                        vm.cookieLookup = { url -> BrowserPrivateSessions.cookies(this, privateProfileName).getCookie(url) }
                        mobileUserAgent = settings.userAgentString
                        if (desktop) settings.userAgentString = desktopBrowserUserAgent(settings.userAgentString)
                        setFindListener { index, count, complete ->
                            if (complete && finding && findQuery.isNotBlank()) findResult = if (count == 0) "No matches" else "${index + 1} of $count"
                        }
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        // Shared settings preserve Chromium's HTTPS, cookie, and popup policies.
                        // Sign-ins (Facebook, Instagram…) live in the WebView's own cookie store (applyBrowserSettings);
                        // QuickTube never sees passwords.
                        if (!silent) addJavascriptInterface(object {
                            @JavascriptInterface
                            fun enabled(): Boolean = isActive && privateProfileName == null && vm.adBlockState.value.options.background

                            @JavascriptInterface
                            fun filterMobileVideo(): Boolean {
                                val state = vm.adBlockState.value
                                return state.options.youtube && state.enabledFor("https://m.youtube.com")
                            }
                        }, "QtPlayback")
                        // Run the detector and playback policy in every frame from the very start.
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                            if (!silent) WebViewCompat.addDocumentStartJavaScript(this, BACKGROUND_PLAY_JS, setOf("*"))
                            if (!silent) WebViewCompat.addDocumentStartJavaScript(this, MOBILE_VIDEO_FILTER, setOf("https://m.youtube.com"))
                            WebViewCompat.addDocumentStartJavaScript(this, SNIFF_JS, setOf("*"))
                            if (silent) WebViewCompat.addDocumentStartJavaScript(this, SILENT_JS, setOf("*"))
                        }
                        vm.userAgent = settings.userAgentString
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun report(json: String) {
                                if (json.length > 262144) return
                                val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return
                                val arr = o.optJSONArray("v") ?: org.json.JSONArray()
                                val videos = (0 until minOf(arr.length(), 64)).mapNotNull { i ->
                                    val v = arr.optJSONObject(i) ?: return@mapNotNull null
                                    val srcs = v.optJSONArray("s")
                                    PageVideo(
                                        sources = (0 until minOf(srcs?.length() ?: 0, 32)).map { srcs!!.optString(it) }.filter { it.isNotEmpty() }.distinct(),
                                        userStarted = v.optBoolean("u"),
                                        playing = v.optBoolean("p"), currentTime = v.optDouble("t", 0.0), duration = v.optDouble("d", -1.0),
                                        muted = v.optBoolean("m"), loop = v.optBoolean("l"), width = v.optDouble("w", 0.0),
                                        viewportWidth = v.optDouble("vw", 0.0), poster = v.optString("po").ifBlank { null },
                                        link = v.optString("k").ifBlank { null }, isAudio = v.optBoolean("a"),
                                    )
                                }
                                val title = o.optString("t").ifBlank { null }
                                val image = if (o.isNull("i")) null else o.optString("i").ifBlank { null }
                                val frame = o.optString("f")
                                val top = o.optBoolean("top", true)
                                post { vm.onPageReport(frame, top, videos, if (top) title else null, if (top) image else null) }
                            }
                        }, "QtSniffer")
                        addJavascriptInterface(fetcher, "QtFetch")
                        fetcher.webView = this
                        vm.openPage = { u -> post { loadUrl(u) } }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val u = request.url.toString()
                                if (isWebNavigation(u) || u == "about:blank") return false
                                if (!request.isForMainFrame) return true
                                // The invisible page behind the share sheet must never open another app (e.g. Facebook's
                                // "open in app" bounce); it stays on the web page.
                                if (silent) {
                                    runCatching { Intent.parseUri(u, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") }
                                        .getOrNull()?.takeIf(::isWebNavigation)?.let(view::loadUrl)
                                    return true
                                }
                                val intent = runCatching {
                                    if (u.startsWith("intent:")) Intent.parseUri(u, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(u))
                                }.getOrNull() ?: return true
                                // Sites try to bounce visitors into their app; stay in the browser unless the user tapped a link.
                                val fallback = intent.getStringExtra("browser_fallback_url")?.takeIf(::isWebNavigation)
                                if (!request.hasGesture()) {
                                    if (fallback != null) view.loadUrl(fallback)
                                    return true
                                }
                                if (!isActive) return true
                                runCatching { view.context.startActivity(intent) }.onFailure { if (fallback != null) view.loadUrl(fallback) }
                                return true
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) vm.onPageError(request.url.toString(), "Couldn't load this page. Check your connection and try again.")
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                if (request.isForMainFrame) vm.onPageError(request.url.toString(), "This page returned HTTP ${response.statusCode}.")
                            }

                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                fileChooser.cancelFor(view)
                                documentVersion++
                                readingRequest++
                                readingText = null
                                vm.onPageStarted(url)
                                applyFilters(view, url, false)
                                updateNavigation(view)
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                if (view.url != url) return
                                vm.onPageFinished(url, view.title)
                                applyFilters(view, url, true)
                                updateNavigation(view)
                                // The WebView writes cookies to disk only every ~30 s: a sign-in followed by closing the app
                                // (swiped away, killed in the background) would be lost. Save them as soon as a page is in.
                                if (privateProfileName == null) CookieManager.getInstance().flush()
                                if (!silent) view.evaluateJavascript(BACKGROUND_PLAY_JS, null)
                                if (!silent && android.net.Uri.parse(url).host == "m.youtube.com") view.evaluateJavascript(MOBILE_VIDEO_FILTER, null)
                                if (silent) view.evaluateJavascript(SILENT_JS, null)
                                view.evaluateJavascript(SNIFF_JS, null)
                                grabHtml(view, vm)
                                // Players often inject their config a moment after load.
                                view.postDelayed({ if (view === webView && view.url == url) {
                                    grabHtml(view, vm)
                                    applyFilters(view, url, true)
                                } }, 2500)
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                vm.onUrlChanged(url, view.title, record = view.progress == 100)
                                updateNavigation(view)
                                view.postDelayed({ if (view === webView && view.url == url) {
                                    grabHtml(view, vm)
                                    applyFilters(view, url, true)
                                } }, 1500)
                                // Keep YouTube watch, subscriptions, and playlists in the signed-in web session.
                                // Native extraction remains available through explicit Download actions.
                            }

                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                val u = request.url.toString()
                                val path = request.url.path.orEmpty().lowercase()
                                val mediaCandidate = path.endsWith(".mp4") || path.endsWith(".m4v") || path.endsWith(".m4a") || path.endsWith(".mp3") ||
                                    path.endsWith(".webm") || path.endsWith(".mov") || path.endsWith(".flv") || path.endsWith(".m3u8") ||
                                    u.contains("mime_type=video_mp4") || u.contains(".mp4?") || u.contains(".m3u8?")
                                if (mediaCandidate) view.post { vm.onMediaRequest(u) }
                                if (!vm.shouldBlockRequest(u, request.requestHeaders, request.isForMainFrame, mediaCandidate)) return null
                                return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(byteArrayOf()))
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) = vm.onProgress(newProgress, view.canGoBack(), view.canGoForward())

                            override fun onReceivedTitle(view: WebView, title: String?) {
                                vm.onTitleChanged(title)
                                updateNavigation(view)
                            }

                            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
                                // Do not replace transport windows with loadUrl/newTab: that loses opener/POST state.
                                return !silent && isActive && isUserGesture && signInWindows.open(view, resultMsg)
                            }
                            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                                if (silent || !isActive) { callback.onReceiveValue(null); return true }
                                return fileChooser.open(view, callback, params)
                            }
                            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                                if (!isActive) { callback.onCustomViewHidden(); return }
                                val decor = ctx.findActivity()?.window?.decorView as? FrameLayout ?: return
                                decor.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                                customView = view
                                // A page's full-screen video keeps playing in picture-in-picture when the user leaves the app.
                                if (!silent && koinPlayer.prefs.autoPip) { PipState.ratio.value = 16f / 9f; PipState.wanted.value = true }
                            }
                            override fun onHideCustomView() {
                                val decor = ctx.findActivity()?.window?.decorView as? FrameLayout ?: return
                                if (customView != null) {
                                    customView?.let { decor.removeView(it) }
                                    customView = null
                                    PipState.wanted.value = false
                                }
                            }
                        }
                        // The invisible page behind the share sheet never offers files (an ad could trigger one).
                        if (!silent && privateProfileName == null) setDownloadListener { url, _, disposition, mime, _ ->
                            if (isActive) vm.downloadFile(url, mime, URLUtil.guessFileName(url, disposition, mime))
                        }
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(this, silent || !isActive)
                        webView = this
                        webViewCallback(this)
                        val initialView = this
                        scope.launch {
                            // Wait only for the local snapshot, never for network refresh. A broken
                            // install must still permit browsing and an address typed meanwhile wins.
                            if (!silent) kotlinx.coroutines.withTimeoutOrNull(5000) {
                                vm.adBlockState.first { !it.loading || !it.options.enabled }
                            }
                            if (webView !== initialView || initialView.url != null) return@launch
                            val restored = initialView.restoreState(navigationState)
                            if (restored == null) initialView.loadUrl(fallbackUrl)
                            else restored.currentItem?.let {
                                vm.restorePage(it.url, it.title)
                                updateNavigation(initialView)
                            }
                        }
                    }
                },
            )
            // Own bar under the page (never over it), so page elements and ad overlays can't steal the tap.
            AnimatedVisibility(canDownload, enter = expandVertically(tween(MotionTokens.Short4, easing = MotionTokens.Easing)),
                exit = shrinkVertically(tween(MotionTokens.Short4, easing = MotionTokens.Easing))) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val d = ui.mainVideo?.duration?.takeIf { it > 0 && it.isFinite() } ?: ui.pageMedia?.durationSec
                    Column(Modifier.weight(1f)) {
                        val instagramPost = ui.mainVideo == null && ui.pageMedia == null &&
                            com.shslabs.shstube.core.extractor.InstagramReader.isSupportedUrl(ui.url)
                        Text(if (instagramPost) "Download this post" else "Video found on this page", style = MaterialTheme.typography.labelLarge)
                        Text(
                            listOfNotNull(d?.let { Format.duration(it.toLong()) }, Urls.host(ui.url)).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        )
                    }
                    PillButton("Download", { vm.download(isNative) }, icon = QtIcons.Download)
                }
            }
            if (!silent) BrowserBottomBar(tabCount,
                onHome = { handoffPlayback(); webView?.loadUrl("about:blank") }, onNew = ::openBlankTab,
                onTabs = { editing = false; focusManager.clearFocus(); onShowTabs() }) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(QtIcons.MoreVert, "Browser menu") }
                    BrowserOverflowMenu(menu, { menu = false }, ui, saved, canDownload, desktop,
                        onBulk != null && privateProfileName == null,
                        incognitoSupported, privateProfileName != null, ::handleAction)
                }
            }
            Spacer(Modifier.navigationBarsPadding())
        }
        readingText?.let { BrowserReadingPane(ui.title, it) { readingText = null } }
        if (siteControls) BrowserInfoDialog("Site controls", { siteControls = false }) {
            Column {
                Text(Urls.host(ui.url) ?: "No website open", style = MaterialTheme.typography.titleSmall)
                Text(if (ui.url.startsWith("https://")) "Connection uses HTTPS" else "This page does not use HTTPS",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = MaterialTheme.spacing.sm))
                val status = when {
                    !adBlock.options.enabled -> "Ad blocking is off in Settings"
                    adBlock.loading -> "Loading filter lists…"
                    adBlock.updating -> "Updating filter lists…"
                    adBlock.updateFailed && adBlock.ruleCount > 0 -> "Using saved filter lists"
                    adBlock.updateFailed -> "Filter lists unavailable"
                    else -> "Ad and tracker filtering"
                }
                Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Block ads and trackers", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Checkbox(adBlockEnabled, enabled = adBlock.options.enabled && privateProfileName == null && canAllowSite && !savingSiteAllowance, onCheckedChange = {
                        val siteUrl = ui.url
                        val view = webView
                        savingSiteAllowance = true
                        scope.launch {
                            try {
                                vm.setSiteAllowed(siteUrl, adBlockEnabled)
                                if (vm.ui.value.url == siteUrl && webView === view) view?.reload()
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { Toast.makeText(context, "Could not save site preference", Toast.LENGTH_SHORT).show() }
                            finally { savingSiteAllowance = false }
                        }
                    })
                }
                if (privateProfileName != null) Text("Downloads, bookmarks, shortcuts, and saved site preferences are unavailable in Incognito.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = MaterialTheme.spacing.sm))
                libraryError?.let { error ->
                    Text(error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { vm.reloadLibrary() }) { Text("Retry saved library") }
                }
                TextButton(onClick = { context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("url", ui.url)) }) { Text("Copy link") }
                TextButton(onClick = { signInHelp = true }) { Text("Google sign-in help") }
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ui.url))) }
                        .onFailure { Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show() }
                }, enabled = canAllowSite) { Text("Open in external browser") }
            }
        }
        signIn?.takeIf { active }?.let { w -> SignInOverlay(w, signInWindows.currentUrl,
            onHelp = { signInHelp = true }, onClose = signInWindows::closeTop) }
        if (signInHelp) BrowserInfoDialog("Google sign-in", { signInHelp = false }) {
            Column {
                Text("Google may refuse embedded-browser sign-in even with cookies and JavaScript enabled. " +
                    "Updating Android System WebView may help, but this app cannot override Google's policy.",
                    style = MaterialTheme.typography.bodyMedium)
                Text("You can open the site in an external browser and sign in there. " +
                    "That session stays in the external browser; it does not sign you in here. " +
                    "For a site using Google OAuth, restart sign-in from that site in the external browser.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = MaterialTheme.spacing.md))
                if (privateProfileName != null) Text("External browsing is outside this Incognito session and may save history and cookies.",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { openBrowserSignInFallback(context, ui.url) }) { Text("Open site in external browser") }
            }
        }
    }

    // The repository loads saved lists first and persists update attempts to enforce the daily limit.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { vm.refreshAdBlock() }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        if (active) webView?.let { view ->
            view.onResume()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view, silent)
        }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
        if (privateProfileName == null) CookieManager.getInstance().flush()
        // Keep the page alive until ON_STOP; opening a permission dialog or sign-in must not transfer playback.
        if (!active) {
            handoffPlayback()
            webView?.evaluateJavascript("window.__qtPauseMedia && window.__qtPauseMedia();", null)
            webView?.onPause()
        }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        if (active && privateProfileName == null && vm.adBlockState.value.options.background) handoffPlayback()
        else {
            webView?.evaluateJavascript("window.__qtPauseMedia && window.__qtPauseMedia();", null)
            webView?.onPause()
        }
        if (privateProfileName == null) CookieManager.getInstance().flush()
        webView?.saveState(navigationState)
        saveNavigation(Bundle(navigationState))
    }
    DisposableEffect(Unit) {
        onDispose {
            handoffPlayback()
            signInWindows.close()
            webView?.webChromeClient?.onHideCustomView()
            if (privateProfileName == null) CookieManager.getInstance().flush()
            webViewCallback(null)
            fetcher.webView = null
            vm.pageFetch = null
            vm.apiFetch = null
            vm.openPage = null
            vm.cookieLookup = { null }
            vm.active = false
            webView?.run {
                fileChooser.cancelFor(this)
                saveState(navigationState)
                saveNavigation(Bundle(navigationState))
                stopLoading()
                (parent as? ViewGroup)?.removeView(this)
                try { destroy() } finally { BrowserPrivateSessions.release(privateProfileName) }
            }
        }
    }
}
