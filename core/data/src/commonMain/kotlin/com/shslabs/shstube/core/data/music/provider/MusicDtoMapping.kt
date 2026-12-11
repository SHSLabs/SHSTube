package com.shslabs.shstube.core.data.music.provider

import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.model.*
import kotlinx.serialization.json.*

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
internal fun JsonObject.flag(key: String): Boolean? = when (text(key)?.lowercase()) { "true", "1" -> true; "false", "0" -> false; else -> null }
internal fun JsonElement?.strings(): List<String> = when (this) {
    is JsonArray -> flatMap { it.strings() }
    is JsonPrimitive -> contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let(::listOf).orEmpty()
    else -> emptyList()
}
internal fun JsonObject.objects(key: String): List<JsonObject> = (get(key) as? JsonArray)?.mapNotNull { it.obj() }.orEmpty()
internal fun parseObject(body: String): JsonObject = Json.parseToJsonElement(body) as? JsonObject ?: throw IllegalArgumentException("Expected metadata object")
internal fun publicUrl(url: String?) = url?.takeIf { safeMusicUrl(it) != null }
internal fun fact(source: MusicSource, id: String, field: String, raw: String, scope: MusicScope, confidence: MusicConfidence = MusicConfidence.DECLARED): MusicFact =
    MusicFact(source, id, field, raw, raw.trim(), scope, confidence,
        attribution = if (source == MusicSource.MUSICBRAINZ) "MusicBrainz contributors; field/dataset licensing applies" else null,
        metadataLicenseUrl = if (source == MusicSource.MUSICBRAINZ) "https://musicbrainz.org/doc/About/Data_License" else null)
internal fun genreValue(raw: String): String = when (raw.trim().lowercase()) { "hip hop", "hip-hop" -> "hip-hop"; "r&b", "rnb" -> "r&b"; else -> raw.trim().lowercase() }
internal fun audioLanguage(raw: String): String? = when (raw.trim().lowercase()) {
    "en", "eng", "english" -> "en"; "ar", "ara", "arabic" -> "ar"; "fr", "fra", "fre", "french" -> "fr"
    "es", "spa", "spanish" -> "es"; "de", "deu", "ger", "german" -> "de"; "ur", "urd", "urdu" -> "ur"
    "hi", "hin", "hindi" -> "hi"; "bn", "ben", "bengali" -> "bn"; "ja", "jpn", "japanese" -> "ja"
    else -> null
}
internal fun yearValue(raw: String): String? = Regex("^[0-9]{4}(?=-|$)").find(raw)?.value
internal fun durationMs(raw: String?): Long? {
    if (raw == null) return null
    val parts = raw.split(':')
    val seconds = if (parts.size == 1) raw.toDoubleOrNull() else {
        val values = parts.map { it.toDoubleOrNull() ?: return null }
        if (values.size !in 2..3 || values.any { it < 0 } || values.drop(1).any { it >= 60 }) return null
        values.fold(0.0) { acc, v -> acc * 60 + v }
    } ?: return null
    return (seconds * 1000).takeIf { it.isFinite() && it >= 0 && it < Long.MAX_VALUE }?.toLong()
}
internal fun validatedMbid(value: String): String {
    require(value.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")))
    return value.lowercase()
}
