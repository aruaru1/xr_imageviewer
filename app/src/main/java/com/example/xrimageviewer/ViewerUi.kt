package com.example.xrimageviewer

import com.example.stereoviewer.Projection
import com.example.stereoviewer.StereoLayout

/** Previous/next buttons: hidden when there is no queue to move through, disabled at either end. */
internal data class Navigation(val visible: Boolean, val previous: Boolean, val next: Boolean) {
    companion object {
        val NONE = Navigation(false, false, false)
    }
}

internal fun queueNavigation(position: Int, size: Int): Navigation =
    if (size < 2 || position !in 0 until size) Navigation.NONE
    else Navigation(true, position > 0, position + 1 < size)

/**
 * Controls shown directly on the Full Space dock instead of only inside the viewing settings.
 * `sizeIndex` is null when the size cannot change (panoramas fill the sphere); `reversed` is null when
 * the eye order cannot be swapped (2D content and videos use the container's order).
 */
internal data class SpaceControls(val sizeIndex: Int?, val reversed: Boolean?)

internal fun spaceControls(
    inSpace: Boolean,
    projection: Projection,
    photo: Boolean,
    layout: StereoLayout,
    reversed: Boolean,
    sizeIndex: Int,
): SpaceControls? = if (!inSpace) null else SpaceControls(
    sizeIndex.takeIf { projection == Projection.FLAT },
    reversed.takeIf { photo && layout != StereoLayout.MONO },
)

/** Closing the SBS editor asks first only when photos are loaded and the current result is not saved. */
internal fun needsDiscardConfirmation(loadedPhotos: Int, savedCurrentResult: Boolean): Boolean =
    loadedPhotos > 0 && !savedCurrentResult
