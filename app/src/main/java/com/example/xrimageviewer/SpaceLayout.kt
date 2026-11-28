package com.example.xrimageviewer

import kotlin.math.roundToInt

/**
 * Size and distance of flat content in Full Space. Scale multiplies the default picture size (at most
 * 0.90 × 0.50 m); distance is metres from the viewer. Large values may overflow the field of view on
 * purpose: the user can fix the picture in place and turn their head to look around it.
 */
internal object SpaceLayout {
    const val MIN_SCALE = 0.5f
    const val MAX_SCALE = 3.5f
    const val SCALE_STEP = 0.05f
    const val DEFAULT_SCALE = 1f

    const val MIN_DISTANCE = 0.5f
    const val MAX_DISTANCE = 5f
    const val DISTANCE_STEP = 0.05f

    /** Follow mode places content this far in front of the head unless the user picks a distance. */
    const val FOLLOW_DISTANCE = 1.4f

    /** Gap between the dock's top edge and the picture's bottom edge in fixed mode, in metres. */
    const val DOCK_GAP = 0.04f

    /** Content sits just in front of the panel plane so it never z-fights with the dock. */
    const val PANEL_FRONT = 0.03f

    const val SCALE_KEY = "space_scale"
    const val DISTANCE_KEY = "space_distance"

    val scaleSteps = ((MAX_SCALE - MIN_SCALE) / SCALE_STEP).roundToInt()
    val distanceSteps = ((MAX_DISTANCE - MIN_DISTANCE) / DISTANCE_STEP).roundToInt()

    fun clampScale(value: Float) = value.coerceIn(MIN_SCALE, MAX_SCALE)
    fun clampDistance(value: Float) = value.coerceIn(MIN_DISTANCE, MAX_DISTANCE)

    fun scaleToProgress(scale: Float) = ((clampScale(scale) - MIN_SCALE) / SCALE_STEP).roundToInt()
    fun progressToScale(progress: Int) = clampScale(MIN_SCALE + progress * SCALE_STEP)
    fun distanceToProgress(distance: Float) = ((clampDistance(distance) - MIN_DISTANCE) / DISTANCE_STEP).roundToInt()
    fun progressToDistance(progress: Int) = clampDistance(MIN_DISTANCE + progress * DISTANCE_STEP)

    fun scaleLabel(scale: Float) = "%.2f".format(java.util.Locale.ROOT, scale).trimEnd('0').trimEnd('.') + "×"
    fun distanceLabel(distance: Float) = "%.2f".format(java.util.Locale.ROOT, distance).trimEnd('0').trimEnd('.') + " m"

    /**
     * Bottom edge of the picture in the main panel's local frame (origin at the panel centre, y up), so the
     * picture rests [DOCK_GAP] above the dock instead of floating far above it. [dockTopPx] is measured from
     * the panel's top edge; the dock sits at the bottom of the panel.
     */
    fun pictureBottomY(panelHeightM: Float, panelHeightPx: Int, dockTopPx: Int): Float {
        if (panelHeightPx <= 0 || panelHeightM <= 0f) return DOCK_GAP
        val dockTopFromCentre = panelHeightM / 2 - dockTopPx.coerceIn(0, panelHeightPx) * panelHeightM / panelHeightPx
        return dockTopFromCentre + DOCK_GAP
    }

    /**
     * Offset toward the viewer (panel local +z) that puts content [distance] metres from the viewer when the
     * panel itself is [panelDistance] metres away. Null distance keeps the picture at the panel plane.
     */
    fun panelDepth(panelDistance: Float?, distance: Float?): Float =
        if (panelDistance == null || distance == null) PANEL_FRONT else PANEL_FRONT + panelDistance - distance
}
