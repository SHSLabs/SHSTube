package com.shslabs.shstube.core.extractor

internal actual fun instagramSession(scope: org.koin.core.scope.Scope): InstagramSession = object : InstagramSession {
    override fun headersFor(url: String): Map<String, String> = mapOf("User-Agent" to WebMediaFinder.DESKTOP_UA)
}
