package jp.mozkey.fold6

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** Which page of the palette is open; the category of each tab is remembered separately. */
internal data class PaletteState(val tab: Int = EMOJI_TAB, val emojiGroup: Int = 0, val faceGroup: Int = 0) {
    companion object {
        const val EMOJI_TAB = 0
        const val FACE_TAB = 1
        const val FAVORITES_TAB = 2
        const val HISTORY_TAB = 3
    }
}

/** What the emoji and kaomoji palette asks of the keyboard that shows it. */
internal class PaletteActions(
    val button: (label: String, fill: Int) -> TextView,
    val changed: (PaletteState) -> Unit,
    val insert: (String) -> Unit,
    val favoriteChanged: (added: Boolean) -> Unit,
)

private object PaletteMetrics {
    const val TAB_HEIGHT = 40
    const val TAB_TEXT_SP = 14f
    const val GROUP_HEIGHT = 36
    const val GROUP_PADDING = 10
    const val GROUP_ICON_SP = 20f
    const val GROUP_TEXT_SP = 14f
    const val GROUP_CORNER = 18
    const val EMOJI_CELL = 40
    const val EMOJI_HEIGHT = 44
    const val EMOJI_TEXT_SP = 24f
    const val FACE_CELL = 108
    const val FACE_HEIGHT = 44
    const val FACE_TEXT_SP = 15f
    const val FACE_MIN_SP = 9
    const val FACE_CORNER = 8
    const val SPACING = 4
    const val MIN_FACE_COLUMNS = 2
    const val MIN_EMOJI_COLUMNS = 6
    const val RIPPLE = 0x33888888
}

private val TAB_NAMES = listOf("絵文字", "顔文字", "お気に入り", "履歴")

/** Build the palette: tabs, the selected tab's categories, then a recycling grid of its items. */
internal fun Context.expressionPalette(options: Options, colors: KeyColors, state: PaletteState, privateInput: Boolean,
    widthPx: Int, actions: PaletteActions): LinearLayout {
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.setBackgroundColor(colors.background)
    val historyShown = !privateInput && options.expressionHistory
    val tabs = LinearLayout(this)
    column.addView(tabs, LinearLayout.LayoutParams(-1, px(PaletteMetrics.TAB_HEIGHT)))
    for ((index, name) in TAB_NAMES.withIndex()) {
        if (index == PaletteState.HISTORY_TAB && !historyShown) continue
        val button = actions.button(name, if (index == state.tab) colors.accent else colors.key)
        button.textSize = PaletteMetrics.TAB_TEXT_SP
        button.setOnClickListener { actions.changed(state.copy(tab = index)) }
        tabs.addView(button, LinearLayout.LayoutParams(0, -1, 1f))
    }
    val emoji = state.tab == PaletteState.EMOJI_TAB
    val items = when (state.tab) {
        PaletteState.EMOJI_TAB -> pickGroup(column, colors, ExpressionCatalog.emoji(this), state.emojiGroup, true) {
            actions.changed(state.copy(emojiGroup = it))
        }
        PaletteState.FACE_TAB -> pickGroup(column, colors, ExpressionCatalog.faces(this, options.customFaces),
            state.faceGroup, false) { actions.changed(state.copy(faceGroup = it)) }
        PaletteState.FAVORITES_TAB -> options.favorites
        else -> if (privateInput) emptyList() else options.recent
    }
    if (items.isEmpty()) {
        column.addView(TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(colors.foreground(colors.background))
            text = emptyMessage(state)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        return column
    }
    column.addView(expressionGrid(colors, items, emoji, widthPx, actions, options), LinearLayout.LayoutParams(-1, 0, 1f))
    return column
}

private fun emptyMessage(state: PaletteState): String = when (state.tab) {
    PaletteState.FACE_TAB -> "設定の「入力と操作」→「マイ顔文字」から追加できます"
    PaletteState.FAVORITES_TAB -> "絵文字・顔文字を長押しして登録"
    else -> "最近使った項目がここに表示されます"
}

/** Add the category bar for [groups] and return the selected category's items. */
private fun Context.pickGroup(column: LinearLayout, colors: KeyColors, groups: List<ExpressionGroup>, selected: Int,
    icons: Boolean, choose: (Int) -> Unit): List<String> {
    val shown = groups.filter { it.items.isNotEmpty() || it.key == ExpressionCatalog.MY_FACES }
    if (shown.isEmpty()) return emptyList()
    val index = selected.coerceIn(0, shown.lastIndex)
    val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    for ((i, group) in shown.withIndex()) {
        bar.addView(groupChip(colors, group, i == index, icons) { choose(i) },
            LinearLayout.LayoutParams(-2, px(PaletteMetrics.GROUP_HEIGHT)))
    }
    val scroller = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(bar)
    }
    column.addView(scroller, LinearLayout.LayoutParams(-1, px(PaletteMetrics.GROUP_HEIGHT)))
    // Keep the selected category in view when the bar is wider than the screen.
    scroller.post { bar.getChildAt(index)?.let { scroller.scrollTo((it.left - it.width).coerceAtLeast(0), 0) } }
    return shown[index].items
}

