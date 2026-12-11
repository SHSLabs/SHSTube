package com.shslabs.shstube.feature.browser

import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Each tab owns its media reader, navigation and memory-only preview. Private state is never saved. */
class BrowserTabsViewModel(
    private val savedState: SavedStateHandle,
    private val storage: BrowserTabGroupStore? = null,
) : ViewModel() {
    private val owners = mutableMapOf<String, ViewModelStoreOwner>()
    private val privateNavigation = mutableMapOf<String, Bundle>()
    private val restored = savedState.get<String>("tabs")?.let {
        runCatching { Json.decodeFromString<List<BrowserTab>>(it) }.getOrNull()
    }.orEmpty().filterNot { it.incognito }
    private val restoredGroups = savedState.get<String>("groups")?.let {
        runCatching { Json.decodeFromString<List<BrowserTabGroup>>(it) }.getOrNull()
    }.orEmpty()
    private val restoredClosedTabs = savedState.get<String>("closedTabs")?.let {
        runCatching { Json.decodeFromString<List<BrowserTab>>(it) }.getOrNull()
    }.orEmpty().filterNot { it.incognito }
    private val _state = MutableStateFlow(BrowserTabsState(
        tabs = restored, selectedId = savedState["selectedTab"],
        groups = restoredGroups, closedTabs = restoredClosedTabs,
    ))
    val state = _state.asStateFlow()
    internal val previews = mutableStateMapOf<String, BrowserTabPreview>()
    var privateProfileName = "qt-private-${UUID.randomUUID()}"
        private set
    val initialTabId: String? get() = savedState["initialTab"]
    private var initializing = false
    private var privateSetHeld = false
    private var session: String? = null
    private var screenKey by mutableStateOf<String?>(null)
    fun ownsScreen(key: String): Boolean = screenKey == key
    fun attachScreen(key: String) { screenKey = key }
    fun detachScreen(key: String) {
        if (screenKey == key) { screenKey = null; closePrivateTabs() }
    }
    private val handledRequests = savedState.get<ArrayList<String>>("browserRequests").orEmpty().toMutableSet()
    private val pendingRequests = linkedMapOf<String, String>()

    init {
        storage?.let { store -> viewModelScope.launch {
            store.error.collect { error -> _state.value = _state.value.copy(storageError = error) }
        } }
    }

    fun initialize(url: String, persistent: Boolean = true, requestKey: String? = null) {
        if (initializing) {
            if (requestKey != null && requestKey !in handledRequests) {
                if (_state.value.loading) pendingRequests[requestKey] = url else openDestination(url, requestKey)
            }
            return
        }
        initializing = true
        if (storage == null || !persistent) {
            initializeTab(url)
            requestKey?.let(::rememberRequest)
            return
        }
        session = "browser-main"
        _state.value = _state.value.copy(loading = true)
        viewModelScope.launch {
            try {
                val stored = storage.load("browser-main")
                val wasInitialized = savedState.get<Boolean>("initialized") == true
                if (stored != null) {
                    // Disk is authoritative after process death, even if Android retained an older Bundle.
                    _state.value = BrowserTabsState(stored.tabs, stored.selectedId, stored.groups,
                        stored.closedTabs, loading = true)
                    if (url != "about:blank" && (requestKey?.let { it !in handledRequests } ?: !wasInitialized)) selectOrOpen(url)
                    savedState["initialized"] = true
                }
                initializeTab(url)
                if (initialTabId == null) savedState["initialTab"] = _state.value.selectedId
                requestKey?.let(::rememberRequest)
                publish(_state.value.copy(loading = false))
                pendingRequests.toMap().forEach { (key, address) -> openDestination(address, key) }
                pendingRequests.clear()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                // Do not overwrite a snapshot that could not be read.
                session = null
                _state.value = _state.value.copy(loading = false, storageError = "Could not load saved tabs and groups")
                initializeTab(url)
                requestKey?.let(::rememberRequest)
            }
        }
    }

    private fun rememberRequest(key: String) {
        handledRequests += key
        savedState["browserRequests"] = ArrayList(handledRequests)
    }

    private fun selectOrOpen(url: String) {
        val id = _state.value.tabs.firstOrNull { !it.incognito && it.url == url }?.id ?: open(url)
        select(id)
        savedState["initialTab"] = id
    }

    private fun openDestination(url: String, key: String) {
        if (key in handledRequests) return
        if (url != "about:blank") selectOrOpen(url)
        rememberRequest(key)
    }

    private fun initializeTab(url: String) {
        if (_state.value.tabs.isEmpty() && savedState.get<Boolean>("initialized") != true) open(url)
        else if (_state.value.tabs.isNotEmpty() && _state.value.selected == null) select(_state.value.tabs.first().id)
        if (initialTabId == null && savedState.get<Boolean>("initialized") != true) savedState["initialTab"] = _state.value.selectedId
        savedState["initialized"] = true
    }

    fun retryStorage() {
        if (session != null) storage?.enqueue(checkNotNull(session), _state.value)
        else { initializing = false; initialize(_state.value.selected?.url ?: "about:blank") }
    }

    fun open(url: String = "about:blank", incognito: Boolean = false, groupId: String? = null): String {
        if (incognito && !privateSetHeld) {
            privateProfileName = "qt-private-${UUID.randomUUID()}"
            BrowserPrivateSessions.retain(privateProfileName)
            privateSetHeld = true
        }
        val tab = BrowserTab(UUID.randomUUID().toString(), url, incognito = incognito,
            groupId = groupId?.takeIf { !incognito && _state.value.groups.any { group -> group.id == it } })
        publish(touchGroups(_state.value.open(tab), setOfNotNull(tab.groupId)))
        return tab.id
    }

    fun select(id: String) = publish(_state.value.select(id))

    fun close(id: String) = closeTabs(setOf(id))

    fun closeTabs(ids: Set<String>, rememberClosed: Boolean = true) {
        val previous = _state.value
        val closing = previous.tabs.filter { it.id in ids }
        if (closing.isEmpty()) return
        var next = previous
        closing.forEach { next = next.close(it.id) }
        if (rememberClosed) next = next.copy(closedTabs =
            (closing.filterNot { it.incognito }.reversed() + previous.closedTabs).take(30))
        publish(touchGroups(next, closing.mapNotNull { it.groupId }.toSet()))
        if (privateSetHeld && next.tabs.none { it.incognito }) {
            BrowserPrivateSessions.release(privateProfileName)
            privateSetHeld = false
        }
        closing.forEach { tab ->
            owners.keys.filter { it.startsWith("${tab.id}:") }.toList().forEach {
                owners.remove(it)?.viewModelStore?.clear()
            }
            privateNavigation.remove(tab.id)
            previews.remove(tab.id)
            savedState.remove<Bundle>("navigation-${tab.id}")
        }
    }

    fun closeAll(rememberClosed: Boolean = true) {
        closeTabs(_state.value.tabs.map { it.id }.toSet(), rememberClosed)
        savedState.remove<String>("initialTab")
        savedState["initialized"] = true
    }

    fun clearRecovery() = publish(_state.value.copy(closedTabs = emptyList(), groups = emptyList()))

    suspend fun persistClearedSession() {
        if (session != null) storage?.save(checkNotNull(session), _state.value)
    }

    suspend fun flush() {
        if (session != null && !_state.value.loading) storage?.save(checkNotNull(session), _state.value)
    }

    fun reopen(id: String): String? {
        val closed = _state.value.closedTabs.firstOrNull { it.id == id } ?: return null
        val tab = closed.copy(id = UUID.randomUUID().toString(), startUrl = closed.url,
            canGoBack = false, canGoForward = false,
            groupId = closed.groupId?.takeIf { group -> _state.value.groups.any { it.id == group } })
        publish(touchGroups(_state.value.copy(closedTabs = _state.value.closedTabs.filterNot { it.id == id }).open(tab),
            setOfNotNull(tab.groupId)))
        return tab.id
    }

    fun createGroup(title: String, tabIds: Set<String>): String {
        val group = BrowserTabGroup(UUID.randomUUID().toString(), title.trim())
        val tabs = _state.value.tabs.map {
            if (it.id in tabIds && !it.incognito) it.copy(groupId = group.id) else it
        }
        val touched = _state.value.tabs.filter { it.id in tabIds && !it.incognito }.mapNotNull { it.groupId }.toSet()
        publish(touchGroups(_state.value.copy(groups = _state.value.groups + group, tabs = tabs), touched))
        return group.id
    }

    fun renameGroup(id: String, title: String) {
        if (title.isBlank()) return
        publish(_state.value.copy(groups = _state.value.groups.map {
            if (it.id == id) it.copy(title = title.trim(), updatedAt = System.currentTimeMillis()) else it
        }))
    }

    fun assignGroup(ids: Set<String>, groupId: String?) {
        if (groupId != null && _state.value.groups.none { it.id == groupId }) return
        val touched = _state.value.tabs.filter { it.id in ids && !it.incognito }.mapNotNull { it.groupId }.toSet() + setOfNotNull(groupId)
        publish(touchGroups(_state.value.copy(tabs = _state.value.tabs.map {
            if (it.id in ids && !it.incognito) it.copy(groupId = groupId) else it
        }), touched))
    }

    fun ungroup(id: String) {
        publish(_state.value.copy(groups = _state.value.groups.filterNot { it.id == id },
            tabs = _state.value.tabs.map { if (it.groupId == id) it.copy(groupId = null) else it },
            closedTabs = _state.value.closedTabs.map { if (it.groupId == id) it.copy(groupId = null) else it }))
    }

    fun closeGroup(id: String) {
        closeTabs(_state.value.tabs.filter { it.groupId == id }.map { it.id }.toSet())
        ungroup(id)
    }

    private fun touchGroups(state: BrowserTabsState, ids: Set<String>) = state.copy(groups = state.groups.map {
        if (it.id in ids) it.copy(updatedAt = System.currentTimeMillis()) else it
    })

    fun update(id: String, page: BrowserUi) {
        if (page.url.isBlank()) return
        val before = _state.value
        val next = before.update(id, page)
        val old = before.tabs.firstOrNull { it.id == id }
        val changed = next.tabs.firstOrNull { it.id == id }
        publish(if (old?.url != changed?.url || old?.title != changed?.title)
            touchGroups(next, setOfNotNull(changed?.groupId)) else next)
    }

    fun owner(id: String, pageKey: String): ViewModelStoreOwner = owners.getOrPut("$id:$pageKey") {
        object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    }

    fun navigation(id: String): Bundle = if (_state.value.tabs.any { it.id == id && it.incognito })
        privateNavigation.getOrPut(id) { Bundle() } else savedState.get<Bundle>("navigation-$id") ?: Bundle()

    fun saveNavigation(id: String, bundle: Bundle) {
        val tab = _state.value.tabs.firstOrNull { it.id == id } ?: return
        if (tab.incognito) privateNavigation[id] = bundle else savedState["navigation-$id"] = bundle
    }

    private fun publish(state: BrowserTabsState) {
        if (_state.value == state) return
        _state.value = state
        val normal = state.tabs.filterNot { it.incognito }
        savedState["tabs"] = Json.encodeToString(normal)
        savedState["groups"] = Json.encodeToString(state.groups)
        savedState["closedTabs"] = Json.encodeToString(state.closedTabs.filterNot { it.incognito })
        savedState["selectedTab"] = state.selectedId?.takeIf { id -> normal.any { it.id == id } }
        if (session != null && !state.loading) storage?.enqueue(checkNotNull(session), state)
    }

    /** Private tabs belong to the visible browser session, not to the Activity-scoped recovery owner. */
    fun closePrivateTabs() = closeTabs(_state.value.tabs.filter { it.incognito }.map { it.id }.toSet(), rememberClosed = false)

    override fun onCleared() {
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
        privateNavigation.clear()
        previews.clear()
        if (privateSetHeld) BrowserPrivateSessions.release(privateProfileName)
        if (session != null && !_state.value.loading) storage?.enqueue(checkNotNull(session), _state.value)
    }
}

internal data class BrowserTabPreview(val image: Bitmap? = null, val favicon: Bitmap? = null)
