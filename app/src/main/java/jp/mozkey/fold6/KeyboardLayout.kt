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
    LETTER, SPACE, BACK, ENTER, JAPANESE, ENGLISH, SYMBOLS, NUMBER, SHIFT, MODIFY,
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

    val back = action("⌫", Command.BACK)
    val space = action("空白", Command.SPACE)
    val symbols = action("記号", Command.SYMBOLS)
    val number = action("123", Command.NUMBER)
    val cursorLeft = action("←", Command.CURSOR_LEFT)
    val cursorRight = action("→", Command.CURSOR_RIGHT)
    val globe = action("🌐", Command.GLOBE)
    private val shift = action("⇧", Command.SHIFT)

    fun enter(label: String) = action(label, Command.ENTER)
    fun language(panel: Panel) = action("あA", if (japanese(panel)) Command.ENGLISH else Command.JAPANESE)
    fun twelveKeys(panel: Panel) = panel in listOf(Panel.KANA_FLICK, Panel.ROMAJI_FLICK, Panel.LATIN_FLICK, Panel.NUMPAD)

    /** Four rows for a character panel. The surrounding controls are shared on the inner display. */
    fun characters(panel: Panel, shifted: Boolean): List<List<Key>> = when (panel) {
        Panel.KANA_FLICK -> kanaGroups.map { it.map(::group) } + listOf(listOf(
            action("小゛゜", Command.MODIFY), group("わをんー〜"), group("、。？！…")))
        Panel.ROMAJI_FLICK, Panel.LATIN_FLICK -> latinGroups.map { row ->
            row.map { symbols ->
                val text = if (shifted) symbols.uppercase() else symbols
                group(text)
            }
        } + listOf(listOf(shift, group("'!?.,"), group("-_/:;")))
        Panel.NUMPAD -> listOf("123", "456", "789", "-0.").map(::letters)
        Panel.ALPHABET, Panel.KANA_QWERTY -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").mapIndexed { index, row ->
            val keys = letters(if (shifted) row.uppercase() else row)
            if (index == 2) listOf(shift) + keys else keys
        } + listOf(letters("',.-"))
        Panel.SYMBOL_1 -> listOf("1234567890", "@#¥%&*-+=/", "!?()[]_.,").map(::letters) +
            listOf(listOf(action("#+=", Command.SHIFT)) + letters(":'"))
        Panel.SYMBOL_2 -> listOf("~`^|\\:;<>", "「」『』【】{}", "☆★♪〒…・〜").map(::letters) +
            listOf(listOf(action("123", Command.SHIFT)) + letters("!?"))
    }

    /** Keep ten-letter rows full width on the cover screen and in password fields. */
    fun wideRows(panel: Panel, shifted: Boolean, enterLabel: String): List<List<Key>> {
        val rows = characters(panel, shifted)
        val third = if (panel == Panel.SYMBOL_1 || panel == Panel.SYMBOL_2) {
            listOf(rows.last().first()) + rows[2] + back
        } else rows[2] + back
        return listOf(rows[0], rows[1], third, listOf(language(panel), symbols, number,
            space.copy(weight = 4f), enter(enterLabel).copy(weight = 1.7f)))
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
