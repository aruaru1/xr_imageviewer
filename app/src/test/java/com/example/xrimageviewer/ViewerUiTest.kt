package com.example.xrimageviewer

import com.example.stereoviewer.Projection
import com.example.stereoviewer.StereoLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerUiTest {
    private val placement1 = SpacePlacement(1f, 1.4f)
    private val placement2 = SpacePlacement(2.5f, 3f)

    @Test
    fun singleItemOrNoQueueHidesPreviousAndNext() {
        assertEquals(Navigation.NONE, queueNavigation(-1, 0))
        assertEquals(Navigation.NONE, queueNavigation(0, 1))
        assertEquals(Navigation.NONE, queueNavigation(-1, 5))
    }

    @Test
    fun queueEndsDisableOnlyTheMissingDirection() {
        assertEquals(Navigation(true, previous = false, next = true), queueNavigation(0, 3))
        assertEquals(Navigation(true, previous = true, next = true), queueNavigation(1, 3))
        assertEquals(Navigation(true, previous = true, next = false), queueNavigation(2, 3))
    }

    @Test
    fun spaceControlsOnlyInFullSpace() {
        assertNull(spaceControls(false, Projection.FLAT, true, StereoLayout.SBS_FULL, false, placement1))
    }

    @Test
    fun flatStereoPhotoGetsSizeAndEyeOrder() {
        assertEquals(SpaceControls(placement2, true), spaceControls(true, Projection.FLAT, true, StereoLayout.SBS_FULL, true, placement2))
    }

    @Test
    fun panoramaHasNoSizeAndVideoOr2dHasNoEyeOrder() {
        assertEquals(SpaceControls(null, false), spaceControls(true, Projection.VR180, true, StereoLayout.SBS_FULL, false, placement1))
        assertEquals(SpaceControls(placement1, null), spaceControls(true, Projection.FLAT, false, StereoLayout.SBS_FULL, false, placement1))
        assertEquals(SpaceControls(placement1, null), spaceControls(true, Projection.FLAT, true, StereoLayout.MONO, false, placement1))
    }

    @Test
    fun closingEditorAsksOnlyWhenWorkWouldBeLost() {
        assertFalse(needsDiscardConfirmation(0, savedCurrentResult = false))
        assertTrue(needsDiscardConfirmation(1, savedCurrentResult = false))
        assertTrue(needsDiscardConfirmation(2, savedCurrentResult = false))
        assertFalse(needsDiscardConfirmation(2, savedCurrentResult = true))
    }
}
