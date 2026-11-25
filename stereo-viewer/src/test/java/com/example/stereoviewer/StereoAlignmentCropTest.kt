package com.example.stereoviewer

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StereoAlignmentCropTest {
    @Test
    fun positionOnlyUsesTheExistingIntersection() {
        assertEquals(StereoCrop(30, 0, 610, 344),
            alignmentCrop(640, 360, 640, 360, StereoAdjustment(dx = 30, dy = -16)))
        assertNull(alignmentCrop(640, 360, 640, 360, StereoAdjustment(dx = 640)))
    }

    @Test
    fun rotationsAndScalesKeepEveryCornerInsideBothPhotographs() {
        for (angle in listOf(-5f, 2.4f, 5f)) {
            for (scale in listOf(0.97f, 1.03f)) {
                val adjustment = StereoAdjustment(41, -21, angle, scale)
                val crop = requireNotNull(alignmentCrop(801, 599, 802, 600, adjustment))
                assertTrue(crop.width > 600 && crop.height > 460)
                assertTrue(crop.x >= 0 && crop.x + crop.width <= 801)
                assertTrue(crop.y >= 0 && crop.y + crop.height <= 599)
                val radians = Math.toRadians(angle.toDouble())
                for (x in listOf(crop.x, crop.x + crop.width)) {
                    for (y in listOf(crop.y, crop.y + crop.height)) {
                        val dx = x - adjustment.dx - 401.0
                        val dy = y - adjustment.dy - 300.0
                        val sourceX = 401 + (cos(radians) * dx + sin(radians) * dy) / scale
                        val sourceY = 300 + (-sin(radians) * dx + cos(radians) * dy) / scale
                        assertTrue(sourceX in 0.0..802.0 && sourceY in 0.0..600.0)
                    }
                }
            }
        }
    }
}
