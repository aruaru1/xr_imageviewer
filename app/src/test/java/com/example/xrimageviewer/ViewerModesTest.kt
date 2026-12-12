package com.example.xrimageviewer

import com.example.stereoviewer.MediaPresentation
import com.example.stereoviewer.Projection
import com.example.stereoviewer.StereoLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerModesTest {
    private val vr180 = MediaPresentation(StereoLayout.SBS_FULL, Projection.VR180)
    private val plain = MediaPresentation(StereoLayout.MONO, Projection.FLAT)

    @Test
    fun savedPairOpensAsFlatSbsWithoutTouchingAutomaticMode() {
        assertEquals(SAVED_PAIR_PRESENTATION, resolvePresentation(0, 0, plain, SAVED_PAIR_PRESENTATION))
        // The next item has no override, so automatic detection applies again.
        assertEquals(vr180, resolvePresentation(0, 0, vr180))
        assertEquals(plain, resolvePresentation(0, 0, plain))
    }

    @Test
    fun savedPairOverridesManualModeOnlyForThatItem() {
        val manual2d = StereoLayout.MONO.ordinal + 1
        val manualVr360 = Projection.VR360.ordinal + 1
        assertEquals(SAVED_PAIR_PRESENTATION, resolvePresentation(manual2d, manualVr360, vr180, SAVED_PAIR_PRESENTATION))
        assertEquals(MediaPresentation(StereoLayout.MONO, Projection.VR360), resolvePresentation(manual2d, manualVr360, vr180))
    }

    @Test
    fun manualAndAutomaticChoicesMixPerAxis() {
        val sbsHalf = StereoLayout.SBS_HALF.ordinal + 1
        assertEquals(MediaPresentation(StereoLayout.SBS_HALF, Projection.VR180), resolvePresentation(sbsHalf, 0, vr180))
    }

    @Test
    fun editorPausesAndResumesVideoThatWasPlaying() {
        val holds = PlaybackHolds()
        holds.enterEditor(videoPlaying = true)
        assertFalse(holds.canPlay)
        assertTrue(holds.leaveEditor())
        assertTrue(holds.canPlay)
    }

    @Test
    fun filePickerDuringEditorKeepsVideoPausedUntilEditorCloses() {
        val holds = PlaybackHolds()
        holds.enterEditor(videoPlaying = true)
        // The system picker stops the activity; the video is already paused by the editor.
        holds.stop(videoPlaying = false)
        assertFalse(holds.start())
        assertTrue(holds.leaveEditor())
    }

    @Test
    fun editorClosedWhileStoppedResumesOnStart() {
        val holds = PlaybackHolds()
        holds.enterEditor(videoPlaying = true)
        holds.stop(videoPlaying = false)
        assertFalse(holds.leaveEditor())
        assertTrue(holds.start())
        assertFalse(holds.start())
    }

    @Test
    fun pausedVideoStaysPaused() {
        val holds = PlaybackHolds()
        holds.enterEditor(videoPlaying = false)
        assertFalse(holds.leaveEditor())
        holds.stop(videoPlaying = false)
        assertFalse(holds.start())
    }

    @Test
    fun replacedVideoIsNotResumed() {
        val holds = PlaybackHolds()
        holds.enterEditor(videoPlaying = true)
        holds.forgetVideo()
        assertFalse(holds.leaveEditor())
    }

    @Test
    fun arrowKeysMoveSmallStepsAndReturnToNeutral() {
        for (spec in listOf(PairSliders.roll, PairSliders.scale)) {
            assertEquals(1, spec.keyStep)
            val range = spec.max - spec.min
            for (presses in 1..range) {
                val right = spec.press(spec.neutral, presses)
                assertEquals(spec.neutral, spec.press(right, -(right - spec.neutral)))
                val left = spec.press(spec.neutral, -presses)
                assertEquals(spec.neutral, spec.press(left, spec.neutral - left))
            }
            assertEquals(spec.max - spec.neutral, spec.neutral - spec.min)
        }
        // One press is 0.1° of roll and 0.1% of scale.
        assertEquals(1, PairSliders.roll.press(0, 1))
        assertEquals(1001, PairSliders.scale.press(1000, 1))
    }

    @Test
    fun pairPreviewIsFlatSbsEvenAfterAPanorama() {
        assertEquals(MediaPresentation(StereoLayout.SBS_FULL, Projection.FLAT),
            shownPresentation(true, StereoLayout.MONO, Projection.VR360))
        assertEquals(MediaPresentation(StereoLayout.TB_FULL, Projection.VR180),
            shownPresentation(false, StereoLayout.TB_FULL, Projection.VR180))
    }
}
