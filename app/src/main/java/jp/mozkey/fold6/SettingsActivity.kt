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
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.io.IOException

class SettingsActivity : Activity(), SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var options: Options
    private lateinit var page: LinearLayout
    private val appTitle get() = getString(R.string.app_name)
    private var status: TextView? = null
    private lateinit var rows: SettingsRows
    private lateinit var scroll: ScrollView
    private var current: SettingsPage? = null
    private var backRegistered = false
    // Android 13+ delivers back through this callback; older versions call onBackPressed.
    private val backCallback by lazy { OnBackInvokedCallback { show(null) } }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        actionBar?.hide()
        options = Options(this)
        scroll = ScrollView(this).apply { isFillViewport = true }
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
        show(SettingsPage.entries.find { it.name == state?.getString(PAGE_STATE) })
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        current?.let { state.putString(PAGE_STATE, it.name) }
    }

    /** Before Android 13 back arrives as a key; from 13 on, [backCallback] handles it instead. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val legacyBack = keyCode == KeyEvent.KEYCODE_BACK && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU
        if (!legacyBack || current == null || event.isCanceled) return super.onKeyUp(keyCode, event)
        show(null)
        return true
    }

    /** Rebuild the screen for [target]; null is the home page listing every page. */
    private fun show(target: SettingsPage?) {
        current = target
        page.removeAllViews()
        rows = SettingsRows(this, page)
        status = null
        if (target == null) home() else {
            pageHeader(target)
            when (target) {
                SettingsPage.APPEARANCE -> appearanceSettings()
                SettingsPage.KEYS -> keySettings()
                SettingsPage.COVER -> coverSettings()
                SettingsPage.MAIN -> mainSettings()
                SettingsPage.TYPING -> typingSettings()
                SettingsPage.CONVERSION -> conversionSettings()
                SettingsPage.ABOUT -> aboutSettings()
            }
        }
        updateBack()
        updateStatus()
        refresh()
        scroll.scrollTo(0, 0)
    }

    private fun updateBack() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
        val wanted = current != null
        if (wanted == backRegistered) return
        if (wanted) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)
        else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
        backRegistered = wanted
    }

    private fun home() {
        page.addView(TextView(this).apply {
            text = appTitle
            textSize = 30f
            setTypeface(typeface, Typeface.BOLD)
        })
        section("セットアップ")
        status = TextView(this).also(page::addView)
        action("キーボードを有効にする") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        action("$appTitle に切り替える") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        tryField()
        section("設定")
        for (target in SettingsPage.entries) action(target.title, description = target.summary) { show(target) }
    }

    /** Back link, page title and a field to try the change right away. */
    private fun pageHeader(target: SettingsPage) {
        page.addView(TextView(this).apply {
            text = "‹ 設定トップに戻る"
            textSize = 15f
            setTextColor(themeColor(android.R.attr.colorAccent))
            minHeight = dp(44)
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            contentDescription = "設定トップに戻る"
            setOnClickListener { show(null) }
        })
        page.addView(TextView(this).apply {
            text = target.title
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(8))
            isAccessibilityHeading = true
        })
        if (target != SettingsPage.ABOUT) tryField()
    }

    private fun tryField() {
        page.addView(EditText(this).apply {
            id = android.R.id.input
            hint = "タップして試し打ち"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setMinLines(2)
            gravity = Gravity.TOP or Gravity.START
        })
    }

    override fun onResume() {
        super.onResume()
        options.prefs.registerOnSharedPreferenceChangeListener(this)
        updateStatus()
        refresh()
    }

    private fun updateStatus() {
        val view = status ?: return
        val enabled = getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/') == packageName
        view.text = when {
            selected -> "使用中のキーボードは $appTitle です"
            enabled -> "有効になっています。使いたい入力欄で $appTitle を選んでください。"
            else -> "Android の設定から $appTitle を有効にしてください。"
        }
    }

    override fun onPause() {
        options.prefs.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    private fun refresh() = rows.refresh()
    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        // The keyboard records the panel it shows on every switch; nothing on these pages displays it.
        if (key != Options.LAST_PANEL) refresh()
    }

    private fun section(title: String) = rows.section(title)

    private fun action(title: String, value: (() -> String)? = null, description: String? = null,
                       requires: Requirement? = null, clicked: () -> Unit) = rows.action(title, value, description, requires, clicked)

    private fun toggle(title: String, read: () -> Boolean, description: String? = null, requires: Requirement? = null,
                       write: (Boolean) -> Unit) = rows.toggle(title, read, description, requires, write)

    private fun <T> choose(title: String, values: List<T>, read: () -> T, label: (T) -> String,
                           description: String? = null, requires: Requirement? = null,
                           summary: (T) -> String = label, write: (T) -> Unit) =
        rows.choose(title, values, read, label, description, requires, summary, write)

    private fun keySettings() {
        toggle("入力画面に片手操作ボタンを表示", options::handButtons,
            "キーボード上部に、片手モードへ切り替えるボタンを表示します") { options.handButtons = it }
        action("操作キーの配置と幅", ::controlSummary, "改行・削除・矢印などの位置と大きさを、配列ごとに変えます") {
            ControlLayoutDialog(this, options).show()
        }
        choose("画面下端の余白", (0..48 step 4).toList(), options::bottomClearance,
            { SettingsRows.marked(it, BOTTOM_CLEARANCE, "$it dp") }, "画面下のジェスチャーバーとキーボードのすき間です",
            summary = { SettingsRows.level(it, BOTTOM_CLEARANCE, "$it dp", "狭め", "広め") }) { options.bottomClearance = it }
    }

    private fun coverSettings() {
        rows.note("スマートフォンや、Fold を閉じたときの外側の画面で使う設定です。")
        choose("キーボードの位置", Dock.entries, options::coverDock, { it.labelFor(false) }) { options.coverDock = it }
        choose("片手モードの幅", (65..95 step 5).toList(), options::coverWidth, { "$it%" },
            "左寄せ・右寄せのときの、画面幅に対するキーボードの幅です",
            Requirement({ options.coverDock != Dock.SPLIT }, "「キーボードの位置」を左寄せか右寄せにすると使えます")) {
            options.coverWidth = it
        }
        choose("日本語の配列", Options.japanesePanels, options::coverJapanese, Panel::label) { options.coverJapanese = it }
        choose("英字の配列", Options.englishPanels, options::coverEnglish, Panel::label) { options.coverEnglish = it }
        choose("入力開始時の文字種", CoverMode.entries, options::coverMode, CoverMode::label) { options.coverMode = it }
    }

    private fun mainSettings() {
        rows.note("Fold を開いたときの内側の大きな画面で使う設定です。")
        toggle("メイン画面用の配置を使う", options::split,
            "オフにすると、カバー画面と同じキーボードを使います") { options.split = it }
        val split = Requirement({ options.split }, "「メイン画面用の配置を使う」をオンにすると使えます")
        choose("キーボードの位置", Dock.entries, options::dock, Dock::label, requires = split) { options.dock = it }
        action("左右の位置と大きさ", { "中央の間隔 ${options.gap} dp" }, "分割したキーボードの幅・高さ・すき間を調整します",
            split) { PlacementDialog(this, options).show() }
        choose("分割中のアプリ画面の表示", EditorLayout.entries, options::editorLayout, EditorLayout::label,
            "入力欄がキーボードに隠れないようにするか、すき間にアプリを表示するかを選びます", split) { options.editorLayout = it }
        val separate = Requirement({ options.split && options.dock == Dock.SPLIT },
            "「メイン画面用の配置を使う」をオンにし、「キーボードの位置」を「分割」にすると使えます")
        toggle("左右に別々の配列を表示", options::independent, "例：左にかなフリック、右にテンキー", separate) {
            options.independent = it
        }
        val independent = Requirement({ options.split && options.dock == Dock.SPLIT && options.independent },
            "「メイン画面用の配置を使う」と「左右に別々の配列を表示」をオンにし、「キーボードの位置」を「分割」にすると使えます")
        val panels = Panel.entries.filter { it != Panel.SYMBOL_2 }
        choose("左の配列", panels, options::left, Panel::label, requires = independent) { options.left = it }
        choose("右の配列", panels, options::right, Panel::label, requires = independent) { options.right = it }
        choose("メイン画面と判定する幅", (480..720 step 20).toList(), options::splitThreshold,
            { SettingsRows.marked(it, SPLIT_THRESHOLD, "$it dp") },
            "画面の短い辺がこの幅以上のとき、メイン画面の設定を使います") { options.splitThreshold = it }
    }

    /** Which layouts have their own control keys, since edits now apply per layout. */
    private fun controlSummary(): String {
        val own = Panel.entries.filter { options.controlOverride(it) != null }
        if (own.isEmpty()) return "すべての配列で同じ配置（${options.controls.position.label}）"
        return own.joinToString("、") { it.label } + "は個別の配置"
    }

    private fun typingSettings() {
        section("フリックと長押し")
        choose("空白キーでカーソル移動", SpaceCursor.entries, options::spaceCursor, SpaceCursor::label) { options.spaceCursor = it }
        action("フリックが反応する距離", {
            SettingsRows.level(options.distance, Options.defaultDistance, "${options.distance} dp", "短め", "長め")
        }, "短いほど小さな動きでフリックになり、長いほどタップと区別しやすくなります") { flickDistanceDialog() }
        choose("長押しの判定時間", (300..800 step 50).toList(), options::longPress,
            { SettingsRows.marked(it, LONG_PRESS, SettingsRows.seconds(it)) }, "キーを押し続けてから長押しになるまでの時間です",
            summary = { SettingsRows.level(it, LONG_PRESS, SettingsRows.seconds(it), "短め", "長め") }) { options.longPress = it }
        action("配列ごとのフリック割り当て", { "文字・数字・記号キーの上下左右を設定" }) {
            // English flick shares its assignments with romaji flick, so it is listed once.
            val panels = Panel.entries - Panel.LATIN_FLICK
            val names = panels.map { if (it == Panel.ROMAJI_FLICK) "ローマ字フリック・英字フリック（共通）" else it.label }
            AlertDialog.Builder(this).setTitle("フリックを編集する配列")
                .setItems(names.toTypedArray()) { _, i -> chooseFlickKey(panels[i]) }
                .setNegativeButton("閉じる", null).show()
        }
        action("空白キーのフリック割り当て", { options.shortcuts.joinToString("　") { it.ifEmpty { "―" } } }) {
            flickDialog("空白キーのフリック割り当て", options.shortcuts, Options.defaultShortcuts) { options.shortcuts = it }
        }
        section("キーの表示")
        toggle("かな・英字フリックの右上に長押し数字を表示", options::holdDigits, "例：「あ」の長押しで「1」") { options.holdDigits = it }
        toggle("テンキーで記号もフリック入力", options::numberSymbols, "例：「0」の上フリックで「_」") { options.numberSymbols = it }
        toggle("フリック中に候補バーにも入力先を表示", options::preview, "指を離したときに入る文字を、候補バーに大きく表示します") {
            options.preview = it
        }
        toggle("キーボード切り替えキーを表示", options::globe, "ほかのキーボードアプリに切り替える 🌐 キーです") { options.globe = it }
        section("絵文字・顔文字")
        action("マイ顔文字", { "${options.customFaces.size} 個" },
            "キーボードの「顔文字」→「マイ」に出す顔文字を、貼り付けやテキストファイルから追加します") {
            myFacesDialog(options, FACES_REQUEST)
        }
        section("振動と音")
        toggle("キー入力時に振動する", options::haptic) { options.haptic = it }
        choose("キーの振動の強さ", (0..3).toList(), options::strength, { listOf("端末の標準", "弱", "中", "強")[it] },
            requires = Requirement({ options.haptic }, "「キー入力時に振動する」をオンにすると使えます")) { options.strength = it }
        choose("キー操作音の音量", (0..100 step 10).toList(), options::volume, { if (it == 0) "オフ" else "$it%" }) { options.volume = it }
    }

    private fun conversionSettings() {
        toggle("ライブ変換", options::live, "入力しながら、自動で漢字かな交じりに変換して表示します") { options.live = it }
        val ai = Requirement({ options.live && !options.privateMode },
            "「ライブ変換」をオン、「シークレットモード」をオフにすると使えます")
        toggle("AI で変換精度を上げる（Zenz）", options::zenz, "前後の文脈から、より自然な変換を選びます（端末内で処理）", ai) {
            options.zenz = it
        }
        choose("AI の待ち時間", listOf(100,200,400,600,800,1000,1500,2000,3000), options::zenzTimeout,
            { SettingsRows.marked(it, ZENZ_TIMEOUT, SettingsRows.seconds(it)) },
            "この時間を過ぎると、AI を待たずに候補を表示します。長いほど精度が上がります",
            Requirement({ options.live && !options.privateMode && options.zenz }, "「AI で変換精度を上げる」をオンにすると使えます"),
            summary = { SettingsRows.level(it, ZENZ_TIMEOUT, SettingsRows.seconds(it), "短め", "長め") }) { options.zenzTimeout = it }
        section("学習と履歴")
        toggle("シークレットモード", options::privateMode, "入力した言葉を学習や履歴に残しません") { options.privateMode = it }
        toggle("確定したフレーズを履歴候補に使う", options::phrases) { options.phrases = it }
        toggle("絵文字・顔文字の使用履歴を保存", options::expressionHistory) { options.expressionHistory = it }
        rows.note("絵文字・顔文字の履歴は直近24件です。保存をオフにすると使用履歴を消去します。お気に入りは一覧の長押しで編集できます。")
    }

    private fun flickDistanceDialog() {
        val title = "フリックが反応する距離"
        val content = dialogColumn()
        val value = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 22f
            text = "${options.distance} dp"
        }
        val slider = SeekBar(this).apply {
            min = Options.flickDistances.first
            max = Options.flickDistances.last
            progress = options.distance
            keyProgressIncrement = 1
            contentDescription = title
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    value.text = "$progress dp"
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        content.addView(value)
        content.addView(slider, LinearLayout.LayoutParams(-1, dp(48)))
        content.addView(TextView(this).apply { text = "短くすると小さな動きでフリックになり、長くするとタップしやすくなります。" })
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(content)
            .setNegativeButton("キャンセル", null).setNeutralButton("初期値", null)
            .setPositiveButton("保存") { _, _ -> options.distance = slider.progress }.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { slider.progress = Options.defaultDistance }
    }

    private fun chooseFlickKey(panel: Panel) {
        val keys = KeyboardLayout.characters(panel, false).flatten()
            .filter { it.command == Command.LETTER }.distinctBy { it.label }
        val arrows = listOf("←", "↑", "→", "↓")
        fun summary(key: Key): String {
            val hints = options.assignedKey(panel, key).flicks().mapIndexedNotNull { i, value ->
                if (value.isEmpty()) null else arrows[i] + value
            }
            return key.label + "　" + hints.joinToString("　").ifEmpty { "割り当てなし" }
        }
        val items = keys.map(::summary).toMutableList()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
        val list = ListView(this).apply {
            this.adapter = adapter
            setOnItemClickListener { _, _, index, _ ->
                val key = keys[index]
                flickDialog(key.label + " キーのフリック", options.assignedKey(panel, key).flicks(), options.defaultFlicks(panel, key)) { values ->
                    options.setKeyFlicks(panel, key, values)
                    items[index] = summary(key)
                    adapter.notifyDataSetChanged()
                }
            }
        }
        val title = if (panel == Panel.ROMAJI_FLICK) "ローマ字フリック・英字フリック（共通）" else panel.label
        AlertDialog.Builder(this).setTitle(title).setView(list)
            .setNegativeButton("閉じる", null).show()
    }

    private fun flickDialog(title: String, current: List<String>, defaults: List<String>, save: (List<String>) -> Unit) {
        val layout = dialogColumn()
        val fields = listOf("← 左", "↑ 上", "→ 右", "↓ 下").mapIndexed { i, direction ->
            val label = TextView(this).apply { text = direction }
            layout.addView(label)
            EditText(this).apply {
                id = View.generateViewId()
                label.labelFor = id
                setSingleLine()
                filters = arrayOf(InputFilter.LengthFilter(32))
                setText(current[i])
                layout.addView(this)
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(scroll(layout))
            .setNegativeButton("キャンセル", null).setNeutralButton("初期値", null).setPositiveButton("保存", null).show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            fields.zip(defaults).forEach { (field, value) -> field.setText(value) }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val values = fields.map { it.text.toString() }
            if (values.any { it.any(Char::isISOControl) }) message("改行や制御文字は登録できません")
            else { save(values); dialog.dismiss() }
        }
    }

    private fun appearanceSettings() {
        section("配色とキー")
        val themes = linkedMapOf("one_ui" to "One UI 風・自動", "one_ui_light" to "One UI 風・明", "one_ui_dark" to "One UI 風・暗",
            "system" to "システムに合わせる", "light" to "ライト", "dark" to "ダーク", "black" to "ブラック",
            "blue" to "ブルー", "green" to "グリーン", "rose" to "ローズ", "purple" to "パープル", "sand" to "サンド", "navy" to "ネイビー")
        if (android.os.Build.VERSION.SDK_INT >= 31) themes["dynamic"] = "壁紙の色"
        themes["sampled"] = "画像の配色"
        choose("配色", themes.keys.toList(), options::theme, { themes[it] ?: it }) {
            if (it == "sampled" && options.sampled == null) pickImage() else options.theme = it
        }
        action("画像から配色を取り込む", description = "キーボードの画像から背景・通常キー・確定キーの3色を選びます") { pickImage() }
        toggle("キーの枠を表示", options::borders) { options.borders = it }
        action(FlickLabelDialog.TITLE, { FlickLabelDialog.summary(options) }) { FlickLabelDialog(this, options).show() }
        choose("キーボードの高さ", (70..150 step 5).toList(), options::heightPercent, { "$it%" }) { options.heightPercent = it }
        section("変換候補")
        choose("変換候補の行数", (CandidateMetrics.MIN_ROWS..CandidateMetrics.MAX_ROWS).toList(), options::candidateRows,
            { if (it == 1) "1行（文字が大きい）" else "${it}行（一度に多く見える）" },
            "行を増やすと候補バーが少し高くなり、文字は行に収まる大きさまで小さくなります") { options.candidateRows = it }
        choose("候補の文字サイズ", (14..26).toList(), options::candidateSp, { "$it sp" },
            "2行・3行のときは、行に収まらない大きさは自動で小さくします") { options.candidateSp = it }
        choose("候補の最大表示件数", listOf(5,10,20,40,60), options::candidateCount, { "$it 件" }) { options.candidateCount = it }
    }

    private fun aboutSettings() {
        action("ユーザー辞書", description = "よく使う言葉と読みを登録します") { WordEditor(this).open() }
        action("同梱データと診断情報", description = "バージョンや辞書・AI モデルの状態を確認します") { showDiagnostics() }
        action("ライセンスと出典") { showNotices() }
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
        if (requestCode == FACES_REQUEST && resultCode == RESULT_OK) data?.data?.let { message(importFaces(it, options)) }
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
                "FOLD6-NOTICES.txt" to "このアプリの出典と同梱内容",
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
    private companion object {
        const val IMAGE_REQUEST = 17
        const val FACES_REQUEST = 18
        const val PAGE_STATE = "settings_page"
        // Defaults from Options, used to say "標準" next to the matching value.
        const val BOTTOM_CLEARANCE = 12
        const val SPLIT_THRESHOLD = 540
        const val LONG_PRESS = 500
        const val ZENZ_TIMEOUT = 400
    }
}
