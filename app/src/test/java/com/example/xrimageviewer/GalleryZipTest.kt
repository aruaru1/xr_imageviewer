package com.example.xrimageviewer

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GalleryZipTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun importsSupportedMediaInNestedFolders() = runBlocking {
        val root = temporary.newFolder("archive")
        val input = archive("photos/eye.jps" to "image", "clips/movie.mp4" to "video", "meta.txt" to "note")

        assertEquals(2, extractGalleryArchive(input.inputStream(), root))
        assertEquals("image", root.resolve("photos/eye.jps").readText())
        assertEquals("video", root.resolve("clips/movie.mp4").readText())
        assertFalse(root.resolve("meta.txt").exists())
    }

    @Test
    fun rejectsArchivePathsOutsideTheChosenDirectory() = runBlocking {
        val root = temporary.newFolder("archive")
        for (entry in listOf("../outside.jpg", "/absolute.jpg", "photos\\..\\other.jpg")) {
            val input = archive(entry to "image")
            val failure = runCatching { extractGalleryArchive(input.inputStream(), root) }.exceptionOrNull()
            assertTrue(failure is GalleryImportException)
        }
        assertFalse(temporary.root.resolve("outside.jpg").exists())
    }

    @Test
    fun rejectsDuplicateOutputPathsAndExcessiveEntries() = runBlocking {
        val root = temporary.newFolder("archive")
        val duplicate = archive("same.jpg" to "first")
        assertEquals(1, extractGalleryArchive(duplicate.inputStream(), root))
        val collision = runCatching { extractGalleryArchive(duplicate.inputStream(), root) }.exceptionOrNull()
        assertTrue(collision is GalleryImportException)

        val tooMany = archive(*(0..500).map { "$it.txt" to "" }.toTypedArray())
        val exceeded = runCatching { extractGalleryArchive(tooMany.inputStream(), root) }.exceptionOrNull()
        assertTrue(exceeded is GalleryImportException)
    }

    private fun archive(vararg entries: Pair<String, String>): ByteArray {
        val container = ByteArrayOutputStream()
        ZipOutputStream(container).use { zip ->
            entries.forEach { (name, contents) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(contents.toByteArray())
                zip.closeEntry()
            }
        }
        return container.toByteArray()
    }
}
