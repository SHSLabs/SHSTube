package com.shslabs.shstube.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class BrowserOptionsTest {
    @Test fun mobileSubscriptionsSelectOnlyApplicableBranches() {
        val rules = """!#if env_mobile
            |mobile
            |!#if !env_chromium
            |other
            |!#else
            |chromium
            |!#endif
            |!#else
            |desktop
            |!#endif
            |!#if cap_html_filtering
            |html
            |!#endif
            |common""".trimMargin()
        assertEquals("mobile\nchromium\ncommon\n", CachedBrowserAdBlockRepository.mobileRules(rules))
    }

    private class Store : BrowserFilterStore {
        override var options = BrowserOptions(custom = "||ads.example.org^")
        override var lastChecked = 0L
        override var lastUpdated = 0L
        override var allowedHosts = setOf("allowed.example")
        override fun read(id: String): BrowserFilterCopy? = null
        override fun write(id: String, copy: BrowserFilterCopy) = error("No remote rules expected")
    }

    @Test fun switchesWorkDuringRefreshAndPreservePerSiteExceptions() = runBlocking {
        val store = Store()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val repo = CachedBrowserAdBlockRepository(store, { _, _ ->
            started.complete(Unit)
            release.await()
            throw java.io.IOException("Offline")
        }, { it })
        fun blocked(site: String) = repo.shouldBlock("https://ads.example.org/script.js", "https://$site/", BrowserResourceType.SCRIPT)
        val update = launch { repo.refreshIfDue() }
        try {
            withTimeout(5000) {
                started.await()
                assertTrue(blocked("news.example"))
                repo.configure { it.copy(enabled = false) }
                repo.configure { it.copy(background = false) }
                assertFalse(blocked("news.example"))
            }
        } finally { release.complete(Unit) }
        update.join()
        repo.configure { it.copy(enabled = true) }
        assertTrue(blocked("news.example"))
        assertFalse(blocked("allowed.example"))
        assertFalse(store.options.background)
        assertTrue(repo.state.value.updateFailed)
    }
}
