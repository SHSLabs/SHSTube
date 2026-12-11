package com.shslabs.shstube.core.data

/** Internal build-time configuration; never populated from user settings or exported backups. */
data class AssistantApiConfig(
    val baseUrl: String = BASE_URL,
    val model: String = MODEL,
    val apiKey: String?,
) {
    fun isConfigured(): Boolean = !apiKey.isNullOrEmpty() && apiKey.all { it in '!'..'~' }

    // Data-class diagnostics must not expose the credential.
    override fun toString(): String = "AssistantApiConfig(configured=${isConfigured()})"

    companion object {
        const val BASE_URL = "https://apihub.agnes-ai.com/v1"
        const val MODEL = "agnes-3.0-flash"
    }
}
