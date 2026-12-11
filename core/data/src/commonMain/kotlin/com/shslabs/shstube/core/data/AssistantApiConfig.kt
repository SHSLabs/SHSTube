package com.shslabs.shstube.core.data

/** Internal build-time configuration; never populated from user settings or exported backups. */
data class AssistantApiConfig(
    val baseUrl: String = BASE_URL,
    val model: String = MODEL,
    val apiKey: String = API_KEY,
) {
    fun isConfigured(): Boolean = apiKey.isNotEmpty() && apiKey.all { it in '!'..'~' }

    companion object {
        const val BASE_URL = "https://apihub.agnes-ai.com/v1"
        const val MODEL = "agnes-3.0-flash"
        const val API_KEY = "" // PASTE BUILT-IN agnes-3.0-flash API KEY HERE (single line, replaced at build time)
    }
}
