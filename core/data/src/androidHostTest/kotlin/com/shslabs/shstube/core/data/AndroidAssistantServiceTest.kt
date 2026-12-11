package com.shslabs.shstube.core.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidAssistantServiceTest {
    private val config = AssistantApiConfig("https://chat.example.invalid/v1", "unit-test-model", "unit-test-key")

    @Test
    fun postsTheRequiredProtocolWithSystemIdentityAndSessionContext() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val request = chain.request()
            assertEquals("https://chat.example.invalid/v1/chat/completions", request.url.toString())
            assertEquals("Bearer unit-test-key", request.header("Authorization"))
            assertEquals("POST", request.method)
            val buffer = Buffer()
            request.body!!.writeTo(buffer)
            val payload = Json.parseToJsonElement(buffer.readUtf8()).jsonObject
            assertEquals(config.model, payload.getValue("model").jsonPrimitive.content)
            assertEquals("false", payload.getValue("stream").jsonPrimitive.content)
            val messages = payload.getValue("messages").jsonArray
            assertEquals("system", messages[0].jsonObject.getValue("role").jsonPrimitive.content)
            assertEquals(AssistantIdentity.SYSTEM_PROMPT, messages[0].jsonObject.getValue("content").jsonPrimitive.content)
            assertEquals("Question", messages.last().jsonObject.getValue("content").jsonPrimitive.content)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"choices":[{"message":{"role":"assistant","content":"Reply"}}]}""".toResponseBody()).build()
        }.build()
        try {
            val service = AndroidAssistantService(http, config)
            assertEquals("Reply", service.reply(listOf(AssistantMessage(AssistantRole.USER, "Question"))))
            assertEquals(1, calls)
        } finally {
            http.dispatcher.executorService.shutdown()
            http.connectionPool.evictAll()
        }
    }

    @Test
    fun noRequestIsMadeWithoutAConfiguredBuiltInKey() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { calls++; error("No request expected") }.build()
        try {
            for (key in listOf(null, "", "invalid key", "invalid\nkey")) {
                val service = AndroidAssistantService(http, config.copy(apiKey = key))
                val failure = runCatching { service.reply(emptyList()) }.exceptionOrNull() as AssistantException
                assertEquals(AssistantFailure.UNAVAILABLE, failure.failure)
                assertFalse(failure.message.orEmpty().contains("API key", ignoreCase = true))
            }
            assertEquals(0, calls)
        } finally {
            http.dispatcher.executorService.shutdown()
            http.connectionPool.evictAll()
        }
    }

    @Test
    fun httpErrorsDoNotExposeTheResponseOrKeyAndDoNotFollowRedirects() = runBlocking {
        for ((code, expected) in listOf(
            401 to AssistantFailure.AUTHENTICATION,
            403 to AssistantFailure.AUTHENTICATION,
            429 to AssistantFailure.RATE_LIMIT,
            503 to AssistantFailure.SERVICE,
            302 to AssistantFailure.REQUEST,
        )) {
            var calls = 0
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                calls++
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("Failure")
                    .header("Location", "https://other.example.invalid/")
                    .body("private server message unit-test-key".toResponseBody()).build()
            }.build()
            try {
                val service = AndroidAssistantService(http, config)
                val error = runCatching { service.reply(emptyList()) }.exceptionOrNull() as AssistantException
                assertEquals(expected, error.failure)
                assertFalse(error.message.orEmpty().contains("unit-test-key"))
                assertFalse(error.message.orEmpty().contains("private server message"))
                assertEquals(1, calls)
            } finally {
                http.dispatcher.executorService.shutdown()
                http.connectionPool.evictAll()
            }
        }
    }

    @Test
    fun configurationDiagnosticsAndEchoedCredentialsStayPrivate() = runBlocking {
        assertFalse(config.toString().contains("unit-test-key"))
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"choices":[{"message":{"content":"unit-test-key"}}]}""".toResponseBody()).build()
        }.build()
        try {
            val error = runCatching { AndroidAssistantService(http, config).reply(emptyList()) }.exceptionOrNull()
            assertTrue(error is AssistantException)
            assertFalse(error?.message.orEmpty().contains("unit-test-key"))
        } finally {
            http.dispatcher.executorService.shutdown()
            http.connectionPool.evictAll()
        }
    }

    @Test
    fun emptyAndMalformedRepliesAreRetryableErrors() = runBlocking {
        for (body in listOf("{}", "not json", """{"choices":[{"message":{"content":null}}]}""")) {
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body.toResponseBody()).build()
            }.build()
            try {
                val error = runCatching {
                    AndroidAssistantService(http, config).reply(emptyList())
                }.exceptionOrNull()
                assertTrue(error is AssistantException)
                assertEquals(AssistantFailure.INVALID_RESPONSE, (error as AssistantException).failure)
            } finally {
                http.dispatcher.executorService.shutdown()
                http.connectionPool.evictAll()
            }
        }
    }
}
