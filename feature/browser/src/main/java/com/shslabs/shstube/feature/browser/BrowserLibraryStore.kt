package com.shslabs.shstube.feature.browser

import android.util.AtomicFile
import com.shslabs.shstube.core.data.BrowserRepository
import com.shslabs.shstube.core.model.Bookmark
import com.shslabs.shstube.core.model.HistoryEntry
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** App-private, atomic JSON storage. Existing Room entries are imported on the first read. */
class BrowserLibraryStore(private val file: File, private val legacy: BrowserRepository) {
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(BrowserLibraryState())
    val state = _state.asStateFlow().onStart { load() }
    private var loaded = false
    private var contents = BrowserLibraryFile()
    private var pendingWrite: BrowserLibraryFile? = null

    suspend fun load() = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                ensureLoaded()
                pendingWrite?.let { updated ->
                    write(updated)
                    contents = updated
                    pendingWrite = null
                }
                publish()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.value = _state.value.copy(loading = false, error = if (pendingWrite != null)
                    "Could not save bookmarks and history" else "Could not load bookmarks and history")
            }
        }
    }

    suspend fun toggleBookmark(title: String, url: String) = change {
        if (!isWebPage(url)) return@change it
        val exists = it.bookmarks.any { bookmark -> bookmark.url == url }
        it.copy(bookmarks = if (exists) it.bookmarks.filterNot { bookmark -> bookmark.url == url }
        else listOf(StoredBookmark(nextId(), title.ifBlank { url }, url, System.currentTimeMillis())) + it.bookmarks)
    }

    suspend fun removeBookmark(url: String) = change { data ->
        data.copy(bookmarks = data.bookmarks.filterNot { it.url == url })
    }

    suspend fun recordVisit(title: String, url: String) = change {
        if (!isWebPage(url)) return@change it
        it.copy(history = listOf(StoredVisit(nextId(), title.ifBlank { url }, url, System.currentTimeMillis())) +
            it.history.filterNot { entry -> entry.url == url })
    }

    suspend fun deleteHistory(id: Long) = change { data -> data.copy(history = data.history.filterNot { it.id == id }) }
    suspend fun clearHistory() = change { it.copy(history = emptyList()) }

    suspend fun deleteBrowsingHistory(): Boolean = withContext(Dispatchers.IO) {
        try {
            clearHistory()
            if (_state.value.error != null) return@withContext false
            // Remove the migration source too; deleted visits must not survive in the old Room table.
            legacy.clearHistory()
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private fun nextId(): Long = maxOf(
        (pendingWrite ?: contents).bookmarks.maxOfOrNull { it.id } ?: 0,
        (pendingWrite ?: contents).history.maxOfOrNull { it.id } ?: 0,
        System.currentTimeMillis(),
    ) + 1

    private suspend fun change(transform: (BrowserLibraryFile) -> BrowserLibraryFile) = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                ensureLoaded()
                val updated = transform(pendingWrite ?: contents)
                pendingWrite = updated
                write(updated)
                contents = updated
                pendingWrite = null
                publish()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.value = _state.value.copy(loading = false, error = "Could not save bookmarks and history")
            }
        }
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        val atomic = AtomicFile(file)
        contents = if (file.exists() || File(file.path + ".bak").exists()) {
            atomic.openRead().bufferedReader().use { json.decodeFromString<BrowserLibraryFile>(it.readText()) }
        } else {
            BrowserLibraryFile(
                bookmarks = legacy.bookmarks.first().map { StoredBookmark(it.id, it.title, it.url, it.createdAt) },
                history = legacy.history.first().map { StoredVisit(it.id, it.title, it.url, it.visitedAt) },
            ).also { write(it) }
        }
        loaded = true
        publish()
    }

    private fun publish() {
        _state.value = BrowserLibraryState(
            loading = false,
            bookmarks = contents.bookmarks.sortedByDescending { it.createdAt }.map { Bookmark(it.id, it.title, it.url, it.createdAt) },
            history = contents.history.sortedByDescending { it.visitedAt }.map { HistoryEntry(it.id, it.title, it.url, it.visitedAt) },
        )
    }

    private fun write(data: BrowserLibraryFile) {
        val parent = file.parentFile
        check(parent == null || parent.isDirectory || parent.mkdirs()) { "Browser storage directory unavailable" }
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(json.encodeToString(data).toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (failure: Exception) {
            atomic.failWrite(stream)
            throw failure
        }
    }

    companion object {
        fun isWebPage(url: String): Boolean = runCatching {
            java.net.URI(url).let { (it.scheme.equals("http", true) || it.scheme.equals("https", true)) && !it.host.isNullOrBlank() }
        }.getOrDefault(false)
    }
}

data class BrowserLibraryState(
    val loading: Boolean = true,
    val bookmarks: List<Bookmark> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class BrowserLibraryFile(
    val bookmarks: List<StoredBookmark> = emptyList(),
    val history: List<StoredVisit> = emptyList(),
)

@Serializable
internal data class StoredBookmark(val id: Long, val title: String, val url: String, val createdAt: Long)

@Serializable
internal data class StoredVisit(val id: Long, val title: String, val url: String, val visitedAt: Long)
