package jp.mozkey.fold6

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class Panel(val label: String) {
    ROMAJI_FLICK("ローマ字フリック（日本語変換）"), KANA_FLICK("かなフリック"),
    LATIN_FLICK("英字フリック（直接入力）"), NUMPAD("テンキー"), ALPHABET("英字 QWERTY"),
    KANA_QWERTY("ローマ字 QWERTY（日本語変換）"), SYMBOL_1("数字・記号"), SYMBOL_2("記号 2")
}

internal enum class SpaceCursor(val label: String) {
    HOLD("長押しして左右になぞる"), SLIDE("すぐに左右になぞる"), OFF("使わない")
}

internal enum class FlickLabels(val label: String, val description: String) {
    DIRECTIONS("四方向", "フリックで入る文字をキーの上下左右に表示します（標準）"),
    CENTER("中央のみ", "中央の文字だけを表示し、まわりの文字（いうえお など）を隠します"),
    GROUP("まとめて表示", "フリックで入る文字をキーの下にまとめて表示します。英字は「abc」のように並べます"),
}

internal enum class EditorLayout(val label: String) {
    AUTO("自動（入力欄を優先）"), RESIZE("常に入力欄の場所を確保"), OVERLAY("常に余白にアプリを表示")
}

data class KeyColors(val background: Int, val key: Int, val accent: Int) {
    val text get() = foreground(key)
    val accentText get() = foreground(accent)
    fun foreground(color: Int) = if (Color.luminance(color) > 0.179f) Color.BLACK else Color.WHITE
}

class Options(context: Context) {
    private val app = context.applicationContext
    val prefs = app.getSharedPreferences("mozkey", Context.MODE_PRIVATE)

