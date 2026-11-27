package com.example.xrimageviewer

/**
 * App-wide theme: Light, Dark or Glass for every screen. SYSTEM is never offered; it stands for "no
 * choice yet" (first run, or a value saved by older versions) and follows the system's dark setting.
 */
internal enum class AppTheme(val title: String) {
    SYSTEM("시스템"), LIGHT("라이트"), DARK("다크"), GLASS("글래스");

    companion object {
        const val KEY = "pair_theme"

        /** The three themes people can pick, in picker order. */
        val choices = listOf(LIGHT, DARK, GLASS)

        fun parse(stored: String?): AppTheme = entries.firstOrNull { it.name == stored } ?: SYSTEM

        /** The theme to draw with: the saved pick, or light/dark from the system when there is none. */
        fun resolve(stored: String?, systemNight: Boolean): AppTheme = when (val saved = parse(stored)) {
            SYSTEM -> if (systemNight) DARK else LIGHT
            else -> saved
        }
    }
}

/** How a glass surface can be drawn on this device and in this place. */
internal enum class GlassMode {
    /** Blurred backdrop bent by a lens at the rounded edge, with a rim highlight (API 33+ AGSL). */
    REFRACTION,
    /** Blurred backdrop without refraction (older Android). */
    BLUR,
    /** Nothing to sample behind the surface (Full Space, empty window): tinted translucency only. */
    TINT,
}

internal fun glassMode(sdk: Int, hasBackdrop: Boolean): GlassMode = when {
    !hasBackdrop -> GlassMode.TINT
    sdk >= 33 -> GlassMode.REFRACTION
    else -> GlassMode.BLUR
}

/**
 * Separable box blur on ARGB pixels, repeated [passes] times (three passes approximate a Gaussian).
 * Runs on small downscaled snapshots only, so a plain loop is fast enough.
 */
internal fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3): IntArray {
    require(pixels.size == width * height) { "pixel count does not match size" }
    if (radius <= 0 || width == 0 || height == 0) return pixels.copyOf()
    var source = pixels.copyOf()
    var target = IntArray(source.size)
    repeat(passes) {
        blurLine(source, target, width, height, radius, horizontal = true)
        blurLine(target, source, width, height, radius, horizontal = false)
    }
    return source
}

private fun blurLine(source: IntArray, target: IntArray, width: Int, height: Int, radius: Int, horizontal: Boolean) {
    val lines = if (horizontal) height else width
    val length = if (horizontal) width else height
    val window = radius * 2 + 1
    for (line in 0 until lines) {
        fun at(i: Int): Int {
            val clamped = i.coerceIn(0, length - 1)
            return if (horizontal) line * width + clamped else clamped * width + line
        }
        var a = 0; var r = 0; var g = 0; var b = 0
        for (i in -radius..radius) {
            val p = source[at(i)]
            a += p ushr 24; r += p shr 16 and 0xFF; g += p shr 8 and 0xFF; b += p and 0xFF
        }
        for (i in 0 until length) {
            target[at(i)] = (a / window shl 24) or (r / window shl 16) or (g / window shl 8) or (b / window)
            val out = source[at(i - radius)]
            val inn = source[at(i + radius + 1)]
            a += (inn ushr 24) - (out ushr 24)
            r += (inn shr 16 and 0xFF) - (out shr 16 and 0xFF)
            g += (inn shr 8 and 0xFF) - (out shr 8 and 0xFF)
            b += (inn and 0xFF) - (out and 0xFF)
        }
    }
}
