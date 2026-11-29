package com.example.xrimageviewer

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Colour roles for one surface family. The viewer is always dark; the SBS editor has light and dark
 * Spatial Daylight palettes. Values live in res/values/colors.xml.
 */
internal data class Palette(
    val background: Int,
    val surface: Int,
    val elevated: Int,
    val fill: Int,
    val separator: Int,
    val label: Int,
    val secondary: Int,
    val tertiary: Int,
    val accent: Int,
    val onAccent: Int,
    val accentFill: Int,
    val focus: Int,
    val dark: Boolean,
    /** Surfaces use [GlassDrawable] over the current [Backdrop]; text stays light on the tinted glass. */
    val glass: Boolean = false,
    /** Floating viewer chrome (toolbar, dock) when it is not glass. */
    val chrome: Int = elevated,
    /** Gradient behind the title over a photo. */
    val scrim: Int = 0x99000000.toInt(),
) {
    companion object {
        fun light(context: Context) = with(context) {
            Palette(
                getColor(R.color.light_background), getColor(R.color.light_surface),
                getColor(R.color.light_elevated), getColor(R.color.light_fill),
                getColor(R.color.light_separator), getColor(R.color.light_label),
                getColor(R.color.light_label_secondary), getColor(R.color.light_label_tertiary),
                getColor(R.color.light_accent), getColor(R.color.light_on_accent),
                getColor(R.color.light_accent_fill), getColor(R.color.light_accent), dark = false,
                chrome = getColor(R.color.light_chrome), scrim = getColor(R.color.light_scrim),
            )
        }

        /** The viewer palette for a resolved [AppTheme]. */
        fun forTheme(context: Context, theme: AppTheme) = when (theme) {
            AppTheme.GLASS -> glass(context)
            AppTheme.GLASS_LIGHT -> glassLight(context)
            AppTheme.LIGHT -> light(context)
            else -> viewer(context)
        }

        /** Light tinted glass with dark text (glass/light theme). */
        fun glassLight(context: Context) = with(context) {
            Palette(
                Color.TRANSPARENT, getColor(R.color.glass_light_tint), getColor(R.color.glass_light_tint_strong),
                getColor(R.color.glass_light_fill), getColor(R.color.glass_light_separator),
                getColor(R.color.glass_light_label), getColor(R.color.glass_light_label_secondary),
                getColor(R.color.glass_light_label_tertiary), getColor(R.color.glass_light_accent),
                getColor(R.color.glass_light_on_accent), getColor(R.color.glass_light_accent_fill),
                getColor(R.color.glass_light_label), dark = false, glass = true,
            )
        }
        fun glass(context: Context) = with(context) {
            Palette(
                Color.TRANSPARENT, getColor(R.color.glass_tint), getColor(R.color.glass_tint_strong),
                getColor(R.color.glass_fill), getColor(R.color.glass_separator), getColor(R.color.glass_label),
                getColor(R.color.glass_label_secondary), getColor(R.color.glass_label_tertiary),
                getColor(R.color.glass_accent), getColor(R.color.glass_on_accent),
                getColor(R.color.glass_accent_fill), getColor(R.color.glass_label), dark = true, glass = true,
            )
        }

        fun viewer(context: Context) = with(context) {
            Palette(
                getColor(R.color.viewer_background), getColor(R.color.viewer_surface),
                getColor(R.color.viewer_elevated), getColor(R.color.viewer_fill),
                getColor(R.color.viewer_separator), getColor(R.color.viewer_label),
                getColor(R.color.viewer_label_secondary), getColor(R.color.viewer_label_tertiary),
                getColor(R.color.viewer_accent), getColor(R.color.viewer_on_accent),
                getColor(R.color.viewer_accent_fill), getColor(R.color.viewer_accent), dark = true,
                chrome = getColor(R.color.viewer_glass), scrim = getColor(R.color.viewer_scrim),
            )
        }

        fun editor(context: Context, dark: Boolean) = with(context) {
            if (dark) Palette(
                getColor(R.color.editor_dark_dock), getColor(R.color.editor_dark_panel),
                getColor(R.color.editor_dark_panel), getColor(R.color.editor_dark_fill),
                getColor(R.color.editor_dark_separator), getColor(R.color.editor_dark_label),
                getColor(R.color.editor_dark_label_secondary), getColor(R.color.editor_dark_label_secondary),
                getColor(R.color.editor_dark_primary), getColor(R.color.editor_dark_on_primary),
                getColor(R.color.editor_dark_accent_fill), getColor(R.color.editor_dark_focus), dark = true,
            ) else Palette(
                getColor(R.color.editor_light_dock), getColor(R.color.editor_light_panel),
                getColor(R.color.editor_light_panel), getColor(R.color.editor_light_fill),
                getColor(R.color.editor_light_separator), getColor(R.color.editor_light_label),
                getColor(R.color.editor_light_label_secondary), getColor(R.color.editor_light_label_secondary),
                getColor(R.color.editor_light_primary), getColor(R.color.editor_light_on_primary),
                getColor(R.color.editor_light_accent_fill), getColor(R.color.editor_light_focus), dark = false,
            )
        }
    }
}

