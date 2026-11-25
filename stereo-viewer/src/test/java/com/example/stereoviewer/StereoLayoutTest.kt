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
    @Test fun fullAndHalfTopBottomUseTheirOwnPerEyeAspectRatio() {
        assertEquals(16f / 9, StereoLayout.TB_FULL.displayAspect(8f / 9), 0.0001f)
        assertEquals(16f / 9, StereoLayout.TB_HALF.displayAspect(16f / 9), 0.0001f)
        assertEquals(1f, MediaPresentation(StereoLayout.TB_FULL, Projection.VR180).displayAspect(10f))
        assertEquals(2f, MediaPresentation(StereoLayout.SBS_FULL, Projection.VR360).displayAspect(10f))
    }

    @Test fun filenamesRequireExplicitTokensAndKeepProjectionIndependent() {
        assertEquals(MediaPresentation(StereoLayout.TB_FULL, Projection.VR360),
            MediaPresentation.fromFilename("walk_VR360_TB.mp4"))
        assertEquals(MediaPresentation(StereoLayout.SBS_HALF, Projection.VR180),
            MediaPresentation.fromFilename("cave-180-half-SBS.jpg"))
        assertEquals(MediaPresentation(StereoLayout.SBS_FULL), MediaPresentation.fromFilename("old.JPS"))
        assertEquals(MediaPresentation(), MediaPresentation.fromFilename("3600x1800-wide.jpg"))
    }
}
