package com.shslabs.shstube.core.download

import com.shslabs.shstube.core.database.DownloadDao
import com.shslabs.shstube.core.database.DownloadEntity
import com.shslabs.shstube.core.model.DownloadStatus
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentDownloadStoreTest {
    private val hash = "a".repeat(40)
    private fun transfer(phase: TorrentPhase = TorrentPhase.DOWNLOADING) = TorrentTransfer(
        hash, "Payload", 0.5f, 50, 100, 12, 0, phase,
    )

    @Test
    fun snapshotAndRestartKeepOneAggregateIdentity() = runBlocking {
        val fixture = Fixture()
        TorrentDownloadStore(fixture.dao).sync(listOf(transfer()))
        val id = fixture.rows.values.single().id
        TorrentDownloadStore(fixture.dao).sync(listOf(transfer(TorrentPhase.PAUSED)))
        val row = fixture.rows.values.single()
        assertEquals(id, row.id)
        assertEquals(DownloadStatus.PAUSED, row.status)
        assertEquals(50L, row.downloadedBytes)
        assertEquals("", row.filePath)
        assertEquals(hash, TorrentDownloadStore.torrentId(row.pageUrl))
        assertNull(TorrentDownloadStore.torrentId("https://example.invalid/$hash"))
        assertNull(TorrentDownloadStore.torrentId("quicktube:torrent:invalid"))
    }

    @Test
    fun completionAndRemovalDoNotDeletePublishedFiles() = runBlocking {
        val fixture = Fixture()
        val store = TorrentDownloadStore(fixture.dao)
        store.sync(listOf(transfer()))
        val aggregate = fixture.rows.values.single()
        val published = aggregate.copy(id = 90, pageUrl = null, filePath = "/saved/payload", status = DownloadStatus.COMPLETED)
        fixture.rows[published.id] = published
        store.sync(listOf(transfer(TorrentPhase.COMPLETED)))
        assertEquals(listOf(published), fixture.rows.values.toList())
        store.sync(listOf(transfer()))
        store.remove(hash)
        assertEquals(listOf(published), fixture.rows.values.toList())
    }

    @Test
    fun persistedIdentityRoutesControlsAndHandlesMissingNativeTransfers() = runBlocking {
        val fixture = Fixture()
        TorrentDownloadStore(fixture.dao).sync(listOf(transfer()))
        val id = fixture.rows.values.single().id
        val torrents = FakeTorrents(transfer())
        val routing = TorrentDownloadRouting(fixture.dao, torrents)
        assertTrue(routing.pause(id))
        assertEquals(hash, torrents.paused)
        assertTrue(routing.resume(id))
        assertEquals(hash, torrents.resumed)
        assertFalse(routing.pause(999))
        torrents.state.value = TorrentSession(starting = false)
        assertTrue(routing.resume(id))
        assertEquals(DownloadStatus.FAILED, fixture.rows.getValue(id).status)
        assertTrue(routing.remove(id))
        assertTrue(fixture.rows.isEmpty())
    }

    @Test
    fun everyNativePhaseMapsToAnExistingDownloadStatus() {
        assertEquals(DownloadStatus.QUEUED, TorrentDownloadStore.status(TorrentPhase.QUEUED))
        assertEquals(DownloadStatus.MERGING, TorrentDownloadStore.status(TorrentPhase.SAVING))
        assertEquals(DownloadStatus.FAILED, TorrentDownloadStore.status(TorrentPhase.ERROR))
        TorrentPhase.entries.forEach { assertTrue(TorrentDownloadStore.status(it) in DownloadStatus.entries) }
    }

    private class FakeTorrents(transfer: TorrentTransfer) : TorrentManager {
        override val state = MutableStateFlow(TorrentSession(torrents = listOf(transfer), starting = false))
        var paused: String? = null
        var resumed: String? = null
        override suspend fun start() = Unit
        override suspend fun addMagnet(link: String) = Unit
        override suspend fun addTorrent(bytes: ByteArray) = Unit
        override suspend fun pause(id: String) { paused = id }
        override suspend fun resume(id: String) { resumed = id }
        override suspend fun remove(id: String) = Unit
        override suspend fun pauseAll() = Unit
    }

    /** Immediate suspend DAO calls let these policy tests run without Room or an Android device. */
    private class Fixture {
        val rows = linkedMapOf<Long, DownloadEntity>()
        private var nextId = 1L
        @Suppress("UNCHECKED_CAST")
        val dao = Proxy.newProxyInstance(DownloadDao::class.java.classLoader, arrayOf(DownloadDao::class.java)) { _, method, args ->
            when (method.name) {
                "byStatus" -> rows.values.filter { it.status in (args!![0] as List<DownloadStatus>) && it.deletedAt == 0L }
                "get" -> rows[args!![0] as Long]
                "insert" -> nextId++.also { id -> rows[id] = (args!![0] as DownloadEntity).copy(id = id) }
                "update" -> Unit.also { val row = args!![0] as DownloadEntity; rows[row.id] = row }
                "updateStatus" -> Unit.also {
                    val id = args!![0] as Long
                    rows[id]?.let { rows[id] = it.copy(status = args[1] as DownloadStatus, error = args[2] as String?) }
                }
                "delete" -> Unit.also { (args!![0] as List<Long>).forEach { rows.remove(it) } }
                else -> error("Unexpected DAO call: ${method.name}")
            }
        } as DownloadDao
    }
}