internal enum class Emphasis { PRIMARY, TINTED, PLAIN }

/** The activity that hosts sheets: the palette for the current theme and what glass sheets sample. */
internal interface SheetHost {
    val sheetPalette: Palette
    val sheetBackdrop: Backdrop?
    /** Context whose theme styles the remaining system dialogs (lists, messages) for the current theme. */
    val dialogContext: Context
}

/** An AlertDialog builder in the current app theme. */
internal fun Context.alertBuilder() = themedAlert((this as? SheetHost)?.dialogContext ?: this)

/**
 * An AlertDialog builder whose dialogs follow the app theme: light or dark text from [base]'s dialog theme, and
 * in glass themes a glass sheet background (like [Sheet]) instead of the opaque system card.
 */
internal fun Context.themedAlert(base: Context): android.app.AlertDialog.Builder {
    val host = this as? SheetHost
    return object : android.app.AlertDialog.Builder(base) {
        override fun create(): android.app.AlertDialog = super.create().also { dialog ->
            val palette = host?.sheetPalette ?: return@also
            if (!palette.glass) return@also
            dialog.setOnShowListener {
                val window = dialog.window ?: return@setOnShowListener
                val decor = window.decorView
                window.setBackgroundDrawable(GlassDrawable(decor, host.sheetBackdrop, base.px(R.dimen.radius_sheet).toFloat(),
                    GlassStyle.SHEET))
                window.setDimAmount(0.15f)
            }
        }
    }
}

internal fun Context.px(dimen: Int): Int = resources.getDimensionPixelSize(dimen)

internal fun Context.roundRect(fill: Int, radius: Float, stroke: Int = 0, strokeWidth: Int = dp(1)) =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius
        if (stroke != 0) setStroke(strokeWidth, stroke)
    }

internal fun Context.icon(id: Int, tint: Int): Drawable = requireNotNull(getDrawable(id)).mutate().apply {
    setTint(tint)
}

internal fun Context.text(value: String, sizeDimen: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
    text = value
    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(sizeDimen))
    setTextColor(color)
    if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    includeFontPadding = false
}

/** Background for capsule buttons: filled, tinted or plain, with a visible focus ring for controllers. */
internal fun Context.capsuleBackground(palette: Palette, emphasis: Emphasis, radius: Float = 999f): Drawable {
    val fill = when (emphasis) {
        Emphasis.PRIMARY -> palette.accent
        Emphasis.TINTED -> palette.accentFill
        Emphasis.PLAIN -> palette.fill
    }
    val ring = if (emphasis == Emphasis.PRIMARY) palette.onAccent else palette.focus
    val states = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), roundRect(fill, radius, ring, dp(2)))
        addState(intArrayOf(android.R.attr.state_hovered), roundRect(fill, radius, ring, dp(1)))
        addState(intArrayOf(), roundRect(fill, radius))
    }
    val ripple = if (palette.dark) 0x33FFFFFF else 0x22000000
    return RippleDrawable(ColorStateList.valueOf(ripple), states, roundRect(Color.WHITE, radius))
}

