package com.example.xrimageviewer

import android.content.Context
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
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.sin

/**
 * How one kind of glass surface looks. Controls are nearly clear; panels and sheets carry more blur
 * and tint because they hold more text. Sizes are in dp.
 */
internal data class GlassStyle(
    val blurDp: Float,
    val strengthDp: Float,
    val bevelFraction: Float,
    val minBevelDp: Float,
    val darkTint: Int,
    val lightTint: Int,
    val adaptive: Boolean,
    /**
     * Tint in the glass/light theme. Strong enough that dark text keeps at least 4.5:1 contrast even over a
     * black photo (see GlassContrastTest).
     */
    val lightThemeTint: Int = lightTint,
) {
    companion object {
        /** Toolbars, badges, small capsules over a photo: clear lens, light tint, adaptive text. */
        val CONTROL = GlassStyle(1.5f, 14f, 0.45f, 12f, 0x29000000, 0x40FFFFFF, adaptive = true,
            lightThemeTint = 0xB3F4F6F9.toInt())
        /** Small capsules that carry text (status, format badge): a little more frost so words stay readable. */
        val LABEL = GlassStyle(6f, 12f, 0.6f, 10f, 0x66000000, 0x80FFFFFF.toInt(), adaptive = true,
            lightThemeTint = 0xBFF4F6F9.toInt())
        /** Cards and docks in the SBS editor and Home tiles. */
        val PANEL = GlassStyle(6f, 20f, 0.45f, 14f, 0x5C000000, 0x52FFFFFF, adaptive = false,
            lightThemeTint = 0xB8F4F6F9.toInt())
        /** Bottom sheets: dense text, so more frost and tint. */
        val SHEET = GlassStyle(12f, 22f, 0.4f, 16f, 0x8C0B1018.toInt(), 0x8CF4F6F9.toInt(), adaptive = false,
            lightThemeTint = 0xC7F4F6F9.toInt())

        /** True in the glass/light theme: every glass surface is light tinted and carries dark text. */
        @Volatile var lightTheme = false
    }
}

/**
 * Direction of the light that makes the rim highlights. Follows device tilt (or head pose on a
 * headset) while glass is shown, at most 20 times a second; stays fixed where there is no sensor.
 */
internal object GlassLight {
    @Volatile var x = -0.55f
        private set
    @Volatile var y = -0.83f
        private set
    private val hosts = mutableListOf<WeakReference<View>>()
    private var manager: SensorManager? = null
    private var lastUpdate = 0L
    private val rotation = FloatArray(9)
    private val angles = FloatArray(3)
    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val now = SystemClock.uptimeMillis()
            if (now - lastUpdate < 50) return
            lastUpdate = now
            SensorManager.getRotationMatrixFromVector(rotation, event.values)
            SensorManager.getOrientation(rotation, angles)
            val lx = -0.55f + sin(angles[2]) * 0.9f
            val ly = -0.83f - sin(angles[1]) * 0.9f
            val length = hypot(lx, ly).coerceAtLeast(0.001f)
            x = lx / length
            y = ly / length
            hosts.removeAll { it.get() == null }
            hosts.forEach { it.get()?.invalidate() }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun follow(host: View) {
        if (hosts.none { it.get() === host }) hosts += WeakReference(host)
    }

    fun start(context: Context) {
        if (manager != null) return
        val sensors = context.getSystemService(SensorManager::class.java) ?: return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        manager = sensors
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        manager?.unregisterListener(listener)
        manager = null
    }
}

/**
 * What sits behind glass surfaces. In the same window a surface can draw [liveSource] directly on the
 * GPU every frame; otherwise it samples [bitmap], a half-size, lightly blurred snapshot that is
 * refreshed when the content changes. The snapshot also gives each surface its backdrop brightness.
 */
internal class Backdrop {
    var bitmap: Bitmap? = null
        private set
    private var source: WeakReference<View>? = null
    private val hosts = mutableListOf<WeakReference<View>>()
    @Volatile private var pending: Any? = null

    /** A view in the same window that glass may record live (API 33+). */
    var liveSource: View? = null

    val sourceView: View? get() = source?.get()

