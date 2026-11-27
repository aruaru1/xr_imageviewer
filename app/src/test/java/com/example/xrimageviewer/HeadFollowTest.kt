package com.example.xrimageviewer

import com.example.stereoviewer.Projection
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadFollowTest {
    private val eps = 1e-4f

    @Test
    fun onlyFlatContentInFullSpaceFollows() {
        assertTrue(followActive(FollowMode.INSTANT, inSpace = true, Projection.FLAT))
        assertFalse(followActive(FollowMode.INSTANT, inSpace = false, Projection.FLAT))
        assertFalse(followActive(FollowMode.SMOOTH, inSpace = true, Projection.VR180))
        assertFalse(followActive(FollowMode.FAST, inSpace = true, Projection.VR360))
        assertFalse(followActive(FollowMode.FIXED, inSpace = true, Projection.FLAT))
    }

    @Test
    fun storedModeDefaultsToFixed() {
        assertEquals(FollowMode.FIXED, FollowMode.parse(null))
        assertEquals(FollowMode.FIXED, FollowMode.parse("nope"))
        assertEquals(FollowMode.INSTANT, FollowMode.parse("INSTANT"))
        assertEquals(listOf("고정", "즉시", "빠르게", "부드럽게"), FollowMode.entries.map { it.title })
    }

    @Test
    fun targetSitsAheadAndFacesBack() {
        val ahead = followTarget(0f, 1.6f, 0f, 0f, 0f, -1f, distance = 1.4f)
        assertEquals(0f, ahead.x, eps)
        assertEquals(1.6f, ahead.y, eps)
        assertEquals(-1.4f, ahead.z, eps)
        assertEquals(0f, ahead.yaw, eps)
        assertEquals(0f, ahead.pitch, eps)

        val right = followTarget(0f, 0f, 0f, 1f, 0f, 0f, distance = 2f)
        assertEquals(2f, right.x, eps)
        assertEquals((-PI / 2).toFloat(), right.yaw, eps)
        val (fx, fy, fz) = forwardOf(right.yaw, right.pitch)
        assertEquals(1f, fx, eps); assertEquals(0f, fy, eps); assertEquals(0f, fz, eps)

        val up = followTarget(0f, 0f, 0f, 0f, 1f, -1f, distance = 1f)
        assertEquals((PI / 4).toFloat(), up.pitch, eps)
    }

    @Test
    fun instantJumpsAndSmoothingConverges() {
        assertEquals(1f, smoothingFactor(0.011f, 0f), eps)
        val fast = smoothingFactor(1f / 90, 0.08f)
        val smooth = smoothingFactor(1f / 90, 0.25f)
        assertTrue(fast > smooth && smooth > 0f && fast < 1f)
        // After one time constant ~63% of the gap is closed, independent of frame rate.
        var a = 0f
        repeat(90) { a += (1f - a) * smoothingFactor(1f / 360, 0.25f) }
        assertEquals(0.632f, a, 0.01f)
        var b = 0f
        repeat(45) { b += (1f - b) * smoothingFactor(1f / 180, 0.25f) }
        assertEquals(a, b, 0.002f)
    }

    @Test
    fun anglesTakeTheShortWayRound() {
        val from = FollowPose(0f, 0f, 0f, (PI - 0.1).toFloat(), 0f)
        val to = FollowPose(0f, 0f, 0f, (-PI + 0.1).toFloat(), 0f)
        val half = approach(from, to, 0.5f)
        assertEquals(PI.toFloat(), half.yaw, 1e-3f)
        assertEquals(to, approach(null, to, 0.2f))
        assertEquals(to, approach(from, to, 1f))
    }
}