/** A capsule button with an optional leading icon. */
internal fun Context.capsule(
    label: String,
    palette: Palette,
    emphasis: Emphasis = Emphasis.PLAIN,
    iconId: Int? = null,
    large: Boolean = false,
    onClick: () -> Unit,
) = Button(this).apply {
    text = label
    isAllCaps = false
    stateListAnimator = null
    gravity = Gravity.CENTER
    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
        resources.getDimension(if (large) R.dimen.text_headline else R.dimen.text_body))
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val height = px(if (large) R.dimen.control_height_large else R.dimen.control_height)
    minHeight = height
    minimumHeight = height
    minWidth = height
    minimumWidth = height
    setPadding(dp(18), 0, dp(18), 0)
    applyCapsule(palette, emphasis, iconId)
    pressMorph()
    setOnClickListener { onClick() }
}

internal fun Button.applyCapsule(palette: Palette, emphasis: Emphasis, iconId: Int? = null) {
    val ink = when (emphasis) {
        Emphasis.PRIMARY -> palette.onAccent
        Emphasis.TINTED -> palette.accent
        Emphasis.PLAIN -> palette.label
    }
    background = context.capsuleBackground(palette, emphasis)
    setTextColor(ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(palette.tertiary, ink),
    ))
    if (iconId != null) {
        setCompoundDrawablesRelativeWithIntrinsicBounds(context.icon(iconId, ink), null, null, null)
        compoundDrawablePadding = context.dp(8)
        if (getTag(R.id.capsule_centered) == null) {
            setTag(R.id.capsule_centered, true)
            // Keep icon and label together in the middle of wide capsules, as one unit.
            addOnLayoutChangeListener { view, left, _, right, _, _, _, _, _ ->
                val button = view as Button
                val drawable = button.compoundDrawablesRelative[0] ?: return@addOnLayoutChangeListener
                val label = button.text.toString()
                val textWidth = if (label.isEmpty()) 0f else button.paint.measureText(label)
                val gap = if (label.isEmpty()) 0 else button.compoundDrawablePadding
                val content = drawable.intrinsicWidth + gap + textWidth.toInt()
                val minimum = button.context.dp(12)
                val inset = maxOf(minimum, (right - left - content) / 2)
                if (button.paddingStart != inset) {
                    button.setTag(R.id.capsule_inset, inset)
                    button.post { button.setPaddingRelative(inset, 0, inset, 0) }
                }
            }
        }
    }
}

/** A round icon-only button for the floating viewer toolbar. */
internal fun Context.iconButton(iconId: Int, description: String, palette: Palette, onClick: () -> Unit) =
    ImageView(this).apply {
        setImageDrawable(icon(iconId, palette.label))
        contentDescription = description
        scaleType = ImageView.ScaleType.CENTER
        isClickable = true
        isFocusable = true
        background = capsuleBackground(palette.copy(fill = Color.TRANSPARENT), Emphasis.PLAIN)
        val size = px(R.dimen.control_height)
        minimumWidth = size
        minimumHeight = size
        pressMorph()
        setOnClickListener { onClick() }
    }

/**
 * A segmented control: one capsule track with the selected option raised. Replaces spinners and rows
 * of equal buttons for small exclusive choices.
 */
internal class Segmented(
    context: Context,
    private var palette: Palette,
    options: List<String>,
    label: String,
    private val onSelect: (Int) -> Unit,
) : LinearLayout(context) {
    private val items = options.mapIndexed { index, option ->
        TextView(context).apply {
            text = option
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.text_footnote))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isClickable = true
            isFocusable = true
            minHeight = context.dp(40)
            setPadding(context.dp(8), 0, context.dp(8), 0)
            contentDescription = "$label $option"
            setOnClickListener { if (selectedItemPosition != index) { select(index); onSelect(index) } }
        }
    }
    var selectedItemPosition = 0
        private set

    init {
        orientation = HORIZONTAL
        setPadding(context.dp(3), context.dp(3), context.dp(3), context.dp(3))
        background = context.roundRect(palette.fill, 999f)
        items.forEach { addView(it, LayoutParams(0, -2, 1f)) }
        select(0)
    }

    /** Re-colours the control for another theme, keeping the selection. */
    fun setPalette(next: Palette) {
        palette = next
        background = context.roundRect(palette.fill, 999f)
        select(selectedItemPosition)
    }

    fun select(index: Int) {
        selectedItemPosition = index
        items.forEachIndexed { i, item ->
            val selected = i == index
            item.isSelected = selected
            item.setTextColor(if (selected) palette.label else palette.secondary)
            val raised = when {
                palette.glass -> 0x40FFFFFF
                palette.dark -> palette.elevated.withAlpha(0xFF)
                else -> Color.WHITE
            }
            item.background = if (selected) context.roundRect(
                if (palette.dark && !palette.glass) lighten(raised) else raised, 999f,
            ) else context.capsuleBackground(palette.copy(fill = Color.TRANSPARENT), Emphasis.PLAIN)
        }
    }

    private fun lighten(color: Int) = Color.rgb(
        minOf(255, Color.red(color) + 26), minOf(255, Color.green(color) + 26), minOf(255, Color.blue(color) + 30),
    )
}