    fun set(next: Bitmap?, from: View?) {
        bitmap = next
        source = from?.let(::WeakReference)
        invalidateHosts()
    }

    fun clear() = set(null, null)

    fun attach(host: View) {
        if (hosts.none { it.get() === host }) hosts += WeakReference(host)
    }

    fun invalidateHosts() {
        hosts.removeAll { it.get() == null }
        hosts.forEach { it.get()?.invalidate() }
    }

    /**
     * Snapshots [view] at half size, including video frames from TextureViews, then blurs it lightly
     * off the main thread. Hardware bitmaps cannot be drawn in software; those keep the old snapshot.
     */
    fun capture(view: View, downscale: Int = 2, blurRadius: Int = 2) {
        if (view.width <= 0 || view.height <= 0) return
        val width = maxOf(1, view.width / downscale)
        val height = maxOf(1, view.height / downscale)
        val small = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { target ->
                val canvas = Canvas(target)
                canvas.scale(width / view.width.toFloat(), height / view.height.toFloat())
                view.draw(canvas)
                drawTextures(view, view, canvas, downscale)
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        } ?: return
        val token = Any()
        pending = token
        worker.execute {
            val blurred = blurred(small, blurRadius)
            main.post { if (pending === token) set(blurred, view) }
        }
    }

    /** Uses [picture] (the photos being edited) stretched over [view] as the backdrop. */
    fun ambient(view: View, picture: Bitmap, darken: Float = 0.42f) {
        val width = 160
        val height = maxOf(1, (width * picture.height.toFloat() / picture.width).toInt())
        val small = Bitmap.createScaledBitmap(picture, width, height, true).copy(Bitmap.Config.ARGB_8888, true)
        Canvas(small).drawColor(Color.argb((darken * 255).toInt(), 0, 0, 0))
        set(blurred(small, 5), view)
    }

    /** Average brightness (0–1) of the backdrop under a rectangle given in source-view pixels. */
    fun luminance(left: Float, top: Float, right: Float, bottom: Float): Float? {
        val image = bitmap ?: return null
        val view = sourceView ?: return null
        if (view.width == 0 || view.height == 0) return null
        val sx = image.width / view.width.toFloat()
        val sy = image.height / view.height.toFloat()
        var sum = 0f
        var count = 0
        for (i in 0..4) for (j in 0..2) {
            val px = ((left + (right - left) * (i + 0.5f) / 5) * sx).toInt().coerceIn(0, image.width - 1)
            val py = ((top + (bottom - top) * (j + 0.5f) / 3) * sy).toInt().coerceIn(0, image.height - 1)
            val c = image.getPixel(px, py)
            sum += (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f
            count++
        }
        return sum / count
    }

    private fun drawTextures(root: View, view: View, canvas: Canvas, downscale: Int) {
        if (view is TextureView && view.isAvailable && view.width > 0) {
            val frame = view.getBitmap(maxOf(1, view.width / downscale), maxOf(1, view.height / downscale)) ?: return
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
            for (i in 0 until view.childCount) drawTextures(root, view.getChildAt(i), canvas, downscale)
        }
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())

        fun blurred(small: Bitmap, radius: Int): Bitmap {
            val pixels = IntArray(small.width * small.height)
            small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
            val out = Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888)
            out.setPixels(boxBlur(pixels, small.width, small.height, radius, passes = 2), 0, small.width, 0, 0,
                small.width, small.height)
            return out
        }

