package com.example.stereoviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StereoLayoutTest {
    @Test fun oppositeOffsetsMapToSameOverlapInBothFrames() {
        assertEquals(Overlap(120, 0, 0, 40, 520, 320), overlap(640, 360, 640, 360, 120, -40))
        assertEquals(Overlap(0, 40, 120, 0, 520, 320), overlap(640, 360, 640, 360, -120, 40))
    }

    @Test fun unequalSizesUseOnlyTheirCommonExtent() {
        assertEquals(Overlap(80, 45, 0, 0, 320, 200), overlap(640, 360, 320, 200, 80, 45))
        assertNull(overlap(640, 360, 320, 200, 640, 0))
    }

    @Test fun fullAndHalfSbsUseTheirOwnPerEyeAspectRatio() {
        assertEquals(16f / 9, StereoLayout.SBS_FULL.displayAspect(32f / 9), 0.0001f)
        assertEquals(16f / 9, StereoLayout.SBS_HALF.displayAspect(16f / 9), 0.0001f)
        assertEquals(4f / 3, StereoLayout.MONO.displayAspect(4f / 3), 0.0001f)
    }
}