private fun Int.withAlpha(alpha: Int) = (this and 0x00FFFFFF) or (alpha shl 24)

/** One row in a sheet. `trailing` is shown in secondary colour (for example the current value). */
internal data class SheetItem(
    val title: String,
    val iconId: Int? = null,
    val subtitle: String? = null,
    val trailing: String? = null,
    val opensMore: Boolean = false,
    val action: () -> Unit,
)

internal data class SheetSection(val header: String?, val items: List<SheetItem>)

/** A button along the bottom of a sheet. With `closes = false` the action decides (for form checks). */
internal data class SheetAction(
    val label: String,
    val emphasis: Emphasis = Emphasis.PLAIN,
    val closes: Boolean = true,
    val onClick: (Dialog) -> Unit = {},
)

/** A text field styled for sheets (rounded fill, theme colours). */
internal fun Context.sheetField(palette: Palette, hint: String, inputType: Int) = android.widget.EditText(this).apply {
    this.hint = hint
    this.inputType = inputType
    isSingleLine = true
    setTextColor(palette.label)
    setHintTextColor(palette.tertiary)
    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.text_body))
    background = roundRect(palette.fill, dp(14).toFloat())
    setPadding(dp(16), dp(14), dp(16), dp(14))
    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
}

/**
 * Inset from both straight edges for a round control of radius [controlRadius] in a corner of radius
 * [cornerRadius]: its centre sits on the corner's own centre, so the gap to the curve equals the gap to the
 * edges. Never smaller than [minimum].
 */
internal fun cornerInset(cornerRadius: Int, controlRadius: Int, minimum: Int): Int =
    maxOf(minimum, cornerRadius - controlRadius)

/** Minimum touch target for XR (hands and controllers): 56 dp tall rows, 28 dp thumbs. */
internal const val XR_TARGET_DP = 56

/**
 * A slider with a large thumb and touch area. A tap anywhere on the track jumps there (SeekBar does this
 * when the tap does not start a drag); [changed] receives every user change, including the -/+ steps of
 * [stepperRow].
 */
internal fun android.widget.SeekBar.styleLarge(palette: Palette) {
    minimumHeight = context.dp(XR_TARGET_DP)
    minHeight = context.dp(XR_TARGET_DP)
    thumb = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(palette.label)
        setStroke(context.dp(2), palette.surface)
        setSize(context.dp(28), context.dp(28))
    }
    thumbOffset = context.dp(14)
    setPadding(context.dp(18), 0, context.dp(18), 0)
    progressTintList = ColorStateList.valueOf(palette.label)
    progressBackgroundTintList = ColorStateList.valueOf(palette.tertiary)
}

/** [slider] between − and + buttons that move it by one key step and report the change like a drag. */
internal fun Context.stepperRow(slider: android.widget.SeekBar, palette: Palette, name: String, changed: (Int) -> Unit) = row().apply {
    gravity = Gravity.CENTER_VERTICAL
    fun step(direction: Int) = iconlessStep(if (direction < 0) "−" else "+", "$name ${if (direction < 0) "줄이기" else "늘리기"}",
        palette) {
        val next = (slider.progress + direction * slider.keyProgressIncrement.coerceAtLeast(1)).coerceIn(slider.min, slider.max)
        if (next != slider.progress && slider.isEnabled) {
            slider.progress = next
            changed(next)
        }
    }
    addView(step(-1), LinearLayout.LayoutParams(dp(44), dp(XR_TARGET_DP)))
    addView(slider, LinearLayout.LayoutParams(0, -2, 1f))
    addView(step(1), LinearLayout.LayoutParams(dp(44), dp(XR_TARGET_DP)))
}

