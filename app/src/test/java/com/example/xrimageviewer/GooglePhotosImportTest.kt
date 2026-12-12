package com.example.xrimageviewer

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GooglePhotosImportTest {
    private var calls = 0

    private fun failing(times: Int, failure: IOException) = runBlocking {
        retryConnection(3, 0) { if (++calls <= times) throw failure else "ok" }
    }

    @Test
    fun shortConnectionErrorsAreRetried() {
        assertEquals("ok", failing(2, IOException("offline")))
        calls = 0
        assertEquals("ok", failing(1, PickerHttpError(503)))
    }

    @Test
    fun lastingErrorsStopAfterTheLimit() {
        assertThrows(IOException::class.java) { failing(9, IOException("offline")) }
        assertEquals(3, calls)
    }

    @Test
    fun rejectedRequestsAreNotRetried() {
        for (status in listOf(401, 403, 404, 413)) {
            calls = 0
            assertThrows(PickerHttpError::class.java) { failing(9, PickerHttpError(status)) }
            assertEquals(1, calls)
        }
    }

    @Test
    fun onlyFilesUnderTheImportFolderAreTemporary() {
        val root = File("cache/google-photos")
        assertTrue(File(root, "viewer/id/01-a.jpg").isInside(root))
        assertFalse(File("files/imported-galleries/id/google-photos/a.jpg").isInside(root))
        assertFalse(File("cache/google-photos-old/a.jpg").isInside(root))
    }
}
