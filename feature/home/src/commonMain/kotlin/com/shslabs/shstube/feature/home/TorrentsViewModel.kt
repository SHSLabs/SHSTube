package com.shslabs.shstube.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.download.TorrentManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TorrentInput(val magnet: String = "", val busy: Boolean = false, val error: String? = null)

class TorrentsViewModel(private val manager: TorrentManager) : ViewModel() {
    val session = manager.state
    private val mutableInput = MutableStateFlow(TorrentInput())
    val input = mutableInput.asStateFlow()

    init { retry() }
    fun retry() { viewModelScope.launch { manager.start() } }
    fun magnet(value: String) { mutableInput.update { it.copy(magnet = value, error = null) } }
    fun addMagnet() = add {
        manager.addMagnet(mutableInput.value.magnet)
        if (session.value.error == null) mutableInput.update { it.copy(magnet = "") }
    }
    fun addFile(bytes: ByteArray?) {
        if (bytes == null) {
            mutableInput.update { it.copy(error = "Couldn't read that .torrent file. Choose a file smaller than 16 MB.") }
        } else add { manager.addTorrent(bytes) }
    }
    private fun add(action: suspend () -> Unit) {
        if (mutableInput.value.busy) return
        mutableInput.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try { action() } finally { mutableInput.update { it.copy(busy = false) } }
        }
    }
    fun pause(id: String) { viewModelScope.launch { manager.pause(id) } }
    fun resume(id: String) { viewModelScope.launch { manager.resume(id) } }
    fun remove(id: String) { viewModelScope.launch { manager.remove(id) } }
}