/** Marks −/+ step buttons so a theme change can recolour them (see [recolorSteppers]). */
private const val STEPPER_TAG = "xr-stepper"

/** Recolours every −/+ step button under this view for [palette], after a theme change. */
internal fun View.recolorSteppers(palette: Palette) {
    if (tag == STEPPER_TAG && this is android.widget.TextView) {
        setTextColor(palette.label)
        background = context.capsuleBackground(palette.copy(fill = Color.TRANSPARENT), Emphasis.PLAIN)
    }
    if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).recolorSteppers(palette)
}

private fun Context.iconlessStep(label: String, description: String, palette: Palette, onClick: () -> Unit) =
    android.widget.TextView(this).apply {
        tag = STEPPER_TAG
        text = label
        contentDescription = description
        gravity = Gravity.CENTER
        textSize = 22f
        setTextColor(palette.label)
        isClickable = true
        isFocusable = true
        background = capsuleBackground(palette.copy(fill = Color.TRANSPARENT), Emphasis.PLAIN)
        setOnClickListener { onClick() }
        pressMorph()
    }

/** Buttons shrink a little while pressed, then spring back. */
internal fun View.pressMorph() {
    stateListAnimator = android.animation.StateListAnimator().apply {
        fun to(scale: Float, duration: Long) = android.animation.AnimatorSet().apply {
            playTogether(
                android.animation.ObjectAnimator.ofFloat(this@pressMorph, View.SCALE_X, scale),
                android.animation.ObjectAnimator.ofFloat(this@pressMorph, View.SCALE_Y, scale),
            )
            this.duration = duration
        }
        addState(intArrayOf(android.R.attr.state_pressed), to(0.96f, 90))
        addState(intArrayOf(), to(1f, 160))
    }
}

/**
 * A floating bottom sheet with a title, grouped rows and optional custom content. Rows close the sheet
 * before running their action, like an action sheet. With [back], the sheet shows ‹ at the top left and the
 * system Back key returns to the previous sheet instead of closing everything.
 */
