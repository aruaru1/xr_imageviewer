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
import androidx.xr.runtime.math.FloatSize3d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.ExperimentalSurfaceEntityPixelDimensionsApi
import androidx.xr.scenecore.InputEvent
import androidx.xr.scenecore.InteractableComponent
import androidx.xr.scenecore.ResizableComponent
import androidx.xr.scenecore.ResizeEvent
import androidx.xr.scenecore.SurfaceEntity

/**
 * The host owns the session, output player and parent entity. Invoke on the UI thread.
 *
 * With [bottomAnchored], [pose] is the bottom centre of a flat picture, so the picture grows upward and never
 * covers what sits below it. With [onResized], flat pictures get the system resize handles; the callback
 * receives the new scale when the user finishes dragging an edge.
 */
@MainThread
@OptIn(ExperimentalSurfaceEntityPixelDimensionsApi::class)
@SuppressLint("RestrictedApi")
class StereoPresenter(
    private val session: Session,
    private val parent: Entity,
    private var pose: Pose,
    private val bottomAnchored: Boolean = false,
    private val onResized: ((Float) -> Unit)? = null,
    /** Hand, controller or mouse input on a flat picture, for example to zoom and pan inside it. */
    private val onInput: ((InputEvent) -> Unit)? = null,
) : AutoCloseable {
    private var entity: SurfaceEntity? = null
    private var player: Player? = null
    private var videoListener: Player.Listener? = null
    private var quadAspect: Float? = null
    private var quadScale = 1f
    private var drawnSize: IntSize2d? = null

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
            drawnSize = IntSize2d(bitmap.width, bitmap.height)
            draw(target, bitmap, layout, swap)
        } catch (failure: RuntimeException) {
            close()
            throw failure
        }
    }

    private fun draw(target: SurfaceEntity, bitmap: Bitmap, layout: StereoLayout, swap: Boolean) {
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
    }

    /**
     * Draws a new photo onto the existing surface when its pixel size and aspect match, so the picture can
     * follow live edits without being recreated. Returns false when a new [showImage] is needed.
     */
    fun redraw(bitmap: Bitmap, presentation: MediaPresentation, swap: Boolean = false): Boolean {
        val target = entity ?: return false
        if (player != null || presentation.projection != Projection.FLAT) return false
        val size = drawnSize ?: return false
        if (size.width != bitmap.width || size.height != bitmap.height) return false
        return try {
            draw(target, bitmap, presentation.layout, swap)
            true
        } catch (_: RuntimeException) {
            false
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
                place()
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
        pose = newPoseInParent
        place()
    }

    /** Resizes an attached flat view without changing the photo or decoder surface. */
    fun resize(scale: Float) {
        val aspect = quadAspect ?: return
        quadScale = scale
        entity?.shape = quad(aspect, scale)
        place()
    }

    /** Width and height of the flat picture in metres, or null for panoramas or before showing. */
    fun pictureSize(): FloatSize2d? = quadAspect?.let { quad(it, quadScale).extents }

    /** Applies [pose], lifting a bottom-anchored flat picture by half its height. */
    private fun place() {
        val target = entity ?: return
        val aspect = quadAspect
        if (!bottomAnchored || aspect == null) {
            target.setPose(pose)
            return
        }
        val lift = pose.rotation * Vector3(0f, quad(aspect, quadScale).extents.height / 2, 0f)
        target.setPose(Pose(pose.translation + lift, pose.rotation))
    }

    private fun attachInput(target: SurfaceEntity) {
        val listener = onInput ?: return
        try {
            target.addComponent(InteractableComponent.create(session) { event -> listener(event) })
        } catch (_: RuntimeException) {
            // Input is optional; the host's sliders still work.
        }
    }

    /** Lets the user drag the picture's edges. Unsupported runtimes keep the size controls only. */
    private fun attachResize(target: SurfaceEntity, aspect: Float) {
        val listener = onResized ?: return
        try {
            val base = quad(aspect, 1f).extents
            val component = ResizableComponent.create(session) { event: ResizeEvent ->
                if (event.resizeState == ResizeEvent.ResizeState.END && base.height > 0f) {
                    listener(event.newSize.height / base.height)
                }
            }
            component.isFixedAspectRatioEnabled = true
            component.minimumEntitySize = FloatSize3d(base.width * MIN_RESIZE, base.height * MIN_RESIZE, 0f)
            component.maximumEntitySize = FloatSize3d(base.width * MAX_RESIZE, base.height * MAX_RESIZE, 0f)
            target.addComponent(component)
        } catch (_: RuntimeException) {
            // Resizing is optional; the host's size controls still work.
        }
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
        ).also { created ->
            entity = created
            place()
            if (presentation.projection == Projection.FLAT) {
                quadAspect?.let { attachResize(created, it) }
                attachInput(created)
            }
        }
    }

    private fun quad(aspect: Float, scale: Float): SurfaceEntity.Shape.Quad =
        SurfaceEntity.Shape.Quad(FloatSize2d(minOf(0.90f, 0.50f * aspect) * scale,
            minOf(0.50f, 0.90f / aspect) * scale))

    private companion object {
        const val MIN_RESIZE = 0.5f
        const val MAX_RESIZE = 3.5f
    }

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
        drawnSize = null
    }
}
