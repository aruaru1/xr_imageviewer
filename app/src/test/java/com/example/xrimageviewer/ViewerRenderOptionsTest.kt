package com.example.xrimageviewer

import com.example.stereoviewer.MediaPresentation
import com.example.stereoviewer.Projection
import com.example.stereoviewer.StereoLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerRenderOptionsTest {
    private val flat = MediaPresentation(StereoLayout.SBS_FULL)

    @Test
    fun panelFitsContentAndIgnoresSpatialScale() {
        val small = ViewerRenderOptions(flat, false, false, 0.8f)
        assertEquals(small.forContent(photo = true), small.copy(scale = 1.16f).forContent(photo = true))
    }

    @Test
    fun spatialResizeKeepsSurfaceOnlyWhenOutputAndFormatMatch() {
        val original = ViewerRenderOptions(flat, true, false, 1f)
        assertTrue(original.copy(scale = 1.16f).changesOnlyPlacement(original))
        assertFalse(original.copy(scale = 1.16f, swap = true).changesOnlyPlacement(original))
        assertFalse(original.copy(scale = 1.16f, inSpace = false).changesOnlyPlacement(original))
    }

    @Test
    fun distanceIsPlacementOnlyAndDroppedOutsideFlatSpace() {
        val original = ViewerRenderOptions(flat, true, false, 1f)
        assertTrue(original.copy(distance = 3f).changesOnlyPlacement(original))
        assertTrue(original.copy(scale = 2.5f, distance = 3f).changesOnlyPlacement(original))
        assertFalse(original.changesOnlyPlacement(original))
        val panel = ViewerRenderOptions(flat, false, false, 1f, distance = 3f)
        assertEquals(null, panel.forContent(photo = true).distance)
    }

    @Test
    fun panoramaAndVideoIgnoreUnsupportedOverrides() {
        val panorama = ViewerRenderOptions(flat.copy(projection = Projection.VR360), true, true, 0.8f)
        assertEquals(panorama.copy(swap = false, scale = 1f), panorama.forContent(photo = false))
    }
}
