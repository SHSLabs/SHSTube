package com.shslabs.shstube.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shslabs.shstube.core.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantKeySettingsTest {
    @Test
    fun legacyUserKeyIsIgnoredAndRemovedOnSettingsUpdate() = runBlocking {
        val store = MemoryStore()
        val source = SettingsDataSource(store, "Downloads")
        assertEquals(ThemeMode.SYSTEM, source.current().themeMode)
        source.update { it.copy(themeMode = ThemeMode.DARK) }
        assertEquals(ThemeMode.DARK, SettingsDataSource(store, "Downloads").current().themeMode)
        assertNull(store.data.value[stringPreferencesKey("assistant_api_key")])
    }

    private class MemoryStore : DataStore<Preferences> {
        override val data = MutableStateFlow(preferencesOf(stringPreferencesKey("assistant_api_key") to "legacy-test-key"))
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
