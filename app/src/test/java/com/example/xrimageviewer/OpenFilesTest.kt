package com.example.xrimageviewer

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OpenFilesTest {
    private fun open(vararg files: String) = runBlocking {
        openAll(files.toList(), { it.endsWith(".zip") }, { it }) { zip ->
            if (zip.startsWith("bad")) throw IOException(zip)
            if (zip.startsWith("stop")) throw CancellationException(zip)
            listOf("$zip/1", "$zip/2")
        }
    }

    @Test
    fun everyZipAndPhotoEndsUpInOneListInOrder() {
        assertEquals(listOf("a.zip/1", "a.zip/2", "b.jpg", "c.zip/1", "c.zip/2"), open("a.zip", "b.jpg", "c.zip").entries)
    }

    @Test
    fun oneBadZipDoesNotLoseTheRest() {
        val opened = open("bad.zip", "b.jpg")
        assertEquals(listOf("b.jpg"), opened.entries)
        assertEquals(1, opened.failures.size)
    }

    @Test
    fun choosingSomethingElseStopsTheImport() {
        assertThrows(CancellationException::class.java) { open("stop.zip", "b.jpg") }
    }
}
