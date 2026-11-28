package com.example.xrimageviewer

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class DeviceOpenTypesTest {
    @Test
    fun mediaOnlyShowsPhotosVideosAndZip() {
        assertArrayEquals(arrayOf("image/*", "video/*", "application/zip", "application/x-zip-compressed"),
            deviceOpenTypes(mediaOnly = true))
    }

    @Test
    fun otherwiseEveryFile() {
        assertArrayEquals(arrayOf("*/*"), deviceOpenTypes(mediaOnly = false))
    }
}
