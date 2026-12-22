package com.shslabs.shstube.core.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Optional integration run with downloaded subscriptions named after the URL's final component. */
class BrowserSubscriptionsTest {
    @Test fun downloadedListsReachTheEngineAndRespectExceptions() = runBlocking {
        val root = System.getenv("SHSTUBE_FILTER_DIR")?.let(::File)
        assumeTrue(root != null)
        val saved = mutableMapOf<String, BrowserFilterCopy>()
        val store = object : BrowserFilterStore {
            override var options = BrowserOptions()
            override var lastChecked = 0L
            override var lastUpdated = 0L
            override var allowedHosts = emptySet<String>()
            override fun read(id: String) = saved[id]
            override fun write(id: String, copy: BrowserFilterCopy) { saved[id] = copy }
        }
        val repo = CachedBrowserAdBlockRepository(store, { list, _ ->
            val content = File(root, list.url.substringAfterLast('/')).readText()
            BrowserFilterResponse(false, BrowserFilterCopy(content))
        }, { it }, compileFilter = NativeFilter::compile)
        repo.refreshIfDue()
        val state = repo.state.value
        assertFalse(state.updateFailed)
        assertEquals(CachedBrowserAdBlockRepository.LISTS.size, saved.size)
        println("Subscriptions=${saved.size} native=${state.native} network=${state.ruleCount}")
        assertTrue(state.ruleCount > 80000)
        val site = "https://m.youtube.com/"
        val ad = "https://securepubads.g.doubleclick.net/tag/js/gpt.js"
        assertTrue(repo.shouldBlock(ad, "https://example.org/", BrowserResourceType.SCRIPT))
        assertFalse(repo.shouldBlock(ad, site, BrowserResourceType.MEDIA))
        assertEquals(System.getenv("SHSTUBE_NATIVE_FILTER") == "1", state.native)
        if (state.native) {
            val rules = checkNotNull(repo.pageRules(site, "ad-banner"))
            assertTrue(rules.contains("adPlacements"))
            assertTrue(rules.contains("ytm-"))
        }
        repo.setAllowed(site, true)
        assertNull(repo.pageRules(site, "ad-banner"))
        assertFalse(repo.shouldBlock(ad, site, BrowserResourceType.SCRIPT))
    }
}
