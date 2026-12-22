package com.shslabs.shstube.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.core.model.VideoEndMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    fun reducedMotionSurvivesReopeningSettings() = runBlocking {
        val store = MemoryStore()
        val source = SettingsDataSource(store, "Downloads")
        assertFalse(source.current().reduceMeMotion)
        source.update { it.copy(reduceMeMotion = true) }
        assertTrue(SettingsDataSource(store, "Downloads").current().reduceMeMotion)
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

    @Test
    fun queueAdvancesByDefault() = runBlocking {
        assertEquals(VideoEndMode.REPEAT_ALL, AppSettings().videoEndMode)
        assertEquals(VideoEndMode.REPEAT_ALL, SettingsDataSource(MemoryStore(), "Downloads").current().videoEndMode)
    }

    @Test
    fun savedRepeatAndStopModesArePreserved() = runBlocking {
        val endModeKey = stringPreferencesKey("video_end_mode")
        for (mode in listOf(VideoEndMode.REPEAT_ONE, VideoEndMode.AUTOPLAY_OFF)) {
            val source = SettingsDataSource(MemoryStore(preferencesOf(endModeKey to mode.name)), "Downloads")
            assertEquals(mode, source.current().videoEndMode)
            source.update { it.copy(backgroundPlay = true) }
            assertEquals(mode, source.current().videoEndMode)
        }
    }

    private class MemoryStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        override val data = MutableStateFlow(initial)
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
