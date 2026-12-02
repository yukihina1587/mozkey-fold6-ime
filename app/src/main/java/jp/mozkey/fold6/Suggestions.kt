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
) : LinearLayout(context) {
    private var down = false
    private var shown = emptyList<Suggestion>()
    private var incoming = emptyList<Suggestion>()
    private val chips = LinearLayout(context)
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
    private val indicator = TextView(context)
    private val controls = LinearLayout(context)
    private val emoji = TextView(context)
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        scroller.isHorizontalScrollBarEnabled = false
        indicator.gravity = Gravity.CENTER
        indicator.textSize = 11f
        addView(indicator, LayoutParams(context.px(14), -1))
        scroller.addView(chips)
        addView(scroller, LayoutParams(0, -1, 1f))
        addView(controls, LayoutParams(-2, -1))
        emoji.gravity = Gravity.CENTER
        emoji.textSize = 22f
        emoji.setOnClickListener { palette() }
        addView(emoji, LayoutParams(context.px(48), -1))
        showingPalette(false)
    }
    fun setControls(buttons: List<View>) {
        controls.removeAllViews()
        for (button in buttons) controls.addView(button, LayoutParams(context.px(36), -1))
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
        for (candidate in shown) {
            val button = TextView(context)
            button.gravity = Gravity.CENTER
            button.typeface = Typeface.DEFAULT
            button.textSize = options.candidateSp.toFloat()
            button.text = candidate.value
            button.setTextColor(options.palette().let { it.foreground(it.background) })
            button.setPadding(context.px(14), 0, context.px(14), 0)
            button.minWidth = context.px(44)
            button.setSingleLine()
            button.setOnClickListener { choose(candidate) }
            chips.addView(button, LayoutParams(-2, -1))
        }
        if (start) scroller.scrollTo(0, 0)
    }
}
