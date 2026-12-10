package com.shslabs.shstube.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.AssistantApiConfig
import com.shslabs.shstube.core.data.AssistantSession
import com.shslabs.shstube.core.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AssistantViewModel(
    private val session: AssistantSession,
    settings: SettingsRepository,
    config: AssistantApiConfig,
) : ViewModel() {
    val chat = session.state
    val keyConfigured = settings.settings.map { config.isConfigured(it.assistantApiKey.trim()) }
        .catch { emit(false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val mutableDraft = MutableStateFlow("")
    val draft = mutableDraft.asStateFlow()

    fun editDraft(text: String) {
        if (text.length <= AssistantSession.MAX_MESSAGE_LENGTH) mutableDraft.value = text
    }

    fun send() {
        if (chat.value.isSending || chat.value.failure != null || !keyConfigured.value) return
        val text = draft.value.trim()
        if (text.isEmpty()) return
        mutableDraft.value = ""
        viewModelScope.launch { session.send(text) }
    }

    fun retry() {
        viewModelScope.launch { session.retry() }
    }

    fun discardFailedMessage() = session.discardFailedMessage()

    fun clear() {
        if (!chat.value.isSending) {
            session.clear()
            mutableDraft.value = ""
        }
    }
}

data class AssistantKeyState(
    val key: String = "",
    val loading: Boolean = true,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
)

class AssistantSettingsViewModel(
    private val settings: SettingsRepository,
    private val config: AssistantApiConfig,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AssistantKeyState())
    val state = mutableState.asStateFlow()

    init { load() }

    fun load() {
        mutableState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                mutableState.value = AssistantKeyState(key = settings.current().assistantApiKey, loading = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(loading = false, error = "Couldn't read Assistant settings. Please retry.") }
            }
        }
    }

    fun editKey(key: String) {
        if (!state.value.loading && !state.value.saving) {
            mutableState.update { it.copy(key = key, saved = false, error = null) }
        }
    }

    fun save() {
        val old = state.value
        if (old.loading || old.saving) return
        val key = old.key.trim()
        if (key.isNotEmpty() && !config.isConfigured(key)) {
            mutableState.update { it.copy(error = "Paste a valid API key, not the placeholder. Keys cannot contain spaces or line breaks.") }
            return
        }
        mutableState.update { it.copy(saving = true, saved = false, error = null) }
        viewModelScope.launch {
            try {
                settings.update { it.copy(assistantApiKey = key) }
                mutableState.update { it.copy(key = key, saving = false, saved = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(saving = false, error = "Couldn't save the API key. Please retry.") }
            }
        }
    }
}
