package com.example.xrimageviewer

import com.example.xrimageviewer.ZoomGesture.Action
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZoomPanTest {
    @Test
    fun cropFollowsZoomAndStaysInside() {
        assertArrayEquals(intArrayOf(0, 0, 1000, 500), ZoomState().crop(1000, 500))
        assertArrayEquals(intArrayOf(250, 125, 750, 375), ZoomState(2f).crop(1000, 500))
        // A centre near the edge is pulled back so the crop never leaves the picture.
        assertArrayEquals(intArrayOf(500, 0, 1000, 250), ZoomState(2f, 0.99f, 0.01f).crop(1000, 500))
    }

    @Test
    fun zoomIsLimited() {
        assertEquals(1f, ZoomState(0.3f).clamped().zoom, 1e-4f)
        assertEquals(ZoomState.MAX_ZOOM, ZoomState(30f).clamped().zoom, 1e-4f)
    }

    @Test
    fun dragMovesContentWithTheHand() {
        // Dragging right by a quarter of the shown picture at 2× moves the view centre left by 1/8.
        val moved = ZoomState(2f).panned(0.25f, 0f)
        assertEquals(0.375f, moved.cx, 1e-4f)
        // Dragging up moves the view down the image (content goes up with the hand).
        assertEquals(0.625f, ZoomState(2f).panned(0f, 0.25f).cy, 1e-4f)
    }

    @Test
    fun sliderMapsToZoom() {
        assertEquals(1f, ZoomState.progressToZoom(0), 1e-4f)
        assertEquals(ZoomState.MAX_ZOOM, ZoomState.progressToZoom(ZoomState.ZOOM_STEPS), 1e-4f)
        assertEquals(ZoomState.ZOOM_STEPS / 2, ZoomState.zoomToProgress(ZoomState.progressToZoom(ZoomState.ZOOM_STEPS / 2)))
        assertEquals("2.5×", ZoomState.label(2.5f))
    }

    private val forward = floatArrayOf(0f, 0f, -1f)

    @Test
    fun twoHandsSpreadingZoomIn() {
        var time = 0L
        val gesture = ZoomGesture { time }
        val start = ZoomState()
        gesture.onEvent(start, 1, Action.DOWN, floatArrayOf(-0.1f, 0f, 0f), forward, 1.5f, 0.9f, 0.5f)
        gesture.onEvent(start, 2, Action.DOWN, floatArrayOf(0.1f, 0f, 0f), forward, 1.5f, 0.9f, 0.5f)
        time = 100
        val zoomed = gesture.onEvent(start, 2, Action.MOVE, floatArrayOf(0.3f, 0f, 0f), forward, 1.5f, 0.9f, 0.5f)
        assertEquals(2f, zoomed!!.zoom, 1e-3f)
    }

    @Test
    fun oneHandPansOnlyWhenZoomed() {
        val gesture = ZoomGesture { 0L }
        assertNull(gesture.onEvent(ZoomState(), 1, Action.DOWN, floatArrayOf(0f, 0f, 0f), forward, 1.5f, 0.9f, 0.5f))
        assertNull(gesture.onEvent(ZoomState(), 1, Action.MOVE, floatArrayOf(0f, 0f, 0f), floatArrayOf(0.06f, 0f, -1f), 1.5f, 0.9f, 0.5f))
        val panned = gesture.onEvent(ZoomState(2f), 1, Action.MOVE, floatArrayOf(0f, 0f, 0f), floatArrayOf(0.12f, 0f, -1f), 1.5f, 0.9f, 0.5f)
        // 0.06 rad at 1.5 m over a 0.9 m wide picture = 0.1 of its width, so the centre moves 0.05 left at 2×.
        assertEquals(0.45f, panned!!.cx, 1e-3f)
    }

    @Test
    fun doublePressResets() {
        var time = 0L
        val gesture = ZoomGesture { time }
        val zoomed = ZoomState(3f, 0.4f, 0.6f)
        gesture.onEvent(zoomed, 1, Action.DOWN, floatArrayOf(0f, 0f, 0f), forward, 1.5f, 0.9f, 0.5f)
        time = 100
        assertNull(gesture.onEvent(zoomed, 1, Action.UP, floatArrayOf(0f, 0f, 0f), forward, 1.5f, 0.9f, 0.5f))
        time = 250
        gesture.onEvent(zoomed, 1, Action.DOWN, floatArrayOf(0f, 0f, 0f), forward, 1.5f, 0.9f, 0.5f)
        time = 330
        assertEquals(ZoomState(), gesture.onEvent(zoomed, 1, Action.UP, floatArrayOf(0f, 0f, 0f), forward, 1.5f, 0.9f, 0.5f))
    }

    @Test
    fun quickPinchesAreNotTaps() {
        var time = 0L
        val gesture = ZoomGesture { time }
        val state = ZoomState(2f)
        fun send(pointer: Int, action: Action, x: Float) =
            gesture.onEvent(state, pointer, action, floatArrayOf(x, 0f, 0f), forward, 1.5f, 0.9f, 0.5f)
        repeat(2) {
            send(1, Action.DOWN, -0.1f)
            send(2, Action.DOWN, 0.1f)
            time += 50
            assertNull(send(1, Action.UP, -0.1f))
            assertNull(send(2, Action.UP, 0.1f))
            time += 50
        }
        // One real tap right after a pinch is still only the first of a double press.
        send(1, Action.DOWN, 0f)
        time += 50
        assertNull(send(1, Action.UP, 0f))
    }
}
