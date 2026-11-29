package com.example.xrimageviewer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassMathTest {
    @Test
    fun refractionNeedsApi33AndSomethingBehind() {
        assertEquals(GlassMode.REFRACTION, glassMode(33, hasBackdrop = true))
        assertEquals(GlassMode.REFRACTION, glassMode(35, hasBackdrop = true))
        assertEquals(GlassMode.BLUR, glassMode(32, hasBackdrop = true))
        assertEquals(GlassMode.BLUR, glassMode(29, hasBackdrop = true))
        // Full Space and empty windows have no backdrop on any version.
        assertEquals(GlassMode.TINT, glassMode(35, hasBackdrop = false))
        assertEquals(GlassMode.TINT, glassMode(29, hasBackdrop = false))
    }

    @Test
    fun storedThemeFallsBackToSystem() {
        assertEquals(AppTheme.GLASS, AppTheme.parse("GLASS"))
        assertEquals(AppTheme.DARK, AppTheme.parse("DARK"))
        assertEquals(AppTheme.SYSTEM, AppTheme.parse(null))
        assertEquals(AppTheme.SYSTEM, AppTheme.parse("unknown"))
    }

    @Test
    fun blurKeepsAUniformImage() {
        val pixels = IntArray(12 * 8) { 0xFF336699.toInt() }
        assertArrayEquals(pixels, boxBlur(pixels, 12, 8, radius = 2))
    }

    @Test
    fun blurSpreadsAPointEvenlyAndKeepsTheInput() {
        val width = 9
        val pixels = IntArray(width * width) { 0xFF000000.toInt() }
        pixels[4 * width + 4] = 0xFFFFFFFF.toInt()
        val copy = pixels.copyOf()
        val out = boxBlur(pixels, width, width, radius = 1, passes = 1)
        assertArrayEquals(copy, pixels)
        val center = out[4 * width + 4] and 0xFF
        assertTrue(center in 1 until 255)
        // Symmetric spread: left/right and up/down neighbours match.
        assertEquals(out[4 * width + 3], out[4 * width + 5])
        assertEquals(out[3 * width + 4], out[5 * width + 4])
        assertEquals(0xFF, out[0] ushr 24)
    }

    @Test
    fun zeroRadiusReturnsACopy() {
        val pixels = intArrayOf(1, 2, 3, 4)
        val out = boxBlur(pixels, 2, 2, radius = 0)
        assertArrayEquals(pixels, out)
        assertTrue(out !== pixels)
    }

    @Test
    fun firstRunAndOldSystemValueFollowTheSystem() {
        assertEquals(AppTheme.DARK, AppTheme.resolve(null, systemNight = true))
        assertEquals(AppTheme.LIGHT, AppTheme.resolve(null, systemNight = false))
        assertEquals(AppTheme.DARK, AppTheme.resolve("SYSTEM", systemNight = true))
        assertEquals(AppTheme.LIGHT, AppTheme.resolve("SYSTEM", systemNight = false))
        assertEquals(AppTheme.LIGHT, AppTheme.resolve("garbage", systemNight = false))
    }

    @Test
    fun savedPickWinsOverTheSystem() {
        assertEquals(AppTheme.LIGHT, AppTheme.resolve("LIGHT", systemNight = true))
        assertEquals(AppTheme.DARK, AppTheme.resolve("DARK", systemNight = false))
        assertEquals(AppTheme.GLASS, AppTheme.resolve("GLASS", systemNight = false))
    }

    @Test
    fun pickerOffersExactlyLightDarkGlass() {
        assertEquals(listOf(AppTheme.LIGHT, AppTheme.DARK, AppTheme.GLASS, AppTheme.GLASS_LIGHT), AppTheme.choices)
        assertEquals(listOf("라이트", "다크", "글래스/다크", "글래스/라이트"), AppTheme.choices.map { it.title })
    }
}