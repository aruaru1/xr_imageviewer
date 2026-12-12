package com.example.xrimageviewer

import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.media3.exoplayer.ExoPlayer
import androidx.xr.runtime.math.Pose
import com.example.stereoviewer.MediaPresentation
import com.example.stereoviewer.Projection
import com.example.stereoviewer.StereoLayout
import com.example.stereoviewer.StereoPresenter
import com.example.stereoviewer.eyeRect

internal sealed interface ViewerMedia {
    val title: String

    /** [source] is where this very picture was read from, when it is a file or content URI. */
    class Photo(override val title: String, val bitmap: Bitmap, val source: Uri? = null) : ViewerMedia
    class Video(override val title: String, val player: ExoPlayer) : ViewerMedia
}

internal data class ViewerRenderOptions(
    val presentation: MediaPresentation,
    val inSpace: Boolean,
    val swap: Boolean,
    val scale: Float,
    /** Flat content in Full Space re-placed in front of the head (see [FollowMode]). */
    val follow: Boolean = false,
    /** Metres from the viewer for flat content in Full Space; null keeps the default placement. */
    val distance: Float? = null,
) {
    fun forContent(photo: Boolean): ViewerRenderOptions {
        val flatInSpace = inSpace && presentation.projection == Projection.FLAT
        return copy(
            follow = follow && flatInSpace,
            swap = swap && photo && presentation.layout != StereoLayout.MONO,
            scale = if (flatInSpace) scale else 1f,
            distance = distance.takeIf { flatInSpace },
        )
    }

    /** Size or distance changed but nothing that needs a new surface. */
    fun changesOnlyPlacement(previous: ViewerRenderOptions) =
        inSpace && this != previous && copy(scale = previous.scale, distance = previous.distance) == previous
}

