package com.example.xrimageviewer

import org.junit.Assert.assertEquals
import org.junit.Test

class SpaceLayoutTest {
    @Test
    fun scaleProgressRoundTripsAndReachesThreeTimesTheOldLarge() {
        assertEquals(0, SpaceLayout.scaleToProgress(0.1f))
        assertEquals(SpaceLayout.scaleSteps, SpaceLayout.scaleToProgress(9f))
        assertEquals(1f, SpaceLayout.progressToScale(SpaceLayout.scaleToProgress(1f)), 1e-4f)
        // The old "large" was 1.16×; the slider must reach about three times that.
        assertEquals(3.5f, SpaceLayout.progressToScale(SpaceLayout.scaleSteps), 1e-4f)
    }

    @Test
    fun distanceProgressRoundTrips() {
        assertEquals(1.4f, SpaceLayout.progressToDistance(SpaceLayout.distanceToProgress(1.4f)), 1e-4f)
        assertEquals(SpaceLayout.MIN_DISTANCE, SpaceLayout.progressToDistance(-3), 1e-4f)
        assertEquals(SpaceLayout.MAX_DISTANCE, SpaceLayout.progressToDistance(10_000), 1e-4f)
    }

    @Test
    fun labelsAreShort() {
        assertEquals("1×", SpaceLayout.scaleLabel(1f))
        assertEquals("2.5×", SpaceLayout.scaleLabel(2.5f))
        assertEquals("1.4 m", SpaceLayout.distanceLabel(1.4f))
    }

    @Test
    fun pictureRestsJustAboveTheDock() {
        // A 1.0 m tall panel of 1000 px whose dock starts 700 px from the top: dock top is 0.2 m below centre.
        assertEquals(-0.2f + SpaceLayout.DOCK_GAP, SpaceLayout.pictureBottomY(1f, 1000, 700), 1e-4f)
        // Unknown sizes fall back to the panel centre plus the gap.
        assertEquals(SpaceLayout.DOCK_GAP, SpaceLayout.pictureBottomY(0f, 0, 0), 1e-4f)
    }

    @Test
    fun depthMovesThePictureRelativeToThePanel() {
        assertEquals(SpaceLayout.PANEL_FRONT, SpaceLayout.panelDepth(null, 2f), 1e-4f)
        assertEquals(SpaceLayout.PANEL_FRONT, SpaceLayout.panelDepth(1.5f, null), 1e-4f)
        // Panel at 1.5 m, picture wanted at 3 m: 1.5 m behind the panel.
        assertEquals(SpaceLayout.PANEL_FRONT - 1.5f, SpaceLayout.panelDepth(1.5f, 3f), 1e-4f)
    }
}
