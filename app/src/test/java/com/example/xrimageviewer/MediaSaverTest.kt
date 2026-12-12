package com.example.xrimageviewer

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MediaSaverTest {
    @Test
    fun savedCopiesKeepTheirImageType() {
        assertEquals("image/jpeg", savedImageMime("01-IMG_1234.jpg"))
        assertEquals("image/heic", savedImageMime("02-photo.HEIC"))
        assertEquals("image/png", savedImageMime("03-shot.png"))
        assertEquals("image/*", savedImageMime("04-unknown"))
    }

    @Test
    fun savedOnlyWhenTheRowIsPublished() {
        var discarded = 0
        publishPending({}, { 1 }, { discarded++ })
        assertEquals(0, discarded)
        assertThrows(IOException::class.java) { publishPending({}, { 0 }, { discarded++ }) }
        assertEquals(1, discarded)
    }

    @Test
    fun failedSaveIsDiscardedAndKeepsTheFirstError() {
        var discarded = 0
        val denied = assertThrows(SecurityException::class.java) {
            publishPending({ throw SecurityException("denied") }, { 1 }, { discarded++; throw IllegalStateException("cleanup") })
        }
        assertEquals("denied", denied.message)
        assertThrows(IOException::class.java) { publishPending({}, { throw IllegalStateException("db") }, { discarded++ }) }
        assertEquals(2, discarded)
    }
}
