package com.shslabs.shstube.core.data.music.provider

import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.model.*
import kotlinx.serialization.json.JsonObject

internal data class ArchiveAudioFile(val name: String, val original: String?, val source: String?, val mime: String, val duration: Long?, val private: Boolean, val title: String?, val downloadAllowed: Boolean)
internal data class ArchiveItem(val album: MusicAlbum, val tracks: List<MusicTrack>, val files: List<ArchiveAudioFile>, val access: MusicAccess)

/** Allowlisted source shelves, not license grants. No inferred soundtrack or country categories. */
internal fun archiveFileUrl(id: String, file: String): String = "https://archive.org/download/${segment(id)}/${file.split('/').joinToString("/", transform = ::segment)}"
internal val archiveCollections = setOf("audio_music", "etree")
internal object ArchiveMapper {
    private fun audioFile(dto: JsonObject): ArchiveAudioFile? {
        val name = dto.text("name") ?: return null
        if (name.split('/').any { it.isEmpty() || it == ".." || it == "." } || name.contains('\\') || name.any { it.isISOControl() }) return null
        val mime = when (dto.text("format")?.lowercase()) {
            "vbr mp3", "mp3", "64kbps mp3", "128kbps mp3", "192kbps mp3", "320kbps mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"; "ogg vorbis" -> "audio/ogg"; "ogg opus", "opus" -> "audio/ogg"
            "wave", "wav" -> "audio/wav"; "24bit flac" -> "audio/flac"
            "aac" -> "audio/aac"; "mpeg4 audio" -> "audio/mp4"
            else -> return null
        }
        val original = dto.text("original")?.takeIf { it.split('/').none { part -> part == ".." || part == "." } && !it.startsWith('/') && !it.contains('\\') }
        val restricted = listOf("private", "restricted", "is_restricted").any { dto[it] != null && dto.flag(it) != false }
        val downloadAllowed = dto["nodownload"] == null || dto.flag("nodownload") == false
        return ArchiveAudioFile(name, original, dto.text("source"), mime, durationMs(dto.text("length")), restricted, dto.text("title"), downloadAllowed)
    }
    fun item(id: String, root: JsonObject, policy: MusicRightsPolicy, now: Long): ArchiveItem {
        if (root.text("error") != null || root.flag("is_dark") == true) throw MusicHttpException(MusicHttpResponse(404, ""))
        val meta = root["metadata"].obj() ?: throw IllegalArgumentException("Missing Archive metadata")
        require(meta.text("identifier") == null || meta.text("identifier") == id)
        val title = meta["title"].strings().firstOrNull() ?: throw IllegalArgumentException("Missing Archive title")
        val page = "https://archive.org/details/${segment(id)}"
        val accessFlags = listOf("is_dark", "is_restricted", "access-restricted-item", "noindex")
        fun restrictionFlag(obj: JsonObject, field: String) = obj[field] != null && obj.flag(field) != false
        val restricted = accessFlags.any { restrictionFlag(root, it) || restrictionFlag(meta, it) } ||
            meta["collection"].strings().any { it in setOf("loggedin", "printdisabled", "access-restricted-item") }
        val noDownload = restrictionFlag(root, "nodownload") || restrictionFlag(meta, "nodownload")
        val creators = meta["creator"].strings().map { MusicCredit(it, role = "creator") }
        val licenseUrls = meta["licenseurl"].strings()
        val statements = meta["rights"].strings()
        val conflict = statements.any { it.contains("all rights reserved", true) || it.contains("no download", true) || it.contains("permission required", true) } && licenseUrls.isNotEmpty()
        val rights = if (licenseUrls.isEmpty()) listOf(MusicRightsEvidence(MusicSource.ARCHIVE, id, MusicScope.ITEM, page,
            status = if (restricted) MusicRightsStatus.RESTRICTED else MusicRightsStatus.UNKNOWN, statement = statements.joinToString("; ").ifBlank { null }, observedAt = now))
        else licenseUrls.map { url -> MusicRightsEvidence(MusicSource.ARCHIVE, id, MusicScope.ITEM, page,
            status = when { restricted -> MusicRightsStatus.RESTRICTED; conflict || licenseUrls.mapNotNull(policy::normalizeLicense).distinct().size > 1 || licenseUrls.size > 1 && licenseUrls.any { policy.normalizeLicense(it) == null } -> MusicRightsStatus.CONTRADICTORY; policy.normalizeLicense(url) != null -> MusicRightsStatus.DECLARED_LICENSE; else -> MusicRightsStatus.UNKNOWN },
            licenseUrl = publicUrl(url), licenseCode = policy.normalizeLicense(url), statement = statements.joinToString("; ").ifBlank { null },
            attribution = creators.takeIf { it.isNotEmpty() }?.joinToString { it.name }?.let { "$it — $title — $page — $url" }, observedAt = now) }
        // Do not expose a derivative of a private original under a different filename.
        val rawFiles = root.objects("files")
        val allFiles = rawFiles.mapNotNull(::audioFile)
        val privateNames = rawFiles.filter { dto ->
            listOf("private", "restricted", "is_restricted").any { dto[it] != null && dto.flag(it) != false }
        }.mapNotNull { it.text("name") }.toMutableSet()
        // Restrictions apply through explicit original links, even for unsupported original codecs.
        val derivatives = rawFiles.groupBy { it.text("original") }
        val pending = java.util.ArrayDeque(privateNames)
        while (pending.isNotEmpty()) {
            derivatives[pending.removeFirst()].orEmpty().mapNotNull { it.text("name") }.forEach { name ->
                if (privateNames.add(name)) pending.addLast(name)
            }
        }
        val files = allFiles.filterNot { it.private || it.name in privateNames || it.original in privateNames }.distinctBy { it.name }
        val access = MusicAccess(!restricted, !restricted, !restricted && !noDownload, restricted)
        val facets = buildList {
            meta["collection"].strings().forEach { add(MusicFacet(MusicFacetKind.COLLECTION, fact(MusicSource.ARCHIVE, id, "collection", it, MusicScope.ITEM))) }
            meta["subject"].strings().forEach { add(MusicFacet(MusicFacetKind.SUBJECT, fact(MusicSource.ARCHIVE, id, "subject", it, MusicScope.ITEM, MusicConfidence.TAG))) }
            meta["language"].strings().forEach { raw -> audioLanguage(raw)?.let { normalized ->
                add(MusicFacet(MusicFacetKind.AUDIO_LANGUAGE, fact(MusicSource.ARCHIVE, id, "language", raw, MusicScope.ITEM).copy(value = normalized)))
            } }
            listOf("date", "year").forEach { field -> meta[field].strings().forEach { raw -> yearValue(raw)?.let { year ->
                add(MusicFacet(MusicFacetKind.YEAR, fact(MusicSource.ARCHIVE, id, field, raw, MusicScope.ITEM_DATE).copy(value = year)))
            } } }
        }
        val albumKey = MusicKey(MusicSource.ARCHIVE, id)
        // Only explicit original links group derivatives. A similar basename/title does not establish identity.
        val groups = files.groupBy { f -> f.original ?: f.name }
        val chosen = groups.values.map { candidates -> candidates.sortedWith(compareBy<ArchiveAudioFile> { mimeRank(it.mime) }.thenBy { it.name }).first() }
        val tracks = chosen.map { f ->
            val filePage = archiveFileUrl(id, f.name) // Stable official file endpoint, not a guessed details subroute or redirect.
            MusicTrack(MusicKey(MusicSource.ARCHIVE, id, f.name), f.title ?: title, creators, albumKey, f.duration,
                sourcePage = filePage, playable = when { restricted -> MusicPlayable.RESTRICTED; else -> MusicPlayable.AVAILABLE }, facets = facets,
                rights = rights, access = access.copy(downloadable = access.downloadable == true && f.downloadAllowed), refreshedAt = now)
        }
        return ArchiveItem(MusicAlbum(albumKey, MusicAlbumKind.ARCHIVE_ITEM, title, page, creators, tracks = tracks.map { it.key },
            facts = facets.map { it.evidence }, rights = rights, facets = facets), tracks, files, access)
    }
    fun searchAlbum(id: String, dto: JsonObject, policy: MusicRightsPolicy, now: Long): MusicAlbum =
        item(id, kotlinx.serialization.json.buildJsonObject { put("metadata", dto) }, policy, now).album
    fun resource(track: MusicTrack, file: ArchiveAudioFile) = MusicStream(track.key, file.name,
        archiveFileUrl(track.key.id, file.name), mimeType = file.mime, durationMs = file.duration)
    fun alternate(item: ArchiveItem, selected: String): ArchiveAudioFile? {
        val file = item.files.firstOrNull { it.name == selected } ?: return null
        val root = file.original ?: file.name
        return item.files.filter { it.name != selected && (it.name == root || it.original == root) }
            .sortedWith(compareBy<ArchiveAudioFile> { mimeRank(it.mime) }.thenBy { it.name }).firstOrNull()
    }
    private fun mimeRank(mime: String) = when (mime) { "audio/mpeg" -> 0; "audio/mp4" -> 1; "audio/ogg" -> 2; "audio/flac" -> 3; else -> 4 }
}
