package com.example.xrimageviewer

import android.graphics.Bitmap
import android.graphics.Matrix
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

    class Photo(override val title: String, val bitmap: Bitmap) : ViewerMedia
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
        if (shown is ViewerMedia.Photo && next is ViewerMedia.Photo && shown !== next && previous == normalized &&
            normalized.inSpace && presenter?.redraw(next.bitmap, normalized.presentation, normalized.swap) == true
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

        clear()
        media = next
        options = normalized
        try {
            if (normalized.inSpace) {
                val target = spatialPresenter(normalized)
                presenter = target
                when (next) {
                    is ViewerMedia.Photo -> target.showImage(
                        next.bitmap, normalized.presentation, normalized.swap, normalized.scale,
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
