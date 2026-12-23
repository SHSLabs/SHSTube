package com.shslabs.shstube.feature.browser

import androidx.lifecycle.ViewModel
import com.shslabs.shstube.core.common.Urls
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.BrowserAdBlockRepository
import com.shslabs.shstube.core.data.BrowserRepository
import com.shslabs.shstube.core.downloadsheet.DownloadSheetController
import com.shslabs.shstube.core.downloadsheet.SheetTarget
import com.shslabs.shstube.core.downloadsheet.sheetTarget
import com.shslabs.shstube.core.extractor.InstagramFetcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shslabs.shstube.core.extractor.InstagramReader
import com.shslabs.shstube.core.extractor.PageMedia
import com.shslabs.shstube.core.extractor.PageMediaParser
import com.shslabs.shstube.core.extractor.StreamCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.shslabs.shstube.core.extractor.StreamResolver
import com.shslabs.shstube.core.extractor.WebMediaFinder
import com.shslabs.shstube.core.model.DownloadOption
import com.shslabs.shstube.core.model.FormatKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A media request the page made (network sniffing), newest last. */
data class SniffedMedia(val url: String, val seenAt: Long = System.currentTimeMillis())

/** A <video> element as reported by the page script. */
data class PageVideo(
    val sources: List<String>,
    /** Playback began right after the user touched the page (a tap on play), as opposed to autoplay. */
    val userStarted: Boolean = false,
    val playing: Boolean,
    val currentTime: Double,
    val duration: Double,
    val muted: Boolean,
    val loop: Boolean,
    val width: Double,
    val viewportWidth: Double,
    val poster: String?,
    /** The video's own page (/video/…, /reel/…, /p/…) when it plays inside a feed or profile; null otherwise. */
    val link: String? = null,
    val isAudio: Boolean = false,
)

data class BrowserUi(
    val url: String = "",
    val title: String = "",
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    /** The video the user is actually watching; null on listing pages or before playback starts. */
    val mainVideo: PageVideo? = null,
    /** The video the page declares in its player data (known before playback starts). */
    val pageMedia: PageMedia? = null,
    val pageImage: String? = null,
    val sniffed: List<SniffedMedia> = emptyList(),
    val pageError: String? = null,
)

