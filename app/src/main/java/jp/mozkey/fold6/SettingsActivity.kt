package jp.mozkey.fold6

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.IOException

class SettingsActivity : Activity(), SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var options: Options
    private lateinit var page: LinearLayout
    private lateinit var status: TextView
    private val bindings = mutableListOf<() -> Unit>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        actionBar?.hide()
        options = Options(this)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        page = column().apply {
            isFocusableInTouchMode = true
            setPadding(dp(18), dp(16), dp(18), dp(24))
        }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        scroll.addView(page)
        setContentView(scroll)
        page.addView(TextView(this).apply {
            text = "Mozkey Fold6"
            textSize = 30f
            setTypeface(typeface, Typeface.BOLD)
        })
        section("セットアップ")
        status = TextView(this)
        page.addView(status)
        action("キーボードを有効にする") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        action("Mozkey Fold6 に切り替える") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        page.addView(EditText(this).apply {
            id = android.R.id.input
            hint = "タップして試し打ち"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setMinLines(2)
            gravity = Gravity.TOP or Gravity.START
        })
        layoutSettings()
        inputSettings()
        appearanceSettings()
        section("辞書とアプリ情報")
        action("ユーザー辞書") { WordEditor(this).open() }
        action("同梱データと診断情報") { showDiagnostics() }
        action("ライセンスと出典") { showNotices() }
    }

    override fun onResume() {
        super.onResume()
        options.prefs.registerOnSharedPreferenceChangeListener(this)
        val enabled = getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/') == packageName
        status.text = when {
            selected -> "使用中のキーボードは Mozkey Fold6 です"
            enabled -> "有効になっています。使いたい入力欄で Mozkey Fold6 を選んでください。"
            else -> "Android の設定から Mozkey Fold6 を有効にしてください。"
        }
        refresh()
    }

    override fun onPause() {
        options.prefs.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    private fun refresh() = bindings.forEach { it() }
    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) = refresh()

    private fun section(title: String) {
        page.addView(TextView(this).apply {
            text = title
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(24), 0, dp(6))
            isAccessibilityHeading = true
        })
    }

    private fun action(title: String, value: (() -> String)? = null, clicked: () -> Unit) {
        val row = android.widget.LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isFocusable = true
            val typed = android.util.TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, typed, true)
            setBackgroundResource(typed.resourceId)
            setOnClickListener { clicked() }
        }
        row.addView(TextView(this).apply { text = title; textSize = 17f })
        if (value != null) {
            val detail = TextView(this)
            row.addView(detail)
            bindings += { detail.text = value() }
        }
        page.addView(row)
    }

    private fun toggle(title: String, read: () -> Boolean, write: (Boolean) -> Unit) {
        val switch = Switch(this).apply {
            text = title
            textSize = 17f
            minHeight = dp(52)
            setPadding(dp(10), 0, dp(10), 0)
            setOnCheckedChangeListener { _, checked -> if (read() != checked) write(checked) }
        }
        page.addView(switch)
        bindings += { switch.isChecked = read() }
    }

    private fun <T> choose(title: String, values: List<T>, read: () -> T, label: (T) -> String, write: (T) -> Unit) {
        action(title, { label(read()) }) {
            val labels = values.map(label).toTypedArray()
            AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(labels, values.indexOf(read())) { dialog, i ->
                write(values[i])
                dialog.dismiss()
            }.setNegativeButton("閉じる", null).show()
        }
    }

    private fun layoutSettings() {
        section("開いた画面のキーボード")
        toggle("大画面でキーボードを左右に分割", options::split) { options.split = it }
        toggle("左右に別々の配列を表示", options::independent) { options.independent = it }
        val panels = Panel.entries.filter { it != Panel.SYMBOL_2 }
        choose("左の配列", panels, options::left, Panel::label) { options.left = it }
        choose("右の配列", panels, options::right, Panel::label) { options.right = it }
        choose("中央の間隔", (0..144 step 4).toList(), options::gap, { "$it dp" }) { options.gap = it }
        choose("左に割り当てる幅", (35..65).toList(), options::leftPercent, { "$it%" }) { options.leftPercent = it }
        choose("カバー画面の日本語配列", listOf(Panel.KANA_FLICK, Panel.KANA_QWERTY),
            options::cover, Panel::label) { options.cover = it }
    }

    private fun inputSettings() {
        section("入力と変換")
        choose("フリック感度", listOf(8,12,18,24,32), options::distance, { "$it dp" }) { options.distance = it }
        choose("長押しの判定時間", (300..800 step 50).toList(), options::longPress, { "$it ms" }) { options.longPress = it }
        action("空白キーのフリック割り当て", { options.shortcuts.joinToString("　") { it.ifEmpty { "―" } } }) { shortcutDialog() }
        toggle("フリック中に候補バーにも入力先を表示", options::preview) { options.preview = it }
        toggle("キー入力時に振動する", options::haptic) { options.haptic = it }
        choose("キーの振動の強さ", (0..3).toList(), options::strength, { listOf("端末の標準", "弱", "中", "強")[it] }) { options.strength = it }
        choose("キー操作音の音量", (0..100 step 10).toList(), options::volume, { if (it == 0) "オフ" else "$it%" }) { options.volume = it }
        toggle("キーボード切り替えキーを表示", options::globe) { options.globe = it }
        toggle("ライブ変換", options::live) { options.live = it }
        toggle("Zenz による文脈補正", options::zenz) { options.zenz = it }
        choose("Zenz の待ち時間", listOf(100,200,400,600,800,1000,1500,2000,3000), options::zenzTimeout, { "$it ms" }) { options.zenzTimeout = it }
        toggle("シークレットモード", options::privateMode) { options.privateMode = it }
        toggle("確定したフレーズを履歴候補に使う", options::phrases) { options.phrases = it }
        toggle("絵文字・顔文字の使用履歴を保存", options::expressionHistory) { options.expressionHistory = it }
        page.addView(TextView(this).apply {
            text = "絵文字・顔文字の履歴は直近24件です。保存をオフにすると使用履歴を消去します。お気に入りは一覧の長押しで編集できます。"
        })
    }

    private fun shortcutDialog() {
        val layout = dialogColumn()
        val fields = listOf("← 左", "↑ 上", "→ 右", "↓ 下").mapIndexed { i, direction ->
            layout.addView(TextView(this).apply { text = direction })
            EditText(this).apply {
                setSingleLine()
                filters = arrayOf(InputFilter.LengthFilter(32))
                setText(options.shortcuts[i])
                layout.addView(this)
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle("空白キーのフリック割り当て").setView(scroll(layout))
            .setNegativeButton("キャンセル", null).setNeutralButton("初期値", null).setPositiveButton("保存", null).show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            fields.zip(Options.defaultShortcuts).forEach { (field, value) -> field.setText(value) }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val values = fields.map { it.text.toString() }
            if (values.any { it.any(Char::isISOControl) }) message("改行や制御文字は登録できません")
            else { options.shortcuts = values; dialog.dismiss() }
        }
    }

    private fun appearanceSettings() {
        section("キーボードの見た目")
        val themes = linkedMapOf("one_ui" to "One UI 風・自動", "one_ui_light" to "One UI 風・明", "one_ui_dark" to "One UI 風・暗",
            "system" to "システムに合わせる", "light" to "ライト", "dark" to "ダーク", "black" to "ブラック",
            "blue" to "ブルー", "green" to "グリーン", "rose" to "ローズ", "purple" to "パープル", "sand" to "サンド", "navy" to "ネイビー")
        if (android.os.Build.VERSION.SDK_INT >= 31) themes["dynamic"] = "壁紙の色"
        themes["sampled"] = "画像の配色"
        choose("配色", themes.keys.toList(), options::theme, { themes[it] ?: it }) {
            if (it == "sampled" && options.sampled == null) pickImage() else options.theme = it
        }
        action("画像から配色を取り込む", { "キーボードの画像から背景・通常キー・確定キーの3色を選びます" }) { pickImage() }
        toggle("キーの枠を表示", options::borders) { options.borders = it }
        choose("キーボードの高さ", (70..150 step 5).toList(), options::heightPercent, { "$it%" }) { options.heightPercent = it }
        choose("候補の文字サイズ", (14..26).toList(), options::candidateSp, { "$it sp" }) { options.candidateSp = it }
        choose("候補の最大表示件数", listOf(5,10,20,40,60), options::candidateCount, { "$it 件" }) { options.candidateCount = it }
    }

    private fun pickImage() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        try {
            startActivityForResult(picker, IMAGE_REQUEST)
        } catch (_: android.content.ActivityNotFoundException) {
            message("端末に画像を選べるファイル管理アプリが見つかりません")
        }
    }

    @Deprecated("Activity result dispatch on the platform")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == IMAGE_REQUEST && resultCode == RESULT_OK) data?.data?.let { ScreenshotColors(this, options).load(it) }
    }

    private fun showDiagnostics() {
        fun installed(dir: String, format: String) = assets.list(dir).orEmpty().any { it.endsWith(format) }
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        val config = resources.configuration
        val report = listOf("バージョン　$version", "Android　API ${android.os.Build.VERSION.SDK_INT}",
            "画面の幅　${config.screenWidthDp} dp（最小幅 ${config.smallestScreenWidthDp} dp）",
            "変換辞書　${if (installed("mozc", ".data")) "同梱" else "見つかりません"}",
            "Zenz モデル　${if (installed("zenz", ".gguf")) "同梱" else "見つかりません"}",
            "ライブ変換　${if (options.live) "オン" else "オフ"}", "辞書の更新回数　${options.dictionaryGeneration}",
            EngineStats.snapshot())
        showText("同梱データと診断情報", report.joinToString("\n"))
    }

    private fun showNotices() {
        try {
            val names = assets.list("licenses").orEmpty().sortedBy { if (it == "FOLD6-NOTICES.txt") "" else it }
            if (names.isEmpty()) { message("同梱されたライセンスが見つかりません"); return }
            val titles = mapOf(
                "FOLD6-NOTICES.txt" to "Fold6版の出典と同梱内容",
                "Mozc-dictionary-README.txt" to "Mozc 基本辞書の出典とライセンス",
                "credits_en.html" to "Mozc のクレジット",
                "CC-BY-SA-4.0.txt" to "Zenz モデルのライセンス（CC BY-SA 4.0）",
                "DICTIONARY_NOTICES.md" to "旧ベータの日次辞書の出典",
                "SudachiDict-LEGAL.txt" to "旧ベータの SudachiDict の告知",
            )
            val labels = names.map { titles[it] ?: it }
            AlertDialog.Builder(this).setTitle("ライセンスと出典").setItems(labels.toTypedArray()) { _, i ->
                try {
                    val contents = assets.open("licenses/${names[i]}").bufferedReader().use { it.readText() }
                    val display = if (names[i].endsWith(".html")) android.text.Html.fromHtml(contents, android.text.Html.FROM_HTML_MODE_LEGACY) else contents
                    showText(labels[i], display)
                } catch (_: IOException) { message("文書を読み込めませんでした") }
            }.setNegativeButton("閉じる", null).show()
        } catch (_: IOException) { message("ライセンス一覧を読み込めませんでした") }
    }

    private fun showText(title: String, body: CharSequence) {
        val value = TextView(this).apply { text = body; textSize = 15f; setPadding(dp(20), dp(12), dp(20), dp(10)); setTextIsSelectable(true) }
        AlertDialog.Builder(this).setTitle(title).setView(scroll(value)).setPositiveButton("閉じる", null).show()
    }

    internal fun message(body: String) = Toast.makeText(this, body, Toast.LENGTH_LONG).show()
    internal fun dialogColumn() = column().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
    internal fun scroll(child: View) = ScrollView(this).apply { addView(child) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    internal fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private companion object { const val IMAGE_REQUEST = 17 }
}
