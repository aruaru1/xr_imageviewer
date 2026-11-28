package com.example.xrimageviewer

import org.junit.Assert.assertEquals
import org.junit.Test

class CornerInsetTest {
    @Test
    fun controlCentreSitsOnTheCornerCentre() {
        // 64 px corner, 28 px chip (radius 14): 50 px from both edges puts the chip centre at (64, 64).
        assertEquals(50, cornerInset(cornerRadius = 64, controlRadius = 14, minimum = 20))
    }

    @Test
    fun smallCornersKeepTheDesignedInset() {
        assertEquals(20, cornerInset(cornerRadius = 32, controlRadius = 14, minimum = 20))
        assertEquals(20, cornerInset(cornerRadius = 0, controlRadius = 14, minimum = 20))
    }
}
