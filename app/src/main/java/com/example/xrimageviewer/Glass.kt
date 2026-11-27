package com.example.xrimageviewer

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import java.lang.ref.WeakReference

/**
 * A small, pre-blurred picture of what sits behind glass surfaces, plus the view it was taken from so
 * a surface can find its own position in it. It is refreshed only when the content changes.
 */
internal class Backdrop {
    var bitmap: Bitmap? = null
        private set
    private var source: WeakReference<View>? = null
    private val hosts = mutableListOf<WeakReference<View>>()

    val sourceView: View? get() = source?.get()

    fun set(next: Bitmap?, from: View?) {
        bitmap = next
        source = from?.let(::WeakReference)
        hosts.removeAll { it.get() == null }
        hosts.forEach { it.get()?.invalidate() }
    }

    fun clear() = set(null, null)

    fun attach(host: View) {
        if (hosts.none { it.get() === host }) hosts += WeakReference(host)
    }

    /**
     * Snapshots [view] at 1/[downscale] size, including video frames from TextureViews, and blurs it.
     * Software drawing is used, so this must only be called with software bitmaps on screen.
     */
    fun capture(view: View, downscale: Int = 8, blurRadius: Int = 3) {
        if (view.width <= 0 || view.height <= 0) return
        val width = maxOf(1, view.width / downscale)
        val height = maxOf(1, view.height / downscale)
        val small = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { target ->
                val canvas = Canvas(target)
                canvas.scale(width / view.width.toFloat(), height / view.height.toFloat())
                view.draw(canvas)
                drawTextures(view, view, canvas)
            }
        } catch (_: IllegalArgumentException) {
            null // A hardware bitmap cannot be drawn in software; fall back to tinted glass.
        } catch (_: IllegalStateException) {
            null
        }
        set(small?.let { blurred(it, blurRadius) }, view.takeIf { small != null })
    }

    /** Uses [picture] (for example the photos being edited) stretched over [view] as the backdrop. */
    fun ambient(view: View, picture: Bitmap, darken: Float = 0.35f) {
        val width = 96
        val height = maxOf(1, (width * picture.height.toFloat() / picture.width).toInt())
        val small = Bitmap.createScaledBitmap(picture, width, height, true).copy(Bitmap.Config.ARGB_8888, true)
        Canvas(small).drawColor(Color.argb((darken * 255).toInt(), 0, 0, 0))
        set(blurred(small, 4), view)
    }

    private fun drawTextures(root: View, view: View, canvas: Canvas) {
        if (view is TextureView && view.isAvailable && view.width > 0) {
            val frame = view.getBitmap(maxOf(1, view.width / 8), maxOf(1, view.height / 8)) ?: return
            var x = 0f
            var y = 0f
            var current: View = view
            while (current !== root) {
                x += current.left + current.translationX
                y += current.top + current.translationY
                current = current.parent as? View ?: return
            }
            canvas.drawBitmap(frame, null, RectF(x, y, x + view.width, y + view.height), Paint(Paint.FILTER_BITMAP_FLAG))
            frame.recycle()
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) drawTextures(root, view.getChildAt(i), canvas)
        }
    }

    companion object {
        fun blurred(small: Bitmap, radius: Int): Bitmap {
            val pixels = IntArray(small.width * small.height)
            small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
            val out = Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888)
            out.setPixels(boxBlur(pixels, small.width, small.height, radius), 0, small.width, 0, 0, small.width, small.height)
            return out
        }

        /** An original, quiet colour field used where there is no photo behind the glass. */
        fun aurora(): Bitmap {
            val bitmap = Bitmap.createBitmap(64, 40, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(0xFF0B1220.toInt())
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            for ((x, y, r, color) in listOf(
                Blob(10f, 8f, 26f, 0xCC1F7A8C.toInt()), Blob(52f, 10f, 24f, 0xAA4B4FBF.toInt()),
                Blob(34f, 36f, 26f, 0x997A3FA6.toInt()), Blob(60f, 38f, 16f, 0x66D07A5A.toInt()),
            )) {
                paint.shader = RadialGradient(x, y, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
                canvas.drawCircle(x, y, r, paint)
            }
            return blurred(bitmap, 3)
        }

        private data class Blob(val x: Float, val y: Float, val r: Float, val color: Int)
    }
}

/**
 * The glass material: the backdrop behind this surface, blurred, bent near the rounded edge like a
 * thick lens, tinted for legible text and lit along the rim. Falls back to blur or tint (see [GlassMode]).
 */
