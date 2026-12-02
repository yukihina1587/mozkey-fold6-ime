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
    var independent by flag("independent_panels", true)
    var haptic by flag("haptic", true)
    var preview by flag("flick_preview", true)
    var borders by flag("key_borders", true)
    var globe by flag("show_ime_switch_key", true)
    var live by flag("live_conversion", true)
    var zenz by flag("zenz", true)
    var privateMode by flag("incognito", false)
    var phrases by flag("phrase_history", true)
    var gap by number("split_gap_dp", 8, 0..144)
    var leftPercent by number("left_panel_percent", 50, 35..65)
    var distance by number("flick_distance_dp", 18, 8..32)
    var longPress by number("long_press_ms", 500, 300..800)
    var heightPercent by number("keyboard_height_percent", 100, 70..150)
    var volume by number("key_sound_volume", 0, 0..100)
    var strength by number("vibration_strength", 0, 0..3)
    var candidateCount by number("candidate_limit", 60, 5..60)
    var candidateSp by number("candidate_size_sp", 18, 14..26)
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
    var cover: Panel
        get() = if (prefs.getString("kana_layout", "flick") == "qwerty") Panel.KANA_QWERTY else Panel.KANA_FLICK
        set(value) {
            require(value == Panel.KANA_FLICK || value == Panel.KANA_QWERTY)
            prefs.edit().putString("kana_layout", if (value == Panel.KANA_QWERTY) "qwerty" else "flick").apply()
        }

    var shortcuts: List<String>
        get() = defaultShortcuts.mapIndexed { i, fallback ->
            prefs.getString("space_flick_$i", fallback).orEmpty().take(32)
        }
        set(values) {
            require(values.size == 4 && values.all { it.length <= 32 && it.none(Char::isISOControl) })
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

    companion object { val defaultShortcuts = listOf("_", "@", "-", "/") }
}
