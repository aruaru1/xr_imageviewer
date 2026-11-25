package com.example.stereoviewer

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import androidx.annotation.MainThread
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.ExperimentalSurfaceEntityPixelDimensionsApi
import androidx.xr.scenecore.SurfaceEntity

/** The host owns the session, output player and parent entity. Invoke on the UI thread. */
@MainThread
@OptIn(ExperimentalSurfaceEntityPixelDimensionsApi::class)
@SuppressLint("RestrictedApi")
class StereoPresenter(
    private val session: Session,
    private val parent: Entity,
    private val pose: Pose,
) : AutoCloseable {
    private var entity: SurfaceEntity? = null
    private var player: Player? = null
    private var videoListener: Player.Listener? = null
    private var quadAspect: Float? = null
    private var quadScale = 1f

    fun showImage(bitmap: Bitmap, layout: StereoLayout, swap: Boolean = false) =
        showImage(bitmap, MediaPresentation(layout), swap)

    fun showImage(
        bitmap: Bitmap,
        presentation: MediaPresentation,
        swap: Boolean = false,
        scale: Float = 1f,
    ) {
        val layout = presentation.layout
        require(!layout.horizontal || bitmap.width >= 2)
        require(!layout.vertical || bitmap.height >= 2)
        val target = create(presentation, bitmap.width.toFloat() / bitmap.height, scale)
        try {
            target.setSurfacePixelDimensions(IntSize2d(bitmap.width, bitmap.height))
            val surface = target.getSurface()
            val canvas = surface.lockCanvas(null)
            try {
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                val destination = Rect(0, 0, canvas.width, canvas.height)
                if (swap && layout != StereoLayout.MONO) {
                    canvas.drawBitmap(bitmap, eyeRect(bitmap.width, bitmap.height, layout, second = true),
                        eyeRect(canvas.width, canvas.height, layout, second = false), paint)
                    canvas.drawBitmap(bitmap, eyeRect(bitmap.width, bitmap.height, layout, second = false),
                        eyeRect(canvas.width, canvas.height, layout, second = true), paint)
                } else {
                    canvas.drawBitmap(bitmap, null, destination, paint)
                }
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
        } catch (failure: RuntimeException) {
            close()
            throw failure
        }
    }

    /** The host must detach its flat video output before this call. Playback state is preserved. */
    fun showVideo(video: Player, layout: StereoLayout) = showVideo(video, MediaPresentation(layout))

    fun showVideo(video: Player, presentation: MediaPresentation, scale: Float = 1f) {
        val target = create(presentation, 16f / 9, scale)
        player = video
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (presentation.projection != Projection.FLAT || videoSize.width <= 0 || videoSize.height <= 0) return
                val encodedAspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                val aspect = presentation.displayAspect(encodedAspect)
                quadAspect = aspect
                target.shape = quad(aspect, quadScale)
            }
        }
        videoListener = listener
        try {
            video.addListener(listener)
            listener.onVideoSizeChanged(video.videoSize)
            video.setVideoSurface(target.getSurface())
        } catch (failure: RuntimeException) {
            close()
            throw failure
        }
    }

    fun recenter(newPoseInParent: Pose) {
        entity?.setPose(newPoseInParent)
    }

    /** Resizes an attached flat view without changing the photo or decoder surface. */
    fun resize(scale: Float) {
        val aspect = quadAspect ?: return
        quadScale = scale
        entity?.shape = quad(aspect, scale)
    }

    private fun create(presentation: MediaPresentation, encodedAspect: Float, scale: Float): SurfaceEntity {
        // The Canvas producer and a video decoder require separate surfaces.
        close()
        val layout = presentation.layout
        val mode = when {
            layout.horizontal -> SurfaceEntity.StereoMode.SIDE_BY_SIDE
            layout.vertical -> SurfaceEntity.StereoMode.TOP_BOTTOM
            else -> SurfaceEntity.StereoMode.MONO
        }
        val shape = when (presentation.projection) {
            Projection.FLAT -> {
                val aspect = presentation.displayAspect(encodedAspect)
                quadAspect = aspect
                quadScale = scale
                quad(aspect, scale)
            }
            Projection.VR180 -> SurfaceEntity.Shape.Hemisphere(12f)
            Projection.VR360 -> SurfaceEntity.Shape.Sphere(12f)
        }
        return SurfaceEntity.create(
            session = session, pose = pose, shape = shape, stereoMode = mode, parent = parent,
        ).also { entity = it }
    }

    private fun quad(aspect: Float, scale: Float): SurfaceEntity.Shape.Quad =
        SurfaceEntity.Shape.Quad(FloatSize2d(minOf(0.90f, 0.50f * aspect) * scale,
            minOf(0.50f, 0.90f / aspect) * scale))

    override fun close() {
        videoListener?.let { player?.removeListener(it) }
        entity?.let { target ->
            player?.clearVideoSurface(target.getSurface())
            target.parent = null
        }
        videoListener = null
        player = null
        entity = null
        quadAspect = null
    }
}
