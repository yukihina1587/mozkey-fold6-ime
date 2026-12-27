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
    CURSOR_LEFT, CURSOR_RIGHT, PANE_LEFT, PANE_RIGHT, GLOBE, PICK_IME, RESTORE, SETTINGS, EMOJI
}

internal data class Key(
    val label: String,
    val command: Command,
    val outputs: List<String> = emptyList(),
    val weight: Float = 1f,
    val literalFlicks: Set<Direction> = emptySet(),
) {
    fun flicks() = Direction.entries.drop(1).map(::value)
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
    /**
     * English flick keys as (center, left, up, right) plus the down flick. Down always gives the key's digit,
     * as on a phone keypad, and no symbol appears on two keys.
     */
    private val latinGroups = listOf(
        listOf("@#/_" to "1", "abc" to "2", "def" to "3"),
        listOf("ghi" to "4", "jkl" to "5", "mno" to "6"),
        listOf("pqrs" to "7", "tuv" to "8", "wxyz" to "9"),
        listOf("'\"()" to "0", ".,?!" to "-"),
    )
    private const val LATIN_SIDE_SLOTS = 4
    private fun latinKey(symbols: String, down: String, shifted: Boolean): Key {
        val key = group(if (shifted) symbols.uppercase() else symbols)
        return key.copy(outputs = key.outputs + List(LATIN_SIDE_SLOTS - key.outputs.size) { "" } + down)
    }

    // In each group the symbols follow left, up, right, down, just like custom flicks.
    val numberFlicks = mapOf(
        "1" to "/:@~", "2" to "\"\\%'", "3" to "+×÷−", "4" to "*;&·",
        "5" to "¥₩€$", "6" to "<^>=", "7" to "#♪〒※", "8" to "[{]}",
        "9" to "☆○◇♡", "-" to "「□」…", "0" to "(_)", "." to ",?!"
    ).mapValues { (_, symbols) -> (0..3).map { symbols.getOrNull(it)?.toString().orEmpty() } }

    fun holdDigit(panel: Panel, key: Key): String? {
        if (key.command != Command.LETTER) return null
        val group = when (panel) {
            Panel.KANA_FLICK -> "あかさたなはまやらわ"
            Panel.ROMAJI_FLICK, Panel.LATIN_FLICK -> "@adgjmptw'"
            else -> return null
        }
        val index = group.indexOf(key.label.lowercase())
        return "1234567890".getOrNull(index)?.toString()
    }

    val back = action("⌫", Command.BACK)
    val space = action("空白", Command.SPACE)
    val symbols = action("記号", Command.SYMBOLS)
    val number = Key("123", Command.NUMBER, listOf("", "", "", "", "_"))
    val cursorLeft = action("←", Command.CURSOR_LEFT)
    val cursorRight = action("→", Command.CURSOR_RIGHT)
    val globe = action("🌐", Command.GLOBE)
    val emoji = action("☺", Command.EMOJI)
    private val shift = action("⇧", Command.SHIFT)

    fun enter(label: String) = action(label, Command.ENTER)
    fun language(panel: Panel) = action("あA", if (japanese(panel)) Command.ENGLISH else Command.JAPANESE)
    fun qwerty(panel: Panel) = panel == Panel.ALPHABET || panel == Panel.KANA_QWERTY
    fun twelveKeys(panel: Panel) = panel in listOf(Panel.KANA_FLICK, Panel.ROMAJI_FLICK, Panel.LATIN_FLICK, Panel.NUMPAD)

    /** Four rows for a character panel. The surrounding controls are shared on the inner display. */
    fun characters(panel: Panel, shifted: Boolean,
        configure: ((Panel, Key) -> Key)? = null): List<List<Key>> {
        val rows = defaultCharacters(panel, shifted)
        return if (configure == null) rows else rows.map { row -> row.map { configure(panel, it) } }
    }

    private fun defaultCharacters(panel: Panel, shifted: Boolean): List<List<Key>> = when (panel) {
        Panel.KANA_FLICK -> kanaGroups.map { it.map(::group) } + listOf(listOf(
            action("小゛゜", Command.MODIFY), group("わをんー〜"), group("、。？！…")))
        Panel.ROMAJI_FLICK, Panel.LATIN_FLICK -> latinGroups.mapIndexed { index, row ->
            val keys = row.map { (symbols, down) -> latinKey(symbols, down, shifted) }
            if (index == latinGroups.lastIndex) listOf(shift) + keys else keys
        }
        Panel.NUMPAD -> listOf("123", "456", "789", "-0.").map(::letters)
        Panel.ALPHABET, Panel.KANA_QWERTY -> QwertyFlicks.rows.mapIndexed { index, row ->
            val keys = row.map { letter ->
                val label = (if (shifted) letter.uppercaseChar() else letter).toString()
                Key(label, Command.LETTER, listOf(label) + QwertyFlicks.defaults(letter))
            }
            if (index == 2) listOf(shift) + keys else keys
        } + listOf(letters("',.-"))
        Panel.SYMBOL_1 -> listOf("1234567890", "@#¥%&*-+=/", "!?()[]_.,").map(::letters) +
            listOf(listOf(action("#+=", Command.SHIFT)) + letters(":'"))
        Panel.SYMBOL_2 -> listOf("~`^|\\:;<>", "「」『』【】{}", "☆★♪〒…・〜").map(::letters) +
            listOf(listOf(action("123", Command.SHIFT)) + letters("!?"))
    }

    /** Keep ten-letter rows full width on the cover screen and in password fields. */
    fun wideRows(panel: Panel, shifted: Boolean, enterLabel: String, spaceKey: Key = space,
        controls: ControlLayout = ControlLayout(), configure: ((Panel, Key) -> Key)? = null): List<List<Key>> {
        val customControls = controls.position != ControlPosition.STANDARD
        val rows = characters(panel, shifted, configure)
        val third = if (panel == Panel.SYMBOL_1 || panel == Panel.SYMBOL_2) {
            listOf(rows.last().first()) + rows[2] + back
        } else rows[2] + back
        val bottom = buildList {
            if (!customControls) add(language(panel))
            add(symbols)
            add(number)
            add(spaceKey.copy(weight = 4f))
            if (!customControls) add(enter(enterLabel).copy(weight = 1.7f * controls.enterWidth / 100f))
        }
        return listOf(rows[0], rows[1], third, bottom)
    }

    fun japanese(panel: Panel) = panel in setOf(Panel.KANA_FLICK, Panel.ROMAJI_FLICK, Panel.KANA_QWERTY)

    /**
     * Sides that show QWERTY with its controls in rows when each half has its own layout.
     * At least one side keeps the shared control columns, so the side selectors stay reachable.
     */
    fun wideQwertySides(separateHalves: Boolean, panels: List<Panel>): Set<Int> {
        if (!separateHalves) return emptySet()
        val sides = panels.indices.filter { qwerty(panels[it]) }.toSet()
        return if (sides.size == panels.size) emptySet() else sides
    }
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
