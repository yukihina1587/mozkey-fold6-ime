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
            val rows = KeyboardLayout.rows(layout, false, globe = true, enter = "完了")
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
        check(label(board, "あ").visibility == View.VISIBLE)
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
