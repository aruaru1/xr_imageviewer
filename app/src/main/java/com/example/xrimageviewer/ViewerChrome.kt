package com.example.xrimageviewer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

internal enum class ViewerAction {
    OPEN, GALLERY, MAKE_STEREO, SPACE, SETTINGS, PREVIOUS, NEXT, PLAY, RETURN_TO_EDITOR,
    SIZE_SMALL, SIZE_DEFAULT, SIZE_LARGE, RECENTER, SWAP_EYES,
}

internal class ViewerChrome(
    private val context: Context,
    onAction: (ViewerAction) -> Unit,
    onSeek: (Int) -> Unit,
) {
    private val ink = Color.WHITE
    private val muted = Color.rgb(203, 213, 225)
    private val canvas = Color.rgb(23, 32, 51)
    private val stageColor = Color.rgb(17, 24, 39)
    private val accent = Color.rgb(23, 162, 164)
    private val blue = Color.rgb(37, 99, 235)

    val root = FrameLayout(context)
    val stage = FrameLayout(context).apply { setBackgroundColor(stageColor) }
    private val panel = context.column()
    private val scroll = ScrollView(context).apply {
        isFillViewport = true
        clipToPadding = false
        addView(panel)
    }
    private val heading = text("XR 미디어 뷰어", 28, ink).apply {
        setTypeface(null, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isAccessibilityHeading = true
    }
    private val format = text("", 14, muted).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val titleRow = context.row().apply {
        addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        addView(format, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(10) })
    }
    private val explanation = text("사진이나 영상을 열어 감상하세요.", 16, muted)
    private val status = text("", 14, muted).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }
    val captions = text("", 16, ink).apply { visibility = View.GONE }
    private val open = button("미디어 열기", true) { onAction(ViewerAction.OPEN) }
    private val gallery = button("갤러리") { onAction(ViewerAction.GALLERY) }
    private val pair = button("SBS 만들기") { onAction(ViewerAction.MAKE_STEREO) }
    private val settings = button("보기 설정") { onAction(ViewerAction.SETTINGS) }
    private val space = button("공간 보기") { onAction(ViewerAction.SPACE) }
    private val sources = actionRow(open, gallery)
    private val home = context.column().apply {
        addView(explanation, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(16) })
        addView(sources)
        addView(pair, LinearLayout.LayoutParams(-2, -2).apply { topMargin = context.dp(8) })
    }
    private val previous = button("이전") { onAction(ViewerAction.PREVIOUS) }
    private val next = button("다음") { onAction(ViewerAction.NEXT) }
    private val play = button("재생") { onAction(ViewerAction.PLAY) }
    private val transport = actionRow(previous, play, next)
    private var pairPreview = false
    private val reopen = button("미디어 열기") {
        onAction(if (pairPreview) ViewerAction.RETURN_TO_EDITOR else ViewerAction.OPEN)
    }
    private val viewTools = actionRow(reopen, settings, space)
    private val sizeButtons = listOf(
        button("작게") { onAction(ViewerAction.SIZE_SMALL) },
        button("기본") { onAction(ViewerAction.SIZE_DEFAULT) },
        button("크게") { onAction(ViewerAction.SIZE_LARGE) },
    ).onEach { it.contentDescription = "공간 화면 ${it.text}" }
    private val sizeRow = actionRow(*sizeButtons.toTypedArray())
    private val recenter = button("중심 맞추기") { onAction(ViewerAction.RECENTER) }
    private val swapEyes = button("눈 순서 전환") { onAction(ViewerAction.SWAP_EYES) }
    private val spaceTools = context.column().apply {
        addView(sizeRow, LinearLayout.LayoutParams(-1, -2))
        addView(actionRow(recenter, swapEyes), LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
        visibility = View.GONE
    }
    private var seeking = false
    private val seek = SeekBar(context).apply {
        contentDescription = "재생 위치"
        max = 1000
        minimumHeight = context.dp(48)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) { seeking = true }
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                seeking = false
                onSeek(seekBar.progress)
            }
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && !seeking) onSeek(progress)
            }
        })
    }
    private val viewer = context.column().apply {
        addView(stage, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = context.dp(8) })
        addView(transport)
        addView(seek, LinearLayout.LayoutParams(-1, context.dp(48)))
        addView(captions)
        addView(spaceTools, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
        addView(viewTools,LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
    }
    private enum class Page { HOME, PANEL, SPACE }
    private var page: Page? = null

    init {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        panel.setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(12))
        panel.addView(titleRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(10) })
        panel.addView(home)
        panel.addView(viewer, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
        show(null, false, false, false, false)
    }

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
        val title = if (hasMedia) mediaTitle.orEmpty().ifBlank { "미디어 뷰어" } else "XR 미디어 뷰어"
        if (heading.text.toString() != title) heading.text = title
        heading.textSize = if (hasMedia) 16f else 28f
        format.text = formatLabel
        format.visibility = if (hasMedia && formatLabel.isNotBlank()) View.VISIBLE else View.GONE
        home.visibility = if (hasMedia) View.GONE else View.VISIBLE
        viewer.visibility = if (hasMedia) View.VISIBLE else View.GONE
        stage.visibility = if (inSpace) View.GONE else View.VISIBLE
        space.visibility = if (spaceAvailable) View.VISIBLE else View.GONE
        space.text = when {
            inSpace -> "패널로 돌아가기"
            spaceRequested -> "공간 열기 취소"
            else -> "공간 보기"
        }
        play.visibility = if (video) View.VISIBLE else View.GONE
        seek.visibility = play.visibility
        pairPreview = editingPair
        previous.visibility = if (editingPair || !navigation.visible) View.GONE else View.VISIBLE
        next.visibility = previous.visibility
        setUsable(previous, navigation.previous)
        setUsable(next, navigation.next)
        transport.visibility = if (play.visibility == View.VISIBLE || previous.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        settings.visibility = if (editingPair) View.GONE else View.VISIBLE
        val tools = spaceControls.takeIf { inSpace && !editingPair }
        spaceTools.visibility = if (tools == null) View.GONE else View.VISIBLE
        sizeRow.visibility = if (tools?.sizeIndex == null) View.GONE else View.VISIBLE
        sizeButtons.forEachIndexed { index, button ->
            val selected = index == tools?.sizeIndex
            button.isSelected = selected
            button.background = buttonBackground(primary = selected)
        }
        swapEyes.visibility = if (tools?.reversed == null) View.GONE else View.VISIBLE
        swapEyes.text = if (tools?.reversed == true) "눈 순서 복원" else "눈 순서 전환"
        reopen.text = if (editingPair) "편집으로 돌아가기" else "미디어 열기"
        reopen.visibility = if (inSpace && !editingPair) View.GONE else View.VISIBLE
        val nextPage = when {
            inSpace -> Page.SPACE
            hasMedia -> Page.PANEL
            else -> Page.HOME
        }
        if (page != nextPage) {
            page = nextPage
            root.removeAllViews()
            scroll.removeView(panel)
            viewer.layoutParams = LinearLayout.LayoutParams(-1, if (inSpace) -2 else 0, if (inSpace) 0f else 1f)
            space.background = buttonBackground(primary = !inSpace)
            panel.background = if (inSpace) rounded(canvas, 0x33FFFFFF, 14) else null
            root.setBackgroundColor(if (inSpace) Color.TRANSPARENT else canvas)
            if (nextPage == Page.HOME) {
                scroll.addView(panel)
                root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
            } else {
                root.addView(panel, FrameLayout.LayoutParams(
                    if (inSpace) context.dp(368) else -1,
                    if (inSpace) -2 else -1,
                    if (inSpace) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.TOP,
                ))
            }
        }
    }

    fun report(message: String) {
        status.text = message
        status.visibility = if (message.isBlank()) View.GONE else View.VISIBLE
    }

    fun playback(label: String, seekable: Boolean) {
        play.text = label
        seek.isEnabled = seekable
    }

    fun progress(percent: Int) {
        if (!seeking) seek.progress = percent
    }

    private fun setUsable(button: Button, usable: Boolean) {
        button.isEnabled = usable
        button.alpha = if (usable) 1f else 0.4f
    }

    private fun actionRow(vararg buttons: Button) = context.row().apply {
        buttons.forEachIndexed { index, item ->
            addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (index < buttons.lastIndex) marginEnd = context.dp(8)
            })
        }
    }

    private fun text(value: String, sp: Int, color: Int) = TextView(context).apply {
        text = value
        textSize = sp.toFloat()
        setTextColor(color)
    }

    private fun button(value: String, primary: Boolean = false, click: () -> Unit) = Button(context).apply {
        text = value
        textSize = 16f
        isAllCaps = false
        minHeight = context.dp(56)
        minimumHeight = minHeight
        minWidth = 0
        minimumWidth = 0
        setPadding(context.dp(8), 0, context.dp(8), 0)
        setTextColor(ink)
        background = buttonBackground(primary)
        setOnClickListener { click() }
    }

    private fun buttonBackground(primary: Boolean): RippleDrawable {
        val fill = if (primary) blue else Color.rgb(42, 50, 67)
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(fill, accent, 8, 2))
            addState(intArrayOf(), rounded(fill, if (primary) blue else 0x33FFFFFF, 8))
        }
        return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), states, null)
    }

    private fun rounded(fill: Int, border: Int, radius: Int, stroke: Int = 1) = GradientDrawable().apply {
        setColor(fill)
        setStroke(context.dp(stroke), border)
        cornerRadius = context.dp(radius).toFloat()
    }
}
