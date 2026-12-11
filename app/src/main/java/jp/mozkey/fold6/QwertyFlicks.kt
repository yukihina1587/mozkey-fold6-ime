package jp.mozkey.fold6

internal object QwertyFlicks {
    val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    // The list order matches the directional actions and the assignment editor.
    private fun vertical(up: String, down: String) = listOf("", up, "", down)
    private fun pair(left: String, right: String) = listOf(left, "", right, "")

    private val symbols = mapOf(
        'q' to vertical("1", "!"), 'w' to vertical("2", "@"),
        'e' to vertical("3", "#"), 'r' to vertical("4", "$"),
        't' to vertical("5", "%"), 'y' to vertical("6", "^"),
        'u' to vertical("7", "_"), 'i' to vertical("8", "*"),
        'o' to vertical("9", "("), 'p' to vertical("0", ")"),
        'a' to vertical("'", "\""), 's' to vertical(":", ";"),
        'd' to vertical("/", "\\"), 'f' to vertical("-", "+"),
        'g' to vertical("=", "&"), 'h' to pair("[", "]"),
        'j' to pair("{", "}"), 'k' to pair("<", ">"), 'l' to vertical("|", "~"),
        'z' to vertical("¥", "`"), 'x' to vertical("×", "÷"),
        'c' to vertical(",", "、"), 'v' to vertical(".", "。"),
        'b' to pair("「", "」"), 'n' to pair("『", "』"), 'm' to vertical("?", "…"),
    )

    fun defaults(letter: Char): List<String> = symbols.getValue(letter.lowercaseChar())
}
