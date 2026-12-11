package com.shslabs.shstube.feature.browser

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTabsViewModelTest {
    @Test
    fun closeAllPersistsAnEmptySessionAcrossRecreation() {
        val saved = SavedStateHandle()
        val model = BrowserTabsViewModel(saved)
        model.initialize("https://example.com/first")
        model.open("https://example.com/second")

        model.closeAll()
        val restored = BrowserTabsViewModel(saved)
        restored.initialize("https://example.com/first")

        assertTrue(restored.state.value.tabs.isEmpty())
        assertNull(restored.state.value.selectedId)
        assertNull(restored.initialTabId)
        assertEquals("[]", saved.get<String>("tabs"))
    }

    @Test
    fun initializedSessionsStillRestoreTheirTabsAndSelection() {
        val saved = SavedStateHandle()
        val model = BrowserTabsViewModel(saved)
        model.initialize("https://example.com/first")
        val selected = model.open("https://example.com/second")

        val restored = BrowserTabsViewModel(saved)
        restored.initialize("https://example.com/first")

        assertEquals(model.state.value, restored.state.value)
        assertEquals(selected, restored.state.value.selectedId)
        assertNotNull(restored.initialTabId)
    }

    @Test
    fun repeatedInitializationDoesNotReopenTheOriginalPage() {
        val saved = SavedStateHandle()
        val model = BrowserTabsViewModel(saved)
        model.initialize("https://example.com/first")
        val initial = model.state.value

        model.initialize("https://example.com/other")

        assertEquals(initial, model.state.value)
        assertEquals(initial.selectedId, model.initialTabId)
    }

    @Test
    fun delayedPageUpdatesAfterCloseAllCannotReturnOldTabs() {
        val saved = SavedStateHandle()
        val model = BrowserTabsViewModel(saved)
        model.initialize("https://example.com/old")
        val id = model.state.value.selectedId!!
        model.closeAll()

        model.update(id, BrowserUi(url = "https://example.com/late", title = "Late page"))
        model.select(id)
        model.initialize("https://example.com/old")

        assertTrue(model.state.value.tabs.isEmpty())
        assertNull(model.state.value.selectedId)
        assertEquals("[]", saved.get<String>("tabs"))
    }

    @Test
    fun closeAllIsSafeBeforeInitializationAndWhenRepeated() {
        val saved = SavedStateHandle()
        val model = BrowserTabsViewModel(saved)

        model.closeAll()
        model.closeAll()
        model.initialize("https://example.com/old")

        assertTrue(model.state.value.tabs.isEmpty())
        assertNull(model.initialTabId)
        assertEquals(true, saved.get<Boolean>("initialized"))
    }

    @Test
    fun openingANewTabAfterCloseAllDoesNotRestoreOldTabs() {
        val saved = SavedStateHandle()
        val model = BrowserTabsViewModel(saved)
        model.initialize("https://example.com/old")
        model.closeAll()
        val selected = model.open()

        val restored = BrowserTabsViewModel(saved)
        restored.initialize("https://example.com/old")

        assertEquals(1, restored.state.value.tabs.size)
        assertEquals("about:blank", restored.state.value.selected?.url)
        assertEquals(selected, restored.state.value.selectedId)
        assertNull(restored.initialTabId)
    }
}
