package com.shslabs.shstube.feature.browser

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Each tab owns its media reader and WebView back/forward bundle, including across recreation. */
class BrowserTabsViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    private val owners = mutableMapOf<String, ViewModelStoreOwner>()
    private val restored = savedState.get<String>("tabs")?.let {
        runCatching { Json.decodeFromString<List<BrowserTab>>(it) }.getOrNull()
    }.orEmpty()
    private val _state = MutableStateFlow(BrowserTabsState(restored, savedState["selectedTab"]))
    val state = _state.asStateFlow()
    val initialTabId: String? get() = savedState["initialTab"]

    fun initialize(url: String) {
        if (_state.value.tabs.isEmpty() && savedState.get<Boolean>("initialized") != true) open(url)
        else if (_state.value.tabs.isNotEmpty() && _state.value.selected == null) select(_state.value.tabs.first().id)
        if (initialTabId == null && savedState.get<Boolean>("initialized") != true) savedState["initialTab"] = _state.value.selectedId
        savedState["initialized"] = true
    }

    fun open(url: String = "about:blank"): String {
        val tab = BrowserTab(UUID.randomUUID().toString(), url)
        publish(_state.value.open(tab))
        return tab.id
    }

    fun select(id: String) = publish(_state.value.select(id))

    fun close(id: String) {
        publish(_state.value.close(id))
        owners.remove(id)?.viewModelStore?.clear()
        savedState.remove<Bundle>("navigation-$id")
    }

    fun closeAll() {
        val ids = _state.value.tabs.map { it.id }
        publish(_state.value.closeAll())
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
        ids.forEach { savedState.remove<Bundle>("navigation-$it") }
        savedState.remove<String>("initialTab")
        savedState["initialized"] = true
    }

    fun update(id: String, page: BrowserUi) {
        if (page.url.isNotBlank()) publish(_state.value.update(id, page))
    }

    fun owner(id: String): ViewModelStoreOwner = owners.getOrPut(id) {
        object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    }

    fun navigation(id: String): Bundle = savedState.get<Bundle>("navigation-$id") ?: Bundle()

    fun saveNavigation(id: String, bundle: Bundle) {
        if (_state.value.tabs.any { it.id == id }) savedState["navigation-$id"] = bundle
    }

    private fun publish(state: BrowserTabsState) {
        if (_state.value == state) return
        _state.value = state
        savedState["tabs"] = Json.encodeToString(state.tabs)
        savedState["selectedTab"] = state.selectedId
    }

    override fun onCleared() {
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
    }
}
