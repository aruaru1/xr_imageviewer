package com.example.xrimageviewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View

/** Draws the same two cropped eyes used by the stereo preview, with a gutter for the editor. */
internal class PairPhotos(context: Context) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val target = RectF()
    private var left: Bitmap? = null
    private var right: Bitmap? = null
    private var stereo: Bitmap? = null

    fun show(left: Bitmap?, right: Bitmap?, stereo: Bitmap? = null) {
        this.left = left
        this.right = right
        this.stereo = stereo
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val height = (available / 3).coerceIn(context.dp(112), context.dp(300))
        setMeasuredDimension(available, resolveSize(height, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val inset = context.dp(8).toFloat()
        val eyeWidth = (width - 3 * inset) / 2
        if (eyeWidth <= 0 || height <= 2 * inset) return
        for (eye in 0..1) {
            val x = inset + eye * (eyeWidth + inset)
            val bitmap = stereo ?: (if (eye == 0) left else right) ?: continue
            val sourceWidth = if (stereo == null) bitmap.width else bitmap.width / 2
            val sourceX = if (stereo == null) 0 else eye * sourceWidth
            source.set(sourceX, 0, sourceX + sourceWidth, bitmap.height)
            val ratio = minOf(eyeWidth / sourceWidth, (height - 2 * inset) / bitmap.height)
            val h = bitmap.height * ratio
            val w = sourceWidth * ratio
            val leftEdge = x + (eyeWidth - w) / 2
            val top = (height - h) / 2
            target.set(leftEdge, top, leftEdge + w, top + h)
            canvas.drawBitmap(bitmap, source, target, paint)
        }
    }
}
