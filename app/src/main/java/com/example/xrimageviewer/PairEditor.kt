package com.example.xrimageviewer

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.lifecycle.lifecycleScope
import com.example.stereoviewer.StereoAdjustment
import com.example.stereoviewer.StereoImages
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal class PairEditor(
    private val activity: MainActivity,
    choose: () -> Unit,
    save: () -> Unit,
    reopen: (Uri) -> Unit,
    inspect: (Bitmap) -> Unit,
    dismiss: () -> Unit,
    /** The shared app theme changed here; the viewer follows (for example into or out of glass). */
    private val themeChanged: (AppTheme) -> Unit = {},
) : LinearLayout(activity) {
    private val preferences = activity.getPreferences(0)
    private var theme = resolvedTheme()

    private fun resolvedTheme() = AppTheme.resolve(preferences.getString(AppTheme.KEY, null),
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)

    /** What the editor's glass panels sample: a blurred copy of the photos being edited. */
    val backdrop = Backdrop()
    private val auroraDark: android.graphics.Bitmap by lazy { Backdrop.aurora() }
    private val auroraLight: android.graphics.Bitmap by lazy { Backdrop.aurora(light = true) }
    private val aurora: Bitmap get() = if (theme == AppTheme.GLASS_LIGHT) auroraLight else auroraDark
    private val slots = arrayOfNulls<Bitmap>(2)
    private var selected = 0
    val selectedEye get() = selected
    private var swapped = false
    private var exported: Uri? = null
    private var io: Job? = null
    private var render: Job? = null
    private var alignment: Job? = null
    private var previewBitmap: Bitmap? = null
    private val title = activity.label("SBS 사진 만들기", 24).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        isAccessibilityHeading = true
    }
    private val status = activity.label("왼쪽과 오른쪽 원본 사진을 선택하세요.", 14).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val geometry = activity.label("", 14).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }
    private val preview = PairPhotos(activity).apply {
        contentDescription = "왼쪽·오른쪽 합성 미리보기"
    }
    private val eyeLabels = listOf("왼쪽 눈", "오른쪽 눈").map { activity.label(it, 14) }
    private val xValue = activity.label("0 px", 14)
    private val yValue = activity.label("0 px", 14)
    private val rollValue = activity.label("0.0°", 14)
    private val scaleValue = activity.label("100.0%", 14)
    private val x = slider("가로 기준")
    private val y = slider("세로 이동")
    private val roll = slider("회전", PairSliders.roll)
    private val scale = slider("배율", PairSliders.scale)
    private val leftButton = activity.action("왼쪽 사진 열기") { selected = 0; updateTrayTitle(); choose() }
    private val rightButton = activity.action("오른쪽 사진 열기") { selected = 1; updateTrayTitle(); choose() }
    private val swapButton = activity.action("좌우 바꾸기") { swapped = !swapped; renderChanged() }
    private val autoButton = activity.action("자동 정렬") { startAlignment() }
    private val resetButton = activity.action("보정 초기화") {
        cancelAlignment()
        setAdjustment(StereoAdjustment())
        status.text = "보정을 초기화했습니다."
        renderChanged()
    }
    private val saveButton = activity.action("JPEG 저장", onClick = save)
    private val inspectButton = activity.action("입체 미리보기", true) { previewBitmap?.let(inspect) }
    private val reopenButton = activity.action("저장본 열기") { exported?.let(reopen) }
    private val backButton = activity.action("", onClick = dismiss).apply { contentDescription = "편집 닫기" }

    // Photos imported from Google Photos: tap one to put it into the eye that is next.
    private val trayTitle = activity.label("", 13)
    private val trayRow = LinearLayout(activity).apply { orientation = HORIZONTAL }
    private val tray = activity.column().apply {
        visibility = View.GONE
        addView(trayTitle, LayoutParams(-1, -2).apply { bottomMargin = activity.dp(6) })
        addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(trayRow)
        }, LayoutParams(-1, -2))
    }
    private var trayFiles: List<File> = emptyList()
    private var trayJob: Job? = null
    private val themeButton = activity.action("", onClick = { chooseTheme() }).apply { contentDescription = "테마" }
    /** Leading icons for the capsule buttons; null keeps a text-only button. */
    private val buttonIcons = mapOf(
        backButton to R.drawable.ic_chevron_left, themeButton to R.drawable.ic_palette,
        leftButton to R.drawable.ic_add_photo_alternate, rightButton to R.drawable.ic_add_photo_alternate,
        swapButton to R.drawable.ic_swap_horiz, saveButton to R.drawable.ic_download,
        inspectButton to R.drawable.ic_view_in_ar, reopenButton to R.drawable.ic_image,
        autoButton to R.drawable.ic_auto_fix_high, resetButton to R.drawable.ic_restart_alt,
    )
    private val card = activity.column()
    private val dock = activity.column()
    private val upperActions = activity.row()
    private val lowerActions = activity.row()
    private var dockColumns = 0
    private val fineNames = listOf("가로 기준", "세로 이동", "회전", "배율").map { activity.label(it, 14) }
    /** Says which photo the sliders move: the right one is fitted to the left, which stays fixed. */
    private val fineCaption = activity.label(ADJUST_CAPTION, 13)
    private val fineControls = activity.column().apply {
        addView(fineCaption, LayoutParams(-1, -2).apply { bottomMargin = activity.dp(6) })
        listOf(xValue to this@PairEditor.x, yValue to this@PairEditor.y, rollValue to roll, scaleValue to scale)
            .forEachIndexed { index, (value, slider) ->
                addView(activity.row().apply {
                    setPadding(activity.dp(8), 0, activity.dp(8), 0)
                    addView(fineNames[index], LayoutParams(0, -2, 1f))
                    addView(value, LayoutParams(-2, -2))
                })
                addView(activity.stepperRow(slider, palette, fineNames[index].text.toString()) { userAdjusted() })
            }
        addView(buttonRow(autoButton, resetButton), LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        visibility = View.GONE
    }
    private val fineButton = activity.action("세부 조정") {
        val opening = fineControls.visibility != View.VISIBLE
        fineControls.visibility = if (opening) View.VISIBLE else View.GONE
        fineButtonText(opening)
        eyeLabels[1].text = if (opening) "오른쪽 눈 · 조정 대상" else "오른쪽 눈"
        applyTheme()
    }

    init {
        orientation = VERTICAL
        setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(12))
        card.setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(16))
        card.addView(activity.row().apply {
            addView(backButton, LayoutParams(-2, -2))
            addView(title, LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(12) })
            addView(themeButton, LayoutParams(-2, -2))
        })
        card.addView(status)
        card.addView(geometry)
        card.addView(FrameLayout(activity).apply {
            addView(preview, FrameLayout.LayoutParams(-1, -2))
            addView(activity.row().apply {
                eyeLabels.forEach { label ->
                    val slot = FrameLayout(activity)
                    slot.addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.TOP))
                    addView(slot, LayoutParams(0, -2, 1f))
                }
                setPadding(activity.dp(15), activity.dp(12), 0, 0)
            }, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        }, LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        card.addView(buttonRow(leftButton, rightButton), LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        card.addView(tray, LayoutParams(-1, -2).apply { topMargin = activity.dp(12) })
        addView(card, LayoutParams(-1, -2))
        dock.setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
        dock.addView(upperActions, LayoutParams(-1, -2))
        dock.addView(lowerActions, LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        dock.addView(reopenButton, LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
        fineControls.setPadding(activity.dp(8), activity.dp(8), activity.dp(8), 0)
        dock.addView(fineControls, LayoutParams(-1, -2))
        addView(dock, LayoutParams(-1, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = activity.dp(12)
        })
        applyTheme()
        updateControls()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = View.MeasureSpec.getSize(widthMeasureSpec)
        val width = available - paddingLeft - paddingRight
        dock.layoutParams.width = minOf(width.coerceAtLeast(0), activity.dp(600))
        val columns = if (available < activity.dp(480)) 2 else 4
        var focusedAction: View? = null
        if (columns != dockColumns) {
            val buttons = listOf(fineButton, swapButton, saveButton, inspectButton)
            focusedAction = upperActions.findFocus() ?: lowerActions.findFocus()
            upperActions.removeAllViews()
            lowerActions.removeAllViews()
            putButtons(upperActions, buttons.take(columns))
            putButtons(lowerActions, buttons.drop(columns))
            lowerActions.visibility = if (columns == 2) View.VISIBLE else View.GONE
            dockColumns = columns
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        focusedAction?.requestFocus()
    }

    private fun buttonRow(vararg buttons: Button) = activity.row().apply {
        putButtons(this, buttons.toList())
    }

    private fun putButtons(row: LinearLayout, buttons: List<Button>) {
        buttons.forEachIndexed { index, button ->
            row.addView(button, LayoutParams(0, -2, 1f).apply {
                if (index != buttons.lastIndex) marginEnd = activity.dp(8)
            })
        }
    }

    private fun isGlass() = theme.isGlass

    private fun isDark() = theme == AppTheme.DARK || theme == AppTheme.GLASS

    /** Dialogs opened from the editor follow its light/dark/system choice instead of the dark viewer. */
    fun dialogContext(): Context = ContextThemeWrapper(activity,
        if (isDark()) R.style.Theme_XrImageViewer_Dialog_EditorDark else R.style.Theme_XrImageViewer_Dialog_EditorLight)

    /** The editor's current Spatial Daylight palette, for sheets opened from it. */
    val palette: Palette get() = when (theme) {
        AppTheme.GLASS -> Palette.glass(activity)
        AppTheme.GLASS_LIGHT -> Palette.glassLight(activity)
        else -> Palette.editor(activity, isDark())
    }

    /** True when closing would throw away loaded photos or adjustments that are not in a saved JPEG. */
    val needsCloseConfirmation: Boolean
        get() = needsDiscardConfirmation(slots.count { it != null }, exported != null)

    private fun chooseTheme() {
        Sheet.show(activity, palette, "테마", listOf(SheetSection("앱 전체에 적용됩니다.",
            AppTheme.choices.map { option ->
                SheetItem(option.title, R.drawable.ic_palette, trailing = if (option == theme) "사용 중" else null) {
                    theme = option
                    preferences.edit().putString(AppTheme.KEY, theme.name).apply()
                    applyTheme()
                    themeChanged(theme)
                }
            })))
    }

    fun applyTheme() {
        theme = resolvedTheme()
        val colors = palette
        val dark = isDark()
        val matte = activity.getColor(if (dark) R.color.editor_dark_matte else R.color.editor_light_matte)
        if (isGlass()) {
            refreshBackdrop()
            card.background = GlassDrawable(card, backdrop, activity.dp(28).toFloat(), GlassStyle.PANEL)
            dock.background = GlassDrawable(dock, backdrop, activity.dp(26).toFloat(), GlassStyle.PANEL)
            preview.background = rounded(0x1FFFFFFF, 0, 20)
        } else {
            background = null
            backdrop.clear()
            card.background = rounded(colors.surface, 0, 28)
            dock.background = rounded(colors.background, colors.separator, 26)
            preview.background = rounded(matte, 0, 20)
        }
        title.setTextColor(colors.label)
        for (label in listOf(status, geometry, trayTitle, fineCaption) + fineNames) label.setTextColor(colors.secondary)
        for (label in listOf(xValue, yValue, rollValue, scaleValue)) label.setTextColor(colors.label)
        for (label in eyeLabels) {
            label.setTextColor(colors.label)
            label.textSize = 13f
            label.background = activity.roundRect(when (theme) {
                AppTheme.GLASS -> 0x8C0D131D.toInt()
                AppTheme.GLASS_LIGHT -> 0xD9F4F6F9.toInt()
                else -> colors.surface
            }, 999f)
            label.setPadding(activity.dp(10), activity.dp(4), activity.dp(10), activity.dp(4))
        }
        recolorSteppers(colors)
        for (index in 0 until trayRow.childCount) {
            val cell = trayRow.getChildAt(index) as? LinearLayout ?: continue
            (cell.getChildAt(0) as? ImageView)?.background = activity.roundRect(colors.fill, activity.dp(12).toFloat())
            (cell.getChildAt(1) as? android.widget.TextView)?.setTextColor(colors.accent)
        }
        for (slider in listOf(x, y, roll, scale)) {
            slider.styleLarge(colors)
            slider.progressTintList = ColorStateList.valueOf(colors.focus)
            slider.thumbTintList = ColorStateList.valueOf(colors.focus)
            slider.progressBackgroundTintList = ColorStateList.valueOf(colors.separator)
        }
        val fineOpen = fineControls.visibility == View.VISIBLE
        for (button in listOf(backButton, themeButton, leftButton, rightButton, swapButton, autoButton,
            resetButton, fineButton, saveButton, inspectButton, reopenButton)) {
            val emphasis = when {
                button === inspectButton -> Emphasis.PRIMARY
                button === fineButton && fineOpen -> Emphasis.TINTED
                else -> Emphasis.PLAIN
            }
            val icon = if (button === fineButton) R.drawable.ic_tune else buttonIcons[button]
            button.applyCapsule(colors, emphasis, icon)
            val iconOnly = button === backButton || button === themeButton
            button.minHeight = activity.dp(52)
            button.minimumHeight = button.minHeight
            button.minWidth = activity.dp(52)
            button.minimumWidth = button.minWidth
            button.setPadding(activity.dp(if (iconOnly) 14 else 12), 0, activity.dp(if (iconOnly) 14 else 12), 0)
            if (iconOnly) button.compoundDrawablePadding = 0
        }
    }

    /**
     * Glass only: a blurred, darkened copy of the current photos fills the editor behind its panels,
     * so they have something to refract. Refreshed when the photos or the preview change.
     */
    private fun refreshBackdrop() {
        if (!isGlass()) return
        if (width == 0 || height == 0) {
            post { refreshBackdrop() }
            return
        }
        val picture = previewBitmap ?: slots[0] ?: slots[1]
        if (picture != null) backdrop.ambient(this, picture) else backdrop.set(aurora, this)
        background = backdrop.bitmap?.let { bitmap ->
            androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(resources, bitmap).apply {
                cornerRadius = activity.dp(32).toFloat()
                setAntiAlias(true)
                paint.isFilterBitmap = true
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (isGlass()) refreshBackdrop()
    }

    private fun rounded(fill: Int, stroke: Int, radius: Int, strokeWidth: Int = 1) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = activity.dp(radius).toFloat()
        if (stroke != 0) setStroke(activity.dp(strokeWidth), stroke)
    }

    private fun fineButtonText(opening: Boolean) {
        fineButton.isSelected = opening
        if (Build.VERSION.SDK_INT >= 30) fineButton.stateDescription = if (opening) "펼침" else "접힘"
    }

    private fun slider(name: String, spec: SliderSpec? = null) = SeekBar(activity).apply {
        contentDescription = name
        minimumHeight = activity.dp(48)
        if (spec != null) {
            // SeekBar recalculates the key step to about 1/20 of the range when min or max changes
            // (0.8° for roll, 5.2% for scale), which overshoots and cannot return to neutral.
            max = spec.max
            min = spec.min
            progress = spec.neutral
            keyProgressIncrement = spec.keyStep
        }
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) userAdjusted()
            }
        })
    }

    /** A slider moved by the user (drag, tap or −/+): manual adjustment replaces the automatic one. */
    private fun userAdjusted() {
        cancelAlignment()
        if (status.text.toString() != "수동 조정") status.text = "수동 조정"
        renderChanged()
    }

    private fun updateControls() {
        val ready = slots.all { it != null }
        val idle = io?.isActive != true
        val aligning = alignment?.isActive == true
        for (slider in listOf(x, y, roll, scale)) slider.isEnabled = ready && idle
        leftButton.isEnabled = idle
        rightButton.isEnabled = idle
        swapButton.isEnabled = ready && idle
        autoButton.isEnabled = ready && idle && !aligning
        resetButton.isEnabled = ready && idle
        fineButton.isEnabled = ready
        saveButton.isEnabled = ready && previewBitmap != null && render?.isActive != true && idle && !aligning
        inspectButton.isEnabled = saveButton.isEnabled
        reopenButton.visibility = if (exported == null) View.GONE else View.VISIBLE
        reopenButton.isEnabled = idle
    }

    fun load(uri: Uri) = load(selected, reader(uri))

    /** Loads a shared photo into one eye (0 = left, 1 = right). */
    fun load(eye: Int, uri: Uri) = load(eye, reader(uri))

    /** Loads both originals at once, for example two photos shared from another app. */
    fun loadPair(left: Uri, right: Uri) = load(mapOf(0 to reader(left), 1 to reader(right)))

    fun load(eye: Int, read: () -> Bitmap) = load(mapOf(eye to read))

    private fun reader(uri: Uri): () -> Bitmap = {
        StereoImages.decode(ImageDecoder.createSource(activity.contentResolver, uri), maxEdge = 2048)
    }

    private fun load(reads: Map<Int, () -> Bitmap>) {
        if (io?.isActive == true) return
        io = activity.lifecycleScope.launch {
            try {
                // Read everything first: when one photo fails, the pair on screen stays as it was.
                val loaded = withContext(Dispatchers.IO) { reads.mapValues { (_, read) -> read() } }
                cancelAlignment()
                render?.cancel()
                render = null
                loaded.forEach { (eye, bitmap) -> slots[eye] = bitmap }
                leftButton.text = if (slots[0] == null) "왼쪽 사진 열기" else "왼쪽 다시 선택"
                rightButton.text = if (slots[1] == null) "오른쪽 사진 열기" else "오른쪽 다시 선택"
                val left = slots[0]
                val right = slots[1]
                if (left != null && right != null) {
                    x.min = 1 - right.width
                    x.max = left.width - 1
                    y.min = 1 - right.height
                    y.max = left.height - 1
                    x.keyProgressIncrement = 1
                    y.keyProgressIncrement = 1
                    setAdjustment(StereoAdjustment())
                    swapped = false
                    renderChanged()
                    startAlignment()
                } else {
                    preview.show(left, right)
                    refreshBackdrop()
                    status.text = "반대쪽 원본 사진을 선택하세요."
                }
            } catch (_: IOException) {
                status.text = "사진을 읽을 수 없습니다."
            } catch (_: SecurityException) {
                status.text = "사진 접근 권한이 만료되었습니다. 다시 선택하세요."
            } finally {
                io = null
                updateControls()
            }
        }
        updateControls()
    }

    private fun startAlignment() {
        val left = slots[0] ?: return
        val right = slots[1] ?: return
        cancelAlignment()
        status.text = "두 사진의 공통점을 찾는 중…"
        alignment = activity.lifecycleScope.launch {
            val job = coroutineContext.job
            try {
                val result = withContext(Dispatchers.Default) { StereoImages.autoAlign(left, right) }
                if (result == null) {
                    status.text = "자동 정렬이 어렵습니다. 세부 조정에서 직접 맞출 수 있습니다."
                } else {
                    setAdjustment(result.adjustment)
                    val disparity = (result.disparityFraction * 1000f).roundToInt() / 10f
                    status.text = "자동 정렬 완료 · 공통점 ${result.matches}개 · 가로 시차 폭 ${disparity}%"
                    renderChanged()
                }
            } finally {
                if (alignment === job) {
                    alignment = null
                    updateControls()
                }
            }
        }
        updateControls()
    }

    private fun cancelAlignment() {
        alignment?.cancel()
        alignment = null
    }

    private fun setAdjustment(adjustment: StereoAdjustment) {
        x.progress = adjustment.dx
        y.progress = adjustment.dy
        roll.progress = (adjustment.rollDegrees * 10f).roundToInt()
        scale.progress = (adjustment.scale * 1000f).roundToInt()
    }

    private fun currentAdjustment() = StereoAdjustment(x.progress, y.progress, roll.progress / 10f, scale.progress / 1000f)

    private fun renderChanged() {
        exported = null
        updatePreview()
    }

    private fun updatePreview() {
        val left = slots[0] ?: return
        val right = slots[1] ?: return
        val adjustment = currentAdjustment()
        val reverse = swapped
        xValue.text = "${adjustment.dx} px"
        yValue.text = "${adjustment.dy} px"
        rollValue.text = "${roll.progress / 10f}°"
        scaleValue.text = "${scale.progress / 10f}%"
        if (Build.VERSION.SDK_INT >= 30) {
            x.stateDescription = "${adjustment.dx} px"
            y.stateDescription = "${adjustment.dy} px"
            roll.stateDescription = "${roll.progress / 10f}°"
            scale.stateDescription = "${scale.progress / 10f}%"
        }
        swapButton.text = if (swapped) "좌우 복원" else "좌우 바꾸기"
        render?.cancel()
        render = activity.lifecycleScope.launch {
            delay(100)
            try {
                val result = withContext(Dispatchers.Default) {
                    StereoImages.combineAligned(left, right, adjustment, reverse, maxEdge = 1600)
                }
                previewBitmap = result
                onPreviewRendered?.invoke(result)
                preview.show(left, right, result)
                refreshBackdrop()
                showOverlap(true)
            } catch (_: IOException) {
                previewBitmap = null
                if (reverse) preview.show(right, left) else preview.show(left, right)
                showOverlap(false)
            }
            render = null
            updateControls()
        }
        updateControls()
    }

    /** Tells the editor and the Full Space sliders whether the two photos still overlap. */
    private fun showOverlap(overlaps: Boolean) {
        geometry.text = if (overlaps) "" else "사진이 겹치도록 가로·세로 위치를 조정하세요."
        geometry.visibility = if (overlaps) View.GONE else View.VISIBLE
        showAdjustCaption(overlaps)
    }

    private fun showAdjustCaption(overlaps: Boolean) {
        val (caption, palette) = adjustCaption ?: return
        val text = if (overlaps) ADJUST_CAPTION else NO_OVERLAP_CAPTION
        if (caption.text.toString() != text) caption.text = text
        caption.setTextColor(if (overlaps) palette.secondary else palette.label)
    }

    fun write(uri: Uri) {
        val left = slots[0] ?: return
        val right = slots[1] ?: return
        val adjustment = currentAdjustment()
        val reverse = swapped
        io = activity.lifecycleScope.launch {
            try {
                val dimensions = withContext(Dispatchers.IO) {
                    val result = StereoImages.combineAligned(left, right, adjustment, reverse)
                    try {
                        val output = activity.contentResolver.openOutputStream(uri)
                            ?: throw IOException("Output unavailable")
                        output.use {
                            if (!result.compress(Bitmap.CompressFormat.JPEG, 95, it)) {
                                throw IOException("JPEG encoding failed")
                            }
                        }
                        "${result.width} × ${result.height}"
                    } finally {
                        result.recycle()
                    }
                }
                exported = uri
                status.text = "JPEG 저장 완료 · ${dimensions}"
            } catch (_: IOException) {
                status.text = "JPEG 저장 실패. 저장 위치를 확인하세요."
            } catch (_: SecurityException) {
                status.text = "선택한 위치에 파일을 저장할 수 없습니다."
            } finally {
                io = null
                updateControls()
            }
        }
        updateControls()
    }

    /**
     * Shows imported photos as thumbnails. With two photos and no originals yet, the first goes left and the
     * second right right away; otherwise the user taps thumbnails to fill the next eye.
     */
    fun setTray(files: List<File>) {
        trayFiles = files
        trayJob?.cancel()
        trayRow.removeAllViews()
        tray.visibility = if (files.isEmpty()) View.GONE else View.VISIBLE
        if (files.isEmpty()) return
        val size = activity.dp(72)
        val views = files.map { file ->
            val thumb = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = file.name
                clipToOutline = true
                background = activity.roundRect(palette.fill, activity.dp(12).toFloat())
                isClickable = true
                isFocusable = true
                setOnClickListener { useTrayPhoto(file) }
            }
            val save = activity.label("기기에 저장", 12).apply {
                gravity = Gravity.CENTER
                setTextColor(palette.accent)
                contentDescription = "${file.name} 기기에 저장"
                isClickable = true
                isFocusable = true
                minHeight = activity.dp(32)
                setOnClickListener { saveTrayPhoto(file, this) }
            }
            trayRow.addView(activity.column().apply {
                addView(thumb, LayoutParams(size, size))
                addView(save, LayoutParams(size, -2))
            }, LayoutParams(-2, -2).apply { marginEnd = activity.dp(8) })
            thumb
        }
        trayJob = activity.lifecycleScope.launch {
            files.zip(views).forEach { (file, view) ->
                val thumb = withContext(Dispatchers.IO) {
                    try {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                            val edge = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
                            val factor = (edge / (size * 2)).coerceAtLeast(1)
                            decoder.setTargetSize(info.size.width / factor, info.size.height / factor)
                        }
                    } catch (_: IOException) {
                        null
                    }
                }
                view.setImageBitmap(thumb)
            }
        }
        if (files.size >= 2 && slots[0] == null && slots[1] == null) {
            loadPair(Uri.fromFile(files[0]), Uri.fromFile(files[1]))
            selected = 0
        }
        updateTrayTitle()
    }

    /** Keeps one imported photo: a copy goes to Pictures/XR Image Viewer and survives the temporary cleanup. */
    private fun saveTrayPhoto(file: File, button: android.widget.TextView) {
        button.isEnabled = false
        activity.lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    activity.savePhotoCopy(file)
                    true
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            button.text = if (saved) "저장됨" else "저장 실패"
            button.isEnabled = !saved
            status.text = if (saved) "사진 폴더의 \"$SAVED_PHOTOS_FOLDER\"에 저장했습니다." else "기기에 저장하지 못했습니다."
        }
    }

    private fun useTrayPhoto(file: File) {
        if (io?.isActive == true) return
        val eye = selected
        load(eye, Uri.fromFile(file))
        selected = 1 - eye
        updateTrayTitle()
    }

    private fun updateTrayTitle() {
        trayTitle.text = "가져온 사진 ${trayFiles.size}장 · 탭하면 ${if (selected == 0) "왼쪽" else "오른쪽"}에 넣습니다"
    }

    /** Called with each newly rendered pair, so the 3D preview can follow adjustments live. */
    var onPreviewRendered: ((Bitmap) -> Unit)? = null

    /** The line above the Full Space sliders, which turns into a warning when the photos no longer overlap. */
    private var adjustCaption: Pair<android.widget.TextView, Palette>? = null

    /**
     * Fine-adjust sliders for the Full Space preview dock. They mirror the editor's own sliders (same ranges and
     * values) and re-render the pair as they move.
     */
    fun adjustPanel(palette: Palette): View = activity.column().apply {
        val caption = activity.label(ADJUST_CAPTION, 13).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        adjustCaption = caption to palette
        showAdjustCaption(geometry.visibility != View.VISIBLE)
        addView(caption, LayoutParams(-1, -2).apply { bottomMargin = activity.dp(4) })
        val sources = listOf(this@PairEditor.x, this@PairEditor.y, roll, this@PairEditor.scale)
        val names = listOf("가로", "세로", "회전", "배율")
        sources.forEachIndexed { index, source ->
            val value = activity.label(valueText(index), 12).apply {
                setTextColor(palette.label)
                gravity = Gravity.END
            }
            fun applyMirror(progress: Int) {
                source.progress = progress
                userAdjusted()
                value.text = valueText(index)
            }
            val mirror = SeekBar(activity).apply {
                contentDescription = "오른쪽 사진 ${names[index]}"
                max = source.max
                min = source.min
                progress = source.progress
                keyProgressIncrement = source.keyProgressIncrement
                isEnabled = source.isEnabled
                styleLarge(palette)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (fromUser) applyMirror(progress)
                    }
                })
            }
            addView(activity.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(activity.label(names[index], 12).apply { setTextColor(palette.secondary) },
                    LayoutParams(activity.dp(36), -2))
                addView(activity.stepperRow(mirror, palette, "오른쪽 사진 ${names[index]}") { applyMirror(it) },
                    LayoutParams(0, -2, 1f))
                addView(value, LayoutParams(activity.dp(64), -2))
            }, LayoutParams(-1, -2))
        }
    }

    private fun valueText(index: Int) = when (index) {
        0 -> "${x.progress} px"
        1 -> "${y.progress} px"
        2 -> "${roll.progress / 10f}°"
        else -> "${scale.progress / 10f}%"
    }

    fun close() {
        cancelAlignment()
        io?.cancel()
        render?.cancel()
        trayJob?.cancel()
    }
}

private const val NO_OVERLAP_CAPTION = "사진이 겹치지 않아 미리보기를 갱신하지 못했습니다. 가로·세로를 되돌려 주세요."
private const val ADJUST_CAPTION = "오른쪽 사진을 왼쪽 사진에 맞춰 움직입니다. 왼쪽은 기준이라 그대로입니다."
