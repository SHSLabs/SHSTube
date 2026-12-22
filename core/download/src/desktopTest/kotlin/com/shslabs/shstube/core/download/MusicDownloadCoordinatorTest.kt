package com.shslabs.shstube.core.download

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.shslabs.shstube.core.data.music.*
import com.shslabs.shstube.core.database.*
import com.shslabs.shstube.core.model.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MusicDownloadCoordinatorTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = MusicKey(MusicSource.ARCHIVE, "item", "a.mp3")
    private val track = MusicTrack(key, "Recording", sourcePage = "https://archive.org/download/item/a.mp3")
    private val evidence = listOf(MusicRightsEvidence(MusicSource.ARCHIVE, "item", MusicScope.ITEM,
        "https://archive.org/details/item", status = MusicRightsStatus.DECLARED_LICENSE,
        licenseUrl = "https://creativecommons.org/licenses/by/4.0/", licenseCode = "CC-BY-4.0"))

    private inner class Fixture : AutoCloseable {
        val db = Room.inMemoryDatabaseBuilder<SHSTubeDatabase>().setDriver(BundledSQLiteDriver()).build()
        val music = db.musicDao()
        val downloads = db.downloadDao()
        var decision: MusicDownloadAvailability = MusicDownloadAvailability.Allowed(MusicStream(key, "a.mp3", track.sourcePage), evidence)
        var enqueueCalls = 0
        var cancelled = false
        var failCompletion = false
        val repository = object : MusicRepository {
            override fun search(query: String, filters: MusicFilters, cursors: Map<MusicSource, MusicCursor>): Flow<MusicSearchState> = emptyFlow()
            override suspend fun home(context: MusicContext): List<MusicResult<List<MusicSection>>> = emptyList()
            override suspend fun track(key: MusicKey, refresh: Boolean): MusicResult<MusicTrack> = MusicResult.Success(track.copy(key = key))
            override suspend fun artist(key: MusicKey): MusicResult<MusicArtist> = error("unused")
            override suspend fun album(key: MusicKey): MusicResult<MusicAlbum> = error("unused")
            override suspend fun resolveStreams(key: MusicKey): MusicResult<List<MusicStream>> = error("unused")
            override suspend fun downloadAvailability(key: MusicKey): MusicDownloadAvailability {
                if (cancelled) throw CancellationException("cancel")
                return if (key.source == MusicSource.AUDIUS) MusicDownloadAvailability.StreamOnly("Streaming only") else decision
            }
            override suspend fun enrich(track: MusicTrack): MusicResult<MusicTrack> = MusicResult.Success(track)
        }
        val library = object : MusicLibraryRepository {
            override val favorites: Flow<List<MusicTrack>> = emptyFlow()
            override val recentPlays: Flow<List<MusicRecentPlay>> = emptyFlow()
            override val recentSearches: Flow<List<MusicRecentSearch>> = emptyFlow()
            override fun playlistEntries(playlistId: Long): Flow<List<MusicPlaylistEntry>> = emptyFlow()
            override suspend fun setFavorite(track: MusicTrack, favorite: Boolean) = Unit
            override suspend fun toggleFavorite(track: MusicTrack) = false
            override suspend fun addToPlaylist(playlistId: Long, track: MusicTrack) = false
            override suspend fun recordListening(track: MusicTrack, sessionToken: String, startedAt: Long, lastPlayedAt: Long, listenedMs: Long, completed: Boolean) = Unit
            override suspend fun clearHistory() = Unit
            override suspend fun rememberSearch(query: String, filters: MusicFilters, historyAllowed: Boolean) = Unit
            override suspend fun clearSearches() = Unit
            override suspend fun saveQueue(snapshot: MusicQueueSnapshot) = Unit
            override suspend fun queue(): MusicQueueSnapshot? = null
            override suspend fun beginDownload(intent: MusicDownloadIntent): MusicDownloadIntent {
                music.upsertTrack(MusicTrackEntity(key.encoded(), "ARCHIVE", key.encoded(), track.title, null, track.sourcePage, null, "{}", 1, 0))
                val id = music.insertIntent(MusicDownloadLinkEntity(intentKey = intent.intentKey, trackKey = key.encoded(), downloadId = null,
                    deletedHistoryId = null, providerFileId = "a.mp3", requestedAt = 1, completedAt = null, sourcePage = track.sourcePage, evidencePayload = "[{}]"))
                return intent.copy(id = id)
            }
            override suspend fun pendingDownloads() = music.pendingIntents().map {
                MusicDownloadIntent(id = it.id, intentKey = it.intentKey, trackKey = key, providerFileId = it.providerFileId,
                    requestedAt = it.requestedAt, evidence = evidence, sourcePage = it.sourcePage)
            }
            override suspend fun attachDownload(intentId: Long, downloadId: Long) {
                check(music.attachDownload(intentId, downloadId, 1) == 1)
            }
            override suspend fun completeDownload(intentId: Long, completedAt: Long) {
                if (failCompletion) throw IOException("Fixture link failure")
                music.completeDownload(intentId, completedAt)
            }
        }
        val gate = MusicDownloadGate(repository, library, music, downloads)
        val manager = object : DownloadManager {
            override val speeds = MutableStateFlow<Map<Long, Long>>(emptyMap())
            override suspend fun enqueue(request: DownloadRequest): Long {
                val intent = gate.validate(request)!!
                enqueueCalls++
                val id = downloads.insert(task().copy(url = request.url, headers = "{\"X-SHS-Music-Intent\":\"$intent\"}"))
                gate.attach(intent, id)
                return id
            }
            override fun submit(request: DownloadRequest) = error("unused")
            override suspend fun findExisting(request: DownloadRequest): DownloadTask? = null
            override fun pause(id: Long) = Unit
            override fun resume(id: Long) = Unit
            override fun pauseAll() = Unit
            override fun resumeAll() = Unit
            override suspend fun remove(ids: List<Long>) = downloads.delete(ids)
            override fun reschedule() = Unit
            override fun start() = Unit
        }
        val coordinator = MusicDownloadCoordinator(manager, repository, library, music, downloads, gate)
        fun task() = DownloadEntity(title = track.title, pageUrl = track.sourcePage, sourceHost = "archive.org", thumbnail = null,
            url = track.sourcePage, audioUrl = null, filePath = File(tmp.root, "audio-${enqueueCalls}.mp3").path, mimeType = "audio/mpeg",
            type = ContentType.AUDIO, quality = null, totalBytes = 10, downloadedBytes = 0, audioTotalBytes = -1, audioDownloadedBytes = 0,
            status = DownloadStatus.QUEUED, error = null, durationSec = -1, createdAt = 1, completedAt = 0, inVault = false, deletedAt = 0, lastPlayedPositionMs = 0)
        override fun close() = db.close()
    }

    @Test fun queuedYouTubeSongUsesTheExtractorAndOnlyCompletePublicAudioForOfflinePlayback() = runBlocking {
        Fixture().use { f ->
            val song = MusicKey(MusicSource.YOUTUBE, "dQw4w9WgXcQ")
            val page = "https://www.youtube.com/watch?v=${song.id}"
            f.music.upsertTrack(MusicTrackEntity(song.encoded(), "YOUTUBE", song.encoded(), "Song", null, page, null, "{}", 1, 0))
            val url = "https://example.org/audio"
            assertNull(f.gate.validate(DownloadRequest("Song", url, ext = "mp3", mimeType = "audio/mpeg", pageUrl = page)))
            val audio = f.task().copy(pageUrl = page, url = url, sourceHost = "www.youtube.com")
            val id = f.downloads.insert(audio)
            assertNull(f.gate.refresh(audio.copy(id = id)))
            val files = MusicLocalFiles(f.music, f.downloads)
            val file = File(audio.filePath).apply { writeText("audio") }
            val done = audio.copy(status = DownloadStatus.COMPLETED)
            f.downloads.insert(done.copy(inVault = true))
            f.downloads.insert(done.copy(deletedAt = 2))
            f.downloads.insert(done.copy(clipEndMs = 1_000))
            f.downloads.insert(done.copy(type = ContentType.VIDEO))
            f.downloads.insert(done.copy(pageUrl = page + "2"))
            assertEquals(listOf(id), f.gate.tasks(song).first().map { it.id })
            assertEquals(MusicLocalFile.None, files.lookup(song))
            f.downloads.update(done.copy(id = id))
            assertEquals(MusicLocalFile.Available(file.toURI().toString()), files.lookup(song))
            assertTrue(file.delete())
            assertEquals(MusicLocalFile.None, files.lookup(song))
        }
    }

    @Test fun doubleTapRetryAndRightsRevocationStayOnTheExistingTaskStateMachine() = runBlocking {
        Fixture().use { f ->
            val ids = (1..8).map { async { f.coordinator.enqueue(track) } }.awaitAll()
            assertEquals(1, ids.toSet().size); assertEquals(1, f.enqueueCalls)
            val task = f.downloads.get(ids.first())!!
            f.decision = MusicDownloadAvailability.Allowed(MusicStream(key, "a.mp3", track.sourcePage + "?fresh=1"), evidence)
            val refreshed = f.gate.refresh(task)!!
            assertTrue(refreshed.url.endsWith("?fresh=1"))
            f.decision = MusicDownloadAvailability.UnknownRights("Permission removed")
            try { f.gate.refresh(refreshed); fail("Retry must recheck rights") } catch (_: IOException) { }
            assertEquals(1, f.enqueueCalls)
        }
    }

    @Test fun completionDeletionHistoryAndRedownloadRetainExactProviderIdentity() = runBlocking {
        Fixture().use { f ->
            val id = f.coordinator.enqueue(track)
            val task = f.downloads.get(id)!!.copy(status = DownloadStatus.COMPLETED, completedAt = 100)
            File(task.filePath).writeText("audio")
            f.downloads.update(task)
            f.gate.reconcile()
            assertEquals(100L, f.music.downloadLink(id)?.completedAt)
            f.db.deletedHistoryDao().archiveDownload(task, 200)
            f.downloads.delete(listOf(id))
            val history = f.db.deletedHistoryDao().observe().first().single()
            assertEquals(key.encoded(), f.music.deletedDownloadLink(history.id)?.trackKey)
            assertTrue(f.coordinator.enqueueDeleted(history.id))
            assertEquals(2, f.enqueueCalls)
            f.db.deletedHistoryDao().delete(listOf(history.id))
            assertNull(f.music.deletedDownloadLink(history.id))
        }
    }

    @Test fun tasksSurfaceExcludesTrashVaultAndUnrelatedTasksAndKeepsFailures() = runBlocking {
        Fixture().use { f ->
            val id = f.coordinator.enqueue(track)
            f.downloads.insert(f.task().copy(pageUrl = "https://example.org/unrelated"))
            f.downloads.updateStatus(id, DownloadStatus.FAILED, "Denied")
            assertEquals("Denied", f.coordinator.tasks(key).first().single().error)
            val task = f.downloads.get(id)!!
            f.downloads.update(task.copy(inVault = true))
            assertTrue(f.coordinator.tasks(key).first().isEmpty())
            f.downloads.update(task.copy(deletedAt = 100))
            assertTrue(f.coordinator.tasks(key).first().isEmpty())
        }
    }

    @Test fun interruptedTaskAttachmentIsReconciledBeforeAnotherEnqueue() = runBlocking {
        Fixture().use { f ->
            val intent = f.library.beginDownload(MusicDownloadIntent(intentKey = "interrupted", trackKey = key, providerFileId = "a.mp3",
                requestedAt = 1, evidence = evidence, sourcePage = track.sourcePage))
            val taskId = f.downloads.insert(f.task().copy(headers = "{\"X-SHS-Music-Intent\":\"${intent.id}\"}"))
            f.gate.reconcile()
            assertEquals(taskId, f.music.intentById(intent.id)?.downloadId)
            assertEquals(taskId, f.coordinator.enqueue(track))
            assertEquals(0, f.enqueueCalls)
        }
    }

    @Test fun completedOfflineLookupDistinguishesMissingTrashVaultAndExactVariants() = runBlocking {
        Fixture().use { f ->
            val id = f.coordinator.enqueue(track)
            val task = f.downloads.get(id)!!.copy(status = DownloadStatus.COMPLETED)
            f.downloads.update(task)
            val local = MusicLocalFiles(f.music, f.downloads)
            assertEquals(MusicLocalFile.Missing, local.lookup(key))
            File(task.filePath).writeText("audio")
            assertTrue(local.lookup(key) is MusicLocalFile.Available)
            assertEquals(MusicLocalFile.None, local.lookup(key.copy(file = "b.mp3")))
            f.downloads.update(task.copy(inVault = true))
            assertEquals(MusicLocalFile.None, local.lookup(key))
            f.downloads.update(task.copy(deletedAt = 1))
            assertEquals(MusicLocalFile.None, local.lookup(key))
        }
    }

    @Test fun enginePreflightAndCompletionSeamsPersistBeforeTransportAndKeepIdentity() = runBlocking {
        Fixture().use { f ->
            val id = f.coordinator.enqueue(track)
            val original = f.downloads.get(id)!!
            f.decision = MusicDownloadAvailability.Allowed(MusicStream(key, "a.mp3", track.sourcePage + "?fresh=engine"), evidence)
            val prepared = f.gate.prepareTask(original)
            assertEquals(prepared.url, f.downloads.get(id)?.url)
            assertEquals(original.filePath, prepared.filePath)
            assertEquals(original.id, prepared.id)
            assertEquals(setOf(MUSIC_INTENT_HEADER), f.gate.headers(prepared).keys)
            // Fake transfer/publish boundary; the exact prepared bytes remain unchanged.
            val payload = byteArrayOf(1, 2, 3, 4)
            File(prepared.filePath).writeBytes(payload)
            f.gate.completeTask(prepared.copy(status = DownloadStatus.COMPLETED, completedAt = 400,
                totalBytes = payload.size.toLong(), downloadedBytes = payload.size.toLong()))
            assertArrayEquals(payload, File(prepared.filePath).readBytes())
            assertEquals(DownloadStatus.COMPLETED, f.downloads.get(id)?.status)
            assertEquals(400L, f.music.downloadLink(id)?.completedAt)
        }
    }

    @Test fun secondaryCompletionFailureLeavesThePublishedTaskCompleteForReconciliation() = runBlocking {
        Fixture().use { f ->
            val id = f.coordinator.enqueue(track)
            val completed = f.downloads.get(id)!!.copy(status = DownloadStatus.COMPLETED, completedAt = 500)
            File(completed.filePath).writeText("audio")
            f.failCompletion = true
            f.gate.completeTask(completed)
            assertEquals(DownloadStatus.COMPLETED, f.downloads.get(id)?.status)
            assertNull(f.music.downloadLink(id)?.completedAt)
            f.failCompletion = false
            f.gate.reconcile()
            assertEquals(500L, f.music.downloadLink(id)?.completedAt)
        }
    }

    @Test fun enginePreflightRejectsRevocationTransformsAndCancellationBeforeTransfer() = runBlocking {
        Fixture().use { f ->
            val id = f.coordinator.enqueue(track)
            val original = f.downloads.get(id)!!
            var transfers = 0
            suspend fun run(task: DownloadEntity) { f.gate.prepareTask(task); transfers++ }
            for (changed in listOf(original.copy(extractAudio = true), original.copy(audioUrl = "https://example.org/audio"),
                original.copy(protocol = StreamProtocol.HLS), original.copy(clipEndMs = 1000), original.copy(slideImages = "[]"))) {
                try { run(changed); fail("Altered provider task must fail") } catch (_: IOException) { }
            }
            f.decision = MusicDownloadAvailability.Restricted("Permission revoked")
            try { run(original); fail("Rights must be checked before transport") } catch (_: IOException) { }
            f.cancelled = true
            try { run(original); fail("Cancellation must propagate") } catch (_: CancellationException) { }
            assertEquals(0, transfers)
            assertEquals(original.url, f.downloads.get(id)?.url)
        }
    }

    @Test fun usedIntentCannotCreateAnotherTaskAfterPermanentDeletion() = runBlocking {
        Fixture().use { f ->
            val taskId = f.coordinator.enqueue(track)
            val original = f.downloads.get(taskId)!!
            val link = f.music.downloadLink(taskId)!!
            f.downloads.delete(listOf(taskId))
            assertNull(f.music.intentById(link.id)?.downloadId)
            assertTrue(f.music.pendingIntents().isEmpty())
            try {
                f.gate.validate(DownloadRequest(title = track.title, url = original.url, ext = "mp3", mimeType = "audio/mpeg",
                    pageUrl = track.sourcePage, headers = mapOf(MUSIC_INTENT_HEADER to link.id.toString())))
                fail("A consumed intent must not be reused")
            } catch (_: IOException) { }
            f.coordinator.enqueue(track)
            assertEquals(2, f.enqueueCalls)
        }
    }

    @Test fun mismatchedTaskMarkerCannotChangeTheDurableRecordingLink() = runBlocking {
        Fixture().use { f ->
            val id = f.coordinator.enqueue(track)
            val original = f.downloads.get(id)!!
            try { f.gate.refresh(original.copy(headers = "{\"X-SHS-Music-Intent\":\"999\"}")); fail("Mismatched marker") }
            catch (_: IOException) { }
            assertEquals(key.encoded(), f.music.downloadLink(id)?.trackKey)
        }
    }

    @Test fun replayedInsertBeforeAttachMarkerCannotCreateADuplicateTask() = runBlocking {
        Fixture().use { f ->
            val intent = f.library.beginDownload(MusicDownloadIntent(intentKey = "replay", trackKey = key, providerFileId = "a.mp3",
                requestedAt = 1, evidence = evidence, sourcePage = track.sourcePage))
            f.downloads.insert(f.task().copy(headers = "{\"X-SHS-Music-Intent\":\"${intent.id}\"}"))
            try {
                f.gate.validate(DownloadRequest(title = track.title, url = track.sourcePage, ext = "mp3", mimeType = "audio/mpeg",
                    headers = mapOf(MUSIC_INTENT_HEADER to intent.id.toString())))
                fail("An inserted task already owns this marker")
            } catch (_: IOException) { }
            f.gate.reconcile()
            assertNotNull(f.music.intentById(intent.id)?.downloadId)
            assertEquals(0, f.enqueueCalls)
        }
    }

    @Test fun missingIntentFailsClosedAndBulkReportsDenialsWithoutSwallowingCancellation() = runBlocking {
        Fixture().use { f ->
            try { f.gate.refresh(f.task().copy(headers = "{\"X-SHS-Music-Intent\":\"999\"}")); fail("Missing intent") } catch (_: IOException) { }
            val audius = track.copy(key = MusicKey(MusicSource.AUDIUS, "a"))
            val result = f.coordinator.enqueueAll(listOf(track, track, audius))
            assertEquals(1, result.accepted); assertEquals(setOf(audius.key), result.failures.keys)
            f.cancelled = true
            try { f.coordinator.enqueueAll(listOf(track)); fail("Cancellation must propagate") } catch (_: CancellationException) { }
        }
    }
}