        /** An original, quiet colour field used where there is no photo behind the glass. */
        /** The ambient field behind glass where there is no photo; pale pastels for the glass/light theme. */
        fun aurora(light: Boolean = false): Bitmap {
            val bitmap = Bitmap.createBitmap(64, 40, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(if (light) 0xFFE8EDF4.toInt() else 0xFF0B1220.toInt())
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val blobs = if (light) listOf(
                Blob(10f, 8f, 26f, 0x997FC8D6.toInt()), Blob(52f, 10f, 24f, 0x889DA2F0.toInt()),
                Blob(34f, 36f, 26f, 0x77C9A4E6.toInt()), Blob(60f, 38f, 16f, 0x66F2B9A0),
            ) else listOf(
                Blob(10f, 8f, 26f, 0xCC1F7A8C.toInt()), Blob(52f, 10f, 24f, 0xAA4B4FBF.toInt()),
                Blob(34f, 36f, 26f, 0x997A3FA6.toInt()), Blob(60f, 38f, 16f, 0x66D07A5A.toInt()),
            )
            for ((x, y, r, color) in blobs) {
                paint.shader = RadialGradient(x, y, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
                canvas.drawCircle(x, y, r, paint)
            }
            return blurred(bitmap, 3)
        }

        private data class Blob(val x: Float, val y: Float, val r: Float, val color: Int)
    }
}

/**
 * The glass material. A rounded slab with a bevelled edge: the backdrop is seen through it nearly
 * clear in the middle and bent outward near the rim (lines curve, a little colour fringing), with a
 * thin specular rim that follows [GlassLight]. Tint and foreground adapt to the backdrop brightness.
 * Falls back to blur (API < 33) or tinted translucency (nothing behind), see [GlassMode].
 */
internal class GlassDrawable(
    private val host: View,
    private val backdrop: Backdrop?,
    private val radius: Float,
    private val style: GlassStyle = GlassStyle.CONTROL,
    /** Called with `true` when the backdrop under this surface is bright and text should turn dark. */
    private val onTone: ((Boolean) -> Unit)? = null,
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
    private var light: Boolean? = null
    private var gpu: Any? = null

    init {
        backdrop?.attach(host)
        GlassLight.follow(host)
    }

    val mode: GlassMode get() = glassMode(Build.VERSION.SDK_INT, backdrop?.bitmap != null || backdrop?.liveSource != null)

    private fun tint() = when {
        GlassStyle.lightTheme -> style.lightThemeTint
        light == true -> style.lightTint
        else -> style.darkTint
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return
        rect.set(bounds)
        val source = backdrop?.liveSource?.takeIf { it.isAttachedToWindow && it.rootView === host.rootView }
            ?: backdrop?.sourceView
        if (source == null || mode == GlassMode.TINT) {
            drawTint(canvas)
            return
        }
        host.getLocationOnScreen(hostOnScreen)
        source.getLocationOnScreen(sourceOnScreen)
        val originX = hostOnScreen[0] - sourceOnScreen[0] + bounds.left.toFloat()
        val originY = hostOnScreen[1] - sourceOnScreen[1] + bounds.top.toFloat()
        updateTone(originX, originY)
        val live = source === backdrop?.liveSource && canvas.isHardwareAccelerated
        val bitmap = backdrop?.bitmap
        when {
            Build.VERSION.SDK_INT >= 33 && live -> Gpu.drawLive(this, canvas, source, originX, originY)
            Build.VERSION.SDK_INT >= 33 && bitmap != null && backdrop.sourceView === source ->
                Gpu.drawBitmap(this, canvas, shaderFor(bitmap), originX, originY,
                    bitmap.width / source.width.toFloat(), bitmap.height / source.height.toFloat(),
                    source.width.toFloat(), source.height.toFloat())
            bitmap != null && backdrop.sourceView === source -> drawBlur(canvas, bitmap, source, originX, originY)
            else -> drawTint(canvas)
        }
    }

    private fun updateTone(originX: Float, originY: Float) {
        if (GlassStyle.lightTheme) {
            // Light glass is tinted enough for dark text everywhere, so text no longer follows the photo.
            if (light != true) {
                light = true
                onTone?.let { callback -> host.post { callback(true) } }
            }
            return
        }
        if (!style.adaptive) {
            light = false
            return
        }
        val luminance = backdrop?.luminance(originX, originY, originX + rect.width(), originY + rect.height()) ?: return
        // Hysteresis keeps text from flickering on mid-grey content.
        val next = when (light) {
            true -> luminance > 0.5f
            false -> luminance > 0.62f
            null -> luminance > 0.56f
        }
        if (next != light) {
            light = next
            onTone?.let { callback -> host.post { callback(next) } }
        }
    }

    private fun drawBlur(canvas: Canvas, bitmap: Bitmap, source: View, originX: Float, originY: Float) {
        val shader = shaderFor(bitmap)
        val scaleX = bitmap.width / source.width.toFloat()
        val scaleY = bitmap.height / source.height.toFloat()
        shader.setLocalMatrix(Matrix().apply {
            setScale(1 / scaleX, 1 / scaleY)
            postTranslate(rect.left - originX, rect.top - originY)
        })
        fill.shader = shader
        canvas.drawRoundRect(rect, radius, radius, fill)
        fill.shader = null
        fill.color = tint()
        canvas.drawRoundRect(rect, radius, radius, fill)
        drawRim(canvas)
    }

    private fun drawTint(canvas: Canvas) {
        val base = tint()
        fill.shader = null
        fill.color = Color.argb(minOf(230, Color.alpha(base) + 90), Color.red(base), Color.green(base), Color.blue(base))
        canvas.drawRoundRect(rect, radius, radius, fill)
        drawRim(canvas)
    }

    private fun drawRim(canvas: Canvas) {
        val inset = rim.strokeWidth / 2
        rim.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(0x8CFFFFFF.toInt(), 0x14FFFFFF, 0x4DFFFFFF), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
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
        }
    }

