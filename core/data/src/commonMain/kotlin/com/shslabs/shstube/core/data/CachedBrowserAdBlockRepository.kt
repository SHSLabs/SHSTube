package com.shslabs.shstube.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class BrowserFilterList(val id: String, val url: String)
internal data class BrowserFilterCopy(val text: String, val etag: String? = null, val modified: String? = null)
internal data class BrowserFilterResponse(val notModified: Boolean, val copy: BrowserFilterCopy? = null)

internal interface BrowserFilterStore {
    var options: BrowserOptions
    var lastChecked: Long
    var lastUpdated: Long
    var allowedHosts: Set<String>
    fun read(id: String): BrowserFilterCopy?
    /** Must atomically replace the previous good copy, or throw leaving it intact. */
    fun write(id: String, copy: BrowserFilterCopy)
}

/** Disk and HTTP work never runs in shouldInterceptRequest; readers use an immutable engine snapshot. */
internal class CachedBrowserAdBlockRepository(
    private val store: BrowserFilterStore,
    private val fetch: suspend (BrowserFilterList, BrowserFilterCopy?) -> BrowserFilterResponse,
    private val siteDomain: (String) -> String,
    private val now: () -> Long = System::currentTimeMillis,
    private val compileFilter: (List<String>) -> NetworkFilter = { BrowserFilterEngine.parse(it) },
) : BrowserAdBlockRepository {
    private val mutex = Mutex()
    private val optionsMutex = Mutex()
    private val allowMutex = Mutex()
    private val _state = MutableStateFlow(BrowserAdBlockState(options = store.options, allowedHosts = store.allowedHosts, lastUpdated = store.lastUpdated.takeIf { it > 0 }))
    override val state = _state.asStateFlow()
    @Volatile private var engine: NetworkFilter = BrowserFilterEngine.parse(emptyList())
    private var loaded = false
    private val copies = mutableMapOf<String, BrowserFilterCopy>()

    override suspend fun configure(change: (BrowserOptions) -> BrowserOptions) = withContext(Dispatchers.IO) {
        // A slow list refresh must not delay switches or cause one change to replace another.
        val recompile = optionsMutex.withLock {
            val options = change(state.value.options)
            require(options.custom.length <= 32768)
            val changed = state.value.options.custom != options.custom
            store.options = options
            _state.update { it.copy(options = options) }
            changed
        }
        if (recompile) mutex.withLock { publish() }
    }

    override suspend fun refreshIfDue(force: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                LISTS.forEach { list ->
                    try {
                        store.read(list.id)?.takeIf { valid(it.text) }?.let { copies[list.id] = it }
                    } catch (_: Exception) {
                        // A missing or damaged cache must not prevent checking the other list.
                    }
                }
                publish()
                loaded = true
            }
            val time = now()
            if (!force && !state.value.options.enabled) return@withLock
            // Persist attempts, not only successes: offline launches must not retry more than daily.
            val checked = store.lastChecked
            if (!force && checked > 0 && (time < checked || time - checked < UPDATE_INTERVAL)) return@withLock
            store.lastChecked = time
            _state.update { it.copy(updating = true, updateFailed = false) }
            var failed = false
            try {
                LISTS.forEach { list ->
                    try {
                        val old = copies[list.id]
                        val response = fetch(list, old)
                        if (response.notModified) {
                            check(old != null) { "No cached filter list for a not-modified response" }
                        } else {
                            val copy = checkNotNull(response.copy)
                            check(valid(copy.text)) { "Invalid filter list" }
                            store.write(list.id, copy)
                            copies[list.id] = copy
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep this list's last good copy; another list may still update successfully.
                        failed = true
                    }
                }
                if (!failed) store.lastUpdated = time
            } finally {
                publish()
                _state.update { it.copy(updating = false, updateFailed = failed, lastUpdated = store.lastUpdated.takeIf { value -> value > 0 }) }
            }
        }
    }

    override suspend fun setAllowed(siteUrl: String, allowed: Boolean) = withContext(Dispatchers.IO) {
        val host = browserHost(siteUrl) ?: return@withContext
        allowMutex.withLock {
            val hosts = _state.value.allowedHosts.let { if (allowed) it + host else it - host }
            store.allowedHosts = hosts
            _state.update { it.copy(allowedHosts = hosts) }
        }
    }

    override fun shouldBlock(url: String, pageUrl: String, type: BrowserResourceType, initiatorUrl: String): Boolean {
        if (type == BrowserResourceType.DOCUMENT || type == BrowserResourceType.MEDIA || !state.value.enabledFor(pageUrl)) return false
        val host = browserHost(url) ?: return false
        val pageHost = browserHost(initiatorUrl) ?: browserHost(pageUrl) ?: return false
        return engine.shouldBlock(url, pageHost, type, siteDomain(host) != siteDomain(pageHost))
    }

    private fun publish() {
        val next = compileFilter(copies.values.map { it.text } + state.value.options.custom)
        engine = next
        _state.update { it.copy(ruleCount = next.ruleCount, loading = false, native = next.native) }
    }

    private fun valid(text: String): Boolean = text.length in 1024..MAX_LIST_BYTES &&
        (text.startsWith("[Adblock Plus") || text.startsWith("! Title: uBlock filters")) &&
        BrowserFilterEngine.hasNetworkRules(text, 100)

    companion object {
        const val UPDATE_INTERVAL = 24L * 60 * 60 * 1000
        const val MAX_LIST_BYTES = 16 * 1024 * 1024
        // The same public subscriptions supported by uBlock Origin; no extension or Maglev source is bundled.
        val LISTS = listOf(
            BrowserFilterList("easylist", "https://easylist.to/easylist/easylist.txt"),
            BrowserFilterList("easyprivacy", "https://easylist.to/easylist/easyprivacy.txt"),
            BrowserFilterList("ublock", "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt"),
            BrowserFilterList("ublock-privacy", "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/privacy.txt"),
        )
    }
}
