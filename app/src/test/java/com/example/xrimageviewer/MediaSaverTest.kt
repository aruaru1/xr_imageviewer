package com.example.xrimageviewer

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSaverTest {
    @Test
    fun savedCopiesKeepTheirImageType() {
        assertEquals("image/jpeg", savedImageMime("01-IMG_1234.jpg"))
        assertEquals("image/heic", savedImageMime("02-photo.HEIC"))
        assertEquals("image/png", savedImageMime("03-shot.png"))
        assertEquals("image/*", savedImageMime("04-unknown"))
    }
}
