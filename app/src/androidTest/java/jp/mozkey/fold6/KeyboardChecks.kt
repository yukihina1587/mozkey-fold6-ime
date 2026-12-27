package jp.mozkey.fold6

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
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
        val all = QwertyFlicks.rows.joinToString("")
        check(all.toSet() == ('a'..'z').toSet() && all.length == 26)
        val symbols = all.flatMap { QwertyFlicks.defaults(it) }.toSet()
        check(('!'..'~').filterNot(Char::isLetter).all { it.toString() in symbols })
        for (key in all) {
            check(QwertyFlicks.defaults(key).size == 4 && QwertyFlicks.defaults(key).any { it.isNotEmpty() })
        }
        externalEdits()
        editorVisibility()
        val config = Configuration(context.resources.configuration).apply { smallestScreenWidthDp = 680 }
        val file = "fold_keyboard_test_" + SystemClock.elapsedRealtimeNanos()
        val test = object : ContextWrapper(context.createConfigurationContext(config)) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(file, mode)
        }
        try { interactions(test); flickLabelDialog(test); emojiKey(test); handGutter(); wideQwerty(); latinFlicks(); expressions(test); blockSizes(test); swapPreview(test); candidateGestures(test) } finally { context.deleteSharedPreferences(file) }
    }

    private fun externalEdits() {
        val composing = EditorComposition()
        check(!composing.endedByEditor(1, 0, 0, -1, -1))
        composing.active = true
        check(!composing.endedByEditor(0, 1, 1, -1, -1))
        check(!composing.endedByEditor(1, 2, 2, 0, 2))
        check(composing.endedByEditor(2, 0, 0, -1, -1))
        check(composing.endedByEditor(2, 2, 2, -1, -1))
        check(composing.endedByEditor(2, 4, 4, 0, 2))
        composing.active = false
        composing.active = true
        check(!composing.endedByEditor(0, 1, 1, -1, -1))
        check(composing.endedByEditor(1, 0, 0, -1, -1))
    }

    private fun editorVisibility() {
        val visibility = EditorVisibility()
        fun marker(bottom: Float, offset: Float = 0f, visible: Boolean = true) =
            android.view.inputmethod.CursorAnchorInfo.Builder()
                .setMatrix(android.graphics.Matrix().apply { setTranslate(0f, offset) })
                .setInsertionMarkerLocation(24f, bottom - 20f, bottom - 5f, bottom,
                    if (visible) android.view.inputmethod.CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION
                    else android.view.inputmethod.CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION)
                .build()
        check(!visibility.canOverlay(500, 48))
        visibility.update(marker(90f, 100f))
        check(visibility.canOverlay(500, 48))
        visibility.update(marker(10f, visible = false))
        check(!visibility.canOverlay(500, 48))
        visibility.update(marker(400f, 52f))
        check(!visibility.canOverlay(500, 48))
        visibility.update(marker(60f))
        check(!visibility.canOverlay(500, 48))
        visibility.reset()
        check(!visibility.canOverlay(500, 48))
        visibility.update(marker(60f))
        check(visibility.canOverlay(500, 48))
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
    private fun label(view: View, value: String) = descendants(view).filterIsInstance<TextView>()
        .first { it.text.toString() == value }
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
                events += if (key.command == Command.SPACE && direction == Direction.TAP) "SPACE"
                    else if (key.command == Command.SPACE) key.value(direction) else panel.name + "/" + key.value(direction)
            }
            override fun longKey(command: Command) {}
            override fun edit(action: EditAction, select: Boolean, steps: Int) { events += "${action.name}:$select:$steps" }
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
        fun labels(value: String) = descendants(board).filterIsInstance<TextView>().filter { it.text.toString() == value }.toList()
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
        // Palette items live in a recycling grid, so act on the grid by position.
        fun grid() = descendants(board).filterIsInstance<android.widget.GridView>().single()
        check(grid().adapter.getItem(0) == "😀")
        grid().onItemLongClickListener.onItemLongClick(grid(), null, 0, 0)
        label(board, "お気に入り").performClick()
        check(grid().adapter.getItem(0) == "😀")
        grid().performItemClick(null, 0, 0)
        check(events.last() == "😀" && options.recent.first() == "😀")
        board.begin(null, "改行", true)
        label(board, "☺").performClick()
        check(descendants(board).filterIsInstance<TextView>().none { it.text == "履歴" })
        width(360)
        check(descendants(board).filterIsInstance<TextView>().none { it.text == "5" })
        val a = label(board, "あ")
        check(a is FlickKeyView && a.visibility == View.VISIBLE)
        for (threshold in listOf(4, 17, 64)) {
            options.distance = threshold
            for (step in listOf(threshold - 1, threshold)) {
                touch(a, MotionEvent.ACTION_DOWN, 0f, 0f)
                touch(a, MotionEvent.ACTION_UP, context.px(step).toFloat(), 0f)
                check(events.last() == if (step < threshold) "KANA_FLICK/あ" else "KANA_FLICK/え")
            }
        }
        options.distance = Options.defaultDistance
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
        // The permanent shortcut works even after all four space flicks were reassigned.
        val numericSwitch = label(board, "123")
        touch(numericSwitch, MotionEvent.ACTION_DOWN, 20f, 20f)
        touch(numericSwitch, MotionEvent.ACTION_UP, 20f, 20f + drag)
        check(events.last() == "_" && labels("あ").isNotEmpty())
        numericSwitch.performClick()
        check(labels("5").size == 1)

        options.placement = SplitPlacement(64, 55, PanePlacement(85, 16, 36), PanePlacement(82, 20, 4))
        width(700)
        val touches = android.graphics.Region()
        check(board.floatingTouchRegion(touches))
        val leftEdge = bounds(label(board, "記号"))
        val rightKeys = bounds(label(board, "3"))
        check(leftEdge.left >= context.px(16) && rightKeys.top - leftEdge.top >= context.px(31))
        check(bounds(label(board, "4")).left - bounds(label(board, "d")).right >= context.px(64))
        val gapX = (bounds(label(board, "4")).left + bounds(label(board, "d")).right) / 2
        check(!touches.contains(gapX, rightKeys.centerY()) && !touches.contains(gapX, context.px(20)))
        check(touches.contains(leftEdge.centerX(), leftEdge.centerY()) && touches.contains(rightKeys.centerX(), rightKeys.centerY()))
        options.showAppInGaps = false
        width(700)
        check(!board.floatingTouchRegion(touches))
        options.showAppInGaps = true
        width(700)
        // The large screen uses the same one-hand button as the cover screen, not text buttons in the toolbar.
        check(labels("左寄せ").isEmpty() && labels("右寄せ").isEmpty())
        options.dock = Dock.LEFT
        options.dock = Dock.SPLIT
        width(700)
        descendants(board).first { it.contentDescription == "片手入力に切り替える" }.performClick()
        lay(board, context.px(700), context.px(350))
        check(labels("5").isEmpty() && bounds(label(board, "改行")).right < context.px(380))
        val oneHandSpace = bounds(label(board, "空白"))
        check(board.floatingTouchRegion(touches) && !touches.contains(context.px(650), oneHandSpace.centerY()))
        descendants(board).single { it.contentDescription == "キーボードを右寄せ" }.performClick()
        lay(board, context.px(700), context.px(350))
        check(labels("j").size == 1 && bounds(label(board, "記号")).left > context.px(350))
        check(bounds(label(board, "空白")).left > oneHandSpace.left)
        descendants(board).single { it.contentDescription == "分割に戻す" }.performClick()
        check(labels("j").size == 1 && labels("5").size == 1)
        options.independent = false
        width(640)
        check(labels("空白").size == 1 && labels("ら").size == 1 && labels("左").isEmpty())
        options.coverJapanese = Panel.KANA_QWERTY
        width(360)
        check(labels("q").size == 1 && labels("空白").size == 1 && labels("改行").size == 1)
        check(!board.floatingTouchRegion(touches))
        options.preview = true
        fun flick(keyLabel: String, x: Float, y: Float) {
            val key = label(board, keyLabel)
            touch(key, MotionEvent.ACTION_DOWN, 100f, 100f)
            touch(key, MotionEvent.ACTION_UP, 100f + x, 100f + y)
        }
        flick("u", 0f, drag)
        check(events.last() == "KANA_QWERTY/_")
        val qSpace = label(board, "空白")
        val count = events.size
        check(qSpace !is FlickKeyView)
        flick("空白", -drag, 0f)
        check(events.size == count)
        qSpace.performClick()
        check(events.last() == "SPACE")

        options.setQwertyFlicks('u', listOf("[", "★", "]", ""))
        width(360)
        val u = label(board, "u")
        touch(u, MotionEvent.ACTION_DOWN, 100f, 100f)
        check(visibleHints() == listOf("←  [", "↑  ★", "→  ]", "↓  —"))
        touch(u, MotionEvent.ACTION_UP, 100f - drag, 100f)
        check(events.last() == "KANA_QWERTY/[")
        val afterLeft = events.size
        flick("u", 0f, drag)
        check(events.size == afterLeft)
        label(board, "⇧").performClick()
        flick("U", 0f, -drag)
        check(events.last() == "KANA_QWERTY/★")
        flick("u", drag, 0f)
        check(events.last() == "KANA_QWERTY/]")
        options.independent = true
        options.left = Panel.ALPHABET
        width(700)
        check(label(board, "空白") !is FlickKeyView)
        flick("u", 0f, -drag)
        check(events.last() == "ALPHABET/★")
        options.left = Panel.ROMAJI_FLICK
        options.independent = false
        options.coverJapanese = Panel.ROMAJI_FLICK
        options.coverEnglish = Panel.ALPHABET
        options.coverMode = CoverMode.ENGLISH
        width(360)
        label(board, "q").performClick()
        check(events.last() == "ALPHABET/q" && labels("左寄せ").isEmpty())
        label(board, "あA").performClick()
        label(board, "a").performClick()
        check(events.last() == "ROMAJI_FLICK/a")
        label(board, "あA").performClick()
        label(board, "a").performClick()
        check(events.last() == "ALPHABET/a")
        // Password, URL and email fields open in the chosen English layout and return to it after a trip to Japanese.
        val passwordType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        val urlType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        check(fieldPanel(android.text.InputType.TYPE_CLASS_NUMBER, false, Panel.ALPHABET) == Panel.NUMPAD)
        check(fieldPanel(android.text.InputType.TYPE_CLASS_TEXT, false, Panel.ALPHABET) == null)
        options.coverJapanese = Panel.KANA_FLICK
        for ((english, letter) in listOf(Panel.ALPHABET to "q", Panel.LATIN_FLICK to "@")) {
            options.coverEnglish = english
            check(fieldPanel(urlType, false, english) == english)
            board.begin(fieldPanel(passwordType, true, options.coverEnglish), "完了", true)
            lay(board, context.px(360), context.px(300))
            label(board, letter).performClick()
            check(events.last() == "${english.name}/$letter") { events.last() }
            label(board, "あA").performClick()
            check(labels("あ").isNotEmpty() && labels(letter).isEmpty())
            label(board, "あA").performClick()
            label(board, letter).performClick()
            check(events.last() == "${english.name}/$letter") { events.last() }
        }
        options.coverEnglish = Panel.LATIN_FLICK
        width(360)
        label(board, "a").performClick()
        check(events.last() == "LATIN_FLICK/a")
        options.coverMode = CoverMode.SYMBOL
        width(360)
        check(labels("#+=").size == 1)
        val layout = ControlLayout(ControlPosition.TOP, listOf(ControlSlot(ControlKey.ENTER, 200),
            ControlSlot(ControlKey.LEFT), ControlSlot(ControlKey.LANGUAGE), ControlSlot(ControlKey.RIGHT)))
        options.controls = ControlLayout()
        width(360)
        val normalEnter = label(board, "改行").width
        options.controls = layout.copy(position = ControlPosition.STANDARD)
        width(360)
        check(label(board, "改行").width > normalEnter * 1.5)
        options.controls = layout
        options.coverMode = CoverMode.JAPANESE
        for (panel in listOf(Panel.KANA_FLICK, Panel.KANA_QWERTY)) {
            options.coverJapanese = panel
            width(360)
            val confirm = labels("改行").single()
            val arrow = labels("←").single()
            val mode = labels("あA").single()
            val first = label(board, if (panel == Panel.KANA_FLICK) "あ" else "q")
            check(bounds(confirm).right <= bounds(arrow).left && bounds(arrow).right <= bounds(mode).left)
            check(bounds(confirm).bottom <= bounds(first).top && confirm.width > 1.8 * arrow.width)
            board.showComposing(true)
            check(labels("確定").single() === confirm)
            board.showComposing(false)
            mode.performClick()
            check(labels("a").isNotEmpty())
        }
        options.controls = layout.copy(position = ControlPosition.BOTTOM, leftCount = 1)
        options.independent = true
        width(700)
        check(bounds(labels("改行").single()).top >= bounds(label(board, "j")).bottom)
        check(bounds(labels("←").single()).left > bounds(label(board, "改行")).right)
        label(board, "右").performClick()
        label(board, "あA").performClick()
        check(labels("j").size == 2 && labels("q").size == 1 && labels("5").isEmpty())
        options.dock = Dock.LEFT
        width(700)
        check(bounds(label(board, "→")).right < context.px(400))
        options.dock = Dock.SPLIT
        options.coverMode = CoverMode.JAPANESE
        options.coverJapanese = Panel.KANA_FLICK
        options.left = Panel.KANA_FLICK
        options.right = Panel.NUMPAD
        options.controls = ControlLayout()
            .move(PlacedKey(ControlKey.NUMBER, 0, KeyZone.ROW1, 1, 150), 0)
            .move(PlacedKey(ControlKey.LEFT, 1, KeyZone.RIGHT), 0)
            .move(PlacedKey(ControlKey.SYMBOLS, 1, KeyZone.TOP), 0)
            .move(PlacedKey(ControlKey.LANGUAGE, 0, KeyZone.BOTTOM), 0)
            .move(PlacedKey(ControlKey.ENTER, 1, KeyZone.ROW2, ControlLayout.ROW_END), 0)
        val allControls = listOf("123", "記号", "←", "→", "あA", "改行", "空白", "⌫")
        for (screenWidth in listOf(360, 700)) {
            width(screenWidth)
            for (name in allControls) check(labels(name).size == 1) { "Duplicate or missing $name on $screenWidth" }
            val kana = bounds(label(board, "あ"))
            val number = bounds(label(board, "123"))
            check(kana.right <= number.left && number.right <= bounds(label(board, "か")).left)
            check(kana.top == number.top && number.width() > kana.width() * 1.35)
            val rightTop = bounds(label(board, if (screenWidth == 700) "1" else "あ"))
            check(bounds(label(board, "記号")).bottom <= rightTop.top)
            val last = bounds(label(board, if (screenWidth == 700) "6" else "は"))
            check(bounds(label(board, "改行")).left >= last.right)
            check(bounds(label(board, "←")).left >= rightTop.right)
            flick("123", 0f, drag)
            check(events.last() == "_")
            label(board, "123").performClick()
            check(labels("あ").isEmpty())
            label(board, "あA").performClick()
            check(labels("あ").isNotEmpty())
            label(board, "記号").performClick()
            check(labels("#+=").isNotEmpty())
        }
        options.independent = false
        width(700)
        check(labels("123").size == 1 && bounds(label(board, "123")).right <= bounds(label(board, "か")).left)
        options.dock = Dock.RIGHT
        options.coverJapanese = Panel.KANA_QWERTY
        width(700)
        check(labels("q").size == 1 && bounds(label(board, "q")).right <= bounds(label(board, "123")).left)
        check(bounds(label(board, "123")).right <= bounds(label(board, "w")).left)
        check(bounds(label(board, "記号")).left > context.px(350))
        board.begin(Panel.ALPHABET, "送信", true)
        check(labels("送信").size == 1 && labels("q").size == 1)
        options.dock = Dock.SPLIT
        options.independent = true
        options.coverJapanese = Panel.KANA_FLICK
        options.controls = ControlLayout().copy(position = ControlPosition.INDIVIDUAL, pairArrows = true, pairSelectors = true)
        width(700)
        val languageBounds = bounds(label(board, "あA"))
        check(bounds(label(board, "→")).right - bounds(label(board, "←")).left <= context.px(62))
        options.controls = options.controls.swap(ControlKey.LEFT, ControlKey.LANGUAGE)
        width(700)
        val arrowLeft = bounds(label(board, "←"))
        val arrowRight = bounds(label(board, "→"))
        check(arrowLeft.left == languageBounds.left && arrowRight.right == languageBounds.right)
        check(arrowLeft.right <= arrowRight.left && arrowLeft.top == arrowRight.top)
        options.controls = options.controls.swap(ControlKey.PANE_LEFT, ControlKey.LEFT)
        width(700)
        val sideLeft = bounds(label(board, "左"))
        val sideRight = bounds(label(board, "右"))
        check(sideLeft.left == languageBounds.left && sideRight.right == languageBounds.right)
        label(board, "右").performClick()
        label(board, "あA").performClick()
        check(labels("5").isEmpty() && labels("あ").size == 2)
        width(360)
        check(labels("左").isEmpty() && labels("右").isEmpty() && labels("←").size == 1 && labels("あA").size == 1)
        options.controls = options.controls.copy(pairSelectors = false, pairArrows = false)
        width(700)
        check(label(board, "左").parent !== label(board, "右").parent)
        options.controls = ControlLayout()
        options.dock = Dock.SPLIT
        options.coverMode = CoverMode.NUMBER
        width(360)
        check(labels("5").size == 1)
        board.begin(Panel.ALPHABET, "完了", true)
        check(labels("q").size == 1)
        width(700)
        options.dock = Dock.RIGHT
        board.begin(Panel.NUMPAD, "完了", true)
        lay(board, context.px(700), context.px(350))
        check(bounds(label(board, "1")).left > context.px(350) && descendants(board).count { it.contentDescription == "全幅に戻す" } == 1)
        descendants(board).first { it.contentDescription == "全幅に戻す" }.performClick()
        lay(board, context.px(700), context.px(350))
        check(bounds(label(board, "1")).left < context.px(140))

        val customNumber = ControlLayout().move(PlacedKey(ControlKey.NUMBER, 0, KeyZone.ROW1, 1), 0)
        for (panel in Panel.entries) {
            val first = KeyboardLayout.characters(panel, false).first().first()
            val output = "_${panel.ordinal}"
            options.setKeyFlicks(panel, first, listOf(output, "", "", ""))
            options.saveControls(mapOf(panel to customNumber))
            width(360)
            board.begin(panel, "完了", false)
            lay(board, context.px(360), context.px(300))
            val number = descendants(board).single { it.contentDescription == "数字入力" }
            val key = label(board, first.label)
            check(bounds(key).right <= bounds(number).left && bounds(key).top == bounds(number).top) { panel }
            flick(first.label, -drag, 0f)
            check(events.last() == "${panel.name}/$output") { panel }
            key.performClick()
            check(events.last() == "${panel.name}/${first.label}") { panel }
            options.saveControls(mapOf(panel to null))
        }

        options.saveControls(mapOf(Panel.NUMPAD to customNumber))
        width(700)
        check(bounds(label(board, "123")).right <= bounds(label(board, "あ")).left)
        label(board, "右").performClick()
        lay(board, context.px(700), context.px(300))
        check(bounds(label(board, "あ")).right <= bounds(label(board, "123")).left)
        flick("1", -drag, 0f)
        check(events.last() == "NUMPAD/_${Panel.NUMPAD.ordinal}")
        flick("あ", -drag, 0f)
        check(events.last() == "KANA_FLICK/_${Panel.KANA_FLICK.ordinal}")

        // Freely placed keys show on both halves even when one half is QWERTY.
        options.independent = true
        options.left = Panel.KANA_FLICK
        options.right = Panel.ALPHABET
        options.controls = ControlLayout.fourRowSides()
        width(700)
        check(labels("q").size == 1 && labels("記号").size == 1 && labels("123").size == 1)
        check(labels("あA").size == 1 && labels("←").size == 1 && labels("→").size == 1)
        check(labels("⌫").size == 1 && labels("空白").size == 1 && labels("改行").size == 1)
        check(bounds(labels("記号").single()).right <= context.px(350))
        check(bounds(labels("→").single()).left >= context.px(350))
        // A QWERTY left half still shows its letters beside a flick panel, with standard and free controls.
        for (layout in listOf(ControlLayout(), ControlLayout.fourRowSides())) {
            options.left = Panel.ALPHABET
            options.right = Panel.KANA_FLICK
            options.controls = layout
            width(700)
            check(labels("q").size == 1 && labels("p").size == 1 && labels("あ").isNotEmpty())
            check(bounds(labels("q").single()).left < context.px(350))
        }
        // Top and bottom rows also reach the QWERTY half, without duplicating the keys from its bottom row.
        options.controls = ControlLayout(ControlPosition.TOP, listOf(ControlSlot(ControlKey.ENTER, 200),
            ControlSlot(ControlKey.LEFT), ControlSlot(ControlKey.LANGUAGE), ControlSlot(ControlKey.RIGHT)))
        width(700)
        check(labels("→").size == 1 && bounds(labels("→").single()).left >= context.px(350))
        for (name in listOf("あA", "←", "改行")) {
            check(labels(name).size == 1) { "Duplicate or missing $name next to QWERTY" }
        }
        options.left = Panel.KANA_FLICK
        options.right = Panel.NUMPAD

        options.coverMode = CoverMode.JAPANESE
        options.controls = ControlLayout()
        val original = options.controls
        fun keypadGeometry(layout: ControlLayout): Map<String, android.graphics.Rect> {
            options.controls = layout
            width(360)
            val preview = ControlSwapPreview(context, options) { _ -> error("Unexpected exchange") }
            preview.showPanel(Panel.KANA_FLICK)
            preview.show(layout)
            val diagram = descendants(preview).filterIsInstance<KeyboardBoard>().single()
            lay(diagram, context.px(360), context.px(300))
            val names = listOf("記号", "123", "あA", "←", "→", "⌫", "空白", "改行",
                "あ", "か", "さ", "た", "な", "は", "ま", "や", "ら", "小゛゜", "わ", "、")
            return names.associateWith { name ->
                val cell = label(diagram, name)
                val rect = android.graphics.Rect(0, 0, cell.width, cell.height)
                diagram.offsetDescendantRectToMyCoords(cell, rect)
                check(rect == bounds(label(board, name))) { "Preview differs for $name: $rect" }
                rect
            }
        }
        val before = keypadGeometry(original)
        check(before.getValue("あA").right <= before.getValue("ま").left)
        check(before.getValue("あA").centerY() in before.getValue("ま").top..before.getValue("ま").bottom)
        check(before.getValue("改行").height() >= before.getValue("空白").height() * 1.9)
        val arrows = ControlCell(ControlKey.LEFT, ControlKey.RIGHT)
        val language = ControlCell(ControlKey.LANGUAGE)
        val whole = original.exchangeCells(arrows, language, members = false)
        val wholeRects = keypadGeometry(whole)
        val mode = wholeRects.getValue("あA")
        check(mode.width() == before.getValue("あA").width() && mode.top == before.getValue("←").top)
        check(wholeRects.getValue("←").left == before.getValue("あA").left)
        check(wholeRects.getValue("→").right == before.getValue("あA").right)
        check(wholeRects.getValue("←").top == before.getValue("あA").top)
        check(before.filterKeys { it !in setOf("←", "→", "あA") } == wholeRects.filterKeys { it !in setOf("←", "→", "あA") })
        val unequal = whole.configureCell(arrows.copy(leftPercent = 70))
        val uneven = keypadGeometry(unequal)
        check(uneven.getValue("←").width() > uneven.getValue("→").width() * 2)
        check(Options(context).controls == unequal)
        val reassigned = unequal.configureCell(ControlCell(ControlKey.LEFT, ControlKey.NUMBER, 70))
        val regrouped = keypadGeometry(reassigned)
        check(regrouped["あA"] == mode && regrouped["123"] == uneven["→"])
        check(regrouped.getValue("→").bottom <= regrouped.getValue("あ").top)
        val changedHalf = unequal.exchangeCells(ControlCell(ControlKey.RIGHT), ControlCell(ControlKey.NUMBER), members = true)
        val changedRects = keypadGeometry(changedHalf)
        check(changedRects["123"] == uneven["→"] && changedRects["→"] == uneven["123"])
        check(changedRects["←"] == uneven["←"] && changedRects["あA"] == mode)
        label(board, "123").performClick()
        check(labels("5").size == 1)

        // Repair a beta-14 half-slot exchange directly by putting the other arrow beside the first.
        val oldHalf = original.exchange(ControlKey.LEFT, ControlKey.LANGUAGE)
        val repaired = keypadGeometry(oldHalf.configureCell(arrows))
        check(repaired == wholeRects)
        // Splitting the built-in cell leaves the first action full width; its sibling stays reachable.
        val separated = keypadGeometry(original.configureCell(ControlCell(ControlKey.LEFT), ControlKey.LEFT))
        check(separated.getValue("←").width() == mode.width() && separated.getValue("→").bottom <= separated.getValue("あ").top)
        val mixed = original.configureCell(ControlCell(ControlKey.LANGUAGE, ControlKey.PANE_RIGHT, 60))
        check(keypadGeometry(mixed) == before)
        options.controls = original.exchangeCells(ControlCell(ControlKey.PANE_LEFT, ControlKey.PANE_RIGHT), language, members = false)
        width(700)
        check(bounds(label(board, "あA")).width() == bounds(label(board, "記号")).width())
        check(label(board, "左").parent === label(board, "右").parent)
        label(board, "右").performClick()
        label(board, "あA").performClick()
        check(labels("5").isEmpty() && labels("あ").size == 2)

        val reordered = original.exchange(ControlKey.LANGUAGE, ControlKey.NUMBER)
        check(reordered.position == ControlPosition.STANDARD)
        val after = keypadGeometry(reordered)
        for (name in before.keys) check(after[name] == before[when (name) {
            "あA" -> "123"
            "123" -> "あA"
            else -> name
        }])
        label(board, "123").performClick()
        check(labels("1").size == 1 && labels("あ").isEmpty())
        check(Options(context).controls == reordered)

        // A split-only selector traded with a visible key must not hide that action on the cover.
        val across = reordered.exchange(ControlKey.LANGUAGE, ControlKey.PANE_RIGHT)
        check(across.actionAt(ControlKey.NUMBER, true) == ControlKey.PANE_RIGHT)
        check(across.actionAt(ControlKey.NUMBER, false) == ControlKey.LANGUAGE)
        keypadGeometry(across)
        options.controls = original

        fun quick(): QuickSettingsPanel {
            descendants(board).first { it.contentDescription == "クイック設定を開く" }.performClick()
            return descendants(board).filterIsInstance<QuickSettingsPanel>().single()
        }
        width(360)
        board.candidates(listOf(Suggestion("候補を保持", null, 7)))
        board.showComposing(true)
        fun command(name: String) = descendants(board).first { it.contentDescription == name }
        command("片手入力に切り替える").performClick()
        check(options.coverDock == Dock.RIGHT)
        command("キーボードを左寄せ").performClick()
        check(options.coverDock == Dock.LEFT && labels("確定").size == 1)
        command("片手キーボードのサイズを調整").performClick()
        val initialWidth = options.coverWidth
        val initialHeight = options.heightPercent
        command("幅を狭くする").performClick()
        command("高さを高くする").performClick()
        check(options.coverWidth == initialWidth - 5 && options.heightPercent == initialHeight + 5)
        command("幅を広くする").performClick()
        command("高さを低くする").performClick()
        command("サイズ調整を終了").performClick()
        command("全幅に戻す").performClick()
        command("片手入力に切り替える").performClick()
        check(options.coverDock == Dock.LEFT)
        options.coverWidth = 95
        width(360)
        command("キーボードを右寄せ").performClick()
        check(options.coverDock == Dock.RIGHT && command("全幅に戻す").isClickable)
        command("全幅に戻す").performClick()
        options.coverWidth = initialWidth
        board.candidates(listOf(Suggestion("候補を保持", null, 7)))
        board.showComposing(true)
        var menu = quick()
        label(menu, "編集").performClick()
        label(menu, "矢印で範囲選択").performClick()
        label(menu, "←").performClick()
        check(events.last() == "LEFT:true:1")
        label(menu, "入力・操作").performClick()
        val vibrate = options.haptic
        label(menu, "キー入力時に振動").performClick()
        check(Options(context).haptic != vibrate)
        label(menu, "入力に戻る").performClick()
        check(labels("候補を保持").size == 1 && labels("確定").size == 1)
        lay(board, context.px(360), context.px(300))
        val leftAtFullWidth = bounds(label(board, "あ")).left
        for (target in listOf(Dock.RIGHT, Dock.LEFT, Dock.SPLIT)) {
            label(quick(), target.labelFor(false)).performClick()
            lay(board, context.px(360), context.px(300))
            check(options.coverDock == target && options.dock == Dock.SPLIT)
            val rect = bounds(label(board, "あ"))
            when (target) {
                Dock.RIGHT -> check(rect.left > leftAtFullWidth)
                Dock.LEFT -> check(bounds(label(board, "確定")).right < context.px(320))
                Dock.SPLIT -> check(rect.left == leftAtFullWidth)
            }
        }

        menu = quick()
        label(menu, "配列").performClick()
        label(menu, Panel.ALPHABET.label).performClick()
        check(options.startPanel == Panel.ALPHABET && labels("q").size == 1)
        width(700)
        menu = quick()
        label(menu, "配列").performClick()
        label(menu, "右面の配列").performClick()
        label(menu, Panel.LATIN_FLICK.label).performClick()
        check(options.left == Panel.KANA_FLICK && options.right == Panel.LATIN_FLICK)
        label(quick(), "右寄せ").performClick()
        check(options.dock == Dock.RIGHT && options.coverDock == Dock.SPLIT)
        label(quick(), "分割").performClick()
        check(labels("あ").size == 1 && labels("j").size == 1)
        board.begin(Panel.NUMPAD, "完了", true)
        menu = quick()
        check(descendants(menu).filterIsInstance<TextView>().none { it.text == "配列" || it.text == "分割" })
        label(menu, "入力に戻る").performClick()
        label(board, "1").performClick()
        check(events.last() == "NUMPAD/1")
        options.right = Panel.NUMPAD
        options.coverMode = CoverMode.JAPANESE

        options.coverJapanese = Panel.KANA_FLICK
        val kanaA = KeyboardLayout.characters(Panel.KANA_FLICK, false)[0][0]
        options.setKeyFlicks(Panel.KANA_FLICK, kanaA, kanaA.flicks())
        options.saveControls(Panel.entries.associateWith { null })
        options.controls = ControlLayout.fourRowSides()
        options.preview = true
        options.holdDigits = true
        options.numberSymbols = true
        options.setFlickLabels(Panel.LATIN_FLICK, FlickLabels.GROUP)
        options.setFlickLabels(Panel.NUMPAD, FlickLabels.GROUP)
        width(360)
        menu = quick()
        label(menu, "入力・操作").performClick()
        label(menu, "中央のみ").performClick()
        check(descendants(menu).any { (it as? TextView)?.text == FlickLabels.CENTER.description })
        label(menu, "入力に戻る").performClick()
        val center = label(board, "あ") as FlickKeyView
        check(center.style == FlickLabels.CENTER && Options(context).flickLabels(Panel.KANA_FLICK) == FlickLabels.CENTER)
        for ((i, delta) in listOf(-drag to 0f, 0f to -drag, drag to 0f, 0f to drag).withIndex()) {
            touch(center, MotionEvent.ACTION_DOWN, 100f, 100f)
            check(preview.visibility == View.VISIBLE)
            touch(center, MotionEvent.ACTION_UP, 100 + delta.first, 100 + delta.second)
            check(events.last() == "KANA_FLICK/" + "いうえお"[i])
        }
        center.performLongClick()
        check(events.last() == "1")
        for (panel in listOf(Panel.KANA_FLICK, Panel.LATIN_FLICK, Panel.NUMPAD)) {
            board.begin(panel, "検索", false)
            lay(board, context.px(360), context.px(300))
            val l = bounds(label(board, "←"))
            val r = bounds(label(board, "→"))
            check(l.centerY() == r.centerY() && l.right < r.left)
            check(bounds(label(board, "検索")).centerY() == bounds(label(board, "あA")).centerY())
        }
        label(quick(), "編集").performClick()
        check(label(board, "貼り付け").isEnabled)
        label(board, "入力に戻る").performClick()
        val zero = label(board, "0") as FlickKeyView
        check(zero.style == FlickLabels.GROUP)
        touch(zero, MotionEvent.ACTION_DOWN, 100f, 100f)
        touch(zero, MotionEvent.ACTION_UP, 100f, 100f - drag)
        check(events.last() == "NUMPAD/_")
        board.begin(Panel.LATIN_FLICK, "検索", false)
        val abc = label(board, "abc")
        abc.performClick()
        check(events.last() == "LATIN_FLICK/a")
        touch(abc, MotionEvent.ACTION_DOWN, 100f, 100f)
        touch(abc, MotionEvent.ACTION_UP, 100f - drag, 100f)
        check(events.last() == "LATIN_FLICK/b")
        abc.performLongClick()
        check(events.last() == "2")
        board.begin(Panel.ALPHABET, "完了", true)
        label(quick(), "編集").performClick()
        check(!label(board, "コピー").isEnabled && !label(board, "切り取り").isEnabled)
        label(board, "入力に戻る").performClick()
        label(board, "⇧").performClick()
        label(board, "⇧").performClick()
        label(board, "A").performClick()
        label(board, "B").performClick()
        check(events.last() == "ALPHABET/B")
        label(board, "⇪").performClick()
        check(labels("b").size == 1)
        label(board, "⇧").performLongClick()
        label(board, "A").performClick()
        label(board, "B").performClick()
        check(events.last() == "ALPHABET/B")
        check(label(board, "⇪").isSelected)
        label(board, "⇪").performClick()
        check(labels("b").size == 1)
        options.spaceCursor = SpaceCursor.SLIDE
        board.begin(Panel.ALPHABET, "完了", false)
        flick("空白", context.px(30).toFloat(), 0f)
        check(events.last() == "RIGHT:false:2") { events.last() }
        options.spaceCursor = SpaceCursor.HOLD
        board.begin(Panel.ALPHABET, "完了", false)
        val heldSpace = label(board, "空白")
        touch(heldSpace, MotionEvent.ACTION_DOWN, 0f, 0f)
        heldSpace.performLongClick()
        touch(heldSpace, MotionEvent.ACTION_UP, -context.px(30).toFloat(), 0f)
        check(events.last() == "LEFT:false:2")
        width(700)
        check(label(board, "あ") is FlickKeyView && (label(board, "0") as FlickKeyView).style == FlickLabels.GROUP)
    }

    private fun flickLabelDialog(context: Context) {
        val options = Options(context)
        options.setFlickLabels(Panel.KANA_FLICK, FlickLabels.DIRECTIONS)
        val dialog = FlickLabelDialog(context, options).build()
        lay(dialog, context.px(360), context.px(800))
        // One real key preview per style, each drawn in that style.
        check(descendants(dialog).filterIsInstance<FlickKeyView>().map { it.style }.toList() == FlickLabels.entries)
        descendants(dialog).first { it.contentDescription?.startsWith(FlickLabels.CENTER.label + "、") == true }.performClick()
        check(options.flickLabels(Panel.KANA_FLICK) == FlickLabels.CENTER)
        check(Panel.KANA_FLICK.label + "：" + FlickLabels.CENTER.label in FlickLabelDialog.summary(options))
        check(descendants(dialog).any { it.isSelected && it.contentDescription?.startsWith("選択中、" + FlickLabels.CENTER.label) == true })
        descendants(dialog).first { it.contentDescription == Panel.LATIN_FLICK.label + "の表示を設定" }.performClick()
        check(descendants(dialog).filterIsInstance<FlickKeyView>().count() == FlickLabels.entries.size)
        options.setFlickLabels(Panel.KANA_FLICK, FlickLabels.DIRECTIONS)
    }

    private fun expressions(context: Context) {
        // The bundled lists hold every Unicode category and Mozc's kaomoji, far beyond the old twenty.
        val emoji = ExpressionCatalog.emoji(context)
        check(emoji.size == 9 && emoji.all { it.items.isNotEmpty() } && emoji.sumOf { it.items.size } > 1500)
        check(emoji.first().items.first() == "😀" && emoji.flatMap { it.items }.none { "🏻" in it })
        val options = Options(context)
        options.saveCustomFaces(emptyList())
        val faces = ExpressionCatalog.faces(context, options.customFaces)
        check(faces.first().label == "定番" && faces.last().key == ExpressionCatalog.MY_FACES)
        check(faces.dropLast(1).sumOf { it.items.size } > 400)
        // Pasted text keeps one clean face per line.
        val long = "x".repeat(Options.MAX_FACE_LENGTH + 1)
        check(Options.cleanFaces(listOf(" (^_^) ", "", "(^_^)", "a\u0007b", long, "(T_T)")) == listOf("(^_^)", "(T_T)"))
        check(options.saveCustomFaces(listOf("(｀・ω・´)ゞ", "(｀・ω・´)ゞ")) == 1 && options.customFaces == listOf("(｀・ω・´)ゞ"))
        check(ExpressionCatalog.faces(context, options.customFaces).last().items == listOf("(｀・ω・´)ゞ"))

        // Emoji fill small borderless cells: a 360 dp wide palette shows nine per row.
        var state = PaletteState()
        var inserted: String? = null
        fun palette() = context.expressionPalette(options, options.palette(), state, false, context.px(360),
            PaletteActions({ label, _ -> TextView(context).apply { text = label } }, { state = it }, { inserted = it }, {}))
        val emojiPalette = palette()
        lay(emojiPalette, context.px(360), context.px(300))
        val emojiGrid = descendants(emojiPalette).filterIsInstance<android.widget.GridView>().single()
        check(emojiGrid.numColumns == 9 && emojiGrid.adapter.count == emoji.first().items.size) { emojiGrid.numColumns }
        // Cells are bare text with only a touch ripple, no key outline.
        val cell = emojiGrid.getChildAt(0) as TextView
        check(cell.text == "😀" && cell.background is android.graphics.drawable.RippleDrawable &&
            (cell.background as android.graphics.drawable.RippleDrawable).numberOfLayers == 1)
        emojiGrid.performItemClick(null, 0, 0)
        check(inserted == "😀")
        label(palette(), "🐶").performClick()
        check(state.emojiGroup == 2)
        check(descendants(palette()).filterIsInstance<android.widget.GridView>().single().adapter.getItem(0) ==
            emoji[2].items.first())
        // The kaomoji tab remembers its own category, and an empty マイ explains where to add faces.
        options.saveCustomFaces(emptyList())
        state = state.copy(tab = PaletteState.FACE_TAB)
        label(palette(), "マイ").performClick()
        check(state.faceGroup == faces.lastIndex && state.emojiGroup == 2)
        check(descendants(palette()).filterIsInstance<TextView>().any { "マイ顔文字" in it.text })
    }

    private fun latinFlicks() {
        for (panel in listOf(Panel.LATIN_FLICK, Panel.ROMAJI_FLICK)) for (shifted in listOf(false, true)) {
            val keys = KeyboardLayout.characters(panel, shifted).flatten().filter { it.command == Command.LETTER }
            // No character can be typed from two different keys or directions.
            val outputs = keys.flatMap { it.outputs }.filter(String::isNotEmpty)
            check(outputs.size == outputs.distinct().size) { outputs.groupBy { it }.filterValues { it.size > 1 }.keys }
            // Flicking down gives the keypad digit: 1 to 9 on the letter keys, 0 on the quote key.
            val digits = keys.map { it.value(Direction.DOWN) }.filter { it.all(Char::isDigit) && it.isNotEmpty() }
            check(digits == listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")) { digits }
            check(keys.all { KeyboardLayout.holdDigit(panel, it) in listOf(null, it.value(Direction.DOWN)) })
        }
        val abc = KeyboardLayout.characters(Panel.LATIN_FLICK, false)[0][1]
        check(inlineLabel(abc.outputs) == "abc" && abc.value(Direction.RIGHT).isEmpty())
        check(inlineLabel(KeyboardLayout.characters(Panel.LATIN_FLICK, false)[3].last().outputs) == ".,?!-")
        // The あA key picks out the current mode, so look-alike romaji and English flick can be told apart.
        fun accented(japanese: Boolean, index: Int) = (languageLabel(japanese, android.graphics.Color.RED) as android.text.Spanned)
            .getSpans(index, index + 1, android.text.style.ForegroundColorSpan::class.java).isNotEmpty()
        check(accented(true, 0) && !accented(true, 1) && accented(false, 1) && !accented(false, 0))
        check(languageLabel(true, 0).toString() == "あA")
    }

    private fun wideQwerty() {
        // Only a QWERTY half of a keyboard with separate halves moves its controls into rows.
        check(KeyboardLayout.wideQwertySides(true, listOf(Panel.KANA_FLICK, Panel.ALPHABET)) == setOf(1))
        check(KeyboardLayout.wideQwertySides(true, listOf(Panel.KANA_QWERTY, Panel.NUMPAD)) == setOf(0))
        check(KeyboardLayout.wideQwertySides(false, listOf(Panel.KANA_FLICK, Panel.ALPHABET)).isEmpty())
        // With QWERTY on both halves one side keeps the shared columns and their side selectors.
        check(KeyboardLayout.wideQwertySides(true, listOf(Panel.ALPHABET, Panel.KANA_QWERTY)).isEmpty())
        val rows = KeyboardLayout.wideRows(Panel.ALPHABET, false, "改行")
        check(rows.first().size == 10 && rows.last().map { it.label }.containsAll(listOf("あA", "記号", "123", "空白", "改行")))
        check(rows[2].last() == KeyboardLayout.back)
    }

    private fun handGutter() {
        // A wide one-hand pane on a cover screen still leaves room for the side buttons.
        val wide = compactPanes(360, 200, 95)
        val left = wide.keepGutter(360, Dock.LEFT, HandMetrics.RAIL_MIN_GUTTER)
        check(left.left.x == 0 && 360 - left.left.width == HandMetrics.RAIL_MIN_GUTTER)
        val right = wide.keepGutter(360, Dock.RIGHT, HandMetrics.RAIL_MIN_GUTTER)
        check(right.right.x == HandMetrics.RAIL_MIN_GUTTER && right.right.x + right.right.width == 360)
        // Panes that already leave enough room are unchanged, and very small screens keep a usable pane.
        val narrow = compactPanes(360, 200, 70)
        check(narrow.keepGutter(360, Dock.LEFT, HandMetrics.RAIL_MIN_GUTTER) == narrow)
        check(compactPanes(200, 200, 95).keepGutter(200, Dock.LEFT, HandMetrics.RAIL_MIN_GUTTER).left.width == 180)
    }

    private fun emojiKey(context: Context) {
        // Layouts saved before the emoji key existed keep their keys and gain it in the toolbar.
        val old = ControlLayout.fourRowSides().individual.orEmpty().filter { it.key != ControlKey.EMOJI }
        val restored = requireNotNull(ControlLayout.decode(ControlLayout.encode(old)))
        check(restored.filter { it.key != ControlKey.EMOJI } == old)
        check(restored.single { it.key == ControlKey.EMOJI }.zone == KeyZone.TOOLBAR)
        check(ControlLayout.withEmoji(ControlKey.entries - ControlKey.EMOJI) == ControlKey.entries)
        check(ControlLayout().emojiInToolbar(false))
        // Moving it into the keys switches a preset to the free layout and takes the other key's place.
        val moved = ControlLayout().exchangeCells(ControlCell(ControlKey.EMOJI), ControlCell(ControlKey.SYMBOLS), false)
        check(moved.position == ControlPosition.INDIVIDUAL && !moved.emojiInToolbar(false))
        check(moved.placementOf(ControlKey.EMOJI)?.zone == KeyZone.LEFT)
        check(moved.placementOf(ControlKey.SYMBOLS)?.zone == KeyZone.TOOLBAR)
        check(ControlKey.from(KeyboardLayout.emoji.command) == ControlKey.EMOJI)

        // Picking a key up needs only a move, and dropping it on another reports the pair.
        var exchanged: Pair<ControlCell, ControlCell>? = null
        val host = KeyDragHost(context, Options(context).palette()) { a, b -> exchanged = a to b }
        val enter = TextView(context)
        val emoji = TextView(context)
        host.addView(enter, android.widget.FrameLayout.LayoutParams(100, 100))
        host.addView(emoji, android.widget.FrameLayout.LayoutParams(100, 100).apply { leftMargin = 200 })
        host.register(enter, ControlCell(ControlKey.ENTER))
        host.register(emoji, ControlCell(ControlKey.EMOJI))
        lay(host, 400, 200)
        touch(host, MotionEvent.ACTION_DOWN, 50f, 50f)
        touch(host, MotionEvent.ACTION_MOVE, 150f, 50f)
        check(enter.alpha < 1f)
        touch(host, MotionEvent.ACTION_MOVE, 250f, 50f)
        touch(host, MotionEvent.ACTION_UP, 250f, 50f)
        check(exchanged == ControlCell(ControlKey.ENTER) to ControlCell(ControlKey.EMOJI) && enter.alpha == 1f)
        // Releasing on the key it started from changes nothing.
        exchanged = null
        touch(host, MotionEvent.ACTION_DOWN, 50f, 50f)
        touch(host, MotionEvent.ACTION_MOVE, 90f, 90f)
        touch(host, MotionEvent.ACTION_UP, 60f, 60f)
        check(exchanged == null)
    }

    private fun blockSizes(context: Context) {
        val standard = ControlLayout()
        check(standard.placementOf(ControlKey.ENTER)?.cells == 2)
        // Converting keeps the standard look: the arrows share the fourth block of the left column.
        val converted = standard.toIndividual()
        check(converted.partner(ControlKey.LEFT) == ControlKey.RIGHT)
        check(converted.displayedKeys(false).filter { it.zone == KeyZone.LEFT }.sumOf { it.size } == 4 * ControlLayout.CELL)
        val single = standard.withSize(ControlKey.ENTER, ControlLayout.CELL)
        check(single.position == ControlPosition.INDIVIDUAL && single.placementOf(ControlKey.ENTER)?.cells == 1)
        // The freed block is filled by the key above Enter, so the column keeps four rows.
        fun column(layout: ControlLayout, zone: KeyZone) =
            layout.resolvedPlacements().filter { it.zone == zone && !layout.followsPair(it.key) }
        check(single.placementOf(ControlKey.SPACE)?.cells == 2)
        check(column(single, KeyZone.RIGHT).sumOf { it.size } == ColumnBalance.ROWS * ControlLayout.CELL)
        val untouched = setOf(ControlKey.ENTER, ControlKey.SPACE)
        check(single.resolvedPlacements().filter { it.key !in untouched } ==
            standard.resolvedPlacements().filter { it.key !in untouched })
        // Growing a key takes the block back from its nearest two-block neighbour.
        val grown = single.withSize(ControlKey.BACK, 2 * ControlLayout.CELL)
        check(column(grown, KeyZone.RIGHT).map { it.size / ControlLayout.CELL } == listOf(2, 1, 1))
        val tall = single.withSize(ControlKey.LEFT, 2 * ControlLayout.CELL)
        check(tall.placementOf(ControlKey.LEFT)!!.vertical && tall.placementOf(ControlKey.LEFT)?.cells == 2)
        // Keys placed in a band grow sideways instead.
        val wide = tall.move(PlacedKey(ControlKey.SPACE, 1, KeyZone.BOTTOM), 0).withSize(ControlKey.SPACE, 2 * ControlLayout.CELL)
        check(!wide.placementOf(ControlKey.SPACE)!!.vertical && wide.placementOf(ControlKey.SPACE)?.cells == 2)
        check(ControlLayout.decode(ControlLayout.encode(wide.resolvedPlacements())) == wide.resolvedPlacements())

        // A side column is a grid of character rows: one block per row, two blocks span two rows.
        val rows = KeyboardLayout.characters(Panel.KANA_FLICK, false)
        val placed = listOf(PlacedKey(ControlKey.BACK, 1, KeyZone.RIGHT),
            PlacedKey(ControlKey.ENTER, 1, KeyZone.RIGHT, size = 2 * ControlLayout.CELL))
        val pane = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun text(value: String) = TextView(context).apply { text = value }
        pane.fillIndividualPane(placed, rows, context.px(60), { false }, { text(it.label) }) { key, _ -> text(key.label) }
        lay(pane, context.px(360), context.px(400))
        val back = label(pane, ControlKey.BACK.label)
        val enter = label(pane, ControlKey.ENTER.label)
        val letter = label(pane, rows[0][0].label)
        check(kotlin.math.abs(back.height - letter.height) <= context.px(2)) { "${back.height} ${letter.height}" }
        check(kotlin.math.abs(enter.height - 2 * back.height) <= context.px(6)) { "${enter.height} ${back.height}" }
    }

    private fun swapPreview(base: Context) {
        // The pane selectors only exist on a two-pane screen, so render as a large inner display.
        val config = Configuration(base.resources.configuration).apply { screenWidthDp = 700; screenHeightDp = 700 }
        val context = base.createConfigurationContext(config)
        Options(base).apply { independent = true; split = true; dock = Dock.SPLIT }
        val steps = mutableListOf<ControlLayout>()
        val preview = ControlSwapPreview(context, Options(base)) { steps.add(it) }
        val controls = ControlLayout(position = ControlPosition.INDIVIDUAL, pairSelectors = true, pairArrows = true)
        preview.show(controls)
        fun tile(key: String) = descendants(preview).first { it.contentDescription == key + "を交換" }
        tile("左 右").performClick()
        check(tile("左 右").isSelected && steps.isEmpty())
        tile("左 右").performClick()
        check(!tile("左 右").isSelected && steps.isEmpty())
        tile("左 右").performClick()
        tile("あA").performClick()
        check(steps.single().placements() == controls.swap(ControlKey.PANE_LEFT, ControlKey.LANGUAGE).placements())
        preview.show(controls.copy(pairArrows = false))
        tile("←").performClick()
        tile("あA").performClick()
        check(steps.last().placements() == controls.copy(pairArrows = false).swap(ControlKey.LEFT, ControlKey.LANGUAGE).placements())

        val narrowConfig = Configuration(base.resources.configuration).apply { screenWidthDp = 360 }
        val narrow = ControlSwapPreview(base.createConfigurationContext(narrowConfig), Options(base)) { }
        narrow.show(ControlLayout())
        for (tab in listOf("左面", "右面")) {
            descendants(narrow).first { it.contentDescription == tab + "の配置を表示" }.performClick()
            lay(narrow, context.px(320), context.px(360))
            val keyboard = descendants(narrow).filterIsInstance<KeyboardBoard>().single()
            val scroll = generateSequence(keyboard.parent) { it.parent }.filterIsInstance<HorizontalScrollView>().first()
            check(keyboard.width >= narrow.width * 2 && label(keyboard, "あA").width > 0)
            check(if (tab == "左面") scroll.scrollX == 0 else scroll.scrollX >= narrow.width)
        }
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

        // Rows fill left to right, top to bottom; a full set of rows continues on the next page to the right.
        val arranged = arrangeRows(List(6) { 4 }, { it }, 2, 10)
        check(arranged.map { line -> line.map { it.second } } == listOf(listOf(0, 0, 2, 0), listOf(0, 0)))
        check(arrangeRows(List(3) { 4 }, { it }, 1, 10).single().size == 3)
        check(CandidateMetrics.headerHeight(1) < CandidateMetrics.headerHeight(2))
        check(CandidateMetrics.textSp(1, 26) == 26f && CandidateMetrics.textSp(3, 26) < 26f)

        // Dependent settings are dimmed and explain how to enable them.
        val page = LinearLayout(context)
        var enabled = false
        val rows = SettingsRows(context, page)
        rows.toggle("依存する設定", { false }, "説明", Requirement({ enabled }, "親をオンにすると使えます")) {}
        rows.refresh()
        val row = page.getChildAt(0)
        check(!row.isEnabled && descendants(page).any { (it as? TextView)?.text == "親をオンにすると使えます" && it.visibility == View.VISIBLE })
        enabled = true
        rows.refresh()
        check(row.isEnabled && descendants(page).none { (it as? TextView)?.text == "親をオンにすると使えます" && it.visibility == View.VISIBLE })
        check(SettingsRows.level(300, 500, "0.3 秒", "短め", "長め") == "短め（0.3 秒）" && SettingsRows.seconds(1500) == "1.5 秒")
    }
}
