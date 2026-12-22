package com.shslabs.shstube.feature.browser

import kotlinx.serialization.Serializable

/** Metadata is separate from each tab's WebView navigation bundle and media-detection ViewModel. */
@Serializable
data class BrowserTab(
    val id: String,
    val startUrl: String,
    val url: String = startUrl,
    val title: String = "",
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val groupId: String? = null,
    val incognito: Boolean = false,
)

@Serializable
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
data class BrowserTabGroup(
    val id: String,
    val title: String,
    // Comparing with the dynamic default can omit a freshly updated timestamp on save.
    @kotlinx.serialization.EncodeDefault
    val updatedAt: Long = System.currentTimeMillis(),
)

data class BrowserTabsState(
    val tabs: List<BrowserTab> = emptyList(),
    val selectedId: String? = null,
    val groups: List<BrowserTabGroup> = emptyList(),
    val closedTabs: List<BrowserTab> = emptyList(),
    val loading: Boolean = false,
    val storageError: String? = null,
) {
    val selected: BrowserTab? get() = tabs.firstOrNull { it.id == selectedId }

    fun open(tab: BrowserTab): BrowserTabsState = if (tabs.any { it.id == tab.id }) select(tab.id)
        else copy(tabs = tabs + tab, selectedId = tab.id)

    fun select(id: String): BrowserTabsState = if (tabs.any { it.id == id }) copy(selectedId = id) else this

    fun close(id: String): BrowserTabsState {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return this
        val remaining = tabs.filterNot { it.id == id }
        val next = if (selectedId != id) selectedId else remaining.getOrNull(index.coerceAtMost(remaining.lastIndex))?.id
        return copy(tabs = remaining, selectedId = next)
    }

    fun closeAll(): BrowserTabsState = copy(tabs = emptyList(), selectedId = null)

    fun update(id: String, page: BrowserUi): BrowserTabsState = copy(tabs = tabs.map { tab ->
        if (tab.id != id) tab else tab.copy(
            url = page.url.ifBlank { tab.url },
            title = page.title,
            canGoBack = page.canGoBack,
            canGoForward = page.canGoForward,
        )
    })
}
