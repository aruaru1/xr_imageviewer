package com.example.stereoviewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.annotation.RequiresApi
import java.io.IOException
import kotlin.math.roundToInt

object StereoImages {
    private const val MAX_EDGE = 3072

    /** ImageDecoder applies the embedded orientation before returning a software bitmap. */
    @RequiresApi(28)
    fun decode(source: ImageDecoder.Source, maxEdge: Int = MAX_EDGE): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val size = info.size
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(size.width, size.height))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        if (scale < 1f) {
            decoder.setTargetSize(
                (size.width * scale).roundToInt().coerceAtLeast(1),
                (size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }

    /** Runs on a worker dispatcher. Both eyes use one analysis scale and one decoded-pixel coordinate system. */
    suspend fun autoAlign(left: Bitmap, right: Bitmap): StereoAlignment? {
        val sampleScale = minOf(1f, 512f / maxOf(left.width, left.height, right.width, right.height))
        val leftWidth = (left.width * sampleScale).roundToInt().coerceAtLeast(1)
        val leftHeight = (left.height * sampleScale).roundToInt().coerceAtLeast(1)
        val rightWidth = (right.width * sampleScale).roundToInt().coerceAtLeast(1)
        val rightHeight = (right.height * sampleScale).roundToInt().coerceAtLeast(1)
        val alignment = StereoAligner.estimate(
            grayscale(left, leftWidth, leftHeight), leftWidth, leftHeight,
            grayscale(right, rightWidth, rightHeight), rightWidth, rightHeight,
            pixelsPerSample = 1f / sampleScale,
        ) ?: return null
        val crop = alignmentCrop(left.width, left.height, right.width, right.height, alignment.adjustment)
            ?: return null
        val available = minOf(left.width.toLong() * left.height, right.width.toLong() * right.height)
        return alignment.takeIf { crop.width.toLong() * crop.height >= available * 0.6 }
    }

    private fun grayscale(bitmap: Bitmap, width: Int, height: Int): IntArray {
        val sampled = Bitmap.createScaledBitmap(bitmap, width, height, true)
        return try {
            IntArray(width * height).also { pixels ->
                sampled.getPixels(pixels, 0, width, 0, 0, width, height)
                for (i in pixels.indices) {
                    val pixel = pixels[i]
                    pixels[i] = (77 * Color.red(pixel) + 150 * Color.green(pixel) + 29 * Color.blue(pixel)) shr 8
                }
            }
        } finally {
            if (sampled !== bitmap) sampled.recycle()
        }
    }

    @Throws(IOException::class)
    fun combineAligned(
        left: Bitmap,
        right: Bitmap,
        adjustment: StereoAdjustment,
        swap: Boolean = false,
        maxEdge: Int = Int.MAX_VALUE,
    ): Bitmap {
        if (adjustment.rollDegrees == 0f && adjustment.scale == 1f) {
            return combine(left, right, adjustment.dx, adjustment.dy, swap, maxEdge)
        }
        val crop = alignmentCrop(left.width, left.height, right.width, right.height, adjustment)
            ?: throw IOException("No overlap")
        val outputScale = minOf(1f, maxEdge.toFloat() / maxOf(crop.width * 2, crop.height))
        val eyeWidth = (crop.width * outputScale).roundToInt().coerceAtLeast(1)
        val eyeHeight = (crop.height * outputScale).roundToInt().coerceAtLeast(1)
        val result = Bitmap.createBitmap(eyeWidth * 2, eyeHeight, Bitmap.Config.ARGB_8888)
        val leftEyeX = if (swap) eyeWidth else 0
        val rightEyeX = if (swap) 0 else eyeWidth
        val canvas = Canvas(result)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(left, Rect(crop.x, crop.y, crop.x + crop.width, crop.y + crop.height),
            Rect(leftEyeX, 0, leftEyeX + eyeWidth, eyeHeight), paint)

        val scaleX = eyeWidth.toFloat() / crop.width
        val scaleY = eyeHeight.toFloat() / crop.height
        val pivotX = right.width / 2f
        val pivotY = right.height / 2f
        val matrix = Matrix().apply {
            setScale(adjustment.scale, adjustment.scale, pivotX, pivotY)
            postRotate(adjustment.rollDegrees, pivotX, pivotY)
            postTranslate(adjustment.dx.toFloat(), adjustment.dy.toFloat())
            postScale(scaleX, scaleY)
            postTranslate(rightEyeX - crop.x * scaleX, -crop.y * scaleY)
        }
        canvas.clipRect(rightEyeX, 0, rightEyeX + eyeWidth, eyeHeight)
        canvas.drawBitmap(right, matrix, paint)
        return result
    }

    /** Moves the second photograph by dx/dy in decoded pixels and intersects the two frames. */
    @Throws(IOException::class)
    fun combine(
        left: Bitmap,
        right: Bitmap,
        dx: Int,
        dy: Int,
        swap: Boolean = false,
        maxEdge: Int = Int.MAX_VALUE,
    ): Bitmap {
        val area = overlap(left.width, left.height, right.width, right.height, dx, dy)
            ?: throw IOException("No overlap")
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(area.width * 2, area.height))
        val eyeWidth = (area.width * scale).roundToInt().coerceAtLeast(1)
        val eyeHeight = (area.height * scale).roundToInt().coerceAtLeast(1)
        val result = Bitmap.createBitmap(eyeWidth * 2, eyeHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.BLACK)
        val leftCrop = Rect(area.leftX, area.leftY, area.leftX + area.width, area.leftY + area.height)
        val rightCrop = Rect(area.rightX, area.rightY, area.rightX + area.width, area.rightY + area.height)
        val first = Rect(0, 0, eyeWidth, eyeHeight)
        val second = Rect(eyeWidth, 0, result.width, eyeHeight)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(left, leftCrop, if (swap) second else first, paint)
        canvas.drawBitmap(right, rightCrop, if (swap) first else second, paint)
        return result
    }
}

/** Coordinates of a single packed eye in the encoded frame. */
fun eyeRect(width: Int, height: Int, layout: StereoLayout, second: Boolean): Rect = when {
    layout.horizontal -> {
        val eye = width / 2
        val left = if (second) width - eye else 0
        Rect(left, 0, left + eye, height)
    }
    layout.vertical -> {
        val eye = height / 2
        val top = if (second) height - eye else 0
        Rect(0, top, width, top + eye)
    }
    else -> Rect(0, 0, width, height)
}