/** Owns only the attached output. The caller owns the player and XR session. */
internal class ViewerOutput(
    private val stage: FrameLayout,
    private val spatialPresenter: (ViewerRenderOptions) -> StereoPresenter,
    /** Where flat content should sit for these options; null leaves the current pose. */
    private val spatialPose: (ViewerRenderOptions) -> Pose? = { null },
) {
    private var media: ViewerMedia? = null
    private var options: ViewerRenderOptions? = null
    private var texture: TextureView? = null
    private var presenter: StereoPresenter? = null

    fun show(next: ViewerMedia?, request: ViewerRenderOptions) {
        if (next == null) {
            clear()
            return
        }
        val normalized = request.forContent(next is ViewerMedia.Photo)
        val previous = options
        val shown = media
        // A new render of the pair being edited: same output, newer picture.
        val liveUpdate = shown is ViewerMedia.Photo && next is ViewerMedia.Photo && shown !== next &&
            previous == normalized && normalized.inSpace
        if (liveUpdate && presenter?.redraw(zoomedBitmap(next.bitmap, normalized), normalized.presentation,
                normalized.swap) == true
        ) {
            media = next
            return
        }
        if (media === next && previous != null) {
            if (previous == normalized) return
            if (normalized.changesOnlyPlacement(previous)) {
                options = normalized
                presenter?.resize(normalized.scale)
                spatialPose(normalized)?.let { presenter?.recenter(it) }
                return
            }
        }

        // An adjustment can change the picture's pixel size and need a new surface; the zoom stays.
        val zoom = if (liveUpdate) zoomState else ZoomState()
        clear()
        media = next
        options = normalized
        zoomState = zoom
        try {
            if (normalized.inSpace) {
                val target = spatialPresenter(normalized)
                presenter = target
                when (next) {
                    is ViewerMedia.Photo -> target.showImage(
                        zoomedBitmap(next.bitmap, normalized), normalized.presentation, normalized.swap, normalized.scale,
                    )
                    is ViewerMedia.Video -> target.showVideo(next.player, normalized.presentation, normalized.scale)
                }
            } else when (next) {
                is ViewerMedia.Photo -> showPhoto(next.bitmap, normalized)
                is ViewerMedia.Video -> showVideo(next.player, normalized)
            }
        } catch (failure: RuntimeException) {
            clear()
            throw failure
        }
    }

    fun videoSizeChanged(player: ExoPlayer) {
        if ((media as? ViewerMedia.Video)?.player === player) texture?.requestLayout()
    }

    fun recenter(pose: Pose) {
        presenter?.recenter(pose)
    }

    /** Zoom inside the current flat picture in Full Space; see [ZoomState]. */
    var zoomState = ZoomState()
        private set
    private var zoomBuffer: Bitmap? = null

    /** The presenter's flat picture size in metres, for turning hand movement into panning. */
    fun pictureSize() = presenter?.pictureSize()

    /** Shows [state] for the current photo in Full Space; returns false when zoom does not apply. */
    fun zoom(state: ZoomState): Boolean {
        val photo = media as? ViewerMedia.Photo ?: return false
        val current = options ?: return false
        if (!current.inSpace || current.presentation.projection != Projection.FLAT) return false
        val target = presenter ?: return false
        zoomState = state.clamped()
        return target.redraw(zoomedBitmap(photo.bitmap, current), current.presentation, current.swap)
    }

    /**
     * [source] with every eye cropped to [zoomState] and scaled back to the eye's size, so both eyes show the
     * same part and the stereo depth is kept. Reuses one buffer of the source's size.
     */
    private fun zoomedBitmap(source: Bitmap, options: ViewerRenderOptions): Bitmap {
        val state = zoomState
        if (!state.zoomed) return source
        val buffer = zoomBuffer?.takeIf { it.width == source.width && it.height == source.height && !it.isRecycled }
            ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also { zoomBuffer = it }
        val canvas = android.graphics.Canvas(buffer)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        val layout = options.presentation.layout
        val eyes = when {
            layout.horizontal -> 2 to 1
            layout.vertical -> 1 to 2
            else -> 1 to 1
        }
        val eyeWidth = source.width / eyes.first
        val eyeHeight = source.height / eyes.second
        for (eye in 0 until eyes.first * eyes.second) {
            val ox = if (eyes.first == 2) eye * eyeWidth else 0
            val oy = if (eyes.second == 2) eye * eyeHeight else 0
            val crop = state.crop(eyeWidth, eyeHeight)
            canvas.drawBitmap(source, android.graphics.Rect(ox + crop[0], oy + crop[1], ox + crop[2], oy + crop[3]),
                android.graphics.Rect(ox, oy, ox + eyeWidth, oy + eyeHeight), paint)
        }
        return buffer
    }

    /** Re-applies the placement for the current options, for example after the dock was laid out. */
    fun replace() {
        val current = options ?: return
        if (current.inSpace) spatialPose(current)?.let { presenter?.recenter(it) }
    }

    fun clear() {
        val video = (media as? ViewerMedia.Video)?.player
        texture?.let { video?.clearVideoTextureView(it) }
        presenter?.close()
        texture = null
        presenter = null
        media = null
        options = null
        zoomState = ZoomState()
        stage.removeAllViews()
    }

    private fun showPhoto(bitmap: Bitmap, options: ViewerRenderOptions) {
        val layout = options.presentation.layout
        val crop = eyeRect(bitmap.width, bitmap.height, layout, options.swap)
        val preview = if (layout == StereoLayout.MONO || crop.isEmpty) bitmap else
            Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height())
        val aspect = options.presentation.displayAspect(bitmap.width.toFloat() / bitmap.height)
        stage.addView(ImageView(stage.context).apply {
            setImageBitmap(preview)
            scaleType = ImageView.ScaleType.MATRIX
            addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                val viewWidth = (right - left).toFloat()
                val viewHeight = (bottom - top).toFloat()
                val height = minOf(viewHeight, viewWidth / aspect)
                val width = height * aspect
                imageMatrix = Matrix().apply {
                    setScale(width / preview.width, height / preview.height)
                    postTranslate((viewWidth - width) / 2, (viewHeight - height) / 2)
                }
            }
            contentDescription = if (layout == StereoLayout.MONO) "사진" else "한쪽 눈 사진"
        }, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showVideo(video: ExoPlayer, options: ViewerRenderOptions) {
        val layout = options.presentation.layout
        val surface = TextureView(stage.context).apply {
            if (layout != StereoLayout.MONO) setTransform(Matrix().apply {
                setScale(if (layout.horizontal) 2f else 1f, if (layout.vertical) 2f else 1f)
            })
            contentDescription = if (layout == StereoLayout.MONO) "영상" else "왼쪽 눈 영상"
        }
        texture = surface
        val frame = object : FrameLayout(stage.context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = MeasureSpec.getSize(widthMeasureSpec)
                val height = MeasureSpec.getSize(heightMeasureSpec)
                val size = video.videoSize
                val encodedAspect = if (size.width > 0 && size.height > 0)
                    size.width * size.pixelWidthHeightRatio / size.height else 16f / 9
                val aspect = options.presentation.displayAspect(encodedAspect)
                surface.measure(
                    MeasureSpec.makeMeasureSpec(minOf(width.toFloat(), height * aspect).toInt(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(minOf(height.toFloat(), width / aspect).toInt(), MeasureSpec.EXACTLY),
                )
                setMeasuredDimension(width, height)
            }
        }
        frame.addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        stage.addView(frame, FrameLayout.LayoutParams(-1, -1))
        video.setVideoTextureView(surface)
    }

}
