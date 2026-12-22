package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.data.music.MusicLibraryRepository
import com.shslabs.shstube.core.data.music.MusicRepository
import com.shslabs.shstube.core.database.DownloadDao
import com.shslabs.shstube.core.database.DownloadEntity
import com.shslabs.shstube.core.database.MusicDao
import com.shslabs.shstube.core.database.asModel
import com.shslabs.shstube.core.model.*
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Internal durable marker is removed by the isolated transport, never sent to a provider. */
internal const val MUSIC_INTENT_HEADER = "X-SHS-Music-Intent"

/** Enqueue/start/retry gate. No dependency on DownloadManager, so engine DI has no cycle. */
class MusicDownloadGate(
    private val repository: MusicRepository,
    private val library: MusicLibraryRepository,
    private val music: MusicDao,
    private val downloads: DownloadDao,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private fun marker(headers: Map<String, String>): Long? = headers[MUSIC_INTENT_HEADER]?.toLongOrNull()
    private suspend fun attachable(id: Long): com.shslabs.shstube.core.database.MusicDownloadLinkEntity {
        val intent = music.intentById(id) ?: throw IOException("Music download intent is missing")
        if (intent.downloadId != null || intent.enqueuedAt != null || intent.completedAt != null || intent.deletedHistoryId != null)
            throw IOException("Music download intent was already used; request a new rights check")
        return intent
    }
    internal fun headers(entity: DownloadEntity): Map<String, String> = entity.headers?.let {
        json.parseToJsonElement(it).jsonObject.mapValues { e -> e.value.jsonPrimitive.content }
    }.orEmpty()
    internal suspend fun validate(request: DownloadRequest): Long? {
        val marker = request.headers[MUSIC_INTENT_HEADER]
        if (marker == null) {
            if (music.providerFileKey(request.pageUrl.orEmpty()) != null || music.providerFileKey(request.url) != null)
                throw IOException("Open this provider recording in Music to check current download rights")
            return null
        }
        val id = marker.toLongOrNull() ?: throw IOException("Invalid music download intent")
        val intent = attachable(id)
        // Recover the insert-before-attach window before allowing a marker to create another task.
        if (downloads.musicIntent(id.toString()) != null) throw IOException("This music download is already queued")
        val resource = allowed(MusicKey.decode(intent.trackKey)).resource
        checkResource(resource, intent.providerFileId, request.url)
        if (request.extractAudio || request.audioUrl != null || request.protocol != StreamProtocol.HTTP || request.clipStartMs != 0L || request.clipEndMs != 0L || request.images.isNotEmpty() || !request.mimeType.startsWith("audio/"))
            throw IOException("Music downloads must preserve the permitted audio file")
        return id
    }
    private fun checkResource(resource: MusicStream, file: String, url: String) {
        if (resource.fileId != file || resource.key.file != file || resource.url != url) throw IOException("Music download no longer matches the permitted file")
    }
    internal suspend fun attach(intent: Long, task: Long) = library.attachDownload(intent, task)
    internal suspend fun refresh(entity: DownloadEntity): DownloadEntity? {
        val markerId = marker(headers(entity))
        val linked = music.downloadLink(entity.id)
        if (linked != null && markerId != null && linked.id != markerId)
            throw IOException("Music download marker does not match its recording link")
        val link = linked ?: markerId?.let { music.intentById(it) }
        if (link == null) {
            if (markerId != null || headers(entity).containsKey(MUSIC_INTENT_HEADER) ||
                music.providerFileKey(entity.pageUrl.orEmpty()) != null || music.providerFileKey(entity.url) != null)
                throw IOException("Music download intent is missing; check recording rights in Music")
            return null
        }
        if (link.downloadId == null) attach(link.id, entity.id)
        else if (link.downloadId != entity.id) throw IOException("Music intent belongs to another task")
        val allowed = allowed(MusicKey.decode(link.trackKey))
        val resource = allowed.resource
        if (resource.fileId != link.providerFileId || resource.key.file != link.providerFileId || entity.extractAudio || entity.audioUrl != null ||
            entity.protocol != StreamProtocol.HTTP || entity.clipStartMs != 0L || entity.clipEndMs != 0L || entity.slideImages != null || !entity.mimeType.startsWith("audio/"))
            throw IOException("The permitted music file changed")
        music.updateDownloadEvidence(link.id, json.encodeToString(allowed.evidence))
        return entity.copy(url = resource.url, audioUrl = null, headers = buildJsonObject { put(MUSIC_INTENT_HEADER, JsonPrimitive(link.id.toString())) }.toString())
    }
    /** Shared engine preflight: persist the fresh exact-file URL before any transport/finisher runs. */
    internal suspend fun prepareTask(entity: DownloadEntity): DownloadEntity = refresh(entity)?.also { downloads.update(it) } ?: entity
    /** Task completion commits first; reconcile() repairs an interrupted music-link update on restart. */
    internal suspend fun completeTask(entity: DownloadEntity) {
        require(entity.status == DownloadStatus.COMPLETED)
        downloads.update(entity)
        try { completed(entity.id, entity.completedAt) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            // The published file is complete. Do not relabel it failed for secondary linkage; reconcile retries.
            com.shslabs.shstube.core.common.QtLog.w("MusicDownload", "Completion linkage deferred until reconciliation")
        }
    }
    internal suspend fun completed(id: Long, at: Long) { music.downloadLink(id)?.let { library.completeDownload(it.id, at) } }
    internal suspend fun reconcile() {
        for (intent in library.pendingDownloads()) {
            try { downloads.musicIntent(intent.id.toString())?.let { library.attachDownload(intent.id, it.id) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { com.shslabs.shstube.core.common.QtLog.w("MusicDownload", "Pending download linkage deferred until reconciliation") }
        }
        // Only incomplete links are loaded; completed history is retained without scanning every download on each enqueue.
        for (link in music.enqueuedLinks()) {
            try {
                val task = link.downloadId?.let { downloads.get(it) } ?: continue
                if (task.status == DownloadStatus.COMPLETED && link.completedAt == null)
                    library.completeDownload(link.id, task.completedAt)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { com.shslabs.shstube.core.common.QtLog.w("MusicDownload", "Completion linkage deferred until reconciliation") }
        }
    }
    suspend fun allowed(key: MusicKey): MusicDownloadAvailability.Allowed {
        val decision = repository.downloadAvailability(key)
        if (decision !is MusicDownloadAvailability.Allowed) throw IOException(decision.reason())
        if (key.source != MusicSource.ARCHIVE || decision.resource.key != key || decision.resource.fileId != key.file || decision.evidence.isEmpty())
            throw IOException("No permission for the selected recording file")
        return decision
    }
    fun tasks(key: MusicKey): Flow<List<DownloadTask>> {
        val tasks = if (key.source == MusicSource.YOUTUBE) downloads.songTasks("https://www.youtube.com/watch?v=${key.id}")
            else music.downloadTasks(key.encoded())
        return tasks.map { rows -> rows.map { it.asModel() } }
    }
}

/** Uses the existing task state machine; rights are checked again by the engine before each run. */
class MusicDownloadCoordinator(
    private val manager: DownloadManager,
    private val repository: MusicRepository,
    private val library: MusicLibraryRepository,
    private val music: MusicDao,
    private val downloads: DownloadDao,
    private val gate: MusicDownloadGate,
) {
    private val lock = Mutex()
    suspend fun enqueue(track: MusicTrack): Long = withContext(Dispatchers.IO) { lock.withLock {
        gate.reconcile()
        val allowed = gate.allowed(track.key)
        val current = when (val result = repository.track(track.key, refresh = true)) {
            is MusicResult.Success -> if (!result.stale) result.value else throw IOException("Current source metadata is unavailable")
            is MusicResult.Failure -> throw IOException(result.error.message)
        }
        if (current.key != track.key) throw IOException("The source returned a different recording")
        for (link in music.linksForTrack(track.key.encoded())) {
            val existing = link.downloadId?.let { downloads.get(it) }
            if (existing != null && existing.deletedAt == 0L && !existing.inVault && existing.status != DownloadStatus.FAILED &&
                (existing.status != DownloadStatus.COMPLETED || java.io.File(existing.filePath).isFile)) return@withLock existing.id
        }
        val pending = library.pendingDownloads().firstOrNull { it.trackKey == track.key }
        val intent = pending ?: library.beginDownload(MusicDownloadIntent(intentKey = UUID.randomUUID().toString(), trackKey = track.key,
            providerFileId = allowed.resource.fileId, requestedAt = System.currentTimeMillis(), evidence = allowed.evidence, sourcePage = current.sourcePage))
        val resource = allowed.resource
        val ext = track.key.file!!.substringAfterLast('.').lowercase().takeIf { it in setOf("mp3", "flac", "ogg", "opus", "wav", "aac", "m4a") }
            ?: throw IOException("This audio file format is unsupported")
        manager.enqueue(DownloadRequest(title = current.title, url = resource.url, ext = ext, mimeType = resource.mimeType ?: "audio/mpeg",
            pageUrl = current.sourcePage, thumbnail = current.artwork.firstOrNull()?.url, durationSec = current.durationMs?.div(1000) ?: -1,
            headers = mapOf(MUSIC_INTENT_HEADER to intent.id.toString()), extractAudio = false))
    } }
    /** Bulk callers retain per-item denials and never flatten provider entries into generic URLs. */
    suspend fun enqueueAll(tracks: List<MusicTrack>): MusicBulkDownloadResult {
        var accepted = 0
        val failures = linkedMapOf<MusicKey, String>()
        for (track in tracks.distinctBy { it.key }) {
            try { enqueue(track); accepted++ }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { failures[track.key] = error.message ?: "Recording unavailable" }
        }
        return MusicBulkDownloadResult(accepted, failures)
    }

    suspend fun enqueueDeleted(id: Long): Boolean {
        val link = music.deletedDownloadLink(id) ?: return false
        val key = MusicKey.decode(link.trackKey)
        val track = when (val result = repository.track(key, refresh = true)) {
            is MusicResult.Success -> if (!result.stale && result.value.key == key) result.value
                else throw IOException("Current metadata for this recording is unavailable")
            is MusicResult.Failure -> throw IOException(result.error.message)
        }
        enqueue(track)
        return true
    }
    fun tasks(key: MusicKey): Flow<List<DownloadTask>> = gate.tasks(key)
}

data class MusicBulkDownloadResult(val accepted: Int, val failures: Map<MusicKey, String>)

fun MusicDownloadAvailability.reason(): String = when (this) {
    is MusicDownloadAvailability.Allowed -> "Recording rights permit this file download"
    is MusicDownloadAvailability.StreamOnly -> reason
    is MusicDownloadAvailability.UnknownRights -> reason
    is MusicDownloadAvailability.Restricted -> reason
    is MusicDownloadAvailability.Unavailable -> reason
    is MusicDownloadAvailability.Unsupported -> reason
}
