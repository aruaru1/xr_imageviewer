package com.example.stereoviewer

enum class StereoLayout {
    MONO, SBS_FULL, SBS_HALF, TB_FULL, TB_HALF;

    val horizontal: Boolean get() = this == SBS_FULL || this == SBS_HALF
    val vertical: Boolean get() = this == TB_FULL || this == TB_HALF

    fun displayAspect(encodedAspect: Float): Float = when (this) {
        SBS_FULL -> encodedAspect / 2
        TB_FULL -> encodedAspect * 2
        else -> encodedAspect
    }
}

enum class Projection { FLAT, VR180, VR360 }

data class MediaPresentation(
    val layout: StereoLayout = StereoLayout.MONO,
    val projection: Projection = Projection.FLAT,
) {
    fun displayAspect(encodedAspect: Float): Float = when (projection) {
        Projection.FLAT -> layout.displayAspect(encodedAspect)
        Projection.VR180 -> 1f
        Projection.VR360 -> 2f
    }

    companion object {
        /** Only explicit filename tokens are used. Aspect ratio by itself is ambiguous. */
        fun fromFilename(name: String): MediaPresentation {
            val clean = name.substringBefore('?').substringBeforeLast('.').lowercase()
            val tokens = clean.split(Regex("[^a-z0-9]+")).toSet()
            val projection = when {
                tokens.any { it in setOf("vr180", "180") } -> Projection.VR180
                tokens.any { it in setOf("vr360", "360") } -> Projection.VR360
                else -> Projection.FLAT
            }
            val layout = when {
                "hsbs" in tokens || "sbs" in tokens && "half" in tokens -> StereoLayout.SBS_HALF
                "sbs" in tokens || "fsbs" in tokens || name.endsWith(".jps", ignoreCase = true) -> StereoLayout.SBS_FULL
                "htb" in tokens || tokens.any { it == "tb" || it == "ou" } && "half" in tokens -> StereoLayout.TB_HALF
                tokens.any { it in setOf("tb", "ftb", "ou", "topbottom", "overunder") } -> StereoLayout.TB_FULL
                else -> StereoLayout.MONO
            }
            return MediaPresentation(layout, projection)
        }
    }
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
