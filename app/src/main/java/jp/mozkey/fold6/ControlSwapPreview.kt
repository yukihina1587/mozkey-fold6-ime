package jp.mozkey.fold6

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

internal enum class CellEdit(val label: String) {
    WHOLE("枠ごと交換"), MEMBER("片方だけ交換"), CONTENTS("割り当て・幅"), BLOCKS("大きさ")
}

/** Render the IME with the dialog draft. Only operation keys are interactive in this view. */
internal class SwapDisplay(val layout: ControlLayout, val split: Boolean, val left: Panel, val right: Panel,
                           val single: Panel, val side: Int, private val selected: ControlCell?, val edit: CellEdit,
                           private val select: (ControlCell, ControlKey?) -> Unit,
                           private val register: (View, ControlCell) -> Unit) {
    fun bind(view: TextView, key: ControlKey?, colors: KeyColors) {
        if (key == null) {
            view.isFocusable = false
            return
        }
        val cell = ControlCell(key)
        bindTarget(view, cell, null)
        if (selected == cell) highlight(view, colors)
    }

    fun bindPair(pair: LinearLayout, cell: ControlCell, rail: ControlKey?, colors: KeyColors) {
        if (edit == CellEdit.MEMBER) return
        for (i in 0 until pair.childCount) {
            val half = pair.getChildAt(i) as TextView
            half.setOnClickListener(null)
            half.isClickable = false
            half.isFocusable = false
            half.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            half.contentDescription = null
            if (selected == cell) highlight(half, colors)
        }
        bindTarget(pair, cell, rail)
    }

    private fun bindTarget(view: View, cell: ControlCell, rail: ControlKey?) {
        view.contentDescription = cell.label + when (edit) {
            CellEdit.CONTENTS -> "の枠を編集"
            CellEdit.BLOCKS -> "の大きさを変更"
            else -> "を交換"
        }
        view.isSelected = selected == cell
        view.isFocusable = true
        view.setOnClickListener { select(cell, rail) }
        // Dragging a key onto another exchanges their places; KeyDragHost runs the gesture.
        register(view, cell)
    }

    private fun highlight(view: TextView, colors: KeyColors) {
        (view.background?.mutate() as? GradientDrawable)?.setColor(colors.accent)
        view.setTextColor(colors.accentText)
    }
}

