package jp.mozkey.fold6

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

internal class QuickSettingsPanel(
    context: Context, private val options: Options, private val dock: Dock, private val inner: Boolean, private val allowLayouts: Boolean,
    private var side: Int, private val currentPanel: Panel, private val privateInput: Boolean,
    private val edit: (EditAction, Boolean) -> Unit,
    private val changeDock: (Dock) -> Unit, private val changeLayout: (Int, Panel) -> Unit, private val close: () -> Unit,
) : LinearLayout(context) {
    private enum class Page(val title: String) { PLACEMENT("配置・大きさ"), LAYOUT("配列"), INPUT("入力・操作"), EDIT("編集") }
    private val canSplit get() = inner && allowLayouts
    private val colors = options.palette()
    private val tabs = LinearLayout(context)
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = ScrollView(context).apply { addView(body) }

    init {
        orientation = VERTICAL
        setBackgroundColor(colors.background)
        setPadding(context.px(8), 0, context.px(8), 0)
        val heading = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        addView(heading, LayoutParams(-1, context.px(44)))
        heading.addView(label("クイック設定", 17).apply {
            setTypeface(typeface, Typeface.BOLD)
            isAccessibilityHeading = true
        }, LayoutParams(0, -2, 1f))
        heading.addView(button("詳細設定") {
            close()
            context.startActivity(Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, LayoutParams(-2, -1).apply { setMargins(0, context.px(3), 0, context.px(3)) })
        heading.addView(button("入力に戻る", true, close), LayoutParams(-2, -1).apply {
            setMargins(context.px(4), context.px(3), 0, context.px(3))
        })
        addView(tabs, LayoutParams(-1, context.px(40)))
        addView(scroll, LayoutParams(-1, 0, 1f))
        showPage(Page.PLACEMENT)
    }

    private fun label(value: String, sp: Int = 14) = TextView(context).apply {
        text = value
        textSize = sp.toFloat()
        setTextColor(colors.foreground(colors.background))
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun button(value: String, selected: Boolean = false, click: () -> Unit) = Button(context).apply {
        text = value
        textSize = 14f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minimumHeight = 0
        gravity = Gravity.CENTER
        setPadding(context.px(8), 0, context.px(8), 0)
        val fill = if (selected) colors.accent else colors.key
        setTextColor(colors.foreground(fill))
        background = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = context.px(8).toFloat()
        }
        setOnClickListener { click() }
    }

    private fun choices(row: LinearLayout, value: String, selected: Boolean, click: () -> Unit) {
        row.addView(button(value, selected, click).apply {
            isSelected = selected
            if (row === tabs) {
                setPadding(context.px(2), 0, context.px(2), 0)
                setSingleLine()
                setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
            }
        },
            LayoutParams(0, -1, 1f).apply { setMargins(context.px(2), context.px(2), context.px(2), context.px(2)) })
    }

    private fun showPage(page: Page) {
        tabs.removeAllViews()
        for (tab in Page.entries) if (tab != Page.LAYOUT || allowLayouts) {
            choices(tabs, tab.title, page == tab) { showPage(tab) }
        }
        body.removeAllViews()
        scroll.scrollTo(0, 0)
        if (page == Page.PLACEMENT) {
            body.addView(label("キーボードの位置"), LayoutParams(-1, context.px(24)))
            val positions = LinearLayout(context)
            body.addView(positions, LayoutParams(-1, context.px(44)))
            for (target in Dock.entries) choices(positions, target.labelFor(canSplit), target == dock) { changeDock(target) }
            slider("キーボードの高さ", 70..150, 5, options.heightPercent, "%") { options.heightPercent = it }
            slider("画面下端の余白", 0..48, 4, options.bottomClearance, " dp") { options.bottomClearance = it }
            if (dock != Dock.SPLIT) {
                if (inner) {
                    val placement = options.placement
                    val side = if (dock == Dock.LEFT) placement.left else placement.right
                    slider("片手キー面の幅", 55..100, 1, side.width, "%") {
                        val current = options.placement
                        options.placement = if (dock == Dock.LEFT) current.copy(left = current.left.copy(width = it))
                            else current.copy(right = current.right.copy(width = it))
                    }
                } else slider("片手キー面の幅", 65..95, 5, options.coverWidth, "%") { options.coverWidth = it }
            }
            if (canSplit && dock == Dock.SPLIT) {
                slider("分割の間隔", 0..144, 1, options.gap, " dp") { options.gap = it }
                toggle("左右を別々の配列にする", options.independent) { options.independent = it }
            }
        } else if (page == Page.LAYOUT) {
            val separate = canSplit && dock == Dock.SPLIT && options.independent
            if (separate) {
                val sides = LinearLayout(context)
                body.addView(sides, LayoutParams(-1, context.px(42)))
                for (i in 0..1) choices(sides, if (i == 0) "左面の配列" else "右面の配列", side == i) {
                    side = i
                    showPage(page)
                }
            } else body.addView(label("最初に表示する配列"), LayoutParams(-1, context.px(28)))
            val saved = if (!separate) options.startPanel else if (side == 0) options.left else options.right
            for (pair in Panel.entries.filter { it != Panel.SYMBOL_2 }.chunked(2)) {
                val row = LinearLayout(context)
                body.addView(row, LayoutParams(-1, context.px(48)))
                for (panel in pair) choices(row, panel.label, saved == panel) {
                    changeLayout(if (separate) side else -1, panel)
                }
                if (pair.size == 1) row.addView(View(context), LayoutParams(0, -1, 1f))
            }
        } else if (page == Page.EDIT) {
            var extending = false
            toggle("矢印で範囲選択", false) { extending = it }
            for (group in listOf(listOf(EditAction.LEFT, EditAction.UP, EditAction.DOWN, EditAction.RIGHT),
                listOf(EditAction.SELECT_ALL, EditAction.COPY), listOf(EditAction.CUT, EditAction.PASTE))) {
                val row = LinearLayout(context)
                body.addView(row, LayoutParams(-1, context.px(44)))
                for (action in group) row.addView(button(action.label) { edit(action, extending) }.apply {
                    contentDescription = when (action) {
                        EditAction.LEFT -> "カーソルを左へ"
                        EditAction.UP -> "カーソルを上へ"
                        EditAction.DOWN -> "カーソルを下へ"
                        EditAction.RIGHT -> "カーソルを右へ"
                        else -> action.label
                    }
                    isEnabled = !privateInput || action != EditAction.CUT && action != EditAction.COPY
                    if (!isEnabled) alpha = .45f
                }, LayoutParams(0, -1, 1f).apply { setMargins(context.px(2), context.px(2), context.px(2), context.px(2)) })
            }
        } else {
            slider("フリックが反応する距離", Options.flickDistances, 1, options.distance, " dp") { options.distance = it }
            body.addView(label(currentPanel.label + "のフリック文字（いうえお など）"))
            val styles = LinearLayout(context)
            body.addView(styles, LayoutParams(-1, context.px(48)))
            for (style in FlickLabels.entries) choices(styles, style.label, style == options.flickLabels(currentPanel)) {
                options.setFlickLabels(currentPanel, style)
                showPage(page)
            }
            body.addView(label(options.flickLabels(currentPanel).description, 12).apply {
                setPadding(0, context.px(2), 0, context.px(6))
            })
            toggle("フリック中に候補バーにも入力先を表示", options.preview) { options.preview = it }
            toggle("キー入力時に振動", options.haptic) { options.haptic = it }
        }
    }

    private fun slider(title: String, range: IntRange, step: Int, value: Int, unit: String, save: (Int) -> Unit) {
        val heading = LinearLayout(context)
        val reading = label("$value$unit")
        val name = label(title)
        heading.addView(name, LayoutParams(0, -1, 1f))
        heading.addView(reading)
        body.addView(heading, LayoutParams(-1, context.px(28)))
        body.addView(SeekBar(context).apply {
            id = View.generateViewId()
            name.labelFor = id
            contentDescription = title
            max = (range.last - range.first) / step
            progress = (value - range.first) / step
            keyProgressIncrement = 1
            val ink = colors.foreground(colors.background)
            thumbTintList = ColorStateList.valueOf(ink)
            progressTintList = thumbTintList
            progressBackgroundTintList = ColorStateList.valueOf((ink and 0x00FFFFFF) or 0x60000000)
            stateDescription = "$value$unit"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val next = range.first + progress * step
                    reading.text = "$next$unit"
                    bar.stateDescription = reading.text
                    save(next)
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }, LayoutParams(-1, context.px(36)))
    }

    private fun toggle(title: String, value: Boolean, save: (Boolean) -> Unit) {
        body.addView(Switch(context).apply {
            text = title
            textSize = 15f
            setTextColor(colors.foreground(colors.background))
            isChecked = value
            setOnCheckedChangeListener { _, checked -> save(checked) }
        }, LayoutParams(-1, context.px(44)))
    }
}
