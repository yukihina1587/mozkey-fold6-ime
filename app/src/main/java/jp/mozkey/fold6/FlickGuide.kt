package jp.mozkey.fold6

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.icu.text.BreakIterator
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Grouped latin flick keys show every letter on the key itself, e.g. "abc". */
internal fun inlineFlicks(panel: Panel, spec: Key, style: FlickLabels) =
    style == FlickLabels.GROUP && spec.command == Command.LETTER &&
        (panel == Panel.ROMAJI_FLICK || panel == Panel.LATIN_FLICK) && spec.outputs.all { it.length <= 1 }

/**
 * The あA key with the current mode picked out: Japanese input highlights あ, English input highlights A.
 * Romaji flick and English flick look alike, so this is how the user tells them apart.
 */
internal fun languageLabel(japanese: Boolean, accent: Int): CharSequence =
    android.text.SpannableString("あA").apply {
        val current = if (japanese) 0 else 1
        val other = 1 - current
        setSpan(android.text.style.ForegroundColorSpan(accent), current, current + 1, SPAN_FLAGS)
        setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), current, current + 1, SPAN_FLAGS)
        setSpan(android.text.style.RelativeSizeSpan(INACTIVE_SCALE), other, other + 1, SPAN_FLAGS)
    }
private const val SPAN_FLAGS = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
private const val INACTIVE_SCALE = 0.8f

/** The text of an inline key, e.g. "abc": every output except a keypad digit on the down flick. */
internal fun inlineLabel(outputs: List<String>): String = outputs.filterIndexed { index, value ->
    !(index == Direction.DOWN.ordinal && value.isNotEmpty() && value.all(Char::isDigit))
}.joinToString("")

/** The positions follow Direction and the same outputs the IME dispatches on release. */
internal class FlickKeyView(context: Context, private val choices: List<String>, val style: FlickLabels,
                           private val digit: String?, private val inline: Boolean) : TextView(context) {
    private val caption = choices.drop(1).filter { it.isNotEmpty() }.joinToString("")
    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val guideSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
    private val firstCharacters = choices.map { choice ->
        if (choice.length <= 1) choice else BreakIterator.getCharacterInstance().run {
            setText(choice)
            choice.substring(0, next())
        }
    }
    private var baseTextSize = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        if (baseTextSize == 0f) baseTextSize = textSize
        val widthAtBaseSize = paint.measureText(text.toString()) * baseTextSize / textSize
        val size = minOf(baseTextSize, h * .48f, baseTextSize * w * (if (style == FlickLabels.DIRECTIONS) .52f else .9f) / widthAtBaseSize.coerceAtLeast(1f))
        if (size != textSize) setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    }

    var selectedDirection = Direction.TAP
        set(value) {
            if (field != value) { field = value; invalidate() }
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (digit != null) {
            ink.color = currentTextColor
            ink.isFakeBoldText = false
            ink.textSize = minOf(guideSize, height * .20f)
            canvas.drawText(digit, width - context.px(3) - ink.measureText(digit) / 2f, context.px(1) - ink.ascent(), ink)
        }
        if (style == FlickLabels.GROUP && !inline && caption.isNotEmpty()) {
            ink.color = currentTextColor
            ink.isFakeBoldText = false
            ink.textSize = minOf(guideSize, height * .20f)
            val sample = TextUtils.ellipsize(caption, ink, (width - context.px(4)).coerceAtLeast(0).toFloat(), TextUtils.TruncateAt.END)
            canvas.drawText(sample.toString(), width / 2f, height - context.px(2) - ink.descent(), ink)
        }
        if (style != FlickLabels.DIRECTIONS) return
        val centerWidth = paint.measureText(text.toString())
        val cell = ((width - centerWidth) / 2f - context.px(2)).coerceAtLeast(0f)
        val band = ((height - textSize) / 2f).coerceAtLeast(0f)
        for (i in 1 until choices.size) {
            val dir = Direction.entries[i]
            val label = choices[i]
            if (label.isEmpty()) continue
            ink.color = currentTextColor
            ink.alpha = if (selectedDirection == dir) Color.alpha(currentTextColor) else 185
            ink.isFakeBoldText = selectedDirection == dir
            val side = dir == Direction.LEFT || dir == Direction.RIGHT
            val room = if (side) cell else width.toFloat() - context.px(4)
            if (room <= 0f) continue
            ink.textSize = minOf(guideSize, band * .90f)
            val first = firstCharacters[i]
            val firstWidth = ink.measureText(first)
            if (firstWidth > room) ink.textSize *= room / firstWidth
            val clipped = TextUtils.ellipsize(label, ink, room, TextUtils.TruncateAt.END).toString()
            val sample = if (clipped.isEmpty() || clipped == "…") first else clipped
            val x = when (dir) {
                Direction.LEFT -> context.px(1) + cell / 2f
                Direction.RIGHT -> width - context.px(1) - cell / 2f
                else -> width / 2f
            }
            val y = when (dir) {
                Direction.UP -> band / 2f
                Direction.DOWN -> height - band / 2f
                else -> height / 2f
            }
            canvas.drawText(sample, x, y - (ink.ascent() + ink.descent()) / 2f, ink)
        }
    }
}

/** Shares the candidate strip's space; previewing a flick never moves the keyboard. */
internal class FlickGuide(context: Context) : LinearLayout(context) {
    private val cells = List(4) {
        TextView(context).apply {
            gravity = Gravity.CENTER
            setPadding(context.px(2), 0, context.px(2), 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    }
    private val arrows = listOf("←", "↑", "→", "↓")
    private var owner: View? = null
    private var selected: Direction? = null

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        for (cell in cells) addView(cell, LayoutParams(0, -1, 1f))
    }

    fun show(key: View, choices: List<String>, dir: Direction, colors: KeyColors) {
        if (owner === key && selected == dir) return
        owner = key
        selected = dir
        setBackgroundColor(colors.background)
        for ((index, cell) in cells.withIndex()) {
            val focused = dir.ordinal == index + 1
            val value = choices.getOrNull(index + 1).orEmpty()
            cell.visibility = if (dir == Direction.TAP || focused) VISIBLE else GONE
            cell.setTextColor(colors.foreground(colors.background))
            cell.textSize = if (focused && value.length <= 8) 20f else 14f
            cell.text = arrows[index] + "  " + value.ifEmpty { "—" }
        }
        visibility = VISIBLE
    }

    fun hide(key: View? = null) {
        if (key != null && owner !== key) return
        owner = null
        selected = null
        visibility = GONE
    }
}
