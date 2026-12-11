package jp.mozkey.fold6

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Sizes, in dp, shared by the one-hand rail and the size bar. */
internal object HandMetrics {
    const val RAIL_WIDTH = 48
    const val RAIL_BUTTON = 40
    const val RAIL_GAP = 4
    const val RAIL_MIN_GUTTER = 52
    const val RAIL_BAND = 64
    const val STEP_BUTTON = 32
    const val STEP_LABEL = 58
    const val DONE_HEIGHT = 34
    private const val RAIL_CORNER = 24
    private const val RAIL_ELEVATION = 3
    const val DISABLED_ALPHA = .35f
    const val CAPTION_ALPHA = .7f
    private const val RIPPLE_ALPHA = 0x33

    fun railCorner(context: Context) = context.px(RAIL_CORNER).toFloat()
    fun railElevation(context: Context) = context.px(RAIL_ELEVATION).toFloat()
    fun ripple(foreground: Int) = ColorStateList.valueOf(Color.argb(RIPPLE_ALPHA,
        Color.red(foreground), Color.green(foreground), Color.blue(foreground)))
}

/** One adjustable dimension in the size bar, e.g. width or height. */
internal data class SizeStep(
    val caption: String,
    val percent: Int,
    val lessDescription: String,
    val moreDescription: String,
    val canLess: Boolean,
    val canMore: Boolean,
    val less: () -> Unit,
    val more: () -> Unit,
)

private fun shape(fill: Int, corner: Float? = null) = GradientDrawable().apply {
    if (corner == null) shape = GradientDrawable.OVAL else cornerRadius = corner
    setColor(fill)
}

/** Round icon button used for every one-hand action. [fill] is transparent unless the button needs a surface. */
internal fun Context.handIconButton(icon: Int, description: String, colors: KeyColors,
                                    fill: Int = Color.TRANSPARENT, enabled: Boolean = true,
                                    click: () -> Unit): ImageView = ImageView(this).apply {
    val ink = colors.foreground(if (fill == Color.TRANSPARENT) colors.background else fill)
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(ink)
    scaleType = ImageView.ScaleType.CENTER
    background = RippleDrawable(HandMetrics.ripple(ink), shape(fill), shape(Color.WHITE))
    contentDescription = description
    tooltipText = description
    isFocusable = true
    isEnabled = enabled
    alpha = if (enabled) 1f else HandMetrics.DISABLED_ALPHA
    setOnClickListener { click() }
}

/** Floating card beside a one-hand keyboard. Buttons are stacked and centred. */
internal fun Context.handRail(colors: KeyColors, buttons: List<View>): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    background = shape(colors.background, HandMetrics.railCorner(context))
    elevation = HandMetrics.railElevation(context)
    val size = px(HandMetrics.RAIL_BUTTON)
    for (button in buttons) addView(button, LinearLayout.LayoutParams(size, size).apply {
        topMargin = px(HandMetrics.RAIL_GAP)
        bottomMargin = px(HandMetrics.RAIL_GAP)
    })
}

/** Rail height in dp for [count] buttons. */
internal fun handRailHeight(count: Int) = count * (HandMetrics.RAIL_BUTTON + 2 * HandMetrics.RAIL_GAP) + 2 * HandMetrics.RAIL_GAP

private fun Context.stepper(step: SizeStep, colors: KeyColors): LinearLayout = LinearLayout(this).apply {
    gravity = Gravity.CENTER
    val button = px(HandMetrics.STEP_BUTTON)
    addView(handIconButton(R.drawable.ic_hand_minus, step.lessDescription, colors, colors.key, step.canLess, step.less),
        LinearLayout.LayoutParams(button, button))
    val ink = colors.foreground(colors.background)
    val label = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(TextView(context).apply {
            text = step.caption
            textSize = 11f
            setTextColor(ink)
            alpha = HandMetrics.CAPTION_ALPHA
            gravity = Gravity.CENTER
            includeFontPadding = false
        })
        addView(TextView(context).apply {
            text = step.percent.toString() + "%"
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(ink)
            gravity = Gravity.CENTER
            includeFontPadding = false
        })
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = step.caption + " " + step.percent + "%"
    }
    addView(label, LinearLayout.LayoutParams(px(HandMetrics.STEP_LABEL), -1))
    addView(handIconButton(R.drawable.ic_hand_plus, step.moreDescription, colors, colors.key, step.canMore, step.more),
        LinearLayout.LayoutParams(button, button))
}

/** Replace the contents of [bar] with steppers and an accent "done" pill. */
internal fun Context.fillSizeBar(bar: LinearLayout, colors: KeyColors, steps: List<SizeStep>, done: () -> Unit) {
    bar.removeAllViews()
    bar.orientation = LinearLayout.HORIZONTAL
    bar.gravity = Gravity.CENTER_VERTICAL
    bar.setBackgroundColor(colors.background)
    bar.setPadding(px(6), 0, px(6), 0)
    for (step in steps) bar.addView(stepper(step, colors), LinearLayout.LayoutParams(0, -1, 1f))
    val height = px(HandMetrics.DONE_HEIGHT)
    bar.addView(TextView(this).apply {
        text = "完了"
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setTextColor(colors.accentText)
        setPadding(px(16), 0, px(16), 0)
        background = RippleDrawable(HandMetrics.ripple(colors.accentText),
            shape(colors.accent, height / 2f), shape(Color.WHITE, height / 2f))
        contentDescription = "サイズ調整を終了"
        isFocusable = true
        setOnClickListener { done() }
    }, LinearLayout.LayoutParams(-2, height).apply { leftMargin = px(4) })
}

private object SizeLimits {
    const val STEP = 5
    const val MIN_HEIGHT = 70
    const val MAX_HEIGHT = 150
    val INNER_WIDTHS = 55..100
    val COVER_WIDTHS = 65..95
}

/** The width and height steps of the one-hand size bar; [changed] redraws the keyboard after a step. */
internal fun Options.sizeSteps(inner: Boolean, dock: Dock, changed: () -> Unit): List<SizeStep> {
    val current = placement
    val pane = if (dock == Dock.LEFT) current.left else current.right
    val width = if (inner) pane.width else coverWidth
    val widths = if (inner) SizeLimits.INNER_WIDTHS else SizeLimits.COVER_WIDTHS
    fun adjustWidth(delta: Int) {
        val next = (width + delta).coerceIn(widths)
        if (!inner) coverWidth = next
        else if (dock == Dock.LEFT) placement = current.copy(left = pane.copy(width = next))
        else placement = current.copy(right = pane.copy(width = next))
        changed()
    }
    val height = heightPercent
    val heights = SizeLimits.MIN_HEIGHT..SizeLimits.MAX_HEIGHT
    fun adjustHeight(delta: Int) { heightPercent = (height + delta).coerceIn(heights); changed() }
    return listOf(
        SizeStep("幅", width, "幅を狭くする", "幅を広くする", width > widths.first, width < widths.last,
            { adjustWidth(-SizeLimits.STEP) }, { adjustWidth(SizeLimits.STEP) }),
        SizeStep("高さ", height, "高さを低くする", "高さを高くする", height > heights.first, height < heights.last,
            { adjustHeight(-SizeLimits.STEP) }, { adjustHeight(SizeLimits.STEP) }),
    )
}