    // The keys and stored primitive types also describe the on-disk format of betas 1–3.
    private fun flag(key: String, fallback: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = prefs.getBoolean(key, fallback)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            prefs.edit().putBoolean(key, value).apply()
        }
    }

    private fun number(key: String, fallback: Int, range: IntRange) = object : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = prefs.getInt(key, fallback).coerceIn(range)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
            prefs.edit().putInt(key, value.coerceIn(range)).apply()
        }
    }

    var split by flag("auto_split", true)
    internal var editorLayout: EditorLayout
        get() = EditorLayout.entries.firstOrNull { it.name == prefs.getString("editor_layout", null) }
            ?: if (prefs.getBoolean("show_app_in_keyboard_gaps", true)) EditorLayout.AUTO else EditorLayout.RESIZE
        set(value) {
            prefs.edit().putString("editor_layout", value.name)
                .putBoolean("show_app_in_keyboard_gaps", value != EditorLayout.RESIZE).apply()
        }
    var showAppInGaps: Boolean
        get() = editorLayout != EditorLayout.RESIZE
        set(value) { editorLayout = if (value) EditorLayout.AUTO else EditorLayout.RESIZE }
    var independent by flag("independent_panels", true)
    var haptic by flag("haptic", true)
    var preview by flag("flick_preview", true)
    var bottomClearance by number("bottom_clearance_dp", 12, 0..48)
    var holdDigits by flag("hold_digits", false)
    var numberSymbols by flag("numpad_symbols", false)

    internal fun flickLabels(panel: Panel): FlickLabels {
        val saved = prefs.getString("key_labels_${panel.name}", null)
        return FlickLabels.entries.firstOrNull { it.name == saved } ?: FlickLabels.DIRECTIONS
    }

    internal fun setFlickLabels(panel: Panel, style: FlickLabels) {
        prefs.edit().putString("key_labels_${panel.name}", style.name).apply()
    }

    var borders by flag("key_borders", true)
    var globe by flag("show_ime_switch_key", false)
    var live by flag("live_conversion", true)
    var zenz by flag("zenz", true)
    var privateMode by flag("incognito", false)
    var phrases by flag("phrase_history", true)
    var gap by number("split_gap_dp", SplitPlacement().gap, 0..144)
    var leftPercent by number("left_panel_percent", 50, 35..65)
    var splitThreshold by number("split_threshold_dp", 540, 480..720)
    internal var controls: ControlLayout
        get() = readControls("")
        set(value) = saveControls(mapOf(null to value))

    private fun controlPrefix(panel: Panel) = "layout_${panel.name}_"

    internal fun controlOverride(panel: Panel): ControlLayout? {
        val prefix = controlPrefix(panel)
        return if (prefs.contains(prefix + "control_position")) readControls(prefix) else null
    }

    private fun readControls(prefix: String): ControlLayout {
        val saved = prefs.getString(prefix + "control_order", null)?.split(',')?.mapNotNull { name ->
            ControlKey.entries.find { it.name == name }
        }
        val order = saved?.takeIf { it.size == ControlKey.rowKeys.size && it.toSet() == ControlKey.rowKeys.toSet() }
            ?: ControlKey.rowKeys
        val slots = order.map { key ->
            val width = prefs.getInt(prefix + "control_width_${key.name}", 100)
            ControlSlot(key, width.takeIf { it in ControlLayout.widths } ?: 100)
        }
        val presetOrder = prefs.getString(prefix + "control_slot_keys", null)?.split(',')?.mapNotNull { name ->
            ControlKey.entries.find { it.name == name }
        }?.let(ControlLayout::withEmoji)?.takeIf { it.size == ControlKey.entries.size && it.toSet() == ControlKey.entries.toSet() }
        val position = prefs.getString(prefix + "control_position", null)
        return ControlLayout(ControlPosition.entries.find { it.name == position } ?: ControlPosition.STANDARD,
            slots, prefs.getInt(prefix + "control_left_count", 2).coerceIn(1, slots.lastIndex),
            ControlLayout.decode(prefs.getString(prefix + "individual_keys", null)),
            prefs.getBoolean(prefix + "pair_cursor_keys", false), prefs.getBoolean(prefix + "pair_pane_keys", false),
            presetOrder ?: ControlKey.entries,
            ControlCell.decode(prefs.getString(prefix + "control_pairs", null)),
            prefs.getStringSet(prefix + "single_rails", emptySet()).orEmpty()
                .mapNotNull { name -> listOf(ControlKey.LEFT, ControlKey.PANE_LEFT).find { it.name == name } }.toSet())
    }

    internal fun saveControls(changes: Map<Panel?, ControlLayout?>) {
        val editor = prefs.edit()
        for ((panel, value) in changes) {
            val prefix = panel?.let(::controlPrefix).orEmpty()
            if (value == null) {
                require(panel != null)
                for (key in prefs.all.keys.filter { it.startsWith(prefix) }) editor.remove(key)
                continue
            }
            require(value.slots.map { it.key }.toSet() == ControlKey.rowKeys.toSet() &&
                value.slots.size == ControlKey.rowKeys.size && value.slots.all { it.width in ControlLayout.widths } &&
                value.leftCount in 1..value.slots.lastIndex)
            require(value.individual == null || ControlLayout.valid(value.individual))
            require(value.presetOrder.size == ControlKey.entries.size && value.presetOrder.toSet() == ControlKey.entries.toSet())
            require(ControlCell.validPairs(value.activePairs))
            with(editor) {
                putString(prefix + "control_pairs", value.pairs.takeUnless { it.isEmpty() }?.joinToString(";") {
                    "${it.first.name},${it.second!!.name},${it.leftPercent}"
                })
                putStringSet(prefix + "single_rails", value.separatedRails.map { it.name }.toSet())
                putString(prefix + "control_slot_keys", value.presetOrder.takeUnless { it == ControlKey.entries }
                    ?.joinToString(",") { it.name })
                putBoolean(prefix + "pair_cursor_keys", value.pairArrows)
                putBoolean(prefix + "pair_pane_keys", value.pairSelectors)
                putString(prefix + "individual_keys", value.individual?.let(ControlLayout::encode))
                putString(prefix + "control_position", value.position.name)
                putString(prefix + "control_order", value.slots.joinToString(",") { it.key.name })
                putInt(prefix + "control_left_count", value.leftCount)
                for (slot in value.slots) putInt(prefix + "control_width_${slot.key.name}", slot.width)
            }
        }
        editor.apply()
    }

    /**
     * Older builds saved edits to the shared layout, so a change made while typing Japanese also reshaped
     * QWERTY. Move such a customised shared layout onto the Japanese panels once and reset the rest.
     */
    private fun scopeSharedControls() {
        if (prefs.getBoolean(SCOPED_CONTROLS, false)) return
        val shared = readControls("")
        val moved: Map<Panel?, ControlLayout?> = if (shared == ControlLayout()) emptyMap()
        else japanesePanels.filter { controlOverride(it) == null }.associateWith { shared } + (null to ControlLayout())
        saveControls(moved)
        prefs.edit().putBoolean(SCOPED_CONTROLS, true).apply()
    }

    var handButtons by flag("hand_buttons", true)
    internal var spaceCursor: SpaceCursor
        get() = SpaceCursor.entries.firstOrNull { it.name == prefs.getString("space_cursor", null) } ?: SpaceCursor.HOLD
        set(value) { prefs.edit().putString("space_cursor", value.name).apply() }

    internal fun lastHand(inner: Boolean): Dock =
        if (prefs.getString(if (inner) "inner_hand" else "cover_hand", null) == Dock.LEFT.name) Dock.LEFT else Dock.RIGHT

    private fun saveDock(key: String, hand: String, value: Dock) {
        val edit = prefs.edit().putString(key, value.name)
        val side = if (value != Dock.SPLIT) value.name else prefs.getString(key, null)
        if (side == Dock.LEFT.name || side == Dock.RIGHT.name) edit.putString(hand, side)
        edit.apply()
    }

    var coverWidth by number("cover_width_percent", 80, 65..95)

    internal var coverDock: Dock
        get() = Dock.entries.firstOrNull { it.name == prefs.getString("cover_dock", null) } ?: Dock.SPLIT
        set(value) = saveDock("cover_dock", "cover_hand", value)

    internal var dock: Dock
        get() = Dock.entries.firstOrNull { it.name == prefs.getString("inner_dock", null) } ?: Dock.SPLIT
        set(value) = saveDock("inner_dock", "inner_hand", value)

    private fun pane(side: String) = PanePlacement(
        prefs.getInt("pane_${side}_width", 100).coerceIn(55, 100),
        prefs.getInt("pane_${side}_inset", 0).coerceIn(0, 96),
        prefs.getInt("pane_${side}_lift", 0).coerceIn(0, 72))

    internal var placement: SplitPlacement
        get() = SplitPlacement(gap, leftPercent, pane("left"), pane("right"))
        set(value) {
            val edit = prefs.edit().putInt("split_gap_dp", value.gap.coerceIn(0, 144))
                .putInt("left_panel_percent", value.share.coerceIn(35, 65))
            for ((side, spec) in listOf("left" to value.left, "right" to value.right)) {
                edit.putInt("pane_${side}_width", spec.width.coerceIn(55, 100))
                    .putInt("pane_${side}_inset", spec.inset.coerceIn(0, 96))
                    .putInt("pane_${side}_lift", spec.lift.coerceIn(0, 72))
            }
            edit.apply()
        }

    var distance by number("flick_distance_dp", defaultDistance, flickDistances)
    var longPress by number("long_press_ms", 500, 300..800)
    var heightPercent by number("keyboard_height_percent", 100, 70..150)
    var volume by number("key_sound_volume", 0, 0..100)
    var strength by number("vibration_strength", 0, 0..3)
    var candidateCount by number("candidate_limit", 60, 5..60)
    var candidateSp by number("candidate_size_sp", 18, 14..26)
    var candidateRows by number("candidate_rows", CandidateMetrics.DEFAULT_ROWS,
        CandidateMetrics.MIN_ROWS..CandidateMetrics.MAX_ROWS)
    var zenzTimeout by number("zenz_timeout_msec", 400, 100..3000)
    val dictionaryGeneration: Int get() = prefs.getInt("dictionary_generation", 0)

    private fun panel(key: String, fallback: Panel) =
        Panel.entries.firstOrNull { it.name == prefs.getString(key, null) } ?: fallback

    var left: Panel
        get() = panel("left_panel_mode", Panel.ROMAJI_FLICK)
        set(value) { prefs.edit().putString("left_panel_mode", value.name).apply() }
    var right: Panel
        get() = panel("right_panel_mode", Panel.NUMPAD)
        set(value) { prefs.edit().putString("right_panel_mode", value.name).apply() }
    // Beta 5 used one Japanese setting to choose both language layouts.
    private val legacyQwerty get() = prefs.getString("kana_layout", null) == "qwerty"
    private fun coverPanel(key: String, allowed: List<Panel>, fallback: Panel) =
        allowed.firstOrNull { it.name == prefs.getString(key, null) } ?: fallback

    var coverJapanese: Panel
        get() = coverPanel("cover_japanese_panel", japanesePanels, if (legacyQwerty) Panel.KANA_QWERTY else Panel.KANA_FLICK)
        set(value) {
            require(value in japanesePanels)
            prefs.edit().putString("cover_japanese_panel", value.name).apply()
        }
    var coverEnglish: Panel
        get() = coverPanel("cover_english_panel", englishPanels, if (legacyQwerty) Panel.ALPHABET else Panel.LATIN_FLICK)
        set(value) {
            require(value in englishPanels)
            prefs.edit().putString("cover_english_panel", value.name).apply()
        }
    internal var coverMode: CoverMode
        get() = CoverMode.entries.firstOrNull { it.name == prefs.getString("cover_start_mode", null) } ?: CoverMode.JAPANESE
        set(value) { prefs.edit().putString("cover_start_mode", value.name).apply() }
    internal val startPanel get() = when (coverMode) {
        CoverMode.JAPANESE -> coverJapanese
        CoverMode.ENGLISH -> coverEnglish
        CoverMode.NUMBER -> Panel.NUMPAD
        CoverMode.SYMBOL -> Panel.SYMBOL_1
    }

    internal fun qwertyFlicks(letter: Char): List<String> {
        val defaults = QwertyFlicks.defaults(letter)
        val saved = prefs.getString("qwerty_flick_${letter.lowercaseChar()}", null) ?: return defaults
        return saved.split('\n').takeIf(::validFlicks) ?: defaults
    }

    internal fun setQwertyFlicks(letter: Char, values: List<String>) {
        val defaults = QwertyFlicks.defaults(letter)
        require(validFlicks(values))
        val key = "qwerty_flick_${letter.lowercaseChar()}"
        prefs.edit().apply {
            if (values == defaults) remove(key) else putString(key, values.joinToString("\n"))
        }.apply()
    }

    /** Romaji and English flick keys look the same, so they share one set of flick assignments. */
    private fun flickPanel(panel: Panel) = if (panel == Panel.LATIN_FLICK) Panel.ROMAJI_FLICK else panel
    private fun assignmentKey(panel: Panel, key: Key) = "flick_${flickPanel(panel).name}_${key.label.lowercase()}"

    /** Move English flick assignments saved before they were shared; ones made for romaji win a clash. */
    private fun shareLatinFlicks() {
        if (prefs.getBoolean(SHARED_LATIN_FLICKS, false)) return
        val edit = prefs.edit()
        val romaji = "flick_${Panel.ROMAJI_FLICK.name}_"
        for ((name, value) in prefs.all) {
            val latin = "flick_${Panel.LATIN_FLICK.name}_"
            if (!name.startsWith(latin) || value !is String) continue
            val target = romaji + name.removePrefix(latin)
            if (!prefs.contains(target)) edit.putString(target, value)
            edit.remove(name)
        }
        edit.putBoolean(SHARED_LATIN_FLICKS, true).apply()
    }

    /** The panel last shown on the keyboard, so the layout editor opens on what the user just saw. */
    var lastPanel: Panel?
        get() = Panel.entries.firstOrNull { it.name == prefs.getString(LAST_PANEL, null) }
        set(value) { prefs.edit().putString(LAST_PANEL, value?.name).apply() }

    private fun legacyQwertyKey(panel: Panel, key: Key) =
        KeyboardLayout.qwerty(panel) && key.label.length == 1 && key.label[0].lowercaseChar() in 'a'..'z'

    internal fun defaultFlicks(panel: Panel, key: Key): List<String> =
        if (panel == Panel.NUMPAD && numberSymbols) KeyboardLayout.numberFlicks[key.label] ?: key.flicks() else key.flicks()

    internal fun assignedKey(panel: Panel, key: Key): Key {
        if (key.command != Command.LETTER) return key
        val record = prefs.getString(assignmentKey(panel, key), null)
        val legacy = legacyQwertyKey(panel, key)
        val saved = record?.split('\n')?.takeIf(::validFlicks)
            ?: when {
                legacy -> qwertyFlicks(key.label.single())
                panel == Panel.NUMPAD && numberSymbols -> KeyboardLayout.numberFlicks[key.label] ?: return key
                else -> return key
            }
        val defaults = key.flicks()
        val shifted = (panel == Panel.ROMAJI_FLICK || panel == Panel.LATIN_FLICK) && key.label.any(Char::isUpperCase)
        val values = saved.mapIndexed { i, value ->
            if (shifted && value == defaults[i].lowercase()) defaults[i] else value
        }
        if (values == defaults) return key
        val literal = Direction.entries.drop(1).filterTo(mutableSetOf()) { dir ->
            val value = values[dir.ordinal - 1]
            val letter = value.singleOrNull()
            val phonetic = letter != null && (letter in 'ぁ'..'ゖ' || letter in 'ァ'..'ヺ' || letter == 'ー' ||
                (panel == Panel.ROMAJI_FLICK && letter.lowercaseChar() in 'a'..'z'))
            KeyboardLayout.japanese(panel) && value != key.value(dir) && !phonetic
        }
        return key.copy(outputs = listOf(key.value(Direction.TAP)) + values, literalFlicks = literal)
    }

    internal fun setKeyFlicks(panel: Panel, key: Key, values: List<String>) {
        require(key.command == Command.LETTER && validFlicks(values))
        val fallback = if (legacyQwertyKey(panel, key)) qwertyFlicks(key.label.single()) else defaultFlicks(panel, key)
        val name = assignmentKey(panel, key)
        prefs.edit().apply {
            if (values == fallback) remove(name) else putString(name, values.joinToString("\n"))
        }.apply()
    }

    private fun validFlicks(values: List<String>) =
        values.size == 4 && values.all { it.length <= 32 && it.none(Char::isISOControl) }

    var shortcuts: List<String>
        get() = defaultShortcuts.mapIndexed { i, fallback ->
            prefs.getString("space_flick_$i", fallback).orEmpty().take(32)
        }
        set(values) {
            require(validFlicks(values))
            prefs.edit().also { editor ->
                values.forEachIndexed { i, text -> editor.putString("space_flick_$i", text) }
            }.apply()
        }

    var expressionHistory: Boolean
        get() = prefs.getBoolean("keep_expression_history", true)
        set(value) {
            val editor = prefs.edit().putBoolean("keep_expression_history", value)
            if (!value) editor.remove("recent_expressions")
            editor.apply()
        }
    private fun readList(key: String) = prefs.getString(key, "").orEmpty().lines().filter(String::isNotEmpty).distinct()
    val recent get() = readList("recent_expressions")
    val favorites get() = readList("favorite_expressions")
    fun remember(value: String) {
        if (privateMode || !expressionHistory || value.isBlank() || value.any(Char::isISOControl)) return
        prefs.edit().putString("recent_expressions", (listOf(value) + recent).distinct().take(24).joinToString("\n")).apply()
    }
    /** The user's own kaomoji, shown under 顔文字 → マイ. */
    val customFaces get() = readList("custom_faces")
    /** Save [values] after dropping blanks, control characters, overlong lines and duplicates; returns the count kept. */
    fun saveCustomFaces(values: List<String>): Int {
        val cleaned = cleanFaces(values)
        prefs.edit().putString("custom_faces", cleaned.joinToString("\n")).apply()
        return cleaned.size
    }
    fun favorite(value: String): Boolean {
        if (value.isBlank() || value.any(Char::isISOControl)) return false
        val current = favorites
        val add = value !in current
        val updated = if (add) listOf(value) + current else current - value
        prefs.edit().putString("favorite_expressions", updated.joinToString("\n")).apply()
        return add
    }

    var theme: String
        get() = prefs.getString("keyboard_theme", null) ?: "one_ui"
        set(value) { prefs.edit().putString("keyboard_theme", value).apply() }

    val sampled: KeyColors?
        get() {
            val values = prefs.getString("sampled_colors", null)?.split(',') ?: return null
            if (values.size != 3) return null
            val colors = values.map { it.toIntOrNull() ?: return null }
            return KeyColors(colors[0], colors[1], colors[2])
        }

    fun saveColors(colors: KeyColors) {
        prefs.edit().putString("keyboard_theme", "sampled").putString("sampled_colors",
            listOf(colors.background, colors.key, colors.accent).joinToString(",")).apply()
    }

    fun palette(): KeyColors {
        val night = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        fun colors(bg: String, key: String, accent: String) =
            KeyColors(Color.parseColor(bg), Color.parseColor(key), Color.parseColor(accent))
        val day = colors("#DDE1E7", "#FFFFFF", "#356BB7")
        val dark = colors("#23262C", "#383C43", "#9DC3FC")
        val automatic = if (night) dark else day
        return when (theme) {
            "sampled" -> sampled ?: automatic
            "one_ui_light", "light" -> day
            "one_ui_dark", "dark" -> dark
            "black" -> colors("#000000", "#222222", "#A9CAFB")
            "blue" -> colors("#D3E6F5", "#F4FAFF", "#2974A0")
            "green" -> colors("#D2E8D5", "#F2FCF3", "#3A7654")
            "rose" -> colors("#F1DBE1", "#FFF6FA", "#A24768")
            "purple" -> colors("#E3DAF1", "#F8F3FF", "#7252A3")
            "sand" -> colors("#EBDFC7", "#FFF8EA", "#8B6533")
            "navy" -> colors("#182538", "#2D4059", "#9ABFEA")
            "dynamic" -> if (Build.VERSION.SDK_INT >= 31) {
                val bg = if (night) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_100
                val key = if (night) android.R.color.system_neutral2_800 else android.R.color.system_neutral1_10
                val accent = if (night) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
                KeyColors(app.getColor(bg), app.getColor(key), app.getColor(accent))
            } else automatic
            else -> automatic
        }
    }

    init {
        scopeSharedControls()
        shareLatinFlicks()
    }

    companion object {
        private const val SCOPED_CONTROLS = "controls_scoped_per_panel"
        const val LAST_PANEL = "last_shown_panel"
        private const val SHARED_LATIN_FLICKS = "latin_flicks_shared_with_romaji"
        internal val flickDistances = 4..64
        internal const val defaultDistance = 18
        val defaultShortcuts = listOf("_", "@", "-", "/")
        const val MAX_CUSTOM_FACES = 3000
        const val MAX_FACE_LENGTH = 64
        fun cleanFaces(values: List<String>): List<String> = values.map(String::trim)
            .filter { it.isNotEmpty() && it.length <= MAX_FACE_LENGTH && it.none(Char::isISOControl) }
            .distinct().take(MAX_CUSTOM_FACES)
        val japanesePanels = listOf(Panel.KANA_FLICK, Panel.ROMAJI_FLICK, Panel.KANA_QWERTY)
        val englishPanels = listOf(Panel.LATIN_FLICK, Panel.ALPHABET)
    }
}
