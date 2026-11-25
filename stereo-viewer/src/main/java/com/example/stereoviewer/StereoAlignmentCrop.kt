package com.example.stereoviewer

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

internal data class StereoCrop(val x: Int, val y: Int, val width: Int, val height: Int)

internal fun alignmentCrop(
    leftWidth: Int, leftHeight: Int, rightWidth: Int, rightHeight: Int, adjustment: StereoAdjustment,
): StereoCrop? {
    val cx = rightWidth / 2.0
    val cy = rightHeight / 2.0
    val angle = Math.toRadians(adjustment.rollDegrees.toDouble())
    val cosine = abs(cos(angle))
    val sine = abs(sin(angle))
    // A centered, same-aspect rectangle whose four corners are inside the rotated frame.
    val fraction = minOf(cx / (cosine * cx + sine * cy), cy / (sine * cx + cosine * cy)) * adjustment.scale
    val halfWidth = cx * fraction
    val halfHeight = cy * fraction
    val x = maxOf(0, ceil(cx + adjustment.dx - halfWidth).toInt())
    val y = maxOf(0, ceil(cy + adjustment.dy - halfHeight).toInt())
    val width = minOf(leftWidth, floor(cx + adjustment.dx + halfWidth).toInt()) - x
    val height = minOf(leftHeight, floor(cy + adjustment.dy + halfHeight).toInt()) - y
    return if (width > 0 && height > 0) StereoCrop(x, y, width, height) else null
}
