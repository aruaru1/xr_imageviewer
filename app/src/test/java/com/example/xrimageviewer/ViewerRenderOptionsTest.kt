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
        assertTrue(original.copy(scale = 1.16f).changesOnlyScale(original))
        assertFalse(original.copy(scale = 1.16f, swap = true).changesOnlyScale(original))
        assertFalse(original.copy(scale = 1.16f, inSpace = false).changesOnlyScale(original))
    }

    @Test
    fun panoramaAndVideoIgnoreUnsupportedOverrides() {
        val panorama = ViewerRenderOptions(flat.copy(projection = Projection.VR360), true, true, 0.8f)
        assertEquals(panorama.copy(swap = false, scale = 1f), panorama.forContent(photo = false))
    }
}