internal class ControlSwapPreview(context: Context, private val options: Options,
                                 private val update: (ControlLayout) -> Unit) : LinearLayout(context) {
    private val palette = options.palette()
    private val wide = resources.configuration.screenWidthDp >= 600
    private val modes = if (wide) listOf(if (options.independent) "左右独立" else "左右分割", "1面") else listOf("左面", "右面", "1面")
    private val panels = mutableListOf(options.left, options.right, options.startPanel)
    private val startMode = if (options.split && options.dock == Dock.SPLIT &&
        minOf(resources.configuration.screenWidthDp, resources.configuration.screenHeightDp) >= options.splitThreshold) 0 else modes.lastIndex
    private var mode = startMode
    private var first: ControlCell? = null
    private var edit = CellEdit.WHOLE
    private var keyLayout = ControlLayout()

    init { orientation = VERTICAL }

    private var scope: Panel? = null

    fun showPanel(panel: Panel?) {
        scope = panel
        panels[0] = options.left
        panels[1] = options.right
        panels[2] = panel ?: options.startPanel
        if (panel != null) {
            val side = if (options.right == panel && options.left != panel) 1 else 0
            panels[side] = panel
        }
        mode = if (panel == null) startMode else modes.lastIndex
    }

    fun show(value: ControlLayout) {
        first = null
        keyLayout = value
        drawKeys()
    }

    private fun tile(label: String, active: Boolean, selected: Boolean = false) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = if (active) 14f else 11f
        setSingleLine()
        val fill = when {
            selected -> palette.accent
            active -> palette.key
            else -> palette.background
        }
        setTextColor(palette.foreground(fill))
        if (active) typeface = Typeface.DEFAULT_BOLD
        isSelected = selected
        background = GradientDrawable().apply {
            cornerRadius = context.px(5).toFloat()
            setColor(fill)
            if (active) setStroke(context.px(if (selected) 2 else 1), this@ControlSwapPreview.palette.accent)
        }
    }

    private fun select(cell: ControlCell, rail: ControlKey?) {
        if (edit == CellEdit.CONTENTS) {
            editCell(cell, rail)
            return
        }
        if (edit == CellEdit.BLOCKS) {
            resizeCell(cell)
            return
        }
        val previous = first
        if (previous != null && previous != cell) {
            first = null
            update(keyLayout.exchangeCells(previous, cell, edit == CellEdit.MEMBER))
        } else {
            first = if (previous == cell) null else cell
            drawKeys()
        }
    }

    private fun dropped(source: ControlCell, target: ControlCell) {
        first = null
        update(keyLayout.exchangeCells(source, target, edit == CellEdit.MEMBER))
    }

    private fun resizeCell(cell: ControlCell) {
        val placed = keyLayout.placementOf(cell.first) ?: return
        val direction = if (placed.vertical) "縦" else "横"
        val sizes = ControlLayout.blockSizes
        val labels = sizes.map { "$direction${it / ControlLayout.CELL}マス" }
        AlertDialog.Builder(context).setTitle(cell.label + "の大きさ")
            .setSingleChoiceItems(labels.toTypedArray(), sizes.indexOf(placed.size)) { dialog, index ->
                dialog.dismiss()
                if (sizes[index] != placed.size) update(keyLayout.withSize(cell.first, sizes[index]))
            }.setNegativeButton("キャンセル", null).show()
    }

    private fun editCell(cell: ControlCell, rail: ControlKey?) {
        var second = cell.second
        var share = cell.leftPercent
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(context.px(16), context.px(8), context.px(16), 0)
        }
        column.addView(TextView(context).apply { text = "左側のキー　" + cell.first.label })
        val choose = Button(context)
        column.addView(choose)
        val reading = TextView(context)
        column.addView(reading)
        val slider = SeekBar(context).apply {
            min = 10
            max = 90
            progress = share
            keyProgressIncrement = 1
            contentDescription = "左側のキーの幅"
        }
        column.addView(slider, LayoutParams(-1, context.px(44)))
        fun refresh() {
            choose.text = "右側のキー　" + (second?.label ?: "なし（1キー）")
            reading.text = if (second == null) "1キーで枠全体を使用" else "左 ${share}%　右 ${100 - share}%"
            slider.visibility = if (second == null) GONE else VISIBLE
            slider.stateDescription = reading.text
        }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) { share = value; refresh() }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        val independent = mode != modes.lastIndex && options.independent
        // Presets keep the emoji key in the toolbar; it can share a cell only in the free layout.
        val free = keyLayout.position == ControlPosition.INDIVIDUAL
        val keys = listOf(null) + ControlKey.entries.filter {
            it != cell.first && (independent || !it.selectsPane) && (free || it != ControlKey.EMOJI)
        }
        choose.setOnClickListener {
            AlertDialog.Builder(context).setTitle("右側に置くキー")
                .setSingleChoiceItems(keys.map { it?.label ?: "なし（1キー）" }.toTypedArray(), keys.indexOf(second)) { dlg, index ->
                    second = keys[index]
                    dlg.dismiss()
                    refresh()
                }.setNegativeButton("キャンセル", null).show()
        }
        refresh()
        AlertDialog.Builder(context).setTitle(cell.first.label + "の枠").setView(column)
            .setNegativeButton("キャンセル", null).setPositiveButton("適用") { _, _ ->
                update(keyLayout.configureCell(ControlCell(cell.first, second, share), rail))
            }.show()
    }

    private fun drawKeys() {
        removeAllViews()
        val tabs = LinearLayout(context)
        addView(tabs)
        for ((i, name) in modes.withIndex()) {
            tabs.addView(tile(name, true, mode == i).apply {
                contentDescription = name + "の配置を表示"
                isFocusable = true
                setOnClickListener {
                    if ((mode == modes.lastIndex) != (i == modes.lastIndex)) first = null
                    mode = i
                    drawKeys()
                }
            }, LayoutParams(0, context.px(36), 1f))
        }
        val single = mode == modes.lastIndex
        val sides = if (single) listOf(0) else if (wide) listOf(0, 1) else listOf(mode)
        val selectors = LinearLayout(context)
        if (scope == null) addView(selectors)
        val sharedPanel = single || !options.independent
        if (scope == null) for (side in if (sharedPanel) listOf(0) else sides) {
            val index = if (sharedPanel) 2 else side
            val title = if (single) "1面の配列" else if (sharedPanel) "分割する配列" else if (side == 0) "左面の配列" else "右面の配列"
            val selected = panels[index]
            selectors.addView(tile(title + "　" + selected.label + " ▾", true).apply {
                setSingleLine(false)
                maxLines = 2
                textSize = 13f
                contentDescription = title + "を選択"
                isFocusable = true
                setOnClickListener {
                    AlertDialog.Builder(context).setTitle(title + "（配置図）")
                        .setSingleChoiceItems(Panel.entries.map { it.label }.toTypedArray(), selected.ordinal) { dialog, i ->
                            panels[index] = Panel.entries[i]
                            first = null
                            dialog.dismiss()
                            drawKeys()
                        }.setNegativeButton("キャンセル", null).show()
                }
            }, LayoutParams(0, context.px(44), 1f))
        }
        var actions = LinearLayout(context)
        for ((index, action) in CellEdit.entries.withIndex()) {
            // Two per row keeps the four labels readable on a phone.
            if (index % ACTIONS_PER_ROW == 0) { actions = LinearLayout(context); addView(actions) }
            actions.addView(tile(action.label, true, action == edit).apply {
                setSingleLine(false)
                isFocusable = true
                setOnClickListener { edit = action; first = null; drawKeys() }
            }, LayoutParams(0, context.px(44), 1f))
        }
        addView(TextView(context).apply {
            text = when {
                edit == CellEdit.CONTENTS -> "1枠に入れるキーと横幅を変えるには、枠をタップ"
                edit == CellEdit.BLOCKS -> "大きさを変えるキーをタップ。左右の列では縦、それ以外では横に伸びます"
                first != null -> first!!.label + "と交換する場所をタップ"
                edit == CellEdit.MEMBER -> "交換するキーを1つずつタップ"
                else -> "交換する枠を2つタップ。キーをつかんで別のキーの上まで動かしても入れ替えられます"
            }
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, context.px(6), 0, context.px(4))
        })
        val host = KeyDragHost(context, palette, ::dropped)
        val edit = SwapDisplay(keyLayout, !single, panels[0], panels[1], panels[2],
            if (scope == panels[1] && scope != panels[0]) 1 else 0, first, this.edit, ::select, host::register)
        val board = KeyboardBoard(context, options, edit)
        if (wide || single) {
            host.addView(board, FrameLayout.LayoutParams(-1, -2))
            addView(host, LayoutParams(-1, -2))
        } else {
            // Give each half a phone-sized viewport. The tabs also reach the opposite toolbar.
            host.addView(board, FrameLayout.LayoutParams(-1, -2))
            val canvas = FrameLayout(context).apply { addView(host, FrameLayout.LayoutParams(0, -2)) }
            val scroll = object : HorizontalScrollView(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    host.layoutParams.width = MeasureSpec.getSize(widthMeasureSpec) * 2 + context.px(options.gap)
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                }

                override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                    super.onLayout(changed, l, t, r, b)
                    if (changed) scrollTo(if (mode == 1) board.measuredWidth - width else 0, 0)
                }
            }
            scroll.addView(canvas)
            addView(scroll, LayoutParams(-1, -2))
        }
    }

    private companion object {
        const val ACTIONS_PER_ROW = 2
    }
}
