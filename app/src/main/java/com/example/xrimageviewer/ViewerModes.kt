package com.example.xrimageviewer

import com.example.stereoviewer.MediaPresentation
import com.example.stereoviewer.Projection
import com.example.stereoviewer.StereoLayout

/**
 * Chooses how the current media is presented.
 *
 * `modeIndex` and `projectionIndex` are the viewing-setting spinner positions, where 0 means automatic.
 * `forced` applies to one opened item only (for example a just-saved SBS JPEG) and never changes the
 * user's settings, so the next item goes back to the user's mode or automatic detection.
 */
internal fun resolvePresentation(
    modeIndex: Int,
    projectionIndex: Int,
    hint: MediaPresentation,
    forced: MediaPresentation? = null,
): MediaPresentation = MediaPresentation(
    forced?.layout ?: if (modeIndex <= 0) hint.layout else StereoLayout.entries[modeIndex - 1],
    forced?.projection ?: if (projectionIndex <= 0) hint.projection else Projection.entries[projectionIndex - 1],
)

/** What the viewer shows: the pair preview is always flat SBS, whatever the last opened file used. */
internal fun shownPresentation(pairPreview: Boolean, layout: StereoLayout, projection: Projection): MediaPresentation =
    if (pairPreview) MediaPresentation(StereoLayout.SBS_FULL) else MediaPresentation(layout, projection)

/** The presentation used to reopen a JPEG saved by the SBS pair editor. */
internal val SAVED_PAIR_PRESENTATION = MediaPresentation(StereoLayout.SBS_FULL, Projection.FLAT)

/**
 * Tracks why playback must stay paused: the activity being stopped (for example while a system file
 * picker is in front) and the SBS pair editor being open. Video resumes only when both have cleared and
 * it was playing before the first pause.
 */
internal class PlaybackHolds {
    private var stopped = false
    private var editing = false
    private var resumeVideo = false

    val canPlay: Boolean get() = !stopped && !editing

    fun enterEditor(videoPlaying: Boolean) {
        if (editing) return
        if (canPlay) resumeVideo = videoPlaying
        editing = true
    }

    /** Returns true when the caller should restart the paused video. */
    fun leaveEditor(): Boolean {
        editing = false
        return takeResume()
    }

    fun stop(videoPlaying: Boolean) {
        if (stopped) return
        if (canPlay) resumeVideo = videoPlaying
        stopped = true
    }

    /** Returns true when the caller should restart the paused video. */
    fun start(): Boolean {
        stopped = false
        return takeResume()
    }

    /** The paused video was replaced, so there is nothing left to resume. */
    fun forgetVideo() {
        resumeVideo = false
    }

    private fun takeResume(): Boolean {
        if (!canPlay) return false
        val resume = resumeVideo
        resumeVideo = false
        return resume
    }
}

/**
 * Slider ranges and keyboard steps for the pair editor. One key press moves one progress unit:
 * 0.1° of roll or 0.1% of scale, so arrow keys can always return to the neutral value.
 */
internal data class SliderSpec(val min: Int, val max: Int, val neutral: Int, val keyStep: Int = 1) {
    fun press(progress: Int, presses: Int): Int = (progress + presses * keyStep).coerceIn(min, max)
}

internal object PairSliders {
    /** Roll in tenths of a degree. */
    val roll = SliderSpec(-50, 50, 0)
    /** Scale in tenths of a percent. */
    val scale = SliderSpec(970, 1030, 1000)
}
