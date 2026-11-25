package com.example.stereoviewer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StereoAlignmentTest {
    private val width = 400
    private val height = 280

    @Test fun estimatesVerticalCorrectionWithoutFlatteningDepth() = runBlocking {
        val left = texture(641)
        val right = transform(left, shift = 11, vertical = -8, roll = 2.0, scale = 1.018, layered = true)
        val result = requireNotNull(StereoAligner.estimate(left, width, height, right, width, height))
        assertTrue(result.matches >= 20)
        assertEquals(-8.0, result.adjustment.dy.toDouble(), 1.0)
        assertEquals(2.0, result.adjustment.rollDegrees.toDouble(), 0.22)
        assertEquals(1.018, result.adjustment.scale.toDouble(), 0.004)
        assertEquals(31.0, result.adjustment.dx.toDouble(), 2.0)
        assertEquals(20.0 / width, result.disparityFraction.toDouble(), 0.013)
        assertEquals(result, StereoAligner.estimate(left, width, height, right, width, height))
    }

    @Test fun preservesTheTranslationOnlyPathAndConvertsToSourcePixels() = runBlocking {
        val left = texture(7)
        val right = transform(left, shift = -20, vertical = 5, roll = 0.0, scale = 1.0)
        val result = requireNotNull(StereoAligner.estimate(left, width, height, right, width, height, 2f))
        assertEquals(-40, result.adjustment.dx)
        assertEquals(10, result.adjustment.dy)
        assertEquals(0f, result.adjustment.rollDegrees)
        assertEquals(1f, result.adjustment.scale)
        assertTrue(result.disparityFraction < 0.005)
    }

    @Test fun rejectsFlatUnrelatedAndRepeatingFrames() = runBlocking {
        val flat = IntArray(width * height) { 100 }
        val repeated = IntArray(width * height) { i -> if ((i % width / 8 + i / width / 8) % 2 == 0) 20 else 220 }
        val first = texture(46)
        assertNull(StereoAligner.estimate(first, width, height, flat, width, height))
        assertNull(StereoAligner.estimate(first, width, height, texture(51), width, height))
        assertNull(StereoAligner.estimate(repeated, width, height, repeated, width, height))
    }

    @Test fun rejectsDifferentSamplingSizesAndExcessiveRoll() = runBlocking {
        val left = texture(1607)
        val warped = transform(left, shift = 10, vertical = 5, roll = 9.0, scale = 1.0)
        assertNull(StereoAligner.estimate(left, width, height, warped, width, height))
        assertNull(StereoAligner.estimate(left, width, height, warped, width - 1, height))
        assertNotNull(StereoAligner.estimate(left, width, height, left, width, height))
    }

    private fun texture(seed: Int): IntArray {
        val random = Random(seed)
        val result = IntArray(width * height) { 72 }
        repeat(440) {
            val x = random.nextInt(width - 18)
            val y = random.nextInt(height - 18)
            val w = random.nextInt(3, 17)
            val h = random.nextInt(3, 17)
            val color = random.nextInt(18, 246)
            for (v in y until y + h) for (u in x until x + w) result[v * width + u] = color
        }
        return result
    }

    private fun transform(
        source: IntArray, shift: Int, vertical: Int, roll: Double, scale: Double, layered: Boolean = false,
    ): IntArray {
        val angle = roll * PI / 180
        val a = scale * cos(angle)
        val b = scale * sin(angle)
        return IntArray(source.size) { index ->
            val x = index % width - width / 2.0
            val y = index / width - height / 2.0
            val layerShift = if (layered && x in -80.0..65.0 && y in -68.0..67.0) 20 else 0
            val u = width / 2.0 + a * x - b * y + shift + layerShift
            val v = height / 2.0 + b * x + a * y + vertical
            val ix = floor(u).toInt()
            val iy = floor(v).toInt()
            if (ix !in 0 until width - 1 || iy !in 0 until height - 1) 72
            else {
                val fx = u - ix
                val fy = v - iy
                val i = iy * width + ix
                val top = source[i] * (1 - fx) + source[i + 1] * fx
                val bottom = source[i + width] * (1 - fx) + source[i + width + 1] * fx
                ((top * (1 - fy) + bottom * fy) * 0.81 + 24).toInt()
            }
        }
    }
}
