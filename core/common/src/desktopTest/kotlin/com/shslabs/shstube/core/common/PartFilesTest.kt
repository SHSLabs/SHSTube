package com.shslabs.shstube.core.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PartFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun deletesSharedAndPrivateMultipartDirectoriesWithoutTouchingOtherTasks() {
        val path = File(tmp.root, "video.mp4").path
        val private = tmp.newFolder("private")
        val directories = listOf(File("$path.part.parts"), File("$path.audio.part.parts"), File(private, "task-42.part.parts"))
        directories.forEach { dir -> dir.mkdirs(); File(dir, "0.part").writeText("partial") }
        val other = File(private, "task-420.part.parts").apply { mkdirs() }
        val finalFile = File(path).apply { writeText("finished") }
        PartFiles.delete(path, 42, private)
        directories.forEach { assertFalse(it.exists()) }
        assertTrue(other.exists())
        assertTrue(finalFile.exists())
    }
}
