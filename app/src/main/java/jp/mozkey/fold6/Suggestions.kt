package jp.mozkey.fold6

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

internal data class Suggestion(val value: String, val native: Engine.Candidate?, val revision: Long)

internal fun Context.px(dp: Int) = (dp * resources.displayMetrics.density + .5f).toInt()

/** Keep chip views and their listeners fixed for the lifetime of a touch, including drags. */
internal class Suggestions(
    context: Context, private val options: Options, private val choose: (Suggestion) -> Unit,
    private val palette: () -> Unit,
    private val quickSettings: (() -> Unit)? = null,
) : LinearLayout(context) {
    private var down = false
    private var shown = emptyList<Suggestion>()
    private var incoming = emptyList<Suggestion>()
    private val chips = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroller = object : HorizontalScrollView(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) down = true
            val handled = super.dispatchTouchEvent(event)
            if (event.actionMasked in listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL)) {
                down = false
                post { if (!down) paint() }
            }
            return handled
        }
    }
    private val handTools = LinearLayout(context)
    private val indicator = TextView(context)
    private val controls = LinearLayout(context)
    private val controlScroller = HorizontalScrollView(context).apply { addView(controls); isHorizontalScrollBarEnabled = false }
    private val emoji = TextView(context)
    private var emojiKey: View? = null
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        scroller.isHorizontalScrollBarEnabled = false
        indicator.gravity = Gravity.CENTER
        indicator.textSize = 11f
        addView(TextView(context).apply {
            text = "⚙︎"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(options.palette().let { it.foreground(it.background) })
            if (quickSettings != null) {
                contentDescription = "クイック設定を開く"
                isFocusable = true
                setOnClickListener { quickSettings.invoke() }
            } else importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(context.px(44), -1))
        addView(handTools, LayoutParams(-2, -1))
        addView(indicator, LayoutParams(context.px(14), -1))
        scroller.addView(chips, LayoutParams(-2, -1))
        scroller.isFillViewport = true
        addView(scroller, LayoutParams(0, -1, 1f))
        addView(controlScroller, LayoutParams(-2, -1))
        emoji.gravity = Gravity.CENTER
        emoji.textSize = 22f
        emoji.setOnClickListener { palette() }
        addView(emoji, LayoutParams(context.px(48), -1))
        showingPalette(false)
    }
    /** Hidden when the emoji key has been moved into the keys; shown again to leave the open palette. */
    fun showEmoji(visible: Boolean) {
        emoji.visibility = if (visible) VISIBLE else GONE
    }

    fun placeEmoji(host: LinearLayout) {
        if (emoji.parent === host) return
        (emoji.parent as? LinearLayout)?.removeView(emoji)
        host.addView(emoji, LayoutParams(context.px(EMOJI_WIDTH), -1))
    }

    /** Put [view] in the ☺ slot instead of the button, e.g. the editable emoji control in the layout editor. */
    fun setEmojiKey(view: View?) {
        emojiKey?.let { (it.parent as? LinearLayout)?.removeView(it) }
        emojiKey = view
        val host = emoji.parent as? LinearLayout ?: return
        if (view != null) host.addView(view, host.indexOfChild(emoji) + 1, LayoutParams(context.px(EMOJI_WIDTH), -1))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = View.MeasureSpec.getSize(widthMeasureSpec)
        val requested = (0 until controls.childCount).sumOf { controls.getChildAt(it).layoutParams.width }
        val fixed = context.px(14 + 44 + 44 * handTools.childCount + (if (emoji.parent === this && (emoji.visibility == VISIBLE || emojiKey != null)) EMOJI_WIDTH else 0))
        val remaining = (available - fixed).coerceAtLeast(0)
        val limit = maxOf(remaining / 2, remaining - context.px(64))
        controlScroller.layoutParams.width = minOf(limit, requested)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setHandButtons(buttons: List<View>) {
        handTools.removeAllViews()
        for (button in buttons) handTools.addView(button, LayoutParams(context.px(44), -1))
    }

    fun setControls(buttons: List<View>) {
        controls.removeAllViews()
        for (button in buttons) controls.addView(button, LayoutParams(maxOf(context.px(36), button.minimumWidth), -1))
    }

    fun showingPalette(open: Boolean) {
        emoji.text = if (open) "⌨" else "☺"
        emoji.contentDescription = if (open) "キーボードに戻る" else "絵文字・顔文字"
        emoji.setTextColor(options.palette().let { it.foreground(it.background) })
    }
    fun status(pending: Boolean, applied: Boolean) {
        indicator.text = if (pending || applied) "●" else ""
        indicator.setTextColor(if (pending) 0xffad791c.toInt() else 0xff16836e.toInt())
        indicator.contentDescription = when { pending -> "Zenz 処理中"; applied -> "Zenz 適用済み"; else -> null }
    }
    fun update(values: List<Suggestion>) {
        incoming = values
        if (!down) paint()
    }
    private fun paint() {
        if (incoming == shown) return
        val start = incoming.firstOrNull()?.revision != shown.firstOrNull()?.revision
        shown = incoming
        chips.removeAllViews()
        val rows = options.candidateRows
        val textSp = CandidateMetrics.textSp(rows, options.candidateSp)
        val padding = if (rows > 1) CandidateMetrics.ROWS_CHIP_PADDING else CandidateMetrics.SINGLE_PADDING
        val visible = scroller.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val lines = arrangeRows(shown, { context.chipWidth(it.value, textSp, padding) }, rows, visible)
        for (line in lines) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            for ((candidate, gap) in line) {
                if (gap > 0) row.addView(context.candidateGap(gap))
                row.addView(chip(candidate, textSp, padding), LayoutParams(-2, -1))
            }
            chips.addView(row, LayoutParams(-2, 0, 1f))
        }
        if (start) scroller.scrollTo(0, 0)
    }

    private fun chip(candidate: Suggestion, textSp: Float, padding: Int) = TextView(context).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT
        textSize = textSp
        text = candidate.value
        setTextColor(options.palette().let { it.foreground(it.background) })
        setPadding(context.px(padding), 0, context.px(padding), 0)
        minWidth = context.px(CandidateMetrics.MIN_CHIP)
        setSingleLine()
        setOnClickListener { choose(candidate) }
    }

    private companion object {
        const val EMOJI_WIDTH = 48
    }
}
