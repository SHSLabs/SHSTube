package com.shslabs.shstube.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.AssistantSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AssistantViewModel(private val session: AssistantSession) : ViewModel() {
    val chat = session.state
    private val mutableDraft = MutableStateFlow("")
    val draft = mutableDraft.asStateFlow()

    fun editDraft(text: String) {
        if (text.length <= AssistantSession.MAX_MESSAGE_LENGTH) mutableDraft.value = text
    }

    fun send() {
        if (chat.value.isSending || chat.value.failure != null) return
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