class BrowserViewModel(
    private val repo: BrowserLibraryStore,
    private val sheet: DownloadSheetController,
    private val adBlock: BrowserAdBlockRepository,
    private val instagram: InstagramFetcher,
    private val player: com.shslabs.shstube.core.media.PlayerController,
) : ViewModel() {
    private val _ui = MutableStateFlow(BrowserUi())
    val ui: StateFlow<BrowserUi> = _ui
    private val currentUrl = MutableStateFlow("")
    val adBlockState = adBlock.state
    private val requestFilter = BrowserRequestFilter(adBlock)

    fun refreshAdBlock() = viewModelScope.launch {
        try { adBlock.refreshIfDue() }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failed: Exception) { android.util.Log.w("Browser", "Filter refresh failed: ${failed.javaClass.simpleName}") }
    }

    fun pageRules(url: String, tokens: String) = adBlock.pageRules(url, tokens)

    suspend fun setSiteAllowed(siteUrl: String, allowed: Boolean) {
        if (!privateSession) adBlock.setAllowed(siteUrl, allowed)
    }

    /** Called on WebView's request thread; only reads immutable state and the filter snapshot. */
    fun shouldBlockRequest(url: String, headers: Map<String, String>, isMainFrame: Boolean, mediaCandidate: Boolean): Boolean {
        val page = _ui.value
        val media = page.pageMedia
        val detectedMedia = mediaCandidate || page.mainVideo?.sources?.contains(url) == true ||
            page.sniffed.any { it.url == url } || media?.candidates?.any { it.url == url } == true ||
            media?.photos?.contains(url) == true || media?.music == url
        return requestFilter.shouldBlock(url, page.url, headers, isMainFrame, detectedMedia)
    }

    /** Fetch through the open page (set by the screen while the WebView is alive). */
    var pageFetch: (suspend (String) -> String?)? = null
    /** [pageFetch] with request headers. */
    var apiFetch: (suspend (String, Map<String, String>) -> String?)? = null

    /** The WebView's own User-Agent; media servers often check it matches the session's cookies. */
    var userAgent: String? = null
    var privateSession = false
    var cookieLookup: (String) -> String? = { android.webkit.CookieManager.getInstance().getCookie(it) }

    val bookmarked = combine(currentUrl, repo.state) { url, library -> library.bookmarks.any { it.url == url } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val libraryError = repo.state.map { it.error }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Inactive tabs keep their page state without opening media sheets in the foreground. */
    var active = true
        set(value) {
            val becameActive = value && !field
            field = value
            if (becameActive) maybeAutoDownload()
        }
    private var lastRecordedUrl: String? = null

    private fun sessionHeaders(mediaUrl: String): Map<String, String> = buildMap {
        put("Referer", _ui.value.url)
        android.net.Uri.parse(_ui.value.url).let { page ->
            if (page.scheme == "http" || page.scheme == "https") page.encodedAuthority?.let { put("Origin", "${page.scheme}://$it") }
        }
        userAgent?.let { put("User-Agent", it) }
        cookieLookup(mediaUrl)?.let { put("Cookie", it) }
    }

    fun onPageStarted(url: String) {
        _ui.update { it.copy(pageError = null, progress = 0) }
        lastRecordedUrl = null
        onNavigated(url)
        instagramPageAttempts.remove(url)
        instagramOpened = null
        instagramResult = null
        instagramFailed = null
        // Public posts need no completed WebView document. The page/session fallback waits for page completion.
        if (active && autoDownload && !autoDone && InstagramReader.isSupportedUrl(url)) viewModelScope.launch {
            if (!autoDone && openInstagram(url, allowPageFetch = false)) autoDone = true
        }
    }

    fun onUrlChanged(url: String, title: String?, record: Boolean = false) {
        onNavigated(url)
        if (title != null) _ui.update { it.copy(title = title) }
        if (record) recordVisit(url, title)
    }

    fun restorePage(url: String, title: String?) {
        onUrlChanged(url, title)
        lastRecordedUrl = url
    }

    private fun recordVisit(url: String, title: String?) {
        if (!recordHistory || _ui.value.pageError != null || lastRecordedUrl == url || !BrowserLibraryStore.isWebPage(url)) return
        lastRecordedUrl = url
        viewModelScope.launch { repo.recordVisit(title.orEmpty(), url) }
    }

    /** New page: forget the previous page's video, keep only requests from the last moments (SPA navigations). */
    private fun onNavigated(url: String) {
        currentUrl.value = url
        // The automatic download is for the shared link's own page: once the user (or the page) goes elsewhere —
        // a reel or feed video under a photo post — it would take that video instead.
        if (autoPage != null && pathOf(url) != autoPage) autoDownload = false
        _ui.update { s ->
            if (s.url.substringBefore('#') == url.substringBefore('#')) s.copy(url = url)
            else {
                val recent = System.currentTimeMillis() - 3000
                frames.clear()
                instagramOpened = null
                instagramResult = null
                instagramFailed = null
                instagramPageAttempts.clear()
                s.copy(url = url, title = "", mainVideo = null, pageMedia = null, pageImage = null, sniffed = s.sniffed.filter { it.seenAt >= recent })
            }
        }
    }

    /** False for the invisible browser behind the share sheet: those pages weren't visited by the user. */
    var recordHistory = true

    fun onPageFinished(url: String, title: String?) {
        onNavigated(url)
        // Redirects (a share link → the post) are done by now: this is the page the link stands for.
        if (autoDownload && autoPage == null && !isRedirector(url)) autoPage = pathOf(url)
        _ui.update { it.copy(title = title.orEmpty()) }
        recordVisit(url, title)
        // Shared or pasted Instagram post: its photos and videos come from the post itself, no need to wait for playback.
        if (active && autoDownload && !autoDone && InstagramReader.isSupportedUrl(url)) viewModelScope.launch {
            if (autoDone) return@launch
            if (openInstagram(url)) autoDone = true
            else instagramFailed = url
            maybeAutoDownload()
        }
    }

    /** The Instagram post whose embed couldn't be read: the usual video detection takes over for it. */
    private var instagramFailed: String? = null

    private val instagramLock = Mutex()
    private val instagramPageAttempts = mutableSetOf<String>()
    private var instagramOpened: String? = null
    private var instagramResult: Pair<String, SheetTarget.Direct>? = null
    private var instagramResultAt = 0L

    /** One coordinated reader attempt per document/session; generic fallback never repeats a failed pair. */
    private suspend fun openInstagram(url: String, allowPageFetch: Boolean = true): Boolean = instagramLock.withLock {
        if (!active || privateSession || !InstagramReader.isSupportedUrl(url)) return@withLock false
        if (instagramOpened == url) return@withLock true
        instagramResult?.takeIf { it.first == url && System.currentTimeMillis() - instagramResultAt < 120_000 }?.let {
            sheet.openDirect(it.second)
            instagramOpened = url
            return@withLock true
        }
        val started = System.currentTimeMillis()
        var post = instagram.read(url)
        if (post == null && allowPageFetch && instagramPageAttempts.add(url)) {
            post = InstagramReader.postPageUrl(url)?.let { page ->
                pageFetch?.invoke(page)?.let { html -> withContext(Dispatchers.Default) { InstagramReader.parsePostPage(url, html) } }
            }
            val api = InstagramReader.requestApiUrl(url)
            if (post == null && api != null) post = apiFetch?.invoke(api, InstagramReader.API_HEADERS)?.let { json ->
                withContext(Dispatchers.Default) { InstagramReader.parseApi(json, InstagramReader.storyId(url)) }
            }
            if (post == null) post = InstagramReader.requestEmbedUrl(url)?.let { embed ->
                pageFetch?.invoke(embed)?.let { html -> withContext(Dispatchers.Default) { InstagramReader.parseEmbed(html) } }
            }
            post = post?.let { instagram.checkEmbedAudio(it, url) }
        }
        // A page-session embed can also contain only the reel's poster; keep the video fallback reachable.
        if (InstagramReader.isVideoPermalink(url) && post?.items?.none { it.isVideo } == true) post = null
        com.shslabs.shstube.core.common.QtLog.i("InstagramTiming",
            "browser reader ${if (post == null) "miss" else "success"} in ${System.currentTimeMillis() - started} ms")
        val fallback = if (post == null && allowPageFetch) instagram.readVideoFallback(url) else null
        // A navigation during extraction must not reopen the old post's sheet.
        if (!active || pathOf(_ui.value.url) != pathOf(url)) return@withLock false
        val target = post?.sheetTarget(url, instagram) ?: fallback?.let {
            SheetTarget.Direct(it.title, url, it.thumbnail, it.options, it.headers,
                items = it.options.any { option -> option.itemId != null }, durationSec = it.durationSec)
        } ?: return@withLock false
        instagramResult = url to target
        instagramResultAt = System.currentTimeMillis()
        sheet.openDirect(target)
        instagramOpened = url
        true
    }

    fun onPageError(url: String, message: String) {
        if (_ui.value.url == url) _ui.update {
            it.copy(pageError = message, progress = 100, mainVideo = null, pageMedia = null)
        }
    }

    fun onProgress(p: Int, canGoBack: Boolean, canGoForward: Boolean) = _ui.update {
        it.copy(progress = p, canGoBack = canGoBack, canGoForward = canGoForward)
    }

    fun onTitleChanged(title: String?) {
        if (!title.isNullOrBlank()) _ui.update { it.copy(title = title) }
    }

    /** Network-level sniffing: playlists and media files the page requests. */
    fun onMediaRequest(url: String) {
        if (!url.startsWith("http") || url.contains("googlevideo.com") || StreamResolver.isSegment(url)) return
        _ui.update { s ->
            if (s.sniffed.any { it.url == url }) s
            else s.copy(sniffed = (s.sniffed + SniffedMedia(url)).takeLast(40))
        }
    }

    /** Latest <video> report per frame (top page + iframes), with arrival time. */
    private val frames = mutableMapOf<String, Pair<Long, List<PageVideo>>>()

    /** Page-script report of <video> elements from one frame. */
    fun onPageReport(frameId: String, isTop: Boolean, videos: List<PageVideo>, title: String?, image: String?) {
        val now = System.currentTimeMillis()
        frames[frameId] = now to videos
        frames.entries.removeAll { now - it.value.first > 6000 }
        val all = frames.values.flatMap { it.second }
        val main = all.filter(::isMainVideo).maxWithOrNull(compareBy<PageVideo> { it.playing }
            .thenBy { if (it.duration > 0) it.duration else 1e9 })
        _ui.update { s ->
            val previous = s.mainVideo
            val previousReport = previous?.let { old -> all.firstOrNull { it.sources == old.sources && it.isAudio == old.isAudio } }
            s.copy(
                // Keep the selected element's paused/ended state current so lifecycle handoff cannot restart it.
                mainVideo = main ?: previousReport ?: previous?.copy(playing = false),
                title = title?.takeIf { it.isNotBlank() } ?: s.title,
                pageImage = image ?: s.pageImage,
            )
        }
        maybeAutoDownload()
    }

    /**
     * A "real" video: playback started, and either the user started it (tapped play), or it autoplays big,
     * with sound or long enough not to be a preview. Listing pages autoplay small, muted, looping previews — those never qualify.
     */
    private fun isMainVideo(v: PageVideo): Boolean {
        if (!(v.playing || v.currentTime > 0.5)) return false
        if (v.isAudio) return v.userStarted && !v.muted
        if (v.width < 80) return false
        val big = v.viewportWidth > 0 && v.width >= v.viewportWidth * 0.6
        if (v.userStarted && (big || !v.muted)) return true
        val knownDuration = v.duration > 0
        if (v.muted && v.loop) return false
        if (knownDuration && v.duration < 10) return false
        if (v.muted && knownDuration && v.duration < 45) return false
        return big || !v.muted
    }

    /** Rendered page HTML (with the user's cookies/age gate passed) → declared video sources. */
    fun onPageHtml(url: String, html: String) {
        viewModelScope.launch {
            val media = withContext(Dispatchers.Default) { runCatching { PageMediaParser.parse(html, url) }.getOrNull() } ?: return@launch
            _ui.update { s -> if (s.url.substringBefore('#') != url.substringBefore('#')) s else s.copy(pageMedia = media) }
            maybeAutoDownload()
        }
    }

    /** Automatic lifecycle handoff runs synchronously, before the tab's ViewModel or WebView can be destroyed. */
    fun continueInBackground(videoRequired: Boolean): String? {
        if (privateSession || !recordHistory || !adBlockState.value.options.background) return null
        val page = _ui.value
        val video = page.mainVideo?.takeIf { it.playing && !it.muted } ?: return null
        // A native player started after this page must not be replaced by a stale page report.
        // Media3 can retain playWhenReady after stop() and clearMediaItems(). An empty
        // timeline has no native playback to protect, even if that flag is still set.
        if (player.state.value.let { it.starting || it.current != null && it.playWhenReady && it.error == null && !it.ended }) return null
        val direct = video.sources.firstOrNull { source ->
            val uri = android.net.Uri.parse(source)
            (uri.scheme == "http" || uri.scheme == "https") && !StreamResolver.isSegment(source)
        }
        val nativePage = Urls.youtubeVideoId(page.url) != null ||
            com.shslabs.shstube.core.extractor.VimeoReader.videoId(page.url) != null ||
            com.shslabs.shstube.core.extractor.DailymotionReader.videoId(page.url) != null ||
            com.shslabs.shstube.core.extractor.BilibiliReader.videoId(page.url) != null
        // Blob/MSE and DRM-only elements have no transferable source; do not play a guessed feed item or ad.
        if (direct == null && !nativePage) return null
        val item = if (!videoRequired && Urls.youtubeVideoId(page.url) != null) {
            com.shslabs.shstube.core.media.OnlineAudio.item(page.url, page.title, "YouTube", page.pageImage)
                .copy(startPositionMs = (video.currentTime * 1000).toLong().coerceAtLeast(0))
        } else if (direct != null && !nativePage) com.shslabs.shstube.core.media.PlayItem(
            id = "browser:${page.url}", uri = direct, title = page.title.ifBlank { Urls.host(page.url) ?: page.url },
            artist = Urls.host(page.url).orEmpty(), artwork = video.poster?.takeIf { it.startsWith("http") } ?: page.pageImage,
            isVideo = !video.isAudio, historyKey = page.url,
            startPositionMs = (video.currentTime * 1000).toLong().coerceAtLeast(0), httpHeaders = sessionHeaders(direct),
        ) else com.shslabs.shstube.core.media.OnlineVideo.item(
            com.shslabs.shstube.core.model.MediaItem(url = page.url, title = page.title, thumbnail = page.pageImage),
        ).copy(startPositionMs = (video.currentTime * 1000).toLong().coerceAtLeast(0))
        // Mark the snapshot before dispatch so ON_PAUSE, tab disposal and ON_STOP cannot hand it off twice.
        _ui.update { it.copy(mainVideo = video.copy(playing = false)) }
        player.play(listOf(item))
        return item.occurrenceId
    }

    /** Set when the browser was opened from a pasted/shared link: show the download sheet as soon as possible, once. */
    var autoDownload = false

    /** Path of the page the shared link opened (after redirects); null until it has loaded. */
    private var autoPage: String? = null

    /** Short links that only send the browser on to the real page. */
    private fun isRedirector(url: String) = pathOf(url).let { p ->
        "/share/" in "$p/" || listOf("fb.watch", "l.facebook.com", "lm.facebook.com", "youtu.be", "t.co", "vt.tiktok.com", "vm.tiktok.com").any { p.startsWith("$it/") || p == it }
    }

    private fun pathOf(url: String) = runCatching { java.net.URI(url).let { "${it.host?.removePrefix("www.")?.removePrefix("m.")}${it.path?.trimEnd('/')}" } }.getOrDefault(url)
    private var autoDone = false

    private fun maybeAutoDownload() {
        if (privateSession || !active || !autoDownload || autoDone) return
        val s = _ui.value
        // An Instagram post is read from the post itself (onPageFinished); the video detection is its fallback.
        if (InstagramReader.isSupportedUrl(s.url) && instagramFailed != s.url) return
        if (s.pageMedia == null && s.mainVideo == null) return
        autoDone = true
        // The coordinated Instagram attempt has already failed; do not repeat it via the manual button path.
        downloadPlaying(isNativePage = false)
    }

    fun toggleBookmark() = viewModelScope.launch {
        if (!privateSession) repo.toggleBookmark(_ui.value.title, _ui.value.url)
    }
    fun reloadLibrary() = viewModelScope.launch { repo.load() }

    /** Download button: native extraction for supported pages, otherwise the video that is playing. */
    fun download(isNativePage: Boolean) {
        if (privateSession) return
        val s = _ui.value
        if (InstagramReader.isSupportedUrl(s.url)) {
            // A manual tap is an explicit retry (possibly after sign-in), unlike automatic detection callbacks.
            instagramOpened = null
            instagramPageAttempts.remove(s.url)
            viewModelScope.launch {
                if (!openInstagram(s.url) && active && pathOf(_ui.value.url) == pathOf(s.url)) {
                    instagramFailed = s.url
                    downloadPlaying(isNativePage)
                }
            }
            return
        }
        downloadPlaying(isNativePage)
    }

    /** Opens a page in the WebView (set by the screen). */
    var openPage: ((String) -> Unit)? = null

    private fun downloadPlaying(isNativePage: Boolean) {
        val s = _ui.value
        val main = s.mainVideo
        // A video playing in a feed or profile (TikTok, Instagram…): the page's data and title belong to the whole page,
        // so open the video's own page and download from there, as for a shared link.
        val own = main?.link?.takeIf { !Urls.namesOneMedia(s.url) && Urls.namesOneMedia(it) && Urls.host(it) == Urls.host(s.url) }
        val open = openPage
        if (own != null && open != null && !isNativePage) {
            autoDownload = true; autoDone = false; autoPage = null; instagramFailed = null
            open(own)
            return
        }
        // Facebook's page data lists the first post it loaded, not the reel or feed video being watched now
        // (reels are a reel's own address: the sheet reads that post directly).
        // Instagram's generic page data may be a poster or a partial carousel; only its post reader owns photos.
        val declared = s.pageMedia.takeUnless {
            com.shslabs.shstube.core.extractor.FacebookReader.isFacebook(s.url) || InstagramReader.isSupportedUrl(s.url)
        }
        // A photo post (TikTok photo mode): its photos, plus a video of them with the post's music.
        if (declared != null && declared.photos.isNotEmpty()) {
            sheet.openDirect(SheetTarget.Direct(
                title = declared.title?.takeIf { it.isNotBlank() } ?: s.title, thumbnail = declared.thumbnail ?: declared.photos.first(),
                pageUrl = s.url, options = com.shslabs.shstube.core.downloadsheet.photoPostOptions(declared.photos, declared.music),
                headers = sessionHeaders(declared.photos.first()), items = true,
            ))
            return
        }
        if ((isNativePage && !privateSession) || (main == null && declared == null)) {
            // The shared site extractor reads the normal profile. Private pages use only in-page media.
            if (!privateSession) sheet.open(s.url)
            return
        }
        val direct = main?.sources?.filter { it.startsWith("http") }?.distinct().orEmpty()
        val playing = direct.map { StreamCandidate(it) }
        // Streams the page actually loaded: always offered as a fallback (newest first) in case declared data is stale or blocked.
        val sniffed = s.sniffed.reversed().map { StreamCandidate(it.url) }
        // A feed video without a page of its own (a TikTok ad, a sponsored clip): the page's data is the feed's first
        // post, so the file the playing video uses comes first.
        val feedOnly = main != null && playing.isNotEmpty() && !Urls.namesOneMedia(s.url)
        val candidates = (if (feedOnly) playing + declared?.candidates.orEmpty() + sniffed else declared?.candidates.orEmpty() + playing + sniffed)
            .distinctBy { it.url }
        sheet.openDirect(
            SheetTarget.Sniffed(
                // The page's title and picture are its first post's: not this feed video's.
                title = declared?.title?.takeIf { it.isNotBlank() && !feedOnly } ?: s.title.ifBlank { "video" },
                pageUrl = s.url,
                thumbnail = (if (feedOnly) main?.poster?.takeIf { it.startsWith("http") } else null)
                    ?: declared?.thumbnail ?: main?.poster?.takeIf { it.startsWith("http") } ?: s.pageImage,
                candidates = candidates,
                // The video playing first: on feeds (Facebook) the page's declared data can belong to another post.
                durationSec = main?.duration?.takeIf { it > 0 && it.isFinite() } ?: declared?.durationSec,
                headers = sessionHeaders(candidates.firstOrNull()?.url ?: s.url),
                pageFetch = pageFetch,
            ),
        )
    }

    fun downloadFile(url: String, mime: String?, fileName: String?) {
        if (privateSession) return
        val m = mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" } ?: WebMediaFinder.mimeFor(url)
        val ext = fileName?.substringAfterLast('.', "")?.takeIf { it.length in 2..5 } ?: WebMediaFinder.extFor(m)
        sheet.openDirect(
            SheetTarget.Direct(
                title = fileName?.substringBeforeLast('.') ?: url.substringAfterLast('/').substringBefore('?').ifBlank { "download" },
                pageUrl = _ui.value.url, thumbnail = null,
                options = listOf(DownloadOption("f", if (m.startsWith("audio")) FormatKind.AUDIO else FormatKind.VIDEO, "Download file", ext.uppercase(), ext, m, url)),
                headers = sessionHeaders(url),
            ),
        )
    }
}

class SitesViewModel(private val repo: BrowserRepository, private val library: BrowserLibraryStore) : ViewModel() {
    val sites = repo.sites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val libraryState = library.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BrowserLibraryState())
    fun add(name: String, url: String) = viewModelScope.launch { repo.addSite(name, url) }
    fun delete(ids: List<Long>) = viewModelScope.launch { repo.deleteSites(ids) }
    fun deleteHistory(id: Long) = viewModelScope.launch { library.deleteHistory(id) }
    fun clearHistory() = viewModelScope.launch { library.clearHistory() }
    fun removeBookmark(url: String) = viewModelScope.launch { library.removeBookmark(url) }
    fun reloadLibrary() = viewModelScope.launch { library.load() }
}
