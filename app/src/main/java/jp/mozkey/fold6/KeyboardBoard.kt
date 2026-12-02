package jp.mozkey.fold6

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal interface KeyboardListener {
    fun key(panel: Panel, key: Key, direction: Direction)
    fun longKey(command: Command)
    fun expression(text: String)
    fun pick(choice: Suggestion)
    fun feedback()
}

internal class KeyboardBoard(
    context: Context, private val options: Options, private val listener: KeyboardListener,
) : LinearLayout(context) {
    private var colors = options.palette()
    private val strip = Suggestions(context, options, listener::pick) {
        paletteOpen = !paletteOpen
        render()
    }
    private val frame = LinearLayout(context)
    private val current = mutableMapOf<Int, Panel>()
    private val caps = mutableSetOf<Int>()
    private var forced: Panel? = null
    private var enter = "確定"
    private var privateInput = false
    private var paletteOpen = false
    private var tab = 0
    private var activeSplit = false

    init {
        orientation = VERTICAL
        addView(strip, LayoutParams(-1, context.px(44)))
        addView(frame, LayoutParams(-1, -2))
        render()
    }

    fun begin(panel: Panel?, action: String, sensitive: Boolean) {
        forced = panel
        enter = action
        privateInput = sensitive
        paletteOpen = false
        tab = 0
        current.clear()
        caps.clear()
        strip.update(emptyList())
        render()
    }

    fun candidates(entries: List<Suggestion>) = strip.update(entries)
    fun status(pending: Boolean, applied: Boolean) = strip.status(pending, applied)
    private fun shouldSplit(width: Int) = options.split && forced == null &&
        resources.configuration.smallestScreenWidthDp >= 600 && width >= context.px(600)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (shouldSplit(w) != activeSplit) post { render() }
    }

    private fun render() {
        activeSplit = shouldSplit(width)
        colors = options.palette()
        setBackgroundColor(colors.background)
        strip.showingPalette(paletteOpen)
        frame.removeAllViews()
        frame.orientation = HORIZONTAL
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val normal = if (landscape) 198 else 248
        val max = (resources.configuration.screenHeightDp * .49).toInt().coerceAtLeast(118)
        frame.layoutParams = (frame.layoutParams as LayoutParams).also {
            it.height = context.px((normal * options.heightPercent / 100).coerceIn(110, max))
        }
        if (paletteOpen) { renderPalette(); return }
        val independent = activeSplit && options.independent
        val count = if (activeSplit) 2 else 1
        for (side in 0 until count) {
            if (side == 1) frame.addView(View(context), LayoutParams(context.px(options.gap), 1))
            val slot = if (independent) side else -1
            val saved = if (independent) (if (side == 0) options.left else options.right) else (forced ?: options.cover)
            val panel = current[slot] ?: saved
            val keys = KeyboardLayout.rows(panel, slot in caps, options.globe, enter)
            val rows = if (activeSplit && !independent) KeyboardLayout.splitRows(keys, side == 1) else keys
            val column = LinearLayout(context).apply { orientation = VERTICAL }
            val weight = if (side == 0) options.leftPercent else 100 - options.leftPercent
            frame.addView(column, LayoutParams(0, -1, weight.toFloat()))
            for (row in rows) {
                val line = LinearLayout(context)
                column.addView(line, LayoutParams(-1, 0, 1f))
                for (spec in row) {
                    val base = when (spec.command) { Command.ENTER -> colors.accent; else -> colors.key }
                    val button = keyButton(spec.label, base, options.borders)
                    val size = if (row.size > 7) 17f else if (spec.label.length in 2..4) 14f else 20f
                    button.textSize = size
                    installTouch(button, spec, slot, panel)
                    line.addView(button, LayoutParams(0, -1, spec.weight).apply {
                        val x = context.px(if (row.size > 7) 1 else 2)
                        setMargins(x, context.px(2), x, context.px(2))
                    })
                }
            }
        }
    }

    private fun keyButton(label: String, fill: Int, rounded: Boolean): TextView =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val paint = if (!rounded && fill == colors.key) colors.background else fill
            setTextColor(colors.foreground(paint))
            includeFontPadding = false
            background = GradientDrawable().apply {
                cornerRadius = context.px(if (rounded) 7 else 0).toFloat()
                setColor(paint)
            }
            isFocusable = true
        }

    private fun fire(spec: Key, slot: Int, panel: Panel, drag: Direction) {
        if (drag != Direction.TAP && spec.command !in listOf(Command.LETTER, Command.SPACE)) return
        if (spec.command == Command.LETTER && spec.value(drag).isEmpty()) return
        listener.feedback()
        when (spec.command) {
            Command.JAPANESE -> {
                val configured = when (slot) { 0 -> options.left; 1 -> options.right; else -> options.cover }
                current[slot] = if (KeyboardLayout.japanese(configured)) configured else options.cover
                caps.remove(slot)
                render()
            }
            Command.ENGLISH -> { current[slot] = Panel.ALPHABET; caps.remove(slot); render() }
            Command.SYMBOLS -> { current[slot] = if (panel == Panel.SYMBOL_1) Panel.SYMBOL_2 else Panel.SYMBOL_1; render() }
            Command.SHIFT -> {
                when (panel) {
                    Panel.SYMBOL_1 -> current[slot] = Panel.SYMBOL_2
                    Panel.SYMBOL_2 -> current[slot] = Panel.SYMBOL_1
                    else -> if (!caps.add(slot)) caps.remove(slot)
                }
                render()
            }
            else -> {
                listener.key(panel, spec, drag)
                if (spec.command == Command.LETTER && caps.remove(slot)) render()
            }
        }
    }

    private fun installTouch(view: TextView, spec: Key, slot: Int, panel: Panel) {
        var startX = 0f
        var startY = 0f
        var held = false
        var pointer = -1
        val isMode = spec.command in listOf(Command.JAPANESE, Command.ENGLISH, Command.SYMBOLS)
        val holdable = isMode || spec.command == Command.GLOBE || spec.command == Command.BACK
        if (holdable) view.setOnLongClickListener {
            when {
                isMode -> { listener.feedback(); current.remove(slot); caps.remove(slot); render() }
                spec.command == Command.GLOBE -> listener.longKey(Command.PICK_IME)
                else -> fire(spec, slot, panel, Direction.TAP)
            }
            true
        }
        val longAction = object : Runnable {
            override fun run() {
                if (pointer < 0) return
                held = true
                view.performLongClick()
                if (spec.command == Command.BACK) view.postDelayed(this, 80)
            }
        }
        val mainSize = view.textSize
        val choices = if (spec.command == Command.SPACE) listOf(spec.label) + options.shortcuts else spec.outputs
        if (choices.size > 1) {
            view.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    for (i in 1 until choices.size) if (choices[i].isNotEmpty()) {
                        info.addAction(AccessibilityNodeInfo.AccessibilityAction(FLICK_ACTIONS[i-1],
                            DIRECTION_NAMES[i-1] + "にフリック " + choices[i]))
                    }
                }
                override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                    val i = FLICK_ACTIONS.indexOf(action)
                    if (i >= 0 && !choices.getOrNull(i+1).isNullOrEmpty()) {
                        fire(spec, slot, panel, Direction.entries[i+1])
                        return true
                    }
                    return super.performAccessibilityAction(host, action, args)
                }
            }
        }
        fun restore() {
            view.removeCallbacks(longAction)
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, mainSize)
            view.text = spec.label
            view.alpha = 1f
        }
        fun previewCenter() {
            if (options.preview && choices.size > 1) {
                fun option(i: Int) = choices.getOrNull(i).orEmpty().take(3)
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, mainSize * .65f)
                view.text = listOf(option(2), option(1) + " " + spec.label + " " + option(3), option(4)).joinToString("\n")
            }
        }
        view.setOnClickListener { fire(spec, slot, panel, Direction.TAP) }
        view.setOnTouchListener { _, event ->
            val which = direction(event.rawX - startX, event.rawY - startY, context.px(options.distance).toFloat())
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointer = event.getPointerId(0); startX = event.rawX; startY = event.rawY; held = false
                    view.alpha = .69f
                    previewCenter()
                    if (holdable) view.postDelayed(longAction, options.longPress.toLong())
                }
                MotionEvent.ACTION_MOVE -> if (which != Direction.TAP) {
                    view.removeCallbacks(longAction)
                    if (options.preview) {
                        val hint = if (spec.command == Command.SPACE) options.shortcuts.getOrNull(which.ordinal - 1)
                            else spec.value(which)
                        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, mainSize)
                        view.text = hint?.take(5)?.ifEmpty { spec.label } ?: spec.label
                    }
                } else previewCenter()
                MotionEvent.ACTION_UP -> {
                    restore()
                    if (pointer == event.getPointerId(0) && !held) {
                        if (which == Direction.TAP) view.performClick() else fire(spec, slot, panel, which)
                    }
                    pointer = -1
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    restore(); held = true; pointer = -1
                }
            }
            true
        }
    }

    private fun renderPalette() {
        val column = LinearLayout(context).apply { orientation = VERTICAL }
        frame.addView(column, LayoutParams(-1, -1))
        val tabs = LinearLayout(context)
        column.addView(tabs, LayoutParams(-1, context.px(42)))
        val names = listOf("絵文字", "顔文字", "お気に入り", "履歴")
        for ((i, name) in names.withIndex()) {
            if (i == 3 && (privateInput || !options.expressionHistory)) continue
            val selected = i == tab
            val button = keyButton(name, if (selected) colors.accent else colors.key, true)
            button.textSize = 14f
            button.setOnClickListener { tab = i; render() }
            tabs.addView(button, LayoutParams(0, -1, 1f))
        }
        val items = when (tab) {
            0 -> EMOJI
            1 -> FACES
            2 -> options.favorites
            else -> if (privateInput) emptyList() else options.recent
        }
        if (items.isEmpty()) {
            column.addView(TextView(context).apply {
                gravity = Gravity.CENTER; setTextColor(colors.foreground(colors.background))
                text = if (tab == 2) "絵文字・顔文字を長押しして登録" else "最近使った項目がここに表示されます"
            }, LayoutParams(-1, -1))
            return
        }
        val scroll = ScrollView(context)
        column.addView(scroll, LayoutParams(-1, 0, 1f))
        val grid = GridLayout(context)
        grid.columnCount = (width / context.px(if (tab == 0) 56 else 112)).coerceIn(3, 12)
        scroll.addView(grid)
        for (item in items) {
            val display = keyButton(item, colors.key, true)
            display.textSize = if (tab == 0) 24f else 16f
            display.setOnClickListener {
                listener.feedback()
                listener.expression(item)
                if (!privateInput && options.expressionHistory) options.remember(item)
            }
            display.setOnLongClickListener {
                val added = options.favorite(item)
                announceForAccessibility(if (added) "お気に入りに登録しました" else "お気に入りから削除しました")
                if (tab == 2) render()
                true
            }
            grid.addView(display, GridLayout.LayoutParams().apply {
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                width = 0; height = context.px(48)
                setMargins(2, 2, 2, 2)
            })
        }
    }
    companion object {
        private val DIRECTION_NAMES = listOf("左", "上", "右", "下")
        private val FLICK_ACTIONS = List(4) { View.generateViewId() }
        private val EMOJI = "😀 😃 😄 😁 😆 😅 😂 🤣 😊 🙂 🙃 😉 😌 😍 🥰 😘 😋 😎 🤔 🫠 😴 🥺 😭 😤 😮 😱 🤯 🤗 🥳 🫶 👋 👍 👎 👏 🙌 🙏 💪 ✌️ 🤝 👀 ❤️ 🩷 🧡 💛 💚 💙 💜 🖤 💕 💯 ✨ ⭐ 🌸 🌈 ☀️ 🌙 🔥 🎉 🎂 🎵 📷 📱 👩‍💻 🧑‍💻 🐶 🐱 🐰 🍀 🍙 ☕".split(' ')
        private val FACES = listOf("(´∀｀)", "(^_^)", "(≧▽≦)", "(・∀・)", "(￣▽￣)", "(´ω｀)", "(^-^)/", "ヽ(´▽｀)/",
            "(*´ω｀*)", "(๑˃̵ᴗ˂̵)", "(笑)", "(^^;)", "(・・?)", "(｀・ω・´)", "(´・ω・`)", "(T_T)", "(；ω；)", "m(_ _)m", "( ˘ω˘ )", "(ﾉД`)")
    }
}
