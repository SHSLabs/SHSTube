package com.shslabs.shstube.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.LibraryRepository
import com.shslabs.shstube.core.data.SettingsRepository
import com.shslabs.shstube.core.model.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repo: SettingsRepository,
    library: LibraryRepository,
    private val playHistory: com.shslabs.shstube.core.data.PlaybackHistoryRepository,
) : ViewModel() {
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val trashCount = library.trash.map { it.size }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val vaultCount = library.downloads.map { l -> l.count { it.inVault } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val defaultDir get() = repo.defaultDownloadDir
    val historyCount = playHistory.entries.map { it.size }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun clearPlayHistory() = viewModelScope.launch { playHistory.clear() }

    fun update(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { repo.update(transform) }
}
