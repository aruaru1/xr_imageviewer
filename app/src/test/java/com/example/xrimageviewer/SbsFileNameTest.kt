package com.example.xrimageviewer

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class SbsFileNameTest {
    @Test
    fun includesSbsDateAndTime() {
        assertEquals("SBS_20261128_165055.jpg", sbsFileName(LocalDateTime.of(2026, 11, 28, 16, 50, 55)))
        assertEquals("SBS_20270105_080901.jpg", sbsFileName(LocalDateTime.of(2027, 1, 5, 8, 9, 1)))
    }
}
