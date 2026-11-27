package com.example.xrimageviewer

import com.example.stereoviewer.Projection
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How flat content in Full Space follows the head. FIXED keeps today's world-locked placement.
 * The others re-place the content in front of the head every tracking update; [timeConstant] (seconds)
 * is how long smoothing takes to cover ~63% of the gap, 0 meaning no smoothing at all.
 */
internal enum class FollowMode(val title: String, val timeConstant: Float?) {
    FIXED("고정", null),
    INSTANT("즉시", 0f),
    FAST("빠르게", 0.08f),
    SMOOTH("부드럽게", 0.25f);

    companion object {
        const val KEY = "follow_mode"
        fun parse(stored: String?): FollowMode = entries.firstOrNull { it.name == stored } ?: FIXED
    }
}

/** Panoramas surround the viewer and stay world-locked; only flat (2D, SBS, top-bottom) content follows. */
internal fun followActive(mode: FollowMode, inSpace: Boolean, projection: Projection): Boolean =
    mode != FollowMode.FIXED && inSpace && projection == Projection.FLAT

/** Where followed content sits: its centre and the yaw/pitch (radians) that face it back at the head. */
internal data class FollowPose(val x: Float, val y: Float, val z: Float, val yaw: Float, val pitch: Float)

/**
 * Places content [distance] metres along the head's forward vector, facing the head. Roll is ignored
 * so tilting the head does not tilt the picture. Forward is the head's -Z axis in the same space.
 */
internal fun followTarget(
    headX: Float, headY: Float, headZ: Float,
    forwardX: Float, forwardY: Float, forwardZ: Float,
    distance: Float,
): FollowPose {
    val length = sqrt(forwardX * forwardX + forwardY * forwardY + forwardZ * forwardZ).coerceAtLeast(1e-6f)
    val fx = forwardX / length
    val fy = forwardY / length
    val fz = forwardZ / length
    val yaw = atan2(-fx, -fz)
    val pitch = asin(fy.coerceIn(-1f, 1f))
    return FollowPose(headX + fx * distance, headY + fy * distance, headZ + fz * distance, yaw, pitch)
}

/** Fraction of the remaining gap to close after [dtSeconds] for a time constant; 1 = jump to target. */
internal fun smoothingFactor(dtSeconds: Float, timeConstant: Float): Float =
    if (timeConstant <= 0f) 1f else (1f - exp(-dtSeconds.coerceAtLeast(0f) / timeConstant)).coerceIn(0f, 1f)

/** Moves [current] toward [target] by [factor]; angles take the short way round. */
internal fun approach(current: FollowPose?, target: FollowPose, factor: Float): FollowPose {
    if (current == null || factor >= 1f) return target
    fun mix(a: Float, b: Float) = a + (b - a) * factor
    fun mixAngle(a: Float, b: Float): Float {
        var delta = (b - a) % (2 * PI).toFloat()
        if (delta > PI) delta -= (2 * PI).toFloat()
        if (delta < -PI) delta += (2 * PI).toFloat()
        return a + delta * factor
    }
    return FollowPose(mix(current.x, target.x), mix(current.y, target.y), mix(current.z, target.z),
        mixAngle(current.yaw, target.yaw), mixAngle(current.pitch, target.pitch))
}

/** Unit vector for a yaw/pitch, for tests and callers that need the facing direction back. */
internal fun forwardOf(yaw: Float, pitch: Float): Triple<Float, Float, Float> =
    Triple(-sin(yaw) * cos(pitch), sin(pitch), -cos(yaw) * cos(pitch))
