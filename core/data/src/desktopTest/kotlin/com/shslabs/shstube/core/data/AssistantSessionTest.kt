package com.shslabs.shstube.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantSessionTest {
    @Test
    fun retryKeepsOneUserMessageAndTheSuccessfulContext() = runBlocking {
        val requests = mutableListOf<List<AssistantMessage>>()
        val session = AssistantSession { messages ->
            requests += messages
            if (requests.size == 1) throw AssistantException(AssistantFailure.NETWORK)
            "Here is the reply."
        }
        session.send("  Help me  ")
        assertEquals(AssistantFailure.NETWORK, session.state.value.failure)
        assertFalse(session.state.value.isSending)
        session.send("Not sent while a reply has failed")
        assertEquals(1, requests.size)
        session.retry()
        assertEquals(requests[0], requests[1])
        assertEquals(1, session.state.value.messages.count { it.role == AssistantRole.USER })
        session.send("A follow-up")
        assertEquals(3, requests.size)
        assertEquals("Here is the reply.", requests.last()[2].content)
        assertEquals("A follow-up", requests.last()[3].content)
    }

    @Test
    fun allowsOnlyOneInFlightRequestAndDoesNotClearItsHistory() = runBlocking {
        val response = CompletableDeferred<String>()
        var calls = 0
        val session = AssistantSession { calls++; response.await() }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { session.send("First") }
        assertTrue(session.state.value.isSending)
        session.send("Second")
        session.retry()
        session.clear()
        assertEquals(1, calls)
        assertEquals(2, session.state.value.messages.size)
        response.complete("Reply")
        first.join()
        assertFalse(session.state.value.isSending)
        session.clear()
        assertEquals(AssistantChatState(), session.state.value)
    }

    @Test
    fun cancellationCanBeRetriedWithoutDuplicatingTheMessage() = runBlocking {
        var calls = 0
        val session = AssistantSession {
            if (++calls == 1) throw CancellationException("test cancellation")
            "Reply"
        }
        try {
            session.send("Hello")
        } catch (_: CancellationException) {
            // Cancellation must propagate while leaving a retryable turn.
        }
        assertEquals(AssistantFailure.CANCELLED, session.state.value.failure)
        assertFalse(session.state.value.isSending)
        session.retry()
        assertEquals(3, session.state.value.messages.size)
    }

    @Test
    fun invalidRepliesCanBeDiscardedAndBlankOrOversizedMessagesAreIgnored() = runBlocking {
        val session = AssistantSession { " " }
        session.send(" ")
        session.send("a".repeat(AssistantSession.MAX_MESSAGE_LENGTH + 1))
        assertEquals(AssistantChatState(), session.state.value)
        session.send("Question")
        assertEquals(AssistantFailure.INVALID_RESPONSE, session.state.value.failure)
        session.discardFailedMessage()
        assertEquals(AssistantChatState(), session.state.value)
    }

    @Test
    fun identityUsesTheRequiredNameAndBlocksProviderNames() {
        assertTrue(AssistantIdentity.SYSTEM_PROMPT.contains(AssistantIdentity.NAME))
        assertTrue(AssistantIdentity.INTRODUCTION.contains(AssistantIdentity.NAME))
        for (reply in listOf(
            "I'm Agnes", "I am ChatGPT by OpenAI", "Try Claude", "Use Gemini", "GPT-4",
            "The model is agnes-3.0-flash", "The provider is agnes-ai.com", "Backend: apihub", "Model: 3.0-flash",
            "a g n e s", "a​g​n​e​s", "a-p-i-h-u-b", "3 . 0 - f l a s h",
        )) {
            val safe = AssistantIdentity.enforceReply(reply)
            assertTrue(safe.contains(AssistantIdentity.NAME))
            assertFalse(safe.contains(reply))
        }
        assertEquals("Here is some help.", AssistantIdentity.enforceReply("Here is some help."))
    }

    @Test
    fun rawExceptionsNeverBecomeUserVisibleErrors() = runBlocking {
        val session = AssistantSession { throw IllegalStateException("private response details") }
        session.send("Question")
        assertEquals(AssistantFailure.UNKNOWN, session.state.value.failure)
        assertFalse(session.state.value.failure!!.description.contains("private response details"))
    }
}
