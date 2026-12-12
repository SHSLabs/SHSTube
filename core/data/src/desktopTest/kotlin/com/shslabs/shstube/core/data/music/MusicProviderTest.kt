package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.data.music.provider.*
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

internal fun fixture(name: String): String = requireNotNull(object {}.javaClass.getResourceAsStream("/music/$name")).bufferedReader().use { it.readText() }
internal class FakeClock(var time: Long = 0) : MusicClock { override fun nowMs() = time; suspend fun sleep(ms: Long) { time += ms } }
internal class FakeTransport(val respond: (String, Map<String, String>) -> MusicHttpResponse) : MusicHttpTransport {
    val urls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    override suspend fun get(url: String, headers: Map<String, String>): MusicHttpResponse { urls += url; return respond(url, headers) }
}

class MusicProviderTest {
    @Test fun audiusMappingPreservesUnknownRightsAndLocationScope() {
        val data = parseObject(fixture("audius.json"))["data"] as JsonArray
        val track = requireNotNull(AudiusMapper.track(requireNotNull(data[0].obj()), 1))
        assertEquals(123000L, track.durationMs)
        assertEquals(MusicRightsStatus.UNKNOWN, track.rights.single().status)
        assertTrue(track.facets.none { it.kind in setOf(MusicFacetKind.AUDIO_LANGUAGE, MusicFacetKind.RELEASE_COUNTRY, MusicFacetKind.ARTIST_AREA) })
        assertEquals(MusicScope.CREATOR_LOCATION, track.facets.single { it.kind == MusicFacetKind.CREATOR_LOCATION }.evidence.scope)
        assertEquals(MusicPlayable.RESTRICTED, AudiusMapper.track(requireNotNull(data[1].obj()), 1)?.playable)
    }
    @Test fun archiveScalarListsDerivativesAndUnknownRights() {
        val policy = MusicRightsPolicy()
        val item = ArchiveMapper.item("fixture-item", parseObject(fixture("archive.json")), policy, 1)
        assertEquals(listOf("01.mp3", "02.mp3"), item.tracks.map { it.key.file })
        val track = item.tracks.first()
        assertEquals("01.ogg", ArchiveMapper.alternate(item, "01.mp3")?.name)
        assertEquals(listOf("en"), track.facets.filter { it.kind == MusicFacetKind.AUDIO_LANGUAGE }.map { it.evidence.value })
        assertTrue(policy.download(track, ArchiveMapper.resource(track, item.files.first { it.name == track.key.file })) is MusicDownloadAvailability.Allowed)
        val unknown = ArchiveMapper.item("unknown", parseObject(fixture("archive-unknown.json")), policy, 1)
        assertEquals(2, unknown.tracks.single().credits.size)
        assertTrue(policy.download(unknown.tracks.single(), ArchiveMapper.resource(unknown.tracks.single(), unknown.files.single())) is MusicDownloadAvailability.UnknownRights)
        val restricted = ArchiveMapper.item("restricted", parseObject(fixture("archive-restricted.json")), policy, 1)
        assertTrue(policy.download(restricted.tracks.single(), ArchiveMapper.resource(restricted.tracks.single(), restricted.files.single())) is MusicDownloadAvailability.Restricted)
        assertNull(policy.normalizeLicense("https://creativecommons.org/licenses/by-nc/4.0/"))
        assertNull(policy.normalizeLicense("https://creativecommons.org.evil.example/licenses/by/4.0/"))
    }
    @Test fun musicBrainzReleaseTextNeverBecomesAudioLanguage() {
        val release = requireNotNull(MusicBrainzMapper.release(parseObject(fixture("musicbrainz-release.json"))))
        assertTrue(release.facts.any { it.scope == MusicScope.RELEASE_TEXT_LANGUAGE })
        assertTrue(release.facts.none { it.scope == MusicScope.AUDIO_LANGUAGE })
    }
    @Test fun audiusEmptyMalformedAndUnknownFieldsAreHonest() = runBlocking {
        for (name in listOf("empty.json", "malformed-fields.json", "malformed.json")) {
            val clock = FakeClock()
            val http = FakeTransport { url, _ -> if (url.contains("api.audius.co")) MusicHttpResponse(200, "{\"data\":[]}") else MusicHttpResponse(200, fixture(name)) }
            val scheduler = ProviderRequestScheduler(clock, clock::sleep) { 0 }
            val result = AudiusProvider(AudiusDiscoveryHosts(http, scheduler, clock), clock).search("query", MusicFilters())
            if (name == "malformed.json") assertTrue(result is MusicResult.Failure)
            else assertTrue((result as MusicResult.Success).value.tracks.isEmpty())
        }
    }
    @Test fun caa404IsCachedMissingArtWithoutRetries() = runBlocking {
        val clock = FakeClock()
        val http = FakeTransport { _, _ -> MusicHttpResponse(404, "") }
        val client = CoverArtClient(http, ProviderRequestScheduler(clock, clock::sleep) { 0 })
        repeat(2) { assertTrue((client.releaseArtwork("11111111-1111-4111-8111-111111111111") as MusicResult.Success).value.isEmpty()) }
        assertEquals(1, http.urls.size)
    }
    @Test fun archiveFileRightsAreCheckedFreshForTheExactRepresentation() = runBlocking {
        val clock = FakeClock()
        var body = fixture("archive-file-policy.json")
        val http = FakeTransport { _, headers ->
            assertEquals("no-cache", headers["Cache-Control"])
            MusicHttpResponse(200, body)
        }
        val provider = ArchiveProvider(http, ProviderRequestScheduler(clock, clock::sleep) { 0 }, MusicRightsPolicy(), clock)
        val mp3 = MusicKey(MusicSource.ARCHIVE, "file-policy", "one.mp3")
        assertTrue(provider.downloadAvailability(mp3) is MusicDownloadAvailability.Restricted)
        val flac = mp3.copy(file = "one.flac")
        val allowed = provider.downloadAvailability(flac) as MusicDownloadAvailability.Allowed
        assertEquals("one.flac", allowed.resource.fileId)
        assertEquals(flac, allowed.resource.key)
        body = body.replace("\"creator\":", "\"nodownload\":true,\"creator\":")
        assertTrue(provider.downloadAvailability(flac) is MusicDownloadAvailability.Restricted)
        assertEquals(3, http.urls.size)
    }
    @Test fun forcedArchiveTrackRefreshInvalidatesParsedBrowseMetadataAfterDenial() = runBlocking {
        val clock = FakeClock()
        var denied = false
        var forced = false
        val http = FakeTransport { _, headers ->
            if (denied) {
                forced = headers["Cache-Control"] == "no-cache"
                MusicHttpResponse(403, "")
            } else MusicHttpResponse(200, fixture("archive.json"))
        }
        val provider = ArchiveProvider(http, ProviderRequestScheduler(clock, clock::sleep) { 0 }, MusicRightsPolicy(), clock)
        val key = MusicKey(MusicSource.ARCHIVE, "fixture-item", "01.mp3")
        assertTrue(provider.track(key) is MusicResult.Success)
        denied = true
        val refreshed = provider.refreshTrack(key) as MusicResult.Failure
        assertEquals(MusicErrorKind.RESTRICTED, refreshed.error.kind)
        assertTrue(forced)
        assertTrue(provider.track(key) is MusicResult.Failure)
    }

