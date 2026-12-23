package com.shslabs.shstube.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    private val bundled: (BrowserFilterList) -> String? = { null },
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
        if (recompile) mutex.withLock { if (loaded) publish() }
    }

    override suspend fun refreshIfDue(force: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                LISTS.forEach { list ->
                    // A damaged cache must not disable filtering on the first page, even offline.
                    val saved = try { store.read(list.id)?.takeIf { valid(list, it.text) } }
                        catch (_: Exception) { null }
                    val source = saved ?: try { bundled(list)?.takeIf { valid(list, it) }?.let { BrowserFilterCopy(it) } }
                        catch (_: Exception) { null }
                    if (source != null) copies[list.id] = source
                }
                publish()
                loaded = true
            }
            val time = now()
            if (!force && !state.value.options.enabled) return@withLock
            // An interrupted first install must not leave a browser without lists for a day.
            val checked = store.lastChecked
            val interval = if (copies.size < LISTS.size) 15L * 60 * 1000 else UPDATE_INTERVAL
            if (!force && checked > 0 && time - checked in 0 until interval) return@withLock
            store.lastChecked = time
            _state.update { it.copy(updating = true, updateFailed = false) }
            var failed = false
            var changed = false
            try {
                val limit = Semaphore(4)
                val results = coroutineScope {
                    LISTS.map { list -> async { limit.withPermit { update(list, copies[list.id]) } } }.awaitAll()
                }
                LISTS.zip(results).forEach { (list, copy) ->
                    if (copy == null) failed = true else {
                        if (copy.text != copies[list.id]?.text) changed = true
                        copies[list.id] = copy
                    }
                }
                if (!failed) store.lastUpdated = time
            } finally {
                if (changed) publish()
                _state.update { it.copy(updating = false, updateFailed = failed, lastUpdated = store.lastUpdated.takeIf { value -> value > 0 }) }
            }
        }
    }

    private suspend fun update(list: BrowserFilterList, old: BrowserFilterCopy?): BrowserFilterCopy? {
        val urls = if (list.id.startsWith("easy")) listOf(list.url, "https://easylist.to/easylist/${list.id}.txt") else listOf(list.url)
        for (url in urls) {
            try {
                val response = fetch(list.copy(url = url), old.takeIf { url == list.url })
                if (response.notModified) return checkNotNull(old)
                val copy = checkNotNull(response.copy)
                check(valid(list, copy.text))
                val saved = if (url == list.url) copy else BrowserFilterCopy(copy.text)
                store.write(list.id, saved)
                return saved
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Keep the last good copy when all sources fail. */ }
        }
        return null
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
        if (type == BrowserResourceType.DOCUMENT || type == BrowserResourceType.MEDIA || !state.value.filterPage(pageUrl)) return false
        val host = browserHost(url) ?: return false
        val pageHost = browserHost(initiatorUrl) ?: browserHost(pageUrl) ?: return false
        // Brave determines third-party status from its Request. Only the Kotlin matcher needs the PSL lookup.
        val current = engine
        return current.shouldBlock(url, pageHost, type, !current.native && siteDomain(host) != siteDomain(pageHost))
    }

    override fun pageRules(url: String, tokens: String): String? {
        if (url.length > 8192 || !state.value.filterPage(url)) return null
        return engine.pageRules(url, tokens.take(65536))
    }

    private fun publish() {
        val next = compileFilter(copies.map { (id, copy) ->
            if (id.startsWith("ublock")) mobileRules(copy.text) else copy.text
        } + state.value.options.custom)
        engine = next
        _state.update { it.copy(ruleCount = next.ruleCount, loading = false, native = next.native) }
    }

    private fun valid(list: BrowserFilterList, text: String): Boolean {
        if (text.length !in 1024..MAX_LIST_BYTES) return false
        if (list.id.startsWith("easy")) return text.length >= 500_000 && text.startsWith("[Adblock Plus") &&
            text.take(1024).contains("! Title: ${list.id}", ignoreCase = true) && BrowserFilterEngine.hasNetworkRules(text, 100)
        val heading = if (list.id == "ublock-filters-general") text.startsWith("! SECTION:") else
            text.startsWith("! Title: uBlock filters") || text.startsWith("! Title: uBlock₀ filters")
        return heading && text.lineSequence().filter { it.isNotBlank() && !it.startsWith('!') }.take(20).count() == 20
    }

    companion object {
        const val UPDATE_INTERVAL = 24L * 60 * 60 * 1000
        const val MAX_LIST_BYTES = 16 * 1024 * 1024
        // Resolve the known uAssets !#include files from the same fixed origin, never arbitrary URLs in a list.
        val LISTS = listOf("easylist", "easyprivacy").map { id ->
            BrowserFilterList(id, "https://easylist-downloads.adblockplus.org/$id.txt")
        } + (listOf("filters", "privacy", "badware", "quick-fixes", "unbreak", "resource-abuse",
            "filters-general", "filters-mobile", "ubo-link-shorteners") + (2020..2026).map { "filters-$it" }).map { name ->
            BrowserFilterList(if (name == "filters") "ublock" else "ublock-$name",
                "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/$name.txt")
        }

        /** uAssets targets multiple engines. Ignore unsupported branches instead of applying both sides. */
        internal fun mobileRules(text: String): String = buildString {
            val stack = mutableListOf<Boolean?>()
            text.lineSequence().forEach { line ->
                when {
                    line.startsWith("!#if ") -> {
                        val condition = line.removePrefix("!#if ").trim()
                        val value = when (condition.removePrefix("!")) {
                            "env_chromium", "env_mobile" -> true
                            "env_firefox", "env_safari", "env_mv3", "ext_ubol", "ext_devbuild", "cap_html_filtering", "cap_ipaddress" -> false
                            else -> null
                        }
                        stack.add(value?.let { it != condition.startsWith('!') })
                    }
                    line == "!#else" && stack.isNotEmpty() -> stack[stack.lastIndex] = stack.last()?.not()
                    line == "!#endif" && stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
                    !line.startsWith('!') && stack.all { it == true } -> appendLine(line)
                }
            }
        }
    }
}
