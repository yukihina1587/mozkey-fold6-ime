package jp.mozkey.fold6

import android.content.Context
import android.view.Gravity
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** What the emoji and kaomoji palette asks of the keyboard that shows it. */
internal class PaletteActions(
    val button: (label: String, fill: Int) -> TextView,
    val selectTab: (Int) -> Unit,
    val insert: (String) -> Unit,
    val favoriteChanged: (added: Boolean) -> Unit,
)

private object PaletteMetrics {
    const val TAB_HEIGHT = 42
    const val TAB_TEXT_SP = 14f
    const val EMOJI_CELL = 56
    const val FACE_CELL = 112
    const val MIN_COLUMNS = 3
    const val MAX_COLUMNS = 12
    const val ITEM_HEIGHT = 48
    const val ITEM_MARGIN = 2
    const val EMOJI_TEXT_SP = 24f
    const val FACE_TEXT_SP = 16f
    const val FAVORITES_TAB = 2
    const val HISTORY_TAB = 3
}

private val TAB_NAMES = listOf("絵文字", "顔文字", "お気に入り", "履歴")
private val EMOJI = ("😀 😃 😄 😁 😆 😅 😂 🤣 😊 🙂 🙃 😉 😌 😍 🥰 😘 😋 😎 🤔 🫠 😴 🥺 😭 😤 😮 😱 🤯 🤗 🥳 🫶 " +
    "👋 👍 👎 👏 🙌 🙏 💪 ✌️ 🤝 👀 ❤️ 🩷 🧡 💛 💚 💙 💜 🖤 💕 💯 ✨ ⭐ 🌸 🌈 ☀️ 🌙 🔥 🎉 🎂 🎵 📷 📱 👩‍💻 🧑‍💻 " +
    "🐶 🐱 🐰 🍀 🍙 ☕").split(' ')
private val FACES = listOf("(´∀｀)", "(^_^)", "(≧▽≦)", "(・∀・)", "(￣▽￣)", "(´ω｀)", "(^-^)/", "ヽ(´▽｀)/",
    "(*´ω｀*)", "(๑˃̵ᴗ˂̵)", "(笑)", "(^^;)", "(・・?)", "(｀・ω・´)", "(´・ω・`)", "(T_T)", "(；ω；)", "m(_ _)m",
    "( ˘ω˘ )", "(ﾉД`)")

/** Build the palette column: tabs on top, then a scrolling grid of the selected tab's items. */
internal fun Context.expressionPalette(options: Options, colors: KeyColors, tab: Int, privateInput: Boolean,
    widthPx: Int, actions: PaletteActions): LinearLayout {
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    column.setBackgroundColor(colors.background)
    val historyShown = !privateInput && options.expressionHistory
    val tabs = LinearLayout(this)
    column.addView(tabs, LinearLayout.LayoutParams(-1, px(PaletteMetrics.TAB_HEIGHT)))
    for ((index, name) in TAB_NAMES.withIndex()) {
        if (index == PaletteMetrics.HISTORY_TAB && !historyShown) continue
        val button = actions.button(name, if (index == tab) colors.accent else colors.key)
        button.textSize = PaletteMetrics.TAB_TEXT_SP
        button.setOnClickListener { actions.selectTab(index) }
        tabs.addView(button, LinearLayout.LayoutParams(0, -1, 1f))
    }
    val items = when (tab) {
        0 -> EMOJI
        1 -> FACES
        PaletteMetrics.FAVORITES_TAB -> options.favorites
        else -> if (privateInput) emptyList() else options.recent
    }
    if (items.isEmpty()) {
        column.addView(TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(colors.foreground(colors.background))
            text = if (tab == PaletteMetrics.FAVORITES_TAB) "絵文字・顔文字を長押しして登録" else "最近使った項目がここに表示されます"
        }, LinearLayout.LayoutParams(-1, -1))
        return column
    }
    val scroll = ScrollView(this)
    column.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    val grid = GridLayout(this)
    val cell = if (tab == 0) PaletteMetrics.EMOJI_CELL else PaletteMetrics.FACE_CELL
    grid.columnCount = (widthPx / px(cell)).coerceIn(PaletteMetrics.MIN_COLUMNS, PaletteMetrics.MAX_COLUMNS)
    scroll.addView(grid)
    for (item in items) {
        val display = actions.button(item, colors.key)
        display.textSize = if (tab == 0) PaletteMetrics.EMOJI_TEXT_SP else PaletteMetrics.FACE_TEXT_SP
        display.setOnClickListener { actions.insert(item) }
        display.setOnLongClickListener { actions.favoriteChanged(options.favorite(item)); true }
        grid.addView(display, GridLayout.LayoutParams().apply {
            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            width = 0
            height = px(PaletteMetrics.ITEM_HEIGHT)
            val margin = PaletteMetrics.ITEM_MARGIN
            setMargins(margin, margin, margin, margin)
        })
    }
    return column
}