internal object Sheet {
    fun show(
        context: Context,
        palette: Palette,
        title: String,
        sections: List<SheetSection> = emptyList(),
        content: View? = null,
        onDismiss: (() -> Unit)? = null,
        backdrop: Backdrop? = null,
        message: String? = null,
        actions: List<SheetAction> = emptyList(),
        back: (() -> Unit)? = null,
    ): Dialog {
        val dialog = Dialog(context)
        val goBack = back?.let { previous -> { dialog.dismiss(); previous() } }
        val body = context.column().apply {
            setPadding(context.dp(20), context.dp(10), context.dp(20), context.dp(20))
        }
        body.addView(View(context).apply {
            background = context.roundRect(palette.separator, 999f)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(context.dp(36), context.dp(5)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = context.dp(12)
        })
        body.addView(context.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            goBack?.let { action ->
                addView(context.iconButton(R.drawable.ic_chevron_left, "이전", palette) { action() }.apply {
                    background = context.roundRect(palette.fill, 999f)
                }, LinearLayout.LayoutParams(context.dp(36), context.dp(36)).apply { marginEnd = context.dp(10) })
            }
            addView(context.text(title, R.dimen.text_title, palette.label, bold = true).apply {
                isAccessibilityHeading = true
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(context.iconButton(R.drawable.ic_close, "닫기", palette) { dialog.dismiss() }.apply {
                background = context.roundRect(palette.fill, 999f)
            }, LinearLayout.LayoutParams(context.dp(36), context.dp(36)))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(8) })

        message?.let {
            body.addView(context.text(it, R.dimen.text_body, palette.secondary).apply {
                setLineSpacing(context.dp(2).toFloat(), 1f)
                setPadding(context.dp(4), 0, context.dp(4), context.dp(8))
            })
        }
        content?.let { body.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        sections.forEach { section ->
            section.header?.let {
                body.addView(context.text(it, R.dimen.text_footnote, palette.secondary).apply {
                    setPadding(context.dp(4), context.dp(12), 0, context.dp(6))
                })
            }
            val group = context.column().apply { background = context.roundRect(palette.fill, context.dp(16).toFloat()) }
            section.items.forEachIndexed { index, item ->
                if (index > 0) group.addView(View(context).apply { setBackgroundColor(palette.separator) },
                    LinearLayout.LayoutParams(-1, 1).apply { marginStart = context.dp(if (item.iconId != null) 56 else 16) })
                group.addView(row(context, palette, item) { dialog.dismiss(); item.action() })
            }
            body.addView(group, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(if (section.header == null) 8 else 0) })
        }

        if (actions.isNotEmpty()) body.addView(context.row().apply {
            actions.forEachIndexed { index, action ->
                addView(context.capsule(action.label, palette, action.emphasis) {
                    if (action.closes) dialog.dismiss()
                    action.onClick(dialog)
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = context.dp(10) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(16) })

        val card = FrameLayout(context).apply {
            val radius = context.px(R.dimen.radius_sheet).toFloat()
            background = if (palette.glass) GlassDrawable(this, backdrop ?: (context as? SheetHost)?.sheetBackdrop, radius,
                GlassStyle.SHEET)
                else context.roundRect(palette.surface, radius)
            clipToOutline = true
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(body)
            })
        }
        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            val metrics = context.resources.displayMetrics
            val width = minOf(metrics.widthPixels - context.dp(24), context.px(R.dimen.sheet_max_width))
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            attributes = attributes.apply { y = context.dp(12) }
            setWindowAnimations(android.R.style.Animation_InputMethod)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(if (palette.glass) 0.15f else 0.45f)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        }
        // Long sheets scroll inside 85% of the window height.
        card.post {
            val max = (context.resources.displayMetrics.heightPixels * 0.85f).toInt()
            if (card.height > max) dialog.window?.setLayout(dialog.window!!.attributes.width, max)
        }
        onDismiss?.let { done -> dialog.setOnDismissListener { done() } }
        goBack?.let { action ->
            dialog.setOnKeyListener { _, keyCode, event ->
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP &&
                    !event.isCanceled) { action(); true }
                else keyCode == android.view.KeyEvent.KEYCODE_BACK
            }
        }
        dialog.show()
        return dialog
    }

    private fun row(context: Context, palette: Palette, item: SheetItem, click: () -> Unit) = context.row().apply {
        minimumHeight = context.dp(if (item.subtitle == null) 52 else 64)
        setPadding(context.dp(16), context.dp(8), context.dp(12), context.dp(8))
        isClickable = true
        isFocusable = true
        background = RippleDrawable(ColorStateList.valueOf(if (palette.dark) 0x22FFFFFF else 0x14000000), null,
            ColorDrawable(Color.WHITE))
        foreground = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused),
                context.roundRect(Color.TRANSPARENT, context.dp(16).toFloat(), palette.focus, context.dp(2)))
        }
        item.iconId?.let { id ->
            addView(ImageView(context).apply {
                setImageDrawable(context.icon(id, palette.accent))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply { marginEnd = context.dp(16) })
        }
        addView(context.column().apply {
            addView(context.text(item.title, R.dimen.text_body, palette.label))
            item.subtitle?.let {
                addView(context.text(it, R.dimen.text_footnote, palette.secondary).apply {
                    setPadding(0, context.dp(3), 0, 0)
                })
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        item.trailing?.let {
            addView(context.text(it, R.dimen.text_body, palette.secondary), LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = context.dp(8)
            })
        }
        if (item.opensMore) addView(ImageView(context).apply {
            setImageDrawable(context.icon(R.drawable.ic_chevron_right, palette.tertiary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(context.dp(20), context.dp(20)).apply { marginStart = context.dp(4) })
        setOnClickListener { click() }
    }
}

/** A labelled group for custom sheet content, matching the grouped rows. */
internal fun Context.sheetGroup(palette: Palette, header: String?, content: View) = column().apply {
    header?.let {
        addView(text(it, R.dimen.text_footnote, palette.secondary).apply {
            setPadding(dp(4), dp(12), 0, dp(6))
        })
    }
    addView(content, LinearLayout.LayoutParams(-1, -2))
}
