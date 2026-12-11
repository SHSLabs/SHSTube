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
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.MotionTokens
import com.shslabs.shstube.core.designsystem.PillButton
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.playerui.PipState
import com.shslabs.shstube.core.playerui.findActivity
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private val YT_WATCH = Regex("""youtube\.com/(watch\?|shorts/)|youtu\.be/""")

/** Keep site visibility handlers from pausing playback; installed in every frame, including embedded players. */
private const val BACKGROUND_PLAY_JS = """
(function(){try{
 if(window.__qtPauseMedia)return;
 function enabled(){return QtPlayback.enabled();}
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
    onCloseAllTabs: () -> Unit,
) {
    val vm = koinViewModel<BrowserViewModel>(key = stateKey, viewModelStoreOwner = viewModelOwner)
    val fetcher = remember { PageFetcher() }
    remember(vm, fetcher) {
        vm.autoDownload = autoDownload
        vm.pageFetch = fetcher::fetch
        vm.apiFetch = fetcher::fetchWith
        vm.recordHistory = !silent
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
    var savingSiteAllowance by remember { mutableStateOf(false) }
    var customView by remember { mutableStateOf<View?>(null) }
    // "Continue with Google/Facebook…" opens its sign-in page in a window of its own, shown over the page.
    var signIn by remember { mutableStateOf<WebView?>(null) }
    val signInWindows = remember { SignInWindows(context) { signIn = it } }
    val openVideo by rememberUpdatedState(onOpenVideo)
    val isActive by rememberUpdatedState(active)
    val newTab by rememberUpdatedState(onNewTab)
    val saveNavigation by rememberUpdatedState(onSaveNavigation)
    fun handoffPlayback(): Boolean {
        if (silent || !vm.continueInBackground()) return false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) webView?.let { WebViewCompat.setAudioMuted(it, true) }
        webView?.evaluateJavascript("window.__qtPauseMedia && window.__qtPauseMedia();", null)
        return true
    }
    DisposableEffect(customView, vm) {
        val handoff: (() -> Boolean)? = if (customView != null && !silent) ({ handoffPlayback() }) else null
        if (handoff != null) PipState.browserHandoff = handoff
        onDispose { if (PipState.browserHandoff === handoff) PipState.browserHandoff = null }
    }

    LaunchedEffect(active, webView) {
        if (!active) handoffPlayback()
        vm.active = active
        webView?.let { view ->
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view, silent || !active)
        }
        if (active) webView?.onResume()
        else {
            editing = false
            menu = false
            signInWindows.close()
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
    val canDownload = isNative || ui.mainVideo != null || ui.pageMedia != null ||
        com.shslabs.shstube.core.extractor.InstagramReader.isSupportedUrl(ui.url)

    BackHandler(enabled = active) {
        when {
            customView != null -> webView?.webChromeClient?.onHideCustomView()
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

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                if (editing) {
                    TextField(
                        address, { address = it }, Modifier.weight(1f)
                            .border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                            .focusRequester(addressFocus).semantics { contentDescription = "Search or enter web address" }, singleLine = true,
                        placeholder = { Text("Search or enter address", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        textStyle = MonoTextStyle,
                        shape = MaterialTheme.shapes.medium,
                        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            val t = address.text.trim()
                            if (t.isNotEmpty()) webView?.loadUrl(if (Urls.looksLikeUrl(t)) Urls.normalize(t) else Urls.googleSearch(t))
                            editing = false
                        }),
                    )
                } else {
                    Row(
                        Modifier.weight(1f).padding(vertical = MaterialTheme.spacing.sm).clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                            .clickable(onClickLabel = "Search or edit address") {
                                val currentAddress = ui.url.takeUnless { it == "about:blank" }.orEmpty()
                                address = androidx.compose.ui.text.input.TextFieldValue(currentAddress, androidx.compose.ui.text.TextRange(0, currentAddress.length))
                                editing = true
                            }
                            .heightIn(min = MaterialTheme.spacing.xxxxxl).padding(horizontal = MaterialTheme.spacing.md, vertical = MaterialTheme.spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(when { ui.url == "about:blank" -> QtIcons.Search; ui.url.startsWith("https") -> QtIcons.Lock; else -> QtIcons.Public },
                            null, Modifier.size(MaterialTheme.spacing.xl), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (ui.url == "about:blank") "Search or enter address" else ui.url.removePrefix("https://").removePrefix("http://").trimEnd('/'),
                            Modifier.weight(1f).padding(start = MaterialTheme.spacing.sm), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = ::openBlankTab) { Icon(QtIcons.Add, "Open new tab") }
                IconButton(onClick = { editing = false; focusManager.clearFocus(); onShowTabs() },
                    modifier = Modifier.semantics { contentDescription = "Switch tabs, $tabCount open tabs" }) {
                    BadgedBox(badge = {
                        Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                            Text(tabCount.toString(), style = MonoTextStyle, modifier = Modifier.clearAndSetSemantics { })
                        }
                    }) { Icon(QtIcons.ContentCopy, null) }
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(QtIcons.MoreVert, "Browser menu") }
                    DropdownMenu(menu, { menu = false }, tonalElevation = QtDepth.Elevation, shadowElevation = QtDepth.Elevation) {
                        DropdownMenuItem(text = { Text("New tab") }, leadingIcon = { Icon(QtIcons.Add, null) },
                            onClick = { menu = false; openBlankTab() })
                        DropdownMenuItem(text = { Text("Close tab") }, leadingIcon = { Icon(QtIcons.Close, null) },
                            onClick = { menu = false; onClose() })
                        DropdownMenuItem(text = { Text("Close all tabs") }, leadingIcon = { Icon(QtIcons.Delete, null) },
                            onClick = { menu = false; onCloseAllTabs() })
                        DropdownMenuItem(text = { Text("Reload") }, leadingIcon = { Icon(QtIcons.Refresh, null) },
                            onClick = { menu = false; webView?.reload() })
                        DropdownMenuItem(text = { Text("Open in browser") }, leadingIcon = { Icon(QtIcons.Language, null) }, onClick = {
                            menu = false
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ui.url))) }
                        })
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(if (savingSiteAllowance) "Saving site preference…" else "Block ads and trackers on this site")
                                    val status = when {
                                        adBlock.loading -> "Loading filter lists…"
                                        adBlock.updating -> "Updating filter lists…"
                                        adBlock.updateFailed && adBlock.ruleCount > 0 -> "Using saved filter lists"
                                        adBlock.updateFailed -> "Filter lists unavailable"
                                        else -> null
                                    }
                                    if (status != null) Text(status, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            leadingIcon = { Icon(QtIcons.Shield, null) },
                            trailingIcon = { Checkbox(checked = adBlockEnabled, onCheckedChange = null) },
                            enabled = canAllowSite && !savingSiteAllowance,
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                role = Role.Checkbox
                                toggleableState = ToggleableState(adBlockEnabled)
                            },
                            onClick = {
                                val siteUrl = ui.url
                                val allow = adBlockEnabled
                                val view = webView
                                menu = false
                                savingSiteAllowance = true
                                scope.launch {
                                    try {
                                        vm.setSiteAllowed(siteUrl, allow)
                                        if (vm.ui.value.url == siteUrl && webView === view) view?.reload()
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "Could not save site preference", Toast.LENGTH_SHORT).show()
                                    } finally {
                                        savingSiteAllowance = false
                                    }
                                }
                            },
                        )
                        libraryError?.let { error ->
                            DropdownMenuItem(text = { Text("$error. Retry") }, leadingIcon = { Icon(QtIcons.Refresh, null) },
                                onClick = { menu = false; vm.reloadLibrary() })
                        }
                        DropdownMenuItem(enabled = BrowserLibraryStore.isWebPage(ui.url), text = { Text(if (saved) "Remove bookmark" else "Bookmark page") }, leadingIcon = {
                            Icon(if (saved) QtIcons.Bookmark else QtIcons.BookmarkBorder, null)
                        }, onClick = { vm.toggleBookmark(); menu = false })
                        if (onBulk != null) DropdownMenuItem(text = { Text("Download all on this page") }, leadingIcon = { Icon(QtIcons.Checklist, null) }, onClick = {
                            menu = false
                            // Every post the page lists (a profile's grid, a feed, a playlist), one link each: a bulk download.
                            webView?.evaluateJavascript(COLLECT_LINKS_JS) { result ->
                                val links = runCatching {
                                    val arr = org.json.JSONArray(org.json.JSONTokener(result).nextValue() as String)
                                    (0 until arr.length()).map { arr.getString(it) }
                                }.getOrDefault(emptyList()).filter { Urls.namesOneMedia(it) }.distinct()
                                if (links.isEmpty()) Toast.makeText(context, "No videos or posts found on this page", Toast.LENGTH_SHORT).show()
                                else onBulk(ui.title.substringBefore(" | ").substringBefore(" - ").trim().take(60), links)
                            }
                        })
                        DropdownMenuItem(text = { Text("Bookmarks") }, leadingIcon = { Icon(QtIcons.Collections, null) },
                            onClick = { menu = false; onOpenBookmarks() })
                        DropdownMenuItem(text = { Text("History") }, leadingIcon = { Icon(QtIcons.History, null) },
                            onClick = { menu = false; onOpenHistory() })
                        DropdownMenuItem(text = { Text("Copy link") }, leadingIcon = { Icon(QtIcons.ContentCopy, null) }, onClick = {
                            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("url", ui.url))
                            menu = false
                        })
                        DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(QtIcons.Share, null) }, onClick = {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ui.url), "Share"))
                            menu = false
                        })
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { handoffPlayback(); webView?.goBack() }, enabled = ui.canGoBack) { Icon(QtIcons.ArrowBack, "Go back") }
                IconButton(onClick = { webView?.goForward() }, enabled = ui.canGoForward) {
                    Icon(QtIcons.ArrowBack, "Go forward", Modifier.rotate(180f))
                }
                IconButton(onClick = { vm.toggleBookmark() }, enabled = BrowserLibraryStore.isWebPage(ui.url)) {
                    Icon(if (saved) QtIcons.Bookmark else QtIcons.BookmarkBorder, if (saved) "Remove bookmark" else "Bookmark current page")
                }
            }
            if (ui.progress in 1..99 && ui.pageError == null) LinearProgressIndicator(progress = { ui.progress / 100f }, modifier = Modifier.fillMaxWidth())
            ui.pageError?.let { error ->
                Column(Modifier.fillMaxWidth().padding(MaterialTheme.spacing.lg)) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    TextButton(onClick = { webView?.reload() }, shape = MaterialTheme.shapes.medium) { Text("Retry page") }
                }
            }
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
                            super.onWindowVisibilityChanged(if (isActive && !silent) View.VISIBLE else visibility)
                        }
                    }.apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        applyBrowserSettings()
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        // Ad scripts open pop-ups/pop-unders on any tap; only real links the user tapped may open.
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(true)
                        // Sign-ins (Facebook, Instagram…) live in the WebView's own cookie store (applyBrowserSettings);
                        // QuickTube never sees passwords.
                        if (!silent) addJavascriptInterface(object {
                            @JavascriptInterface
                            fun enabled(): Boolean = isActive
                        }, "QtPlayback")
                        // Run the detector and playback policy in every frame from the very start.
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                            if (!silent) WebViewCompat.addDocumentStartJavaScript(this, BACKGROUND_PLAY_JS, setOf("*"))
                            WebViewCompat.addDocumentStartJavaScript(this, SNIFF_JS, setOf("*"))
                            if (silent) WebViewCompat.addDocumentStartJavaScript(this, SILENT_JS, setOf("*"))
                        }
                        vm.userAgent = settings.userAgentString
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun report(json: String) {
                                val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return
                                val arr = o.optJSONArray("v") ?: org.json.JSONArray()
                                val videos = (0 until arr.length()).map { i ->
                                    val v = arr.getJSONObject(i)
                                    val srcs = v.optJSONArray("s")
                                    PageVideo(
                                        sources = (0 until (srcs?.length() ?: 0)).map { srcs!!.getString(it) }.distinct(),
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
                                if (u.startsWith("http")) return false
                                // The invisible page behind the share sheet must never open another app (e.g. Facebook's
                                // "open in app" bounce); it stays on the web page.
                                if (silent) {
                                    runCatching { Intent.parseUri(u, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") }
                                        .getOrNull()?.takeIf { it.startsWith("http") }?.let(view::loadUrl)
                                    return true
                                }
                                val intent = runCatching {
                                    if (u.startsWith("intent:")) Intent.parseUri(u, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(u))
                                }.getOrNull() ?: return true
                                // Sites try to bounce visitors into their app; stay in the browser unless the user tapped a link.
                                val fallback = intent.getStringExtra("browser_fallback_url")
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

                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = run { vm.onPageStarted(url); updateNavigation(view) }

                            override fun onPageFinished(view: WebView, url: String) {
                                if (view.url != url) return
                                vm.onPageFinished(url, view.title)
                                updateNavigation(view)
                                // The WebView writes cookies to disk only every ~30 s: a sign-in followed by closing the app
                                // (swiped away, killed in the background) would be lost. Save them as soon as a page is in.
                                CookieManager.getInstance().flush()
                                if (!silent) view.evaluateJavascript(BACKGROUND_PLAY_JS, null)
                                if (silent) view.evaluateJavascript(SILENT_JS, null)
                                view.evaluateJavascript(SNIFF_JS, null)
                                grabHtml(view, vm)
                                // Players often inject their config a moment after load.
                                view.postDelayed({ if (view.url == url) grabHtml(view, vm) }, 2500)
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                vm.onUrlChanged(url, view.title, record = view.progress == 100)
                                updateNavigation(view)
                                view.postDelayed({ if (view.url == url) grabHtml(view, vm) }, 1500)
                                // Same as the original app: tapping a YouTube video opens the native video page.
                                if (YT_WATCH.containsMatchIn(url) && !url.contains("/shorts/")) {
                                    view.post {
                                        if (isActive) {
                                            openVideo(url)
                                            if (view.canGoBack()) view.goBack()
                                        }
                                    }
                                }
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
                                // target=_blank links the user tapped open a tab; a window a tapped button opens is
                                // kept only while it is a sign-in page (SignInWindows); other script pop-ups are dropped.
                                val hit = view.hitTestResult
                                val link = if (isUserGesture && (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                                        hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) hit.extra else null
                                if (link != null && link.startsWith("http") && !isSignInUrl(link)) {
                                    if (!silent && isActive) view.post { newTab(link) } else view.loadUrl(link)
                                    return false
                                }
                                return !silent && isActive && isUserGesture && signInWindows.open(resultMsg)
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
                        if (!silent) setDownloadListener { url, ua, disposition, mime, _ ->
                            if (isActive) vm.downloadFile(url, mime, URLUtil.guessFileName(url, disposition, mime))
                        }
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(this, silent || !isActive)
                        val restored = restoreState(navigationState)
                        if (restored == null) loadUrl(fallbackUrl)
                        else restored.currentItem?.let {
                            vm.restorePage(it.url, it.title)
                            updateNavigation(this)
                        }
                        webView = this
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
            Spacer(Modifier.navigationBarsPadding())
        }
        // Closed by hand: the page reloads so a sign-in that finished in the window shows.
        signIn?.let { w -> SignInOverlay(w, onClose = { signInWindows.close(); webView?.reload() }) }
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
        // Keep the page alive until ON_STOP; opening a permission dialog or sign-in must not transfer playback.
        if (!active) {
            handoffPlayback()
            webView?.evaluateJavascript("window.__qtPauseMedia && window.__qtPauseMedia();", null)
            webView?.onPause()
        }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        handoffPlayback()
        CookieManager.getInstance().flush()
        webView?.saveState(navigationState)
        saveNavigation(Bundle(navigationState))
    }
    DisposableEffect(Unit) {
        onDispose {
            handoffPlayback()
            signInWindows.close()
            webView?.webChromeClient?.onHideCustomView()
            CookieManager.getInstance().flush()
            fetcher.webView = null
            vm.pageFetch = null
            vm.apiFetch = null
            vm.openPage = null
            vm.active = false
            webView?.run {
                saveState(navigationState)
                saveNavigation(Bundle(navigationState))
                stopLoading()
                (parent as? ViewGroup)?.removeView(this)
                destroy()
            }
        }
    }
}
