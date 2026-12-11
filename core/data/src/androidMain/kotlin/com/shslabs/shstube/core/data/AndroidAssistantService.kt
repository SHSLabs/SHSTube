package com.shslabs.shstube.core.data

import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Receives a dedicated, non-logging client; never share browser cookies or request interceptors. */
class AndroidAssistantService(
    http: OkHttpClient,
    private val config: AssistantApiConfig,
) : AssistantService {
    private val client = http.newBuilder()
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        // Never forward a credential or conversation to a redirect target, or automatically replay a billed POST.
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    override suspend fun reply(messages: List<AssistantMessage>): String {
        if (!config.isConfigured()) throw AssistantException(AssistantFailure.UNAVAILABLE)
        val key = config.apiKey
        val payload = buildJsonObject {
            put("model", config.model)
            put("stream", false)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", AssistantIdentity.SYSTEM_PROMPT)
                })
                messages.forEach { message ->
                    add(buildJsonObject {
                        put("role", message.role.apiValue)
                        put("content", message.content)
                    })
                }
            })
        }
        val request = Request.Builder()
            .url("${config.baseUrl.trimEnd('/')}/chat/completions")
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(networkFailure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!it.isSuccessful) throw AssistantException(httpFailure(it.code))
                            parseReply(it.body.string())
                        }
                    }
                    if (!continuation.isActive) return
                    result.fold(
                        onSuccess = { continuation.resume(it) },
                        onFailure = {
                            val failure = when (it) {
                                is AssistantException -> it
                                is IOException -> networkFailure(it)
                                else -> AssistantException(AssistantFailure.INVALID_RESPONSE)
                            }
                            // No raw response, exception, request body, or credential enters logs or UI errors.
                            continuation.resumeWithException(failure)
                        },
                    )
                }
            })
        }
    }

    private fun parseReply(body: String): String {
        val root = Json.parseToJsonElement(body) as? JsonObject
        val choice = (root?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject
        val message = choice?.get("message") as? JsonObject
        val content = (message?.get("content") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
        if (content.isNullOrEmpty()) throw AssistantException(AssistantFailure.INVALID_RESPONSE)
        if (config.apiKey?.takeIf { it.isNotEmpty() }?.let { content.contains(it) } == true) {
            throw AssistantException(AssistantFailure.INVALID_RESPONSE)
        }
        return AssistantIdentity.enforceReply(content)
    }

    private fun httpFailure(code: Int) = when (code) {
        401, 403 -> AssistantFailure.AUTHENTICATION
        408, 504 -> AssistantFailure.TIMEOUT
        429 -> AssistantFailure.RATE_LIMIT
        in 500..599 -> AssistantFailure.SERVICE
        else -> AssistantFailure.REQUEST
    }

    private fun networkFailure(error: IOException) = AssistantException(
        if (error is InterruptedIOException) AssistantFailure.TIMEOUT else AssistantFailure.NETWORK,
    )
}
