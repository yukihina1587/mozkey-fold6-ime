package jp.mozkey.fold6

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.TextView

/** Run on Android's main thread. Preferences and widths are isolated from the installed keyboard. */
object KeyboardChecks {
    fun run(context: Context) {
        check(direction(-22f, 1f, 18f) == Direction.LEFT)
        check(direction(-4f, 3f, 18f) == Direction.TAP)
        check(direction(1f, 19f, 18f) == Direction.DOWN)
        check(KeyboardLayout.modified("つ") == "っ" && KeyboardLayout.modified("ぱ") == "は")
        for (layout in Panel.entries) {
            val rows = if (KeyboardLayout.twelveKeys(layout)) KeyboardLayout.characters(layout, false)
                else KeyboardLayout.wideRows(layout, false, "完了")
            check(rows.size == 4)
            val left = KeyboardLayout.splitRows(rows, false)
            val right = KeyboardLayout.splitRows(rows, true)
            check(rows.indices.all { i -> left[i] + right[i] == rows[i] })
        }
        val config = Configuration(context.resources.configuration).apply { smallestScreenWidthDp = 680 }
        val file = "fold_keyboard_test_" + SystemClock.elapsedRealtimeNanos()
        val test = object : ContextWrapper(context.createConfigurationContext(config)) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(file, mode)
        }
        try { interactions(test); candidateGestures(test) } finally { context.deleteSharedPreferences(file) }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
    private fun label(view: View, value: String) = descendants(view).filterIsInstance<TextView>()
        .first { it.text == value }
    private fun lay(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }
    private fun touch(view: View, action: Int, x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(time, time, action, x, y, 0)
        try { view.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    private fun interactions(context: Context) {
        val options = Options(context)
        val events = mutableListOf<String>()
        val board = KeyboardBoard(context, options, object : KeyboardListener {
            override fun key(panel: Panel, key: Key, direction: Direction) {
                events += if (key.command == Command.SPACE) options.shortcuts[direction.ordinal - 1]
                    else panel.name + "/" + key.value(direction)
            }
            override fun longKey(command: Command) {}
            override fun expression(text: String) { events += text }
            override fun pick(choice: Suggestion) {}
            override fun feedback() {}
        })
        fun width(dp: Int) {
            lay(board, context.px(dp), context.px(300))
            board.begin(null, "改行", false)
            lay(board, context.px(dp), context.px(300))
        }
        width(640)
        fun labels(value: String) = descendants(board).filterIsInstance<TextView>().filter { it.text == value }.toList()
        fun bounds(view: View): android.graphics.Rect {
            val r = android.graphics.Rect(0, 0, view.width, view.height)
            board.offsetDescendantRectToMyCoords(view, r)
            return r
        }
        val back = bounds(labels("⌫").single())
        val enter = bounds(labels("改行").single())
        val blank = bounds(labels("空白").single())
        check(back.left == enter.left && enter.left == blank.left && blank.bottom <= enter.top)
        check(enter.height() >= back.height() * 1.9)
        label(board, "右").performClick()
        label(board, "記号").performClick()
        check(labels("j").isNotEmpty() && labels("#+=").isNotEmpty())
        label(board, "記号").performLongClick()
        check(labels("#+=").isEmpty() && labels("5").size == 1)
        val j = label(board, "j")
        touch(j, MotionEvent.ACTION_DOWN, 100f, 15f)
        touch(j, MotionEvent.ACTION_UP, 100f - context.px(24), 16f)
        label(board, "5").performClick()
        val space = label(board, "空白")
        touch(space, MotionEvent.ACTION_DOWN, 100f, 15f)
        touch(space, MotionEvent.ACTION_UP, 100f - context.px(24), 15f)
        check(events == listOf("ROMAJI_FLICK/k", "NUMPAD/5", "_")) { events }
        label(board, "☺").performClick()
        label(board, "😀").performLongClick()
        label(board, "お気に入り").performClick()
        label(board, "😀").performClick()
        check(events.last() == "😀" && options.recent.first() == "😀")
        board.begin(null, "改行", true)
        label(board, "☺").performClick()
        check(descendants(board).filterIsInstance<TextView>().none { it.text == "履歴" })
        width(360)
        check(descendants(board).filterIsInstance<TextView>().none { it.text == "5" })
        val a = label(board, "あ")
        check(a is FlickKeyView && a.visibility == View.VISIBLE)
        val lower = bounds(label(board, "わ"))
        check(lower.left == bounds(label(board, "か")).left && lower.top > bounds(label(board, "ら")).top)
        val preview = descendants(board).filterIsInstance<FlickGuide>().single()
        fun visibleHints() = descendants(preview).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }
            .map { it.text.toString() }.toList()
        touch(a, MotionEvent.ACTION_DOWN, 100f, 100f)
        check(preview.visibility == View.VISIBLE && visibleHints() == listOf("←  い", "↑  う", "→  え", "↓  お"))
        touch(a, MotionEvent.ACTION_MOVE, 100f, 100f - context.px(26))
        check(visibleHints() == listOf("↑  う") && a.selectedDirection == Direction.UP)
        touch(a, MotionEvent.ACTION_UP, 100f, 100f - context.px(26))
        check(events.last() == "KANA_FLICK/う" && preview.visibility == View.GONE)

        val drag = context.px(28).toFloat()
        for ((dir, delta, expected) in listOf(
            Triple(Direction.LEFT, -drag to 0f, "い"),
            Triple(Direction.RIGHT, drag to 0f, "え"),
            Triple(Direction.DOWN, 0f to drag, "お"),
        )) {
            touch(a, MotionEvent.ACTION_DOWN, 100f, 100f)
            touch(a, MotionEvent.ACTION_MOVE, 100f + delta.first, 100f + delta.second)
            check(a.selectedDirection == dir && visibleHints().single().endsWith(expected))
            touch(a, MotionEvent.ACTION_UP, 100f + delta.first, 100f + delta.second)
            check(events.last() == "KANA_FLICK/" + expected && preview.visibility == View.GONE)
        }

        options.shortcuts = listOf("左の定型文", "", "_", "ありがとう")
        board.begin(null, "次へ", false)
        val custom = label(board, "空白")
        touch(custom, MotionEvent.ACTION_DOWN, 100f, 15f)
        check(visibleHints() == listOf("←  左の定型文", "↑  —", "→  _", "↓  ありがとう"))
        val eventCount = events.size
        touch(custom, MotionEvent.ACTION_CANCEL, 100f, 15f)
        check(preview.visibility == View.GONE && events.size == eventCount)

        options.preview = false
        val silent = label(board, "か")
        touch(silent, MotionEvent.ACTION_DOWN, 20f, 20f)
        check(silent is FlickKeyView && preview.visibility == View.GONE)
        touch(silent, MotionEvent.ACTION_CANCEL, 20f, 20f)
        options.independent = false
        width(640)
        check(labels("空白").size == 1 && labels("ら").size == 1 && labels("左").isEmpty())
        options.cover = Panel.KANA_QWERTY
        width(360)
        check(labels("q").size == 1 && labels("空白").size == 1 && labels("改行").size == 1)
    }

    private fun candidateGestures(context: Context) {
        var picked: Suggestion? = null
        val strip = Suggestions(context, Options(context), { picked = it }, {})
        val original = Suggestion("変換", Engine.Candidate(2, "変換"), 2)
        val replaced = Suggestion("別の候補", Engine.Candidate(2, "別の候補"), 2)
        fun show(first: Suggestion) = listOf(first) + (1..20).map { Suggestion("候補" + it, null, 2) }
        strip.update(show(original))
        lay(strip, context.px(360), context.px(46))
        val scroller = descendants(strip).filterIsInstance<HorizontalScrollView>().first()
        val chip = label(scroller, "変換")
        val x = chip.width / 2f
        touch(scroller, MotionEvent.ACTION_DOWN, x, 20f)
        strip.update(show(replaced))
        check(chip.parent != null && chip.text == original.value)
        // Accessibility and normal View clicks share the listener for the originally displayed value.
        chip.performClick()
        check(picked == original)
        picked = null
        touch(scroller, MotionEvent.ACTION_MOVE, x - context.px(50), 20f)
        touch(scroller, MotionEvent.ACTION_CANCEL, 0f, 20f)
        check(picked == null)
        strip.update(show(replaced))
        val newChip = label(scroller, "別の候補")
        newChip.performClick()
        check(picked == replaced)
    }
}