    @Test fun privateOriginalsAndUnsafePathsDoNotBecomePlayableDerivatives() {
        val item = ArchiveMapper.item("file-policy", parseObject(fixture("archive-file-policy.json")), MusicRightsPolicy(), 0)
        assertEquals(listOf("one.mp3"), item.tracks.map { it.key.file })
        assertTrue(item.files.none { it.name.startsWith("secret") || it.name.contains("..") })
        assertEquals("ar", item.tracks.single().facets.single { it.kind == MusicFacetKind.AUDIO_LANGUAGE }.evidence.value)
        val group = requireNotNull(MusicBrainzMapper.release(parseObject(fixture("musicbrainz-release.json")), group = true))
        assertEquals(MusicAlbumKind.RELEASE_GROUP, group.kind)
    }
    @Test fun contradictoryAndUnknownLicensesNeverGainDownloadPermission() {
        val policy = MusicRightsPolicy()
        val root = parseObject(fixture("archive.json"))
        val meta = requireNotNull(root["metadata"].obj())
        for (claim in listOf("All rights reserved", "Permission required before downloading")) {
            val changed = JsonObject(root + ("metadata" to JsonObject(meta + ("rights" to JsonPrimitive(claim)))))
            val item = ArchiveMapper.item("fixture-item", changed, policy, 0)
            val track = item.tracks.first()
            assertTrue(policy.download(track, ArchiveMapper.resource(track, item.files.first { it.name == track.key.file })) is MusicDownloadAvailability.UnknownRights)
        }
    }
    @Test fun caaUsesSafeFrontThumbnailAndNeverOriginalScans() = runBlocking {
        val clock = FakeClock()
        val client = CoverArtClient(FakeTransport { _, _ -> MusicHttpResponse(200, fixture("cover-art.json")) }, ProviderRequestScheduler(clock, clock::sleep) { 0 })
        val art = (client.releaseArtwork("11111111-1111-4111-8111-111111111111") as MusicResult.Success).value.single()
        assertEquals("https://archive.org/front-250.jpg", art.url)
        assertEquals(true, art.approved)
    }
    @Test fun archiveQueriesEscapeInsteadOfInjectingOperators() {
        val q = buildArchiveQuery("a\" OR mediatype:movies", setOf("audio_music"))
        assertTrue(q.contains("a\\\" OR mediatype:movies"))
        assertTrue(q.startsWith("mediatype:audio AND"))
    }
}
