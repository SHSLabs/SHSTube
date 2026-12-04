package com.shslabs.shstube.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class DownloadDirectorySettingsTest {
    private val defaultDir = File("Downloads/SHSTube").absolutePath
    private val dirKey = stringPreferencesKey("download_dir")

    @Test
    fun newSettingsUseSHSTube() = runBlocking {
        val source = SettingsDataSource(MemoryStore(), defaultDir)
        assertEquals(defaultDir, source.current().downloadDir)
    }

    @Test
    fun savedLegacyDefaultUsesNewFolderAndPersistsOnUpdate() = runBlocking {
        val legacy = File(File(defaultDir).parentFile, "QuickTube").absolutePath
        val store = MemoryStore(preferencesOf(dirKey to legacy))
        val source = SettingsDataSource(store, defaultDir)
        assertEquals(defaultDir, source.current().downloadDir)
        source.update { it.copy(speedLimitKbps = 100) }
        assertEquals(defaultDir, store.data.value[dirKey])
    }

    @Test
    fun customDestinationsAreNotRenamed() = runBlocking {
        for (custom in listOf("SDCard/QuickTube", "Downloads/My videos", "SDCard/SHSTube")) {
            val path = File(custom).absolutePath
            val source = SettingsDataSource(MemoryStore(preferencesOf(dirKey to path)), defaultDir)
            assertEquals(path, source.current().downloadDir)
        }
    }

    private class MemoryStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        override val data = MutableStateFlow(initial)
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
