package com.example.xrimageviewer

import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The glass/light theme puts dark text on light tinted glass over any photo. Checks WCAG contrast for body and
 * secondary text against the tint composited over the worst cases: a black and a white photo.
 */
class GlassContrastTest {
    private val label = 0xFF15181D.toInt()
    private val secondary = 0xFF333A45.toInt()

    @Test
    fun darkTextStaysReadableOnEveryLightGlassSurface() {
        val styles = mapOf("CONTROL" to GlassStyle.CONTROL, "LABEL" to GlassStyle.LABEL,
            "PANEL" to GlassStyle.PANEL, "SHEET" to GlassStyle.SHEET)
        for ((name, style) in styles) for (backdrop in listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())) {
            val surface = over(style.lightThemeTint, backdrop)
            for ((textName, text) in listOf("label" to label, "secondary" to secondary)) {
                val ratio = contrast(text, surface)
                assertTrue("$name $textName on ${Integer.toHexString(backdrop)}: $ratio", ratio >= 4.5)
            }
        }
    }

    private fun over(top: Int, bottom: Int): Int {
        val a = (top ushr 24 and 0xFF) / 255.0
        fun channel(shift: Int) = ((top shr shift and 0xFF) * a + (bottom shr shift and 0xFF) * (1 - a)).toInt()
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun luminance(color: Int): Double {
        fun linear(c: Int): Double = (c / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * linear(color shr 16 and 0xFF) + 0.7152 * linear(color shr 8 and 0xFF) + 0.0722 * linear(color and 0xFF)
    }

    private fun contrast(a: Int, b: Int): Double {
        val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }
}
