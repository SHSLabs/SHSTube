package com.shslabs.shstube.feature.browser

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest

private val Context.browserTabsDataStore by preferencesDataStore("browser-tabs")

/** One atomic snapshot keeps group membership and its normal tabs in sync. Private tabs never enter it. */
class BrowserTabGroupStore(context: Context) {
    private val store = context.applicationContext.browserTabsDataStore
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private data class Write(val session: String, val snapshot: StoredBrowserSession?, val done: CompletableDeferred<Unit>)
    private val writes = Channel<Write>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    init {
        // App-owned writes survive destination/ViewModel disposal and finish in submission order.
        scope.launch {
            val committed = mutableMapOf<String, StoredBrowserSession>()
            for (write in writes) {
                try {
                    if (write.snapshot != null && committed[write.session] != write.snapshot) {
                        store.edit { it[key(write.session)] = json.encodeToString(write.snapshot) }
                        committed[write.session] = write.snapshot
                    }
                    _error.value = null
                    write.done.complete(Unit)
                } catch (failure: Exception) {
                    _error.value = "Could not save tabs and groups"
                    write.done.completeExceptionally(failure)
                }
            }
        }
    }

    private fun key(session: String) = stringPreferencesKey(
        MessageDigest.getInstance("SHA-256").digest(session.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) },
    )

    suspend fun load(session: String): StoredBrowserSession? {
        // A replacement Activity must not read disk ahead of the previous owner's queued save.
        val barrier = CompletableDeferred<Unit>()
        check(writes.trySend(Write(session, null, barrier)).isSuccess)
        barrier.await()
        return store.data.first()[key(session)]?.let { json.decodeFromString<StoredBrowserSession>(it).normalOnly() }
    }

    fun enqueue(session: String, state: BrowserTabsState): Deferred<Unit> {
        val done = CompletableDeferred<Unit>()
        val snapshot = StoredBrowserSession(state.tabs, state.selectedId, state.groups, state.closedTabs).normalOnly()
        check(writes.trySend(Write(session, snapshot, done)).isSuccess)
        return done
    }

    suspend fun save(session: String, state: BrowserTabsState) = enqueue(session, state).await()
}

@Serializable
data class StoredBrowserSession(
    val tabs: List<BrowserTab> = emptyList(),
    val selectedId: String? = null,
    val groups: List<BrowserTabGroup> = emptyList(),
    val closedTabs: List<BrowserTab> = emptyList(),
)

internal fun StoredBrowserSession.normalOnly(): StoredBrowserSession {
    val groupIds = groups.map { it.id }.toSet()
    fun normalTabs(tabs: List<BrowserTab>) = tabs.filterNot { it.incognito }.distinctBy { it.id }.map {
        // WebView back/forward state is memory-only; a cold restore starts at the last address.
        it.copy(startUrl = it.url, canGoBack = false, canGoForward = false,
            groupId = it.groupId?.takeIf(groupIds::contains))
    }
    val normal = normalTabs(tabs)
    return copy(tabs = normal,
        selectedId = selectedId?.takeIf { id -> normal.any { it.id == id } } ?: normal.firstOrNull()?.id,
        closedTabs = normalTabs(closedTabs).take(30))
}
