package jp.mozkey.fold6

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** Sizes, in dp, for the pill-shaped choice rows used by settings dialogs. */
internal object ChipMetrics {
    const val HEIGHT = 36
    const val GAP = 6
    const val PADDING = 14
    const val OUTLINE = 0x55888888
    const val BUTTON_CORNER = 10
    const val DISABLED_TEXT_ALPHA = 0x66
    const val BUTTON_INSET = 3
}

/** Rounded rectangle with an outline, used for chips and cards. */
internal fun Context.outlined(fill: Int, stroke: Int, cornerDp: Int, strokeDp: Int = 1) = GradientDrawable().apply {
    cornerRadius = px(cornerDp).toFloat()
    setColor(fill)
    setStroke(px(strokeDp), stroke)
}

/** One pill in a choice row: accent-filled when [selected]. */
internal fun Context.choiceChip(label: String, selected: Boolean, colors: KeyColors, description: String,
                                click: () -> Unit) = TextView(this).apply {
    text = label
    textSize = 14f
    gravity = Gravity.CENTER
    setPadding(px(ChipMetrics.PADDING), 0, px(ChipMetrics.PADDING), 0)
    if (selected) setTextColor(colors.accentText)
    background = outlined(if (selected) colors.accent else Color.TRANSPARENT,
        if (selected) colors.accent else ChipMetrics.OUTLINE, ChipMetrics.HEIGHT / 2)
    isSelected = selected
    isFocusable = true
    contentDescription = description
    setOnClickListener { click() }
}

/** A horizontally scrolling row of chips that keeps the selected one in view. */
internal fun <T> Context.choiceRow(values: List<T>, selected: T, colors: KeyColors, label: (T) -> String,
                                   description: (T) -> String, pick: (T) -> Unit): HorizontalScrollView {
    val row = LinearLayout(this)
    val scroller = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row)
    }
    for (value in values) {
        val chip = choiceChip(label(value), value == selected, colors, description(value)) { pick(value) }
        row.addView(chip, LinearLayout.LayoutParams(-2, px(ChipMetrics.HEIGHT)).apply { rightMargin = px(ChipMetrics.GAP) })
        if (value == selected) scroller.post { scroller.smoothScrollTo(chip.left - px(ChipMetrics.PADDING), 0) }
    }
    return scroller
}

/**
 * Restyle a platform button as an outlined row: the default grey raised button reads as disabled.
 * Text stays in the primary colour and fades only when the button really is disabled.
 */
internal fun Context.outlinedButton(button: android.widget.Button) = button.apply {
    val primary = themeColor(android.R.attr.textColorPrimary)
    isAllCaps = false
    stateListAnimator = null
    setTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(android.graphics.Color.argb(ChipMetrics.DISABLED_TEXT_ALPHA, android.graphics.Color.red(primary),
            android.graphics.Color.green(primary), android.graphics.Color.blue(primary)), primary)))
    background = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(ChipMetrics.OUTLINE),
        android.graphics.drawable.InsetDrawable(outlined(Color.TRANSPARENT, ChipMetrics.OUTLINE, ChipMetrics.BUTTON_CORNER),
            0, px(ChipMetrics.BUTTON_INSET), 0, px(ChipMetrics.BUTTON_INSET)), null)
}
