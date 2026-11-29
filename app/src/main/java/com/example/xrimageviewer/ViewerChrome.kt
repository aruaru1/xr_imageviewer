package com.example.xrimageviewer

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

internal enum class ViewerAction {
    OPEN, GALLERY, MAKE_STEREO, SPACE, SETTINGS, PREVIOUS, NEXT, PLAY, RETURN_TO_EDITOR,
    RECENTER, SWAP_EYES, CLOSE,
}

/**
 * Viewer shell. Home is a short launcher; the panel viewer is content-first with a floating translucent
 * toolbar that fades after a few idle seconds (tap the picture to bring it back); Full Space shows a
 * compact translucent dock with the spatial controls.
 */
internal class ViewerChrome(
    private val context: Context,
    private val onAction: (ViewerAction) -> Unit,
    onSeek: (Int) -> Unit,
) {
    /** Light or dark base palette; glass surfaces use [glassPalette] on top of the dark one. */
    private var palette = Palette.viewer(context)

    val root = FrameLayout(context)
    val stage = FrameLayout(context).apply {
        setBackgroundColor(palette.background)
        contentDescription = null
        setOnClickListener { toggleChrome() }
    }

    // Shared pieces that move between pages.
    private val status = context.text("", R.dimen.text_footnote, palette.label).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
        visibility = View.GONE
    }
    val captions = context.text("", R.dimen.text_body, Color.WHITE).apply {
        gravity = Gravity.CENTER
        setShadowLayer(context.dp(3).toFloat(), 0f, 0f, Color.BLACK)
        setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
        background = context.roundRect(0x99000000.toInt(), context.dp(10).toFloat())
        visibility = View.GONE
    }

    // Home (tiles and the main button are restyled for glass)
    private val tiles = mutableListOf<View>()
    private lateinit var homeOpen: android.widget.Button
    private lateinit var homeTitle: TextView
    private lateinit var homeSettings: ImageView
    private lateinit var homeSubtitle: TextView
    private val home = buildHome()

    // Panel viewer
    private val title = context.text("", R.dimen.text_headline, palette.label, bold = true).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.MIDDLE
        isAccessibilityHeading = true
    }
    private val format = context.text("", R.dimen.text_caption, palette.label).apply {
        setPadding(context.dp(10), context.dp(5), context.dp(10), context.dp(5))
        background = context.roundRect(palette.fill, 999f)
    }
    private val closeButton = tool(R.drawable.ic_chevron_left, "뒤로", ViewerAction.CLOSE)
    private val topBar = context.row().apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(closeButton, LinearLayout.LayoutParams(context.dp(48), context.dp(48)).apply { marginEnd = context.dp(4) })
        setPadding(context.dp(20), context.dp(14), context.dp(20), context.dp(28))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(context.getColor(R.color.viewer_scrim), Color.TRANSPARENT))
        addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        addView(format, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(12) })
    }
    private var seeking = false
    private val seek = SeekBar(context).apply {
        contentDescription = "재생 위치"
        max = 1000
        keyProgressIncrement = 10
        minimumHeight = context.dp(40)
        progressTintList = android.content.res.ColorStateList.valueOf(palette.label)
        thumbTintList = progressTintList
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(palette.tertiary)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) { seeking = true; keepChrome() }
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                seeking = false
                onSeek(seekBar.progress)
                keepChrome()
            }
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && !seeking) { onSeek(progress); keepChrome() }
            }
        })
    }
    private val previous = tool(R.drawable.ic_skip_previous, "이전 항목", ViewerAction.PREVIOUS)
    private val play = tool(R.drawable.ic_play_arrow, "재생", ViewerAction.PLAY)
    private val next = tool(R.drawable.ic_skip_next, "다음 항목", ViewerAction.NEXT)
    private val open = tool(R.drawable.ic_photo_library, "열기", ViewerAction.OPEN)
    private val settings = tool(R.drawable.ic_tune, "보기 설정", ViewerAction.SETTINGS)
    private val divider = View(context).apply { setBackgroundColor(palette.separator) }
    private val space = context.capsule("공간 보기", palette, Emphasis.PRIMARY, R.drawable.ic_fullscreen) {
        act(ViewerAction.SPACE)
    }
    private val returnToEditor = context.capsule("편집으로 돌아가기", palette, Emphasis.PRIMARY, R.drawable.ic_edit) {
        act(ViewerAction.RETURN_TO_EDITOR)
    }
    private val toolbarRow = context.row().apply {
        gravity = Gravity.CENTER
        listOf(previous, play, next).forEach { addView(it, LinearLayout.LayoutParams(context.dp(48), context.dp(48))) }
        addView(divider, LinearLayout.LayoutParams(1, context.dp(24)).apply {
            marginStart = context.dp(8)
            marginEnd = context.dp(8)
        })
        listOf(open, settings).forEach { addView(it, LinearLayout.LayoutParams(context.dp(48), context.dp(48))) }
        addView(space, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) })
        addView(returnToEditor, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) })
    }
    private val toolbar = context.column().apply {
        setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
        background = context.roundRect(palette.chrome, context.dp(30).toFloat(), palette.separator)
        addView(seek, LinearLayout.LayoutParams(-1, -2).apply {
            marginStart = context.dp(4)
            marginEnd = context.dp(4)
        })
        addView(toolbarRow, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
    }
    private val bottomArea = context.column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(context.dp(16), 0, context.dp(16), context.dp(16))
    }
    private val panelView = FrameLayout(context)

    // Full Space dock
    private val spaceTitle = context.text("", R.dimen.text_body, palette.label, bold = true).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.MIDDLE
    }
    private val spaceFormat = context.text("", R.dimen.text_caption, palette.secondary)
    private val spacePrevious = tool(R.drawable.ic_skip_previous, "이전 항목", ViewerAction.PREVIOUS)
    private val spacePlay = tool(R.drawable.ic_play_arrow, "재생", ViewerAction.PLAY)
    private val spaceNext = tool(R.drawable.ic_skip_next, "다음 항목", ViewerAction.NEXT)
    private val spaceSettings = tool(R.drawable.ic_tune, "보기 설정", ViewerAction.SETTINGS)
    /** Each dock slider's change handler, so the −/+ steps report changes like a drag. Declared before the sliders. */
    private val sliderChanges = mutableMapOf<SeekBar, (Int) -> Unit>()

    /** Picture scale or distance chosen on the dock; the other value is null. */
    var onSpacePlacement: (scale: Float?, distance: Float?) -> Unit = { _, _ -> }

    /** Called when the dock's position in the panel changes, so the picture can rest just above it. */
    var onSpaceDockMoved: () -> Unit = {}
    private val sizeLabel = context.text("크기", R.dimen.text_footnote, palette.secondary)
    private val sizeValue = context.text("", R.dimen.text_footnote, palette.label)
    private val size = placementSlider("공간 화면 크기", SpaceLayout.scaleSteps) { progress ->
        val scale = SpaceLayout.progressToScale(progress)
        sizeValue.text = SpaceLayout.scaleLabel(scale)
        onSpacePlacement(scale, null)
    }
    /** Zoom inside the picture chosen on the dock slider. */
    var onSpaceZoom: (Float) -> Unit = {}
    private val zoomLabel = context.text("확대", R.dimen.text_footnote, palette.secondary)
    private val zoomValue = context.text("", R.dimen.text_footnote, palette.label)
    private val zoom = placementSlider("사진 확대", ZoomState.ZOOM_STEPS) { progress ->
        val value = ZoomState.progressToZoom(progress)
        zoomValue.text = ZoomState.label(value)
        onSpaceZoom(value)
    }
    private val zoomRow by lazy { placementRow(zoomLabel, zoomValue, zoom) }
    private val zoomHint = context.text("확대한 뒤 사진을 잡고 끌면 이동 · 두 손으로 벌리면 확대 · 두 번 누르면 원래대로",
        R.dimen.text_caption, palette.secondary)

    /** Shows the zoom chosen by hand gestures on the dock slider. */
    fun showZoom(value: Float) {
        zoom.progress = ZoomState.zoomToProgress(value)
        zoomValue.text = ZoomState.label(value)
    }
    private val distanceLabel = context.text("거리", R.dimen.text_footnote, palette.secondary)
    private val distanceValue = context.text("", R.dimen.text_footnote, palette.label)
    private val distance = placementSlider("공간 화면 거리", SpaceLayout.distanceSteps) { progress ->
        val metres = SpaceLayout.progressToDistance(progress)
        distanceValue.text = SpaceLayout.distanceLabel(metres)
        onSpacePlacement(null, metres)
    }

    private fun placementSlider(description: String, steps: Int, changed: (Int) -> Unit) = SeekBar(context).apply {
        contentDescription = description
        max = steps
        keyProgressIncrement = 1
        styleLarge(palette)
        sliderChanges[this] = changed
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) = keepChrome()
            override fun onStopTrackingTouch(seekBar: SeekBar) = keepChrome()
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) { changed(progress); keepChrome() }
            }
        })
    }

    private fun placementRow(label: TextView, value: TextView, slider: SeekBar) = context.row().apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(label, LinearLayout.LayoutParams(context.dp(36), -2))
        addView(context.stepperRow(slider, palette, slider.contentDescription.toString()) { progress ->
            sliderChanges[slider]?.invoke(progress)
            keepChrome()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(value.apply { gravity = Gravity.END }, LinearLayout.LayoutParams(context.dp(52), -2))
    }
    private val recenter = context.capsule("중심 맞추기", palette, Emphasis.PLAIN, R.drawable.ic_center_focus_strong) {
        act(ViewerAction.RECENTER)
    }
    private val swapEyes = context.capsule("눈 순서 전환", palette, Emphasis.PLAIN, R.drawable.ic_swap_horiz) {
        act(ViewerAction.SWAP_EYES)
    }
    private val spaceReturnToEditor = context.capsule("편집으로 돌아가기", palette, Emphasis.PRIMARY, R.drawable.ic_edit) {
        act(ViewerAction.RETURN_TO_EDITOR)
    }
    private val leaveSpace = context.capsule("패널로 돌아가기", palette, Emphasis.TINTED, R.drawable.ic_fullscreen_exit) {
        act(ViewerAction.SPACE)
    }
    private val spaceSizeGroup = context.column().apply {
        addView(placementRow(sizeLabel, sizeValue, size), LinearLayout.LayoutParams(-1, -2))
        addView(placementRow(distanceLabel, distanceValue, distance), LinearLayout.LayoutParams(-1, -2))
        addView(zoomRow, LinearLayout.LayoutParams(-1, -2))
        addView(zoomHint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(2) })
    }
    private val spaceTools = context.row().apply {
        addView(recenter, LinearLayout.LayoutParams(0, -2, 1f))
        addView(swapEyes, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = context.dp(8) })
    }
    private val spaceTransport = context.row().apply {
        gravity = Gravity.CENTER
        listOf(spacePrevious, spacePlay, spaceNext).forEach { addView(it, LinearLayout.LayoutParams(context.dp(48), context.dp(48))) }
    }
    private val spaceStatus = FrameLayout(context)
    /** Holds the SBS editor's fine-adjust sliders while a pair is previewed in Full Space. */
    private val pairAdjust = FrameLayout(context).apply { visibility = View.GONE }

    /** While the fine-adjust sliders are open, size, distance and zoom step aside so the dock fits the panel. */
    private var pairAdjustOpen = false

    /** Shows [panel] (from the SBS editor) in the Full Space dock, or removes it with null. */
    fun setPairAdjust(panel: View?) {
        pairAdjust.removeAllViews()
        pairAdjust.visibility = if (panel == null) View.GONE else View.VISIBLE
        pairAdjustOpen = false
        applyPairAdjustRoom()
        if (panel == null) return
        // Collapsed by default so the dock stays short enough to sit under the picture.
        panel.visibility = View.GONE
        lateinit var toggle: TextView
        toggle = context.capsule("세부 조정 열기", palette, Emphasis.PLAIN, R.drawable.ic_tune) {
            val opening = panel.visibility != View.VISIBLE
            panel.visibility = if (opening) View.VISIBLE else View.GONE
            toggle.text = if (opening) "세부 조정 닫기" else "세부 조정 열기"
            pairAdjustOpen = opening
            applyPairAdjustRoom()
        }
        pairAdjust.addView(context.column().apply {
            addView(toggle, LinearLayout.LayoutParams(-1, -2))
            addView(panel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
        }, FrameLayout.LayoutParams(-1, -2))
    }

    private var placementShown = false

    private fun applyPairAdjustRoom() {
        spaceSizeGroup.visibility = if (placementShown && !pairAdjustOpen) View.VISIBLE else View.GONE
        spaceTools.visibility = if (recenter.visibility == View.VISIBLE && !pairAdjustOpen) View.VISIBLE else View.GONE
    }

    /** Top edge of the Full Space dock inside the panel, in pixels; null until it is laid out. */
    fun spaceDockTop(): Int? = spaceDock.takeIf { page == Page.SPACE && it.height > 0 && it.parent != null }?.top

    private val spaceDock = context.column().apply {
        addOnLayoutChangeListener { view, _, top, _, _, _, oldTop, _, _ -> if (top != oldTop) view.post { onSpaceDockMoved() } }
        setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(16))
        background = context.roundRect(palette.chrome, context.px(R.dimen.radius_sheet).toFloat(), palette.separator)
        addView(context.row().apply {
            addView(context.column().apply {
                addView(spaceTitle)
                addView(spaceFormat, LinearLayout.LayoutParams(-2, -2).apply { topMargin = context.dp(2) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(spaceSettings, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
        })
        addView(spaceTransport, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(4) })
        addView(spaceSizeGroup, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
        addView(spaceTools, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
        addView(pairAdjust, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
        addView(context.row().apply {
            addView(spaceReturnToEditor, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(8) })
            addView(leaveSpace, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
        addView(spaceStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
    }

    private enum class Page { HOME, PANEL, SPACE }
    private var page: Page? = null
    private var chromeVisible = true
    private var hasVideo = false
    private val hideChrome = Runnable { setChromeVisible(false) }
    private val clearStatus = Runnable { report("") }
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)

    fun show(
        mediaTitle: String?,
        video: Boolean,
        spaceAvailable: Boolean,
        spaceRequested: Boolean,
        inSpace: Boolean,
        formatLabel: String = "",
        editingPair: Boolean = false,
        navigation: Navigation = Navigation.NONE,
        spaceControls: SpaceControls? = null,
    ) {
        val hasMedia = mediaTitle != null
        val name = mediaTitle.orEmpty().ifBlank { "미디어" }
        hasVideo = video
        title.text = name
        spaceTitle.text = name
        format.text = formatLabel
        format.visibility = if (formatLabel.isBlank()) View.GONE else View.VISIBLE
        spaceFormat.text = formatLabel
        spaceFormat.visibility = format.visibility

        // Toolbar contents
        val navigate = navigation.visible && !editingPair
        for ((button, enabled) in listOf(previous to navigation.previous, next to navigation.next,
            spacePrevious to navigation.previous, spaceNext to navigation.next)) {
            button.visibility = if (navigate) View.VISIBLE else View.GONE
            button.isEnabled = enabled
            button.alpha = if (enabled) 1f else 0.35f
        }
        play.visibility = if (video) View.VISIBLE else View.GONE
        spacePlay.visibility = play.visibility
        seek.visibility = play.visibility
        val leading = navigate || video
        divider.visibility = if (leading) View.VISIBLE else View.GONE
        open.visibility = if (editingPair) View.GONE else View.VISIBLE
        settings.visibility = open.visibility
        spaceSettings.visibility = open.visibility
        space.visibility = if (spaceAvailable && !editingPair) View.VISIBLE else View.GONE
        space.text = if (spaceRequested) "공간 열기 취소" else "공간 보기"
        returnToEditor.visibility = if (editingPair) View.VISIBLE else View.GONE
        spaceTransport.visibility = if (navigate || video) View.VISIBLE else View.GONE

        // Full Space dock
        // The SBS preview keeps size and distance; eye order is changed in the editor instead.
        val tools = spaceControls.takeIf { inSpace }
        placementShown = tools?.placement != null
        tools?.placement?.let { placement ->
            size.progress = SpaceLayout.scaleToProgress(placement.scale)
            sizeValue.text = SpaceLayout.scaleLabel(placement.scale)
            distance.progress = SpaceLayout.distanceToProgress(placement.distance)
            distanceValue.text = SpaceLayout.distanceLabel(placement.distance)
            val zoomable = placement.zoom != null
            zoomRow.visibility = if (zoomable) View.VISIBLE else View.GONE
            zoomHint.visibility = zoomRow.visibility
            placement.zoom?.let(::showZoom)
        }
        recenter.visibility = if (tools == null) View.GONE else View.VISIBLE
        swapEyes.visibility = if (tools?.reversed == null || editingPair) View.GONE else View.VISIBLE
        swapEyes.text = if (tools?.reversed == true) "눈 순서 복원" else "눈 순서 전환"
        applyPairAdjustRoom()
        spaceReturnToEditor.visibility = if (editingPair) View.VISIBLE else View.GONE

        val nextPage = when {
            inSpace -> Page.SPACE
            hasMedia -> Page.PANEL
            else -> Page.HOME
        }
        if (page != nextPage) {
            page = nextPage
            root.removeAllViews()
            (status.parent as? ViewGroup)?.removeView(status)
            applyPageBackground()
            when (nextPage) {
                Page.HOME -> {
                    root.addView(home, FrameLayout.LayoutParams(-1, -1))
                    homeStatus.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
                    status.background = null
                    status.setTextColor(palette.secondary)
                }
                Page.PANEL -> {
                    root.addView(panelView, FrameLayout.LayoutParams(-1, -1))
                    // Above the toolbar, out of the middle of the picture.
                    bottomArea.addView(status, 0, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = context.dp(10) })
                    status.background = statusSurface()
                    status.setTextColor(palette.label)
                }
                Page.SPACE -> {
                    root.addView(spaceDock, FrameLayout.LayoutParams(context.dp(420), -2,
                        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = context.dp(8) })
                    spaceStatus.addView(status, FrameLayout.LayoutParams(-1, -2))
                    status.background = null
                    status.setTextColor(palette.secondary)
                }
            }
            setChromeVisible(true)
            contentChanged()
        }
        keepChrome()
    }

    // Glass ----------------------------------------------------------------------------------------

    /** True while the app uses the glass theme. */
    var glass = false
        private set

    /** What glass surfaces sample: the photo on the panel stage, or the ambient field on Home. */
    private val stageBackdrop = Backdrop()
    private val homeBackdrop = Backdrop()
    private val auroraDark: android.graphics.Bitmap by lazy { Backdrop.aurora() }
    private val auroraLight: android.graphics.Bitmap by lazy { Backdrop.aurora(light = true) }
    private val aurora: android.graphics.Bitmap get() = if (GlassStyle.lightTheme) auroraLight else auroraDark
    private var glassPalette = Palette.glass(context)

    /** The backdrop for sheets opened over the current page; none in Full Space. */
    val sheetBackdrop: Backdrop?
        get() = when (page) {
            Page.HOME -> homeBackdrop
            Page.PANEL -> stageBackdrop
            else -> null
        }

    private val captureStage = object : Runnable {
        override fun run() {
            if (!glass || page != Page.PANEL) return
            stageBackdrop.capture(stage)
            // The snapshot only feeds sheets and the light/dark text choice; video refreshes it twice a second.
            if (hasVideo) root.postDelayed(this, 500)
        }
    }

    /** While video plays under glass, redraw the live glass about 30 times a second. */
    private val liveFrames = object : android.view.Choreographer.FrameCallback {
        private var odd = false
        override fun doFrame(frameTimeNanos: Long) {
            if (!glass || page != Page.PANEL || !hasVideo) return
            odd = !odd
            if (odd && chromeVisible) stageBackdrop.invalidateHosts()
            android.view.Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** Applies a resolved theme (light, dark or glass) to every viewer surface, without rebuilding views. */
    fun applyTheme(theme: AppTheme) {
        val enabled = theme.isGlass
        GlassStyle.lightTheme = theme == AppTheme.GLASS_LIGHT
        glassPalette = if (theme == AppTheme.GLASS_LIGHT) Palette.glassLight(context) else Palette.glass(context)
        palette = if (theme.isLight) Palette.light(context) else Palette.viewer(context)
        applyPageBackground()
        if (glass != enabled) {
            glass = enabled
            stageBackdrop.liveSource = stage.takeIf { enabled }
            if (enabled) GlassLight.start(context) else {
                GlassLight.stop()
                stageBackdrop.clear()
            }
        }
        restyle()
        contentChanged()
    }

    /** Pauses or resumes the tilt-following light with the activity. */
    fun setVisible(visible: Boolean) {
        if (visible && glass) GlassLight.start(context) else GlassLight.stop()
    }

    /** The picture on the stage changed or moved: refresh the backdrop shortly, after layout settles. */
    fun contentChanged() {
        root.removeCallbacks(captureStage)
        if (glass && page == Page.PANEL) {
            root.postDelayed(captureStage, 150)
            android.view.Choreographer.getInstance().removeFrameCallback(liveFrames)
            if (hasVideo) android.view.Choreographer.getInstance().postFrameCallback(liveFrames)
        }
    }

    private fun surface(
        view: View, radius: Float, backdrop: Backdrop? = stageBackdrop,
        style: GlassStyle = GlassStyle.CONTROL, onTone: ((Boolean) -> Unit)? = null,
    ): android.graphics.drawable.Drawable =
        if (glass) GlassDrawable(view, backdrop, radius, style, onTone)
        else context.roundRect(palette.chrome, radius, palette.separator.takeIf { radius < 999f } ?: 0)

    /** Over bright content the clear glass keeps its light tint and switches text and icons to dark. */
    private fun toolbarTone(light: Boolean) {
        val ink = if (light) 0xFF15181D.toInt() else palette.label
        for (button in listOf(previous, play, next, open, settings)) button.drawable?.setTint(ink)
        divider.setBackgroundColor(if (light) 0x33000000 else palette.separator)
    }

    private fun statusSurface() = surface(status, 999f, style = GlassStyle.LABEL, onTone = { light ->
        status.setTextColor(if (light) 0xFF15181D.toInt() else palette.label)
    })

    private fun applyPageBackground() {
        when (page) {
            Page.SPACE -> root.background = null
            Page.HOME -> if (glass) {
                root.background = android.graphics.drawable.BitmapDrawable(context.resources, aurora).apply { setFilterBitmap(true) }
                homeBackdrop.set(aurora, root)
            } else root.setBackgroundColor(palette.background)
            else -> root.setBackgroundColor(palette.background)
        }
    }

    private fun restyle() {
        val p = if (glass) glassPalette else palette
        applyPageBackground()
        stage.setBackgroundColor(palette.background)
        topBar.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(palette.scrim, Color.TRANSPARENT))
        for (view in listOf(title, spaceTitle, homeTitle)) view.setTextColor(p.label)
        for (view in listOf(spaceFormat, sizeLabel, distanceLabel, zoomLabel, zoomHint, homeSubtitle)) view.setTextColor(p.secondary)
        for (view in listOf(sizeValue, distanceValue, zoomValue)) view.setTextColor(p.label)
        for (tile in tiles) {
            ((tile as ViewGroup).getChildAt(0) as? ImageView)?.drawable?.setTint(p.accent)
            (tile.getChildAt(1) as? TextView)?.setTextColor(p.label)
            (tile.getChildAt(2) as? TextView)?.setTextColor(p.secondary)
        }
        for (tool in listOf(spacePrevious, spacePlay, spaceNext, spaceSettings, homeSettings, closeButton)) tool.drawable?.setTint(p.label)
        // "‹ 뒤로" floats over the photo like the toolbar: a glass lens in glass themes, a soft fill otherwise.
        closeButton.background = if (glass) surface(closeButton, 999f, onTone = { light ->
            closeButton.drawable?.setTint(if (light) 0xFF15181D.toInt() else glassPalette.label)
        }) else context.roundRect(palette.chrome, 999f)
        spaceDock.recolorSteppers(p)
        seek.progressTintList = android.content.res.ColorStateList.valueOf(p.label)
        seek.thumbTintList = seek.progressTintList
        seek.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(p.tertiary)
        for (slider in listOf(size, distance, zoom)) slider.styleLarge(p)
        status.setTextColor(if (page == Page.PANEL) p.label else p.secondary)
        format.background = if (glass) surface(format, 999f, style = GlassStyle.LABEL, onTone = { light ->
            format.setTextColor(if (light) 0xFF15181D.toInt() else palette.label)
        }) else context.roundRect(palette.fill, 999f)
        if (!glass) format.setTextColor(palette.label)
        toolbar.background = surface(toolbar, context.dp(30).toFloat(), onTone = ::toolbarTone)
        if (!glass) toolbarTone(false)
        if (page == Page.PANEL) status.background = statusSurface()
        spaceDock.background = surface(spaceDock, context.px(R.dimen.radius_sheet).toFloat(), null, GlassStyle.PANEL)
        val tileRadius = context.px(R.dimen.radius_card).toFloat()
        for (tile in tiles) tile.background = if (glass) GlassDrawable(tile, homeBackdrop, tileRadius, GlassStyle.PANEL)
            else context.capsuleBackground(palette.copy(fill = palette.surface), Emphasis.PLAIN, tileRadius)
        homeOpen.applyCapsule(p, Emphasis.PRIMARY, R.drawable.ic_photo_library)
        space.applyCapsule(p, Emphasis.PRIMARY, R.drawable.ic_fullscreen)
        returnToEditor.applyCapsule(p, Emphasis.PRIMARY, R.drawable.ic_edit)
        spaceReturnToEditor.applyCapsule(p, Emphasis.PRIMARY, R.drawable.ic_edit)
        leaveSpace.applyCapsule(p, Emphasis.TINTED, R.drawable.ic_fullscreen_exit)
        recenter.applyCapsule(p, Emphasis.PLAIN, R.drawable.ic_center_focus_strong)
        swapEyes.applyCapsule(p, Emphasis.PLAIN, R.drawable.ic_swap_horiz)
        root.invalidate()
    }

    fun report(message: String) {
        root.removeCallbacks(clearStatus)
        status.text = message
        status.visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        // Progress messages ("…") stay until replaced; results fade after a few seconds.
        if (message.isNotBlank() && !message.endsWith("…")) root.postDelayed(clearStatus, 5_000)
    }

    fun playback(label: String, seekable: Boolean) {
        val playing = label == "일시정지"
        val iconId = when (label) {
            "일시정지" -> R.drawable.ic_pause
            "다시 재생" -> R.drawable.ic_replay
            else -> R.drawable.ic_play_arrow
        }
        for (button in listOf(play, spacePlay)) {
            button.setImageDrawable(context.icon(iconId, palette.label))
            button.contentDescription = label
        }
        seek.isEnabled = seekable
        if (!playing) setChromeVisible(true)
        keepChrome()
    }

    fun progress(percent: Int) {
        if (!seeking) seek.progress = percent
    }

    private fun act(action: ViewerAction) {
        keepChrome()
        onAction(action)
    }

    private fun tool(iconId: Int, description: String, action: ViewerAction) =
        context.iconButton(iconId, description, palette) { act(action) }

    private fun toggleChrome() {
        if (page != Page.PANEL) return
        setChromeVisible(!chromeVisible)
        keepChrome()
    }

    /** Restarts the idle timer. The panel toolbar fades only while a picture is on screen. */
    private fun keepChrome() {
        root.removeCallbacks(hideChrome)
        val canHide = page == Page.PANEL && !seeking && !accessibility.isTouchExplorationEnabled
        if (canHide && chromeVisible) root.postDelayed(hideChrome, if (hasVideo) 3_000 else 4_000)
    }

    private fun setChromeVisible(visible: Boolean) {
        if (visible == chromeVisible && (topBar.visibility == View.VISIBLE) == visible) return
        chromeVisible = visible
        for (view in listOf(topBar, toolbar)) {
            view.animate().cancel()
            if (visible) {
                view.visibility = View.VISIBLE
                view.animate().alpha(1f).setDuration(180).start()
            } else {
                view.animate().alpha(0f).setDuration(240).withEndAction { if (!chromeVisible) view.visibility = View.INVISIBLE }.start()
            }
        }
    }

    // Home -----------------------------------------------------------------------------------------

    private lateinit var homeStatus: FrameLayout

    private lateinit var homeColumn: LinearLayout

    /**
     * Keeps controls near the panel's rounded corners concentric with the corner (see [cornerInset]), so the
     * gap to the curve matches the gap to the straight edges. [radiusPx] is the XR panel's corner radius.
     */
    fun setPanelCornerRadius(radiusPx: Int) {
        val chipHalf = context.dp(14)
        topBar.setPadding(cornerInset(radiusPx, chipHalf, context.dp(20)), cornerInset(radiusPx, chipHalf, context.dp(14)),
            cornerInset(radiusPx, chipHalf, context.dp(20)), context.dp(28))
        val titleHalf = context.dp(18)
        homeColumn.setPadding(cornerInset(radiusPx, titleHalf, context.dp(28)), cornerInset(radiusPx, titleHalf, context.dp(40)),
            cornerInset(radiusPx, titleHalf, context.dp(28)), context.dp(28))
    }

    private fun buildHome(): View {
        val column = context.column().also { homeColumn = it }.apply {
            setPadding(context.dp(28), context.dp(40), context.dp(28), context.dp(28))
        }
        homeTitle = context.text("XR 미디어 뷰어", R.dimen.text_large_title, palette.label, bold = true).apply {
            isAccessibilityHeading = true
        }
        homeSettings = tool(R.drawable.ic_tune, "설정", ViewerAction.SETTINGS)
        column.addView(context.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(homeTitle, LinearLayout.LayoutParams(0, -2, 1f))
            addView(homeSettings, LinearLayout.LayoutParams(context.dp(XR_TARGET_DP), context.dp(XR_TARGET_DP)))
        })
        homeSubtitle = context.text("사진이나 영상을 열어 감상하세요.", R.dimen.text_body, palette.secondary)
        column.addView(homeSubtitle,
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = context.dp(8) })
        homeOpen = context.capsule("열기", palette, Emphasis.PRIMARY, R.drawable.ic_photo_library, large = true) {
            onAction(ViewerAction.OPEN)
        }
        column.addView(homeOpen, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(28) })
        column.addView(context.row().apply {
            addView(tile(R.drawable.ic_history, "최근 본 항목", "최근에 본 사진·영상 다시 열기", ViewerAction.GALLERY),
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(12) })
            addView(tile(R.drawable.ic_view_in_ar, "SBS 만들기", "두 장의 사진으로 입체 사진", ViewerAction.MAKE_STEREO),
                LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
        homeStatus = FrameLayout(context)
        column.addView(homeStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(16) })
        val capped = object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val max = context.dp(640)
                val width = MeasureSpec.getSize(widthMeasureSpec)
                super.onMeasure(if (width > max) MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY) else widthMeasureSpec,
                    heightMeasureSpec)
            }
        }
        capped.addView(column)
        return ScrollView(context).apply {
            isFillViewport = true
            addView(FrameLayout(context).apply {
                addView(capped, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))
            })
        }
    }

    private fun tile(iconId: Int, label: String, caption: String, action: ViewerAction) = context.column().apply {
        tiles += this
        setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(18))
        minimumHeight = context.dp(124)
        isClickable = true
        isFocusable = true
        contentDescription = "$label, $caption"
        background = context.capsuleBackground(palette.copy(fill = palette.surface), Emphasis.PLAIN,
            context.px(R.dimen.radius_card).toFloat())
        addView(ImageView(context).apply {
            setImageDrawable(context.icon(iconId, palette.accent))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(context.dp(28), context.dp(28)))
        addView(context.text(label, R.dimen.text_headline, palette.label, bold = true),
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = context.dp(20) })
        addView(context.text(caption, R.dimen.text_footnote, palette.secondary).apply { maxLines = 2 },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = context.dp(4) })
        setOnClickListener { onAction(action) }
    }

    // Runs last so every property above, including the glass state, is initialised.
    init {
        root.setBackgroundColor(palette.background)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        panelView.addView(stage, FrameLayout.LayoutParams(-1, -1))
        panelView.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        bottomArea.addView(captions, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = context.dp(12) })
        bottomArea.addView(toolbar, LinearLayout.LayoutParams(-2, -2))
        panelView.addView(bottomArea, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        stage.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) contentChanged() }
        show(null, false, false, false, false)
    }
}
