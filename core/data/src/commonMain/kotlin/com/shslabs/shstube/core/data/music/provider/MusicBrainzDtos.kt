package com.shslabs.shstube.core.data.music.provider

import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.model.*
import kotlinx.serialization.json.JsonObject

internal object MusicBrainzMapper {
    private fun credits(dto: JsonObject): List<MusicCredit> = dto.objects("artist-credit").mapNotNull { credit ->
        val artist = credit["artist"].obj()
        val name = credit.text("name") ?: artist?.text("name") ?: return@mapNotNull null
        MusicCredit(name, artist?.text("id")?.let { MusicKey(MusicSource.MUSICBRAINZ, validatedMbid(it)) }, joinPhrase = credit.text("joinphrase"))
    }
    fun recording(dto: JsonObject): MusicTrack? {
        val id = dto.text("id")?.let(::validatedMbid) ?: return null
        val title = dto.text("title") ?: return null
        return MusicTrack(MusicKey(MusicSource.MUSICBRAINZ, id), title, credits(dto),
            durationMs = dto.text("length")?.toLongOrNull()?.takeIf { it >= 0 }, sourcePage = "https://musicbrainz.org/recording/$id",
            playable = MusicPlayable.METADATA_ONLY, facets = tags(dto, id, MusicScope.TRACK),
            externalIds = MusicExternalIds(recordingMbid = id, artistMbids = credits(dto).mapNotNull { it.key?.id }, isrcs = dto["isrcs"].strings().filter { it.matches(Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")) }),
            recordingVersion = dto.text("disambiguation"))
    }
    fun artist(dto: JsonObject): MusicArtist? {
        val id = dto.text("id")?.let(::validatedMbid) ?: return null
        val name = dto.text("name") ?: return null
        val facts = buildList {
            listOf("area" to MusicScope.ARTIST_AREA, "begin-area" to MusicScope.ARTIST_BEGIN_AREA).forEach { (field, scope) ->
                dto[field].obj()?.let { area ->
                    area.text("name")?.let { add(fact(MusicSource.MUSICBRAINZ, id, "$field.name", it, scope, MusicConfidence.STRUCTURED)) }
                    area["iso-3166-1-codes"].strings().forEach { add(fact(MusicSource.MUSICBRAINZ, id, "$field.iso-3166-1-codes", it, scope, MusicConfidence.STRUCTURED)) }
                }
            }
        }
        return MusicArtist(MusicKey(MusicSource.MUSICBRAINZ, id), name, dto.objects("aliases").mapNotNull { it.text("name") },
            sourceLinks = listOf("https://musicbrainz.org/artist/$id"), mbid = id, facts = facts)
    }
    fun release(dto: JsonObject, group: Boolean = false): MusicAlbum? {
        val id = dto.text("id")?.let(::validatedMbid) ?: return null
        val title = dto.text("title") ?: return null
        val facts = buildList {
            dto.text("country")?.takeUnless { it == "XW" }?.let { add(fact(MusicSource.MUSICBRAINZ, id, "country", it, MusicScope.RELEASE_COUNTRY, MusicConfidence.STRUCTURED)) }
            dto.objects("release-events").forEach { event -> event["area"].obj()?.get("iso-3166-1-codes").strings().filterNot { it == "XW" }.forEach {
                add(fact(MusicSource.MUSICBRAINZ, id, "release-events.area.iso-3166-1-codes", it, MusicScope.RELEASE_COUNTRY, MusicConfidence.STRUCTURED))
            } }
            dto["text-representation"].obj()?.text("language")?.let { add(fact(MusicSource.MUSICBRAINZ, id, "text-representation.language", it, MusicScope.RELEASE_TEXT_LANGUAGE, MusicConfidence.STRUCTURED)) }
            dto.text("date")?.let { add(fact(MusicSource.MUSICBRAINZ, id, "date", it, MusicScope.RELEASE_DATE, MusicConfidence.STRUCTURED)) }
            val releaseGroup = if (group) dto else dto["release-group"].obj()
            releaseGroup?.get("secondary-types").strings().filter { it == "Soundtrack" }.forEach {
                add(fact(MusicSource.MUSICBRAINZ, id, "release-group.secondary-types", it, MusicScope.ITEM, MusicConfidence.STRUCTURED))
            }
        }
        val tracks = dto.objects("media").flatMap { it.objects("tracks") }.mapNotNull { it["recording"].obj()?.text("id")?.let { rid -> MusicKey(MusicSource.MUSICBRAINZ, validatedMbid(rid)) } }
        return MusicAlbum(MusicKey(MusicSource.MUSICBRAINZ, id), if (group) MusicAlbumKind.RELEASE_GROUP else MusicAlbumKind.RELEASE, title,
            "https://musicbrainz.org/${if (group) "release-group" else "release"}/$id", credits(dto), tracks = tracks, facts = facts)
    }
    private fun tags(dto: JsonObject, id: String, scope: MusicScope) = dto.objects("tags").mapNotNull { tag ->
        tag.text("name")?.let { MusicFacet(MusicFacetKind.GENRE, fact(MusicSource.MUSICBRAINZ, id, "tags.name", it, scope, MusicConfidence.TAG).copy(value = genreValue(it))) }
    }
}
