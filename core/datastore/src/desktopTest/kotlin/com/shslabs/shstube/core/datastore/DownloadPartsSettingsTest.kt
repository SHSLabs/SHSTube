package com.shslabs.shstube.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import com.shslabs.shstube.core.model.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadPartsSettingsTest {
    @Test
    fun defaultsToEightAndPersistsAcrossUnrelatedChanges() = runBlocking {
        val store = MemoryStore()
        val source = SettingsDataSource(store, "Downloads")
        assertEquals(8, AppSettings().downloadParts)
        assertEquals(8, source.current().downloadParts)
        source.update { it.copy(downloadParts = 4) }
        source.update { it.copy(maxTasksWifi = 2) }
        assertEquals(4, SettingsDataSource(store, "Downloads").current().downloadParts)
        source.update { it.copy(downloadParts = 1) }
        assertEquals(1, source.current().downloadParts)
    }

    @Test
    fun clampsStoredAndUpdatedCounts() = runBlocking {
        val key = intPreferencesKey("download_parts")
        for ((value, expected) in listOf(-1 to 1, 0 to 1, 9 to 9, 32 to 32, Int.MAX_VALUE to 32)) {
            val source = SettingsDataSource(MemoryStore(preferencesOf(key to value)), "Downloads")
            assertEquals(expected, source.current().downloadParts)
            source.update { it.copy(downloadParts = value) }
            assertEquals(expected, source.current().downloadParts)
        }
    }

    private class MemoryStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        override val data = MutableStateFlow(initial)
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
