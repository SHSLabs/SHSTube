package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.database.MusicTrackEntity
import com.shslabs.shstube.core.model.MusicKey
import com.shslabs.shstube.core.model.MusicTrack
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val musicJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
internal fun MusicTrack.asMusicEntity() = MusicTrackEntity(
    trackKey = key.encoded(), provider = key.source.name,
    providerTrackId = MusicKey(key.source, key.id, key.file).encoded(), title = title,
    durationMs = durationMs, sourcePage = sourcePage, artwork = artwork.firstOrNull()?.url,
    payload = musicJson.encodeToString(this), schemaVersion = schemaVersion, refreshedAt = refreshedAt,
)
internal fun MusicTrackEntity.asMusicTrack(): MusicTrack {
    require(schemaVersion == 1) { "Unsupported music snapshot version" }
    return musicJson.decodeFromString<MusicTrack>(payload).also {
        require(it.key.encoded() == trackKey && it.key.source.name == provider && providerTrackId == trackKey && it.schemaVersion == schemaVersion)
    }
}
internal fun normalizedMusicQuery(query: String) = query.trim().replace(Regex("\\s+"), " ")
