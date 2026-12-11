package com.shslabs.shstube.feature.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTabsStateTest {
    private val first = BrowserTab("first", "https://example.com/first")
    private val second = BrowserTab("second", "https://example.com/second")

    @Test
    fun closeAllRemovesEveryTabAndSelection() {
        val state = BrowserTabsState().open(first).open(second).closeAll()

        assertTrue(state.tabs.isEmpty())
        assertNull(state.selectedId)
        assertNull(state.selected)
    }

    @Test
    fun closeAllIsSafeForAnEmptySession() {
        assertEquals(BrowserTabsState(), BrowserTabsState().closeAll().closeAll())
    }

    @Test
    fun delayedPageUpdatesCannotRecreateClosedTabs() {
        val state = BrowserTabsState().open(first).closeAll()
            .update(first.id, BrowserUi(url = "https://example.com/late", title = "Late page"))

        assertEquals(BrowserTabsState(), state)
    }

    @Test
    fun openingAfterCloseAllStartsAnIndependentSession() {
        val state = BrowserTabsState().open(first).closeAll().open(second)

        assertEquals(listOf(second), state.tabs)
        assertEquals(second, state.selected)
    }

    @Test
    fun closingAnUnselectedTabPreservesSelectionAndNavigationMetadata() {
        val secondPage = BrowserUi(
            url = "https://example.com/second/next", title = "Next page", canGoBack = true, canGoForward = true,
        )
        val state = BrowserTabsState().open(first).open(second).update(second.id, secondPage).close(first.id)

        assertEquals(second.id, state.selectedId)
        assertEquals(secondPage.url, state.selected?.url)
        assertEquals(secondPage.title, state.selected?.title)
        assertEquals(true, state.selected?.canGoBack)
        assertEquals(true, state.selected?.canGoForward)
    }

    @Test
    fun closingTheSelectedTabKeepsTheOtherTab() {
        val state = BrowserTabsState().open(first).open(second).close(second.id)

        assertEquals(listOf(first), state.tabs)
        assertEquals(first, state.selected)
    }
}
