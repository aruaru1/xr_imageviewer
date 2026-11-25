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

/**
 * Renders into a host-owned Full Space and its supplied parent. The host owns the player and
 * must detach its flat video output before showVideo, then restore the flat output after close.
 * Call on the UI thread before disposing the parent or releasing the player.
 */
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

    fun showImage(bitmap: Bitmap, layout: StereoLayout, swap: Boolean = false) {
        require(layout == StereoLayout.MONO || bitmap.width >= 2)
        val target = create(layout, bitmap.width.toFloat() / bitmap.height)
        try {
            target.setSurfacePixelDimensions(IntSize2d(bitmap.width, bitmap.height))
            val surface = target.getSurface()
            val canvas = surface.lockCanvas(null)
            try {
                val destination = Rect(0, 0, canvas.width, canvas.height)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                if (layout == StereoLayout.MONO || !swap) {
                    canvas.drawBitmap(bitmap, null, destination, paint)
                } else {
                    val eye = bitmap.width / 2
                    val center = canvas.width / 2
                    canvas.drawBitmap(bitmap, Rect(bitmap.width - eye, 0, bitmap.width, bitmap.height),
                        Rect(0, 0, center, canvas.height), paint)
                    canvas.drawBitmap(bitmap, Rect(0, 0, eye, bitmap.height),
                        Rect(center, 0, canvas.width, canvas.height), paint)
                }
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
        } catch (failure: RuntimeException) {
            close()
            throw failure
        }
    }

    fun showVideo(video: Player, layout: StereoLayout) {
        val target = create(layout, 16f / 9)
        player = video
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width <= 0 || videoSize.height <= 0) return
                val encodedAspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                target.shape = quad(layout.displayAspect(encodedAspect))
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

    private fun create(layout: StereoLayout, encodedAspect: Float): SurfaceEntity {
        // A Surface used with lockCanvas must be separate from a decoder target.
        close()
        val mode = if (layout == StereoLayout.MONO) SurfaceEntity.StereoMode.MONO
            else SurfaceEntity.StereoMode.SIDE_BY_SIDE
        return SurfaceEntity.create(
            session = session,
            pose = pose,
            shape = quad(layout.displayAspect(encodedAspect)),
            stereoMode = mode,
            parent = parent,
        ).also { entity = it }
    }

    private fun quad(aspect: Float): SurfaceEntity.Shape.Quad =
        SurfaceEntity.Shape.Quad(FloatSize2d(minOf(0.90f, 0.50f * aspect), minOf(0.50f, 0.90f / aspect)))

    override fun close() {
        videoListener?.let { player?.removeListener(it) }
        entity?.let { target ->
            player?.clearVideoSurface(target.getSurface())
            target.parent = null
        }
        videoListener = null
        player = null
        entity = null
    }
}
