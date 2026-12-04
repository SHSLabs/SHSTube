package com.shslabs.shstube.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import com.shslabs.shstube.core.model.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPlaySettingsTest {
    private val key = booleanPreferencesKey("background_play")

    @Test
    fun backgroundPlayIsOnByDefault() = runBlocking {
        assertTrue(AppSettings().backgroundPlay)
        assertTrue(SettingsDataSource(MemoryStore(), "Downloads").current().backgroundPlay)
    }

    @Test
    fun savedOptOutIsPreserved() = runBlocking {
        val store = MemoryStore(preferencesOf(key to false))
        val source = SettingsDataSource(store, "Downloads")
        assertFalse(source.current().backgroundPlay)
        source.update { it.copy(playbackSpeed = 1.5f) }
        assertFalse(source.current().backgroundPlay)
    }

    @Test
    fun togglePersistsInBothDirections() = runBlocking {
        val store = MemoryStore()
        val source = SettingsDataSource(store, "Downloads")
        source.update { it.copy(backgroundPlay = false) }
        assertFalse(SettingsDataSource(store, "Downloads").current().backgroundPlay)
        source.update { it.copy(backgroundPlay = true) }
        assertTrue(SettingsDataSource(store, "Downloads").current().backgroundPlay)
    }

    private class MemoryStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        override val data = MutableStateFlow(initial)
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