    @RequiresApi(33)
    private class Gpu {
        val shader = RuntimeShader(SOURCE)
        val node = RenderNode("glass")

        companion object {
            private const val SOURCE = """
                uniform shader backdrop;
                uniform float2 size;
                uniform float2 local0;
                uniform float2 source0;
                uniform float2 scale;
                uniform float radius;
                uniform float bevel;
                uniform float strength;
                uniform float blur;
                uniform float rimWidth;
                uniform float2 light;
                uniform half4 tint;
                uniform float direction;   // +1 bends the view outward (snapshot), -1 inward (live)
                uniform float2 clampMin;   // backdrop area that holds content, in xy space
                uniform float2 clampMax;

                float box(float2 p, float2 b, float r) {
                    float2 q = abs(p) - b + float2(r);
                    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
                }

                half3 at(float2 p) {
                    return backdrop.eval(clamp(p, clampMin, clampMax) * scale).rgb;
                }

                half3 soft(float2 p) {
                    if (blur < 0.5) return at(p);
                    float b = blur;
                    return (at(p) * 2.0 + at(p + float2(b, 0.0)) + at(p - float2(b, 0.0)) +
                            at(p + float2(0.0, b)) + at(p - float2(0.0, b))) / 6.0;
                }

                half4 main(float2 xy) {
                    float2 local = xy - local0;
                    float2 halfSize = size * 0.5;
                    float2 p = local - halfSize;
                    float d = box(p, halfSize, radius);
                    if (d > 1.0) return half4(0.0);
                    float2 e = float2(1.0, 0.0);
                    float2 n = float2(box(p + e.xy, halfSize, radius) - box(p - e.xy, halfSize, radius),
                                      box(p + e.yx, halfSize, radius) - box(p - e.yx, halfSize, radius));
                    n = n / max(length(n), 0.0001);

                    // Height profile: a rounded bevel. Its slope bends the view outward near the rim.
                    float t = clamp(-d / bevel, 0.0, 1.0);
                    float slope = 1.0 - sqrt(1.0 - (1.0 - t) * (1.0 - t));
                    float2 offset = n * strength * slope * direction;
                    float2 src = source0 + xy;
                    half3 color = half3(soft(src + offset * 1.05).r, soft(src + offset).g, soft(src + offset * 0.95).b);
                    color = mix(color, tint.rgb, tint.a);

                    // Thin specular rim facing the light, weaker on the far side, and a soft inner edge.
                    float rim = 1.0 - smoothstep(0.0, rimWidth, -d);
                    float facing = dot(n, normalize(light));
                    float spec = rim * (pow(max(facing, 0.0), 1.5) * 0.85 + pow(max(-facing, 0.0), 2.0) * 0.4);
                    float inner = slope * 0.07 * max(facing, 0.2);
                    color = color + half3(spec + inner);
                    float alpha = clamp(0.5 - d, 0.0, 1.0);
                    return half4(color * alpha, alpha);
                }
            """

            private fun of(glass: GlassDrawable): Gpu = (glass.gpu as? Gpu) ?: Gpu().also { glass.gpu = it }

            private fun uniforms(glass: GlassDrawable, gpu: Gpu, blurPx: Float) {
                val r = glass.rect
                val radius = minOf(glass.radius, r.height() / 2, r.width() / 2)
                val density = glass.density
                val tint = glass.tint()
                gpu.shader.setFloatUniform("size", r.width(), r.height())
                gpu.shader.setFloatUniform("radius", radius)
                gpu.shader.setFloatUniform("bevel", maxOf(radius * glass.style.bevelFraction, glass.style.minBevelDp * density)
                    .coerceAtMost(minOf(r.width(), r.height()) / 2))
                gpu.shader.setFloatUniform("strength", glass.style.strengthDp * density)
                gpu.shader.setFloatUniform("blur", blurPx)
                gpu.shader.setFloatUniform("rimWidth", 1.6f * density)
                gpu.shader.setFloatUniform("light", GlassLight.x, GlassLight.y)
                gpu.shader.setFloatUniform("tint", Color.red(tint) / 255f, Color.green(tint) / 255f,
                    Color.blue(tint) / 255f, Color.alpha(tint) / 255f)
            }

            /** Samples the half-size snapshot (other windows, or before a live frame exists). */
            fun drawBitmap(glass: GlassDrawable, canvas: Canvas, backdrop: Shader, originX: Float, originY: Float,
                           scaleX: Float, scaleY: Float, sourceWidth: Float, sourceHeight: Float) {
                val gpu = of(glass)
                uniforms(glass, gpu, glass.style.blurDp * glass.density)
                gpu.shader.setInputShader("backdrop", backdrop)
                gpu.shader.setFloatUniform("local0", 0f, 0f)
                gpu.shader.setFloatUniform("source0", originX, originY)
                gpu.shader.setFloatUniform("scale", scaleX, scaleY)
                gpu.shader.setFloatUniform("direction", 1f)
                gpu.shader.setFloatUniform("clampMin", 0f, 0f)
                gpu.shader.setFloatUniform("clampMax", sourceWidth - 1f, sourceHeight - 1f)
                glass.fill.shader = gpu.shader
                canvas.save()
                canvas.translate(glass.rect.left, glass.rect.top)
                canvas.drawRect(0f, 0f, glass.rect.width(), glass.rect.height(), glass.fill)
                canvas.restore()
                glass.fill.shader = null
            }

            /**
             * Records the live source behind the glass (plus a margin for the bent rim) into a render
             * node, blurs it on the GPU and runs the lens shader over it. Nothing is read back to the CPU.
             */
            fun drawLive(glass: GlassDrawable, canvas: Canvas, source: View, originX: Float, originY: Float) {
                val gpu = of(glass)
                val r = glass.rect
                val margin = (glass.style.strengthDp + glass.style.blurDp * 2 + 4) * glass.density
                val width = (r.width() + margin * 2).toInt()
                val height = (r.height() + margin * 2).toInt()
                gpu.node.setPosition(0, 0, width, height)
                val recording = gpu.node.beginRecording(width, height)
                try {
                    recording.translate(margin - originX, margin - originY)
                    source.draw(recording)
                } finally {
                    gpu.node.endRecording()
                }
                uniforms(glass, gpu, 0f)
                gpu.shader.setFloatUniform("local0", margin, margin)
                gpu.shader.setFloatUniform("source0", 0f, 0f)
                gpu.shader.setFloatUniform("scale", 1f, 1f)
                // The effect only receives content inside the host's clip, so the live lens samples inward.
                gpu.shader.setFloatUniform("direction", -1f)
                gpu.shader.setFloatUniform("clampMin", margin - originX, margin - originY)
                gpu.shader.setFloatUniform("clampMax", margin - originX + source.width - 1f, margin - originY + source.height - 1f)
                val lens = RenderEffect.createRuntimeShaderEffect(gpu.shader, "backdrop")
                val blur = glass.style.blurDp * glass.density
                gpu.node.setRenderEffect(if (blur >= 1f)
                    RenderEffect.createChainEffect(lens, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
                else lens)
                canvas.save()
                canvas.translate(r.left - margin, r.top - margin)
                canvas.drawRenderNode(gpu.node)
                canvas.restore()
            }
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
