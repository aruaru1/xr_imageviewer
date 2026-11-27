package com.example.xrimageviewer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

internal fun Context.row() = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }

/** A colour from the current theme, so the same widget reads on the dark viewer and themed dialogs. */
internal fun Context.themeColor(attr: Int, fallback: Int = Color.WHITE): Int {
    val values = obtainStyledAttributes(intArrayOf(attr))
    return try { values.getColor(0, fallback) } finally { values.recycle() }
}

internal fun Context.label(text: String, size: Int) = TextView(this).apply {
    this.text = text
    textSize = size.toFloat()
    setTextColor(themeColor(android.R.attr.textColorPrimary))
    setPadding(0, dp(8), 0, dp(8))
}

/** Secondary buttons match ViewerChrome's dark controls; the SBS editor restyles its own buttons. */
internal fun Context.action(text: String, primary: Boolean = false, onClick: () -> Unit) =
    Button(this).apply {
        this.text = text
        textSize = 14f
        isAllCaps = false
        minHeight = dp(48)
        minimumHeight = dp(48)
        setPadding(dp(10), 0, dp(10), 0)
        background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF),
            GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(if (primary) Color.rgb(37, 99, 235) else Color.rgb(42, 50, 67))
                if (!primary) setStroke(dp(1), 0x33FFFFFF)
            },
            null,
        )
        setTextColor(Color.WHITE)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
            marginEnd = dp(6)
            topMargin = dp(6)
        }
        setOnClickListener { onClick() }
    }