private fun Context.groupChip(colors: KeyColors, group: ExpressionGroup, selected: Boolean, icons: Boolean,
    click: () -> Unit): TextView = TextView(this).apply {
    val useIcon = icons && group.icon.isNotEmpty()
    text = if (useIcon) group.icon else group.label
    contentDescription = group.label
    gravity = Gravity.CENTER
    val padding = px(PaletteMetrics.GROUP_PADDING)
    setPadding(padding, 0, padding, 0)
    textSize = if (useIcon) PaletteMetrics.GROUP_ICON_SP else PaletteMetrics.GROUP_TEXT_SP
    val fill = if (selected) colors.accent else Color.TRANSPARENT
    setTextColor(colors.foreground(if (selected) colors.accent else colors.background))
    background = GradientDrawable().apply {
        cornerRadius = px(PaletteMetrics.GROUP_CORNER).toFloat()
        setColor(fill)
    }
    isSelected = selected
    setOnClickListener { click() }
}

/** Emoji sit in small borderless cells; kaomoji, favourites and history in rounded keys. */
private fun Context.expressionGrid(colors: KeyColors, items: List<String>, emoji: Boolean, widthPx: Int,
    actions: PaletteActions, options: Options): GridView {
    val cellWidth = px(if (emoji) PaletteMetrics.EMOJI_CELL else PaletteMetrics.FACE_CELL)
    val minimum = if (emoji) PaletteMetrics.MIN_EMOJI_COLUMNS else PaletteMetrics.MIN_FACE_COLUMNS
    val spacing = if (emoji) 0 else px(PaletteMetrics.SPACING)
    return GridView(this).apply {
        numColumns = maxOf(minimum, widthPx / cellWidth)
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        horizontalSpacing = spacing
        verticalSpacing = spacing
        setPadding(spacing, spacing, spacing, spacing)
        clipToPadding = false
        selector = ColorDrawable(Color.TRANSPARENT)
        adapter = CellAdapter(items) { if (emoji) emojiCell(colors) else faceCell(colors) }
        setOnItemClickListener { _, _, position, _ -> actions.insert(items[position]) }
        setOnItemLongClickListener { _, _, position, _ ->
            actions.favoriteChanged(options.favorite(items[position]))
            true
        }
    }
}

private fun Context.emojiCell(colors: KeyColors): TextView = TextView(this).apply {
    gravity = Gravity.CENTER
    textSize = PaletteMetrics.EMOJI_TEXT_SP
    setTextColor(colors.foreground(colors.background))
    background = RippleDrawable(ColorStateList.valueOf(PaletteMetrics.RIPPLE), null, ColorDrawable(Color.WHITE))
    layoutParams = AbsListView.LayoutParams(-1, px(PaletteMetrics.EMOJI_HEIGHT))
}

private fun Context.faceCell(colors: KeyColors): TextView = TextView(this).apply {
    gravity = Gravity.CENTER
    maxLines = 1
    textSize = PaletteMetrics.FACE_TEXT_SP
    setAutoSizeTextTypeUniformWithConfiguration(PaletteMetrics.FACE_MIN_SP, PaletteMetrics.FACE_TEXT_SP.toInt(), 1,
        TypedValue.COMPLEX_UNIT_SP)
    setTextColor(colors.foreground(colors.key))
    val shape = GradientDrawable().apply {
        cornerRadius = px(PaletteMetrics.FACE_CORNER).toFloat()
        setColor(colors.key)
    }
    background = RippleDrawable(ColorStateList.valueOf(PaletteMetrics.RIPPLE), shape, null)
    layoutParams = AbsListView.LayoutParams(-1, px(PaletteMetrics.FACE_HEIGHT))
}

/** Reuses cell views while scrolling, so thousands of emoji stay smooth. */
private class CellAdapter(private val items: List<String>, private val create: () -> TextView) : BaseAdapter() {
    override fun getCount(): Int = items.size
    override fun getItem(position: Int): String = items[position]
    override fun getItemId(position: Int): Long = position.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        ((convertView as? TextView) ?: create()).apply { text = items[position] }
}
