package com.example.stereoviewer

enum class StereoLayout {
    MONO, SBS_FULL, SBS_HALF;

    fun displayAspect(encodedAspect: Float): Float =
        if (this == SBS_FULL) encodedAspect / 2 else encodedAspect
}

internal data class Overlap(
    val leftX: Int,
    val leftY: Int,
    val rightX: Int,
    val rightY: Int,
    val width: Int,
    val height: Int,
)

internal fun overlap(
    leftWidth: Int, leftHeight: Int, rightWidth: Int, rightHeight: Int, dx: Int, dy: Int,
): Overlap? {
    val x = maxOf(0, dx)
    val y = maxOf(0, dy)
    val width = minOf(leftWidth, dx + rightWidth) - x
    val height = minOf(leftHeight, dy + rightHeight) - y
    if (width <= 0 || height <= 0) return null
    return Overlap(x, y, x - dx, y - dy, width, height)
}
