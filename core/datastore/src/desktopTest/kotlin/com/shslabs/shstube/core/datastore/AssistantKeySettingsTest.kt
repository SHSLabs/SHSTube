package com.shslabs.shstube.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shslabs.shstube.core.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantKeySettingsTest {
    @Test
    fun keyDefaultsEmptyAndSurvivesAnUnrelatedSettingsChange() = runBlocking {
        val store = MemoryStore()
        val source = SettingsDataSource(store, "Downloads")
        assertEquals("", source.current().assistantApiKey)
        source.update { it.copy(assistantApiKey = "  unit-test-key  ") }
        source.update { it.copy(themeMode = ThemeMode.DARK) }
        assertEquals("unit-test-key", SettingsDataSource(store, "Downloads").current().assistantApiKey)
        source.update { it.copy(assistantApiKey = "") }
        assertEquals("", source.current().assistantApiKey)
    }

    private class MemoryStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