internal class GlassDrawable(
    private val host: View,
    private val backdrop: Backdrop?,
    private val radius: Float,
    private val tint: Int,
    private val strength: Float = host.context.dp(10).toFloat(),
) : Drawable() {
    private val density = host.resources.displayMetrics.density
    private val rect = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val hostOnScreen = IntArray(2)
    private val sourceOnScreen = IntArray(2)
    private var shaderBitmap: Bitmap? = null
    private var bitmapShader: BitmapShader? = null
    private var refraction: Any? = null

    init {
        backdrop?.attach(host)
    }

    val mode: GlassMode get() = glassMode(Build.VERSION.SDK_INT, backdrop?.bitmap != null && backdrop.sourceView != null)

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return
        rect.set(bounds)
        val bitmap = backdrop?.bitmap
        val source = backdrop?.sourceView
        val currentMode = mode
        if (currentMode != GlassMode.TINT && bitmap != null && source != null) {
            host.getLocationOnScreen(hostOnScreen)
            source.getLocationOnScreen(sourceOnScreen)
            val originX = hostOnScreen[0] - sourceOnScreen[0] + bounds.left.toFloat()
            val originY = hostOnScreen[1] - sourceOnScreen[1] + bounds.top.toFloat()
            val scaleX = bitmap.width / source.width.toFloat()
            val scaleY = bitmap.height / source.height.toFloat()
            val shader = shaderFor(bitmap)
            if (currentMode == GlassMode.REFRACTION && Build.VERSION.SDK_INT >= 33) {
                Refraction.draw(this, canvas, rect, shader, originX, originY, scaleX, scaleY)
            } else {
                shader.setLocalMatrix(Matrix().apply {
                    setScale(1 / scaleX, 1 / scaleY)
                    postTranslate(bounds.left - originX, bounds.top - originY)
                })
                fill.shader = shader
                canvas.drawRoundRect(rect, radius, radius, fill)
                fill.shader = null
                fill.color = tint
                canvas.drawRoundRect(rect, radius, radius, fill)
            }
        } else {
            fill.shader = null
            fill.color = solidTint()
            canvas.drawRoundRect(rect, radius, radius, fill)
        }
        drawRim(canvas)
    }

    /** Without anything behind, glass needs more tint to keep text legible. */
    private fun solidTint() = Color.argb(minOf(255, Color.alpha(tint) + 70), Color.red(tint), Color.green(tint), Color.blue(tint))

    private fun drawRim(canvas: Canvas) {
        val inset = rim.strokeWidth / 2
        rim.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(0x66FFFFFF, 0x14FFFFFF, 0x33FFFFFF), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset,
            radius - inset, radius - inset, rim)
    }

    private fun shaderFor(bitmap: Bitmap): BitmapShader {
        val cached = bitmapShader
        if (cached != null && shaderBitmap === bitmap) return cached
        return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
            if (Build.VERSION.SDK_INT >= 33) it.filterMode = BitmapShader.FILTER_MODE_LINEAR
            shaderBitmap = bitmap
            bitmapShader = it
            refraction = null
        }
    }

    @RequiresApi(33)
    private object Refraction {
        private const val SOURCE = """
            uniform shader backdrop;
            uniform float2 size;
            uniform float2 origin;
            uniform float2 scale;
            uniform float radius;
            uniform float band;
            uniform float strength;
            uniform half4 tint;

            float box(float2 p, float2 b, float r) {
                float2 q = abs(p) - b + float2(r);
                return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
            }

            half4 main(float2 xy) {
                float2 halfSize = size * 0.5;
                float2 p = xy - halfSize;
                float d = box(p, halfSize, radius);
                float2 e = float2(1.0, 0.0);
                float2 n = float2(box(p + e.xy, halfSize, radius) - box(p - e.xy, halfSize, radius),
                                  box(p + e.yx, halfSize, radius) - box(p - e.yx, halfSize, radius));
                n = n / max(length(n), 0.0001);
                float edge = clamp(1.0 + d / band, 0.0, 1.0);
                float bend = edge * edge * edge;
                float2 base = origin + xy;
                float2 shift = n * bend * strength;
                half4 g = backdrop.eval((base - shift) * scale);
                half r = backdrop.eval((base - shift * 1.3) * scale).r;
                half b = backdrop.eval((base - shift * 0.7) * scale).b;
                half3 color = mix(half3(r, g.g, b), tint.rgb, tint.a);
                float2 light = normalize(float2(-0.55, -0.85));
                float sheen = smoothstep(0.5, 1.0, edge) *
                    (pow(max(dot(n, light), 0.0), 2.0) * 0.38 + pow(max(dot(n, -light), 0.0), 3.0) * 0.14);
                color += half3(sheen);
                float alpha = clamp(0.5 - d, 0.0, 1.0);
                return half4(color * alpha, alpha);
            }
        """

        fun draw(
            glass: GlassDrawable, canvas: Canvas, rect: RectF, backdrop: Shader,
            originX: Float, originY: Float, scaleX: Float, scaleY: Float,
        ) {
            val shader = (glass.refraction as? RuntimeShader) ?: RuntimeShader(SOURCE).also { glass.refraction = it }
            val tint = glass.tint
            shader.setInputShader("backdrop", backdrop)
            shader.setFloatUniform("size", rect.width(), rect.height())
            shader.setFloatUniform("origin", originX, originY)
            shader.setFloatUniform("scale", scaleX, scaleY)
            shader.setFloatUniform("radius", minOf(glass.radius, rect.height() / 2, rect.width() / 2))
            shader.setFloatUniform("band", minOf(glass.density * 18, rect.height() / 2))
            shader.setFloatUniform("strength", glass.strength)
            shader.setFloatUniform("tint", Color.red(tint) / 255f, Color.green(tint) / 255f,
                Color.blue(tint) / 255f, Color.alpha(tint) / 255f)
            glass.fill.shader = shader
            canvas.save()
            canvas.translate(rect.left, rect.top)
            canvas.drawRect(0f, 0f, rect.width(), rect.height(), glass.fill)
            canvas.restore()
            glass.fill.shader = null
        }
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
