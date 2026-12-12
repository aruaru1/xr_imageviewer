package com.example.xrimageviewer

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Zoom inside a flat picture in Full Space. [cx], [cy] are the centre of the visible part as fractions of
 * one eye's image (0..1, y down). For stereo pictures both eyes use the same crop, so depth is kept.
 */
internal data class ZoomState(val zoom: Float = 1f, val cx: Float = 0.5f, val cy: Float = 0.5f) {
    val zoomed get() = zoom > 1.001f

    /** Keeps the zoom in range and the visible part inside the picture. */
    fun clamped(): ZoomState {
        val z = zoom.coerceIn(1f, MAX_ZOOM)
        val half = 0.5f / z
        return ZoomState(z, cx.coerceIn(half, 1f - half), cy.coerceIn(half, 1f - half))
    }

    /** Spreading or closing two hands by [ratio] (new distance / start distance) from [start]. */
    fun pinchedFrom(start: ZoomState, ratio: Float): ZoomState =
        start.copy(zoom = start.zoom * ratio.coerceIn(0.05f, 20f)).clamped()

    /**
     * The content follows a drag of [dx], [dy] given as fractions of the picture's shown width and height
     * (right and up positive), so the view centre moves the other way.
     */
    fun panned(dx: Float, dy: Float): ZoomState = copy(cx = cx - dx / zoom, cy = cy + dy / zoom).clamped()

    /** Crop of one eye image of [width] × [height] pixels: left, top, right, bottom. */
    fun crop(width: Int, height: Int): IntArray {
        val state = clamped()
        val w = (width / state.zoom).roundToInt().coerceIn(1, width)
        val h = (height / state.zoom).roundToInt().coerceIn(1, height)
        val left = (state.cx * width - w / 2f).roundToInt().coerceIn(0, width - w)
        val top = (state.cy * height - h / 2f).roundToInt().coerceIn(0, height - h)
        return intArrayOf(left, top, left + w, top + h)
    }

    companion object {
        const val MAX_ZOOM = 8f
        const val ZOOM_STEPS = 140

        fun zoomToProgress(zoom: Float) = ((zoom.coerceIn(1f, MAX_ZOOM) - 1f) / (MAX_ZOOM - 1f) * ZOOM_STEPS).roundToInt()
        fun progressToZoom(progress: Int) = 1f + progress.coerceIn(0, ZOOM_STEPS) * (MAX_ZOOM - 1f) / ZOOM_STEPS
        fun label(zoom: Float) = "%.1f".format(java.util.Locale.ROOT, zoom) + "×"
    }
}

/**
 * Turns pointer events on the picture into zoom and pan: two pointers (hands or controllers) pressed together
 * zoom by the change in distance between them; one pointer dragging pans; a quick double press resets.
 * Positions are plain `[x, y, z]` arrays in one space so the logic stays testable.
 */
internal class ZoomGesture(private val now: () -> Long = System::currentTimeMillis) {
    private class Touch(var origin: FloatArray, var direction: FloatArray, val downAt: Long, var moved: Float = 0f) {
        /** Took part in a two-hand zoom, so letting go is not a tap. */
        var pinched = false
    }

    private val touches = mutableMapOf<Int, Touch>()
    private var pinchStart: ZoomState? = null
    private var pinchDistance = 0f
    private var lastTap = 0L

    /** Returns the new state, or null when nothing changed. */
    fun onEvent(
        state: ZoomState,
        pointer: Int,
        action: Action,
        origin: FloatArray,
        direction: FloatArray,
        viewDistance: Float,
        pictureWidth: Float,
        pictureHeight: Float,
    ): ZoomState? = when (action) {
        Action.DOWN -> {
            touches[pointer] = Touch(origin, direction, now())
            if (touches.size == 2) startPinch(state)
            null
        }
        Action.MOVE -> {
            val touch = touches[pointer]
            if (touch == null) null else if (touches.size >= 2) {
                touch.origin = origin
                touch.direction = direction
                val start = pinchStart
                if (start == null || pinchDistance <= 1e-4f) null
                else state.pinchedFrom(start, distanceBetweenTouches() / pinchDistance)
            } else {
                val dx = (direction[0] - touch.direction[0]) * viewDistance / pictureWidth.coerceAtLeast(0.01f)
                val dy = (direction[1] - touch.direction[1]) * viewDistance / pictureHeight.coerceAtLeast(0.01f)
                touch.origin = origin
                touch.direction = direction
                touch.moved += kotlin.math.abs(dx) + kotlin.math.abs(dy)
                if (state.zoomed) state.panned(dx, dy) else null
            }
        }
        Action.UP, Action.CANCEL -> {
            val touch = touches.remove(pointer)
            pinchStart = null
            if (touches.size == 2) startPinch(state)
            if (action == Action.UP && touch != null && !touch.pinched && touches.isEmpty()) tapped(touch, state) else null
        }
    }

    private fun startPinch(state: ZoomState) {
        pinchStart = state
        touches.values.forEach { it.pinched = true }
        pinchDistance = distanceBetweenTouches()
        lastTap = 0L
    }

    private fun distanceBetweenTouches(): Float {
        val (a, b) = touches.values.take(2).let { it[0].origin to it[1].origin }
        val dx = a[0] - b[0]
        val dy = a[1] - b[1]
        val dz = a[2] - b[2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** A short press without movement; two within [DOUBLE_TAP_MS] reset the zoom. */
    private fun tapped(touch: Touch, state: ZoomState): ZoomState? {
        val time = now()
        if (time - touch.downAt > TAP_MS || touch.moved > TAP_SLOP) {
            lastTap = 0L
            return null
        }
        val double = lastTap != 0L && time - lastTap <= DOUBLE_TAP_MS
        lastTap = if (double) 0L else time
        return if (double && state != ZoomState()) ZoomState() else null
    }

    fun reset() {
        touches.clear()
        pinchStart = null
        lastTap = 0L
    }

    enum class Action { DOWN, MOVE, UP, CANCEL }

    private companion object {
        const val TAP_MS = 350L
        const val DOUBLE_TAP_MS = 450L
        const val TAP_SLOP = 0.03f
    }
}
