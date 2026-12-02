package jp.mozkey.fold6

import kotlin.math.abs
import kotlin.math.hypot

internal enum class Direction { TAP, LEFT, UP, RIGHT, DOWN }
internal fun direction(x: Float, y: Float, threshold: Float): Direction = when {
    hypot(x, y) < threshold -> Direction.TAP
    abs(x) >= abs(y) -> if (x < 0) Direction.LEFT else Direction.RIGHT
    y < 0 -> Direction.UP
    else -> Direction.DOWN
}

internal enum class Command {
    LETTER, SPACE, BACK, ENTER, JAPANESE, ENGLISH, SYMBOLS, SHIFT, MODIFY,
    CURSOR_LEFT, CURSOR_RIGHT, GLOBE, PICK_IME, RESTORE, SETTINGS
}

internal data class Key(
    val label: String,
    val command: Command,
    val outputs: List<String> = emptyList(),
    val weight: Float = 1f,
) {
    fun value(direction: Direction) = outputs.getOrElse(direction.ordinal) { "" }
}

internal object KeyboardLayout {
    private fun action(label: String, cmd: Command, weight: Float = 1f) = Key(label, cmd, weight = weight)
    private fun group(symbols: String) = symbols.map { it.toString() }.let { Key(it.first(), Command.LETTER, it) }
    private fun letters(row: String) = row.map { Key(it.toString(), Command.LETTER, listOf(it.toString())) }
    private val kanaGroups = listOf(
        listOf("あいうえお", "かきくけこ", "さしすせそ"),
        listOf("たちつてと", "なにぬねの", "はひふへほ"),
        listOf("まみむめも", "や「ゆ」よ", "らりるれろ"),
    )
    private val latinGroups = listOf(
        listOf("@-_/@", "abc", "def"), listOf("ghi", "jkl", "mno"), listOf("pqrs", "tuv", "wxyz"),
    )

    fun rows(panel: Panel, shifted: Boolean, globe: Boolean, enter: String): List<List<Key>> {
        val back = action("⌫", Command.BACK)
        val shift = action("⇧", Command.SHIFT)
        val modify = action("゛゜小", Command.MODIFY)
        val rows = when (panel) {
            Panel.KANA_FLICK -> kanaGroups.map { row -> row.map(::group) } +
                listOf(listOf(modify, Key("わ", Command.LETTER, listOf("わ", "を", "ん", "ー", "〜")), group("、。？！…")))
            Panel.ROMAJI_FLICK, Panel.LATIN_FLICK -> latinGroups.map { row ->
                row.map { group(if (shifted) it.uppercase() else it) }
            } + listOf(listOf(shift, group("'!?.,").copy(label = "。!?"), back))
            Panel.ALPHABET, Panel.KANA_QWERTY -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").mapIndexed { index, row ->
                val chars = letters(if (shifted) row.uppercase() else row)
                if (index == 2) listOf(shift) + chars + back else chars
            }
            Panel.NUMPAD -> listOf("123", "456", "789", "-0.").map(::letters)
            Panel.SYMBOL_1 -> listOf("1234567890", "@#¥%&*-+=/", "!?()[]_.,").map(::letters) + listOf(listOf(shift, back))
            Panel.SYMBOL_2 -> listOf("~`^|\\:;<>", "「」『』【】{}", "☆★♪〒…・〜").map(::letters) + listOf(listOf(shift, back))
        }.toMutableList()
        if (panel == Panel.KANA_FLICK || panel == Panel.NUMPAD) {
            val side = listOf(back, action("◀", Command.CURSOR_LEFT), action("▶", Command.CURSOR_RIGHT),
                action("↵", Command.ENTER))
            for (i in rows.indices) rows[i] = rows[i] + side[i]
        }
        val tools = mutableListOf(action("あ", Command.JAPANESE), action("ABC", Command.ENGLISH),
            action("記号", Command.SYMBOLS))
        if (globe) tools += action("🌐", Command.GLOBE)
        tools += action("空白", Command.SPACE, 1.7f)
        tools += action(enter, Command.ENTER, 1.25f)
        rows += tools
        return rows
    }

    fun japanese(panel: Panel) = panel in setOf(Panel.KANA_FLICK, Panel.ROMAJI_FLICK, Panel.KANA_QWERTY)
    fun modified(kana: String): String? {
        for (cycle in listOf("あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ", "かが", "きぎ", "くぐ", "けげ", "こご",
            "さざ", "しじ", "すず", "せぜ", "そぞ", "ただ", "ちぢ", "つっづ", "てで", "とど", "はばぱ",
            "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ", "やゃ", "ゆゅ", "よょ", "わゎ")) {
            val i = cycle.indexOf(kana)
            if (kana.length == 1 && i >= 0) return cycle[(i + 1) % cycle.length].toString()
        }
        return null
    }

    fun splitRows(rows: List<List<Key>>, right: Boolean): List<List<Key>> = rows.map { row ->
        val cut = (row.size + 1) / 2
        if (right) row.drop(cut) else row.take(cut)
    }
}
