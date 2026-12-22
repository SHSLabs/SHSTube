package com.shslabs.shstube.core.data

import com.shslabs.shstube.core.database.DeletedHistoryDao
import com.shslabs.shstube.core.database.DeletedHistoryEntity
import com.shslabs.shstube.core.database.DownloadDao
import com.shslabs.shstube.core.database.DownloadEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy

class LegacyDownloadFolderTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun newAndLegacyFoldersRemainReadableWithoutMovingOrOverwritingFiles() = runBlocking {
        val parent = temporary.newFolder("Downloads")
        val current = file(parent, "SHSTube/same.jpg", "new")
        val old = file(parent, "QuickTube/same.jpg", "old")
        val torrent = file(parent, "QuickTube/Torrents/hash/album/video.mp4", "torrent")
        val captions = file(parent, "QuickTube/Torrents/hash/album/video.en.srt", "captions")
        val fixture = Fixture()
        val library = fixture.library()

        assertEquals(3, library.importFolder(File(parent, "SHSTube").absolutePath))
        assertEquals(setOf(current.absolutePath, old.absolutePath, torrent.absolutePath), fixture.paths)
        assertEquals(0, library.importFolder(File(parent, "SHSTube").absolutePath))
        assertEquals(listOf(fixture.paths, fixture.paths), fixture.scans)
        assertEquals("new", current.readText())
        assertEquals("old", old.readText())
        assertEquals("torrent", torrent.readText())
        assertEquals("captions", captions.readText())
        assertTrue(old.parentFile.isDirectory)
    }

    @Test
    fun legacyFoldersAreReadEvenBeforeTheNewFolderExistsOrAfterChoosingCustomStorage() = runBlocking {
        val parent = temporary.newFolder("storage")
        val old = file(parent, "QuickTube/old.jpg", "public")
        val fallback = file(parent, "app/Download/QuickTube/Torrents/hash/photo.jpg", "fallback")
        val current = File(parent, "SHSTube")
        val fixture = Fixture()
        val library = fixture.library(listOf(old.parentFile, File(parent, "app/Download/QuickTube")))

        assertFalse(current.exists())
        assertEquals(2, library.importFolder(current.absolutePath))
        assertEquals(setOf(old.absolutePath, fallback.absolutePath), fixture.paths)
        assertEquals(0, library.importFolder(File(parent, "custom").absolutePath))
        assertTrue(old.isFile)
        assertTrue(fallback.isFile)
        assertFalse(current.exists())
    }

    @Test
    fun scannedSongsKeepTheirExactPathAndSkipUnfinishedConversions() = runBlocking {
        val folder = temporary.newFolder("SHSTube")
        val song = file(folder, "গান #1 + 50% (FLAC).flac", "audio")
        file(folder, "track.encoding.mp3", "partial")
        file(folder, "empty.mp4", "")
        file(folder, "clip.video.mp4", "partial")
        val fixture = Fixture()
        assertEquals(1, fixture.library().importFolder(folder.absolutePath))
        val row = fixture.inserted.single()
        assertEquals(song, File(java.net.URI(row.url)))
        assertEquals(song.absolutePath, row.filePath)
        assertEquals("audio/flac", row.mimeType)
        assertEquals(com.shslabs.shstube.core.model.ContentType.AUDIO, row.type)
        assertEquals(com.shslabs.shstube.core.model.DownloadStatus.COMPLETED, row.status)
    }

    @Test
    fun existingDatabasePathsAreNotReplacedOrDuplicated() = runBlocking {
        val parent = temporary.newFolder("known")
        val known = file(parent, "QuickTube/known.jpg", "known")
        val fixture = Fixture(mutableSetOf(known.absolutePath))

        assertEquals(0, fixture.library().importFolder(File(parent, "SHSTube").absolutePath))
        assertEquals(setOf(known.absolutePath), fixture.paths)
        assertTrue(fixture.inserted.isEmpty())
        assertEquals(listOf(setOf(known.absolutePath)), fixture.scans)
        assertEquals("known", known.readText())
    }

    private fun file(parent: File, path: String, content: String) = File(parent, path).apply {
        parentFile.mkdirs()
        writeText(content)
    }

    private inner class Fixture(val paths: MutableSet<String> = mutableSetOf()) {
        val inserted = mutableListOf<DownloadEntity>()
        val scans = mutableListOf<Set<String>>()
        private val downloads = Proxy.newProxyInstance(
            DownloadDao::class.java.classLoader, arrayOf(DownloadDao::class.java),
        ) { _, method, args ->
            when (method.name) {
                "observeAll", "observeTrash" -> MutableStateFlow(emptyList<DownloadEntity>())
                "allPaths" -> paths.toList()
                "insert" -> {
                    val row = args!![0] as DownloadEntity
                    check(paths.add(row.filePath))
                    inserted.add(row)
                    inserted.size.toLong()
                }
                else -> error("Unexpected download DAO call: ${method.name}")
            }
        } as DownloadDao
        private val history = Proxy.newProxyInstance(
            DeletedHistoryDao::class.java.classLoader, arrayOf(DeletedHistoryDao::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "observe" -> MutableStateFlow(emptyList<DeletedHistoryEntity>())
                else -> error("Unexpected history DAO call: ${method.name}")
            }
        } as DeletedHistoryDao

        fun library(legacy: List<File> = emptyList()) = LibraryRepositoryImpl(
            downloads, history, File(temporary.root, "parts"), File(temporary.root, "vault"), { scans.add(it.toSet()) }, legacy,
        ) { File(temporary.root, "SHSTube").absolutePath }
    }
}
