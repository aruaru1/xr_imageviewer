package com.example.stereoviewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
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
