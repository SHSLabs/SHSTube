package com.shslabs.shstube.core.navigation

import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.model.ItemKind
import com.shslabs.shstube.core.model.MediaItem

/** A navigation-time snapshot of the playlist or feed handed to the service-owned playback queue. */
object VideoQueue {
    @Volatile var name: String = ""
        private set
    @Volatile private var items: List<MediaItem> = emptyList()
    @Volatile var autoplayLocked: Boolean = true
        private set

    fun start(name: String, items: List<MediaItem>) {
        this.name = name
        this.items = items.filter { it.kind == ItemKind.VIDEO }.distinctBy { Urls.youtubeVideoId(it.url) ?: it.url }
        autoplayLocked = true
    }

    private fun same(a: String, b: String) = a == b || Urls.youtubeVideoId(a)?.let { it == Urls.youtubeVideoId(b) } == true

    /** Records the visible feed before navigation; playlists/channels must not become queue entries. */
    fun startFeed(name: String, items: List<MediaItem>, selected: MediaItem) {
        if (selected.kind != ItemKind.VIDEO) return
        start(name, items + selected)
        autoplayLocked = false
    }

    /** An immutable snapshot handed to Media3; an unrelated video must not inherit this playlist. */
    fun snapshotFor(url: String): List<MediaItem>? = items.takeIf { list -> list.any { same(it.url, url) } }?.toList()

    fun clear() { name = ""; items = emptyList(); autoplayLocked = true }

    /** "3 / 12" for [url] when it's in the playlist. */
    fun position(url: String): Pair<Int, Int>? = items.indexOfFirst { same(it.url, url) }.takeIf { it >= 0 }?.let { it + 1 to items.size }

    /** The video after [url] in the playlist; null at its end or when [url] isn't in it. */
    fun nextAfter(url: String): MediaItem? = items.indexOfFirst { same(it.url, url) }.takeIf { it >= 0 }?.let { items.getOrNull(it + 1) }
}
