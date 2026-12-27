package jp.mozkey.fold6

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionary
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage
import java.io.File
import java.io.IOException

object SettingsChecks {
    fun run(target: Context) {
        val name = "fold6-test-${SystemClock.elapsedRealtimeNanos()}"
        val sandbox = File(target.cacheDir, name).apply { check(mkdir()) }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = sandbox
            override fun getSharedPreferences(file: String, mode: Int) = target.getSharedPreferences("$name-$file", mode)
        }
        try {
            val options = Options(context)
            options.prefs.edit().putString("left_panel_mode", "LATIN_FLICK")
                .putString("right_panel_mode", "ALPHABET").putString("kana_layout", "qwerty")
                .putInt("split_gap_dp", 20).putString("space_flick_2", "→").commit()
            check(options.left == Panel.LATIN_FLICK && options.right == Panel.ALPHABET && options.coverJapanese == Panel.KANA_QWERTY)
            check(options.gap == 20 && options.shortcuts == listOf("_", "@", "→", "/"))
            check(options.coverEnglish == Panel.ALPHABET)
            options.coverJapanese = Panel.ROMAJI_FLICK
            check(options.coverEnglish == Panel.ALPHABET)
            options.coverEnglish = Panel.LATIN_FLICK
            options.coverMode = CoverMode.ENGLISH
            check(Options(context).startPanel == Panel.LATIN_FLICK && options.coverJapanese == Panel.ROMAJI_FLICK)
            options.prefs.edit().putString("cover_japanese_panel", "NUMPAD").apply()
            check(options.coverJapanese == Panel.KANA_QWERTY)
            check(options.placement.gap == 20)
            val placed = SplitPlacement(60, 45, PanePlacement(70, 15, 24), PanePlacement(85, 8, 16))
            options.placement = placed
            options.dock = Dock.RIGHT
            check(Options(context).placement == placed && Options(context).dock == Dock.RIGHT)
            val extreme = SplitPlacement(144, 35, PanePlacement(55, 96, 72), PanePlacement(55, 96, 0))
            val rect = extreme.position(480, 150, 155, Dock.SPLIT)
            check(rect.left.x >= 0 && rect.left.x + rect.left.width + 144 <= rect.right.x)
            check(rect.right.x + rect.right.width <= 480 && rect.height <= 155)
            check(rect.left.height >= 110 && rect.left.y == 0 && rect.right.y > 0)
            options.prefs.edit().putInt("flick_distance_dp", 12).putBoolean("show_app_in_keyboard_gaps", false).apply()
            check(options.distance == 12 && options.editorLayout == EditorLayout.RESIZE)
            options.prefs.edit().putBoolean("show_app_in_keyboard_gaps", true).apply()
            check(options.editorLayout == EditorLayout.AUTO)
            options.editorLayout = EditorLayout.OVERLAY
            options.distance = 47
            check(Options(context).editorLayout == EditorLayout.OVERLAY && Options(context).distance == 47)
            check(options.controls == ControlLayout())
            val controls = ControlLayout(ControlPosition.BOTTOM, listOf(ControlSlot(ControlKey.ENTER, 250),
                ControlSlot(ControlKey.LANGUAGE, 75), ControlSlot(ControlKey.LEFT), ControlSlot(ControlKey.RIGHT)), 3)
            options.controls = controls
            check(Options(context).controls == controls && controls.pane(true, 1).single().key == ControlKey.RIGHT)
            options.prefs.edit().putString("control_order", "ENTER,ENTER,LEFT,RIGHT")
                .putInt("control_width_ENTER", -9).apply()
            check(options.controls.slots.map { it.key } == ControlKey.rowKeys && options.controls.slots.last().width == 100)
            val inherited = controls.placements()
            check(inherited.filter { it.zone == KeyZone.BOTTOM }.map { it.key } == controls.slots.map { it.key })
            check(inherited.single { it.key == ControlKey.ENTER }.size == 250)
            val change = controls.move(PlacedKey(ControlKey.NUMBER, 1, KeyZone.ROW2, 2, 150), 0)
                .move(PlacedKey(ControlKey.LEFT, 1, KeyZone.ROW2, 2), 0)
            options.controls = change
            check(Options(context).controls == change)
            val sameCell = change.placements().filter { it.zone == KeyZone.ROW2 }
            check(sameCell.map { it.key } == listOf(ControlKey.LEFT, ControlKey.NUMBER))
            val swapped = change.swap(ControlKey.NUMBER, ControlKey.SYMBOLS)
            check(swapped.placements().single { it.key == ControlKey.NUMBER } == PlacedKey(ControlKey.NUMBER, 0, KeyZone.LEFT, size = 150))
            check(swapped.placements().single { it.key == ControlKey.SYMBOLS } == sameCell.last().copy(key = ControlKey.SYMBOLS, size = 100))
            val legacy = change.placements().filterNot { it.key.selectsPane }
            options.prefs.edit().putString("individual_keys", ControlLayout.encode(legacy)).apply()
            check(options.controls.placements().filterNot { it.key.selectsPane } == legacy)
            check(options.controls.placements().filter { it.key.selectsPane }.all { it.zone == KeyZone.TOOLBAR })
            val paired = options.controls.copy(pairArrows = true, pairSelectors = true)
            val combined = paired.swap(ControlKey.LEFT, ControlKey.NUMBER).swap(ControlKey.PANE_LEFT, ControlKey.LANGUAGE)
            options.controls = combined
            check(Options(context).controls == combined)
            // Eight operation keys plus the emoji key; the pairs hide their second members.
            check(combined.displayedKeys().size == 9 && combined.displayedKeys(false).size == 8)
            check(combined.displayedKeys().first { it.key == ControlKey.LEFT }.size == 150)
            check(combined.placements().first { it.key == ControlKey.RIGHT } == change.placements().first { it.key == ControlKey.RIGHT })
            check(combined.copy(pairArrows = false, pairSelectors = false).displayedKeys().size == ControlKey.entries.size)
            options.prefs.edit().putString("individual_keys", "broken").apply()
            check(options.controls.placements().map { it.key }.toSet() == ControlKey.entries.toSet())
            check(ControlCell.decode("LEFT,RIGHT,101").isEmpty())
            check(ControlCell.decode("LEFT,RIGHT,60;RIGHT,ENTER,55").isEmpty())
            check(ControlCell.decode("LEFT,LEFT,50").isEmpty())
            val grouped = paired.configureCell(ControlCell(ControlKey.LEFT, ControlKey.RIGHT, 70))
            val changedMember = grouped.exchangeCells(ControlCell(ControlKey.RIGHT), ControlCell(ControlKey.NUMBER), members = true)
            check(changedMember.placements().map { it.size } == grouped.placements().map { it.size })
            check(ControlCell(ControlKey.LEFT, ControlKey.NUMBER, 70) in changedMember.activePairs)
            val arbitrary = ControlLayout().configureCell(ControlCell(ControlKey.NUMBER, ControlKey.SPACE, 63))
                .configureCell(ControlCell(ControlKey.SYMBOLS, ControlKey.BACK, 32))
            options.saveControls(mapOf(Panel.KANA_FLICK to arbitrary))
            check(Options(context).controlOverride(Panel.KANA_FLICK) == arbitrary)
            check(options.controlOverride(Panel.ALPHABET) == null)
            options.saveControls(mapOf(Panel.KANA_FLICK to null))
            val defaults = options.qwertyFlicks('u')
            check(defaults == listOf("", "7", "", "_"))
            val custom = listOf("_", "", "⭐", "")
            options.setQwertyFlicks('U', custom)
            check(Options(context).qwertyFlicks('u') == custom)
            check(options.qwertyFlicks('w') == QwertyFlicks.defaults('w'))
            check(runCatching { options.setQwertyFlicks('u', listOf("", "\n", "", "")) }.isFailure)
            check(options.qwertyFlicks('u') == custom)
            options.setQwertyFlicks('u', List(4) { "" })
            check(Options(context).qwertyFlicks('U') == List(4) { "" })
            options.setQwertyFlicks('u', defaults)
            check(Options(context).qwertyFlicks('u') == defaults)
            layoutAssignments(context, options)
            val colors = KeyColors(0xFF001122.toInt(), 0xFFABCDEF.toInt(), 0xFF987654.toInt())
            options.saveColors(colors)
            check(Options(context).palette() == colors)
            options.favorite("⭐")
            repeat(30) { options.remember(it.toString()) }
            check(options.recent.size == 24 && options.recent.first() == "29")
            options.privateMode = true
            options.remember("秘密")
            check("秘密" !in options.recent)
            options.expressionHistory = false
            check(options.recent.isEmpty() && options.favorites == listOf("⭐"))
            dictionary(context)
        } finally {
            target.deleteSharedPreferences("$name-mozkey")
            sandbox.deleteRecursively()
        }
    }

    private fun layoutAssignments(context: Context, options: Options) {
        fun letter(panel: Panel, label: String, shifted: Boolean = false) =
            KeyboardLayout.characters(panel, shifted).flatten().first { it.command == Command.LETTER && it.label == label }
        // English flick shares romaji flick's assignments, so it is checked separately below.
        val keys = (Panel.entries - Panel.LATIN_FLICK).associateWith { panel ->
            KeyboardLayout.characters(panel, false).flatten().first { it.command == Command.LETTER }
        }
        for ((panel, key) in keys) {
            options.setKeyFlicks(panel, key, listOf("_", "test${panel.ordinal}", "", "⭐"))
        }
        val restored = Options(context)
        for ((panel, key) in keys) {
            val actual = restored.assignedKey(panel, key)
            check(actual.value(Direction.TAP) == key.label)
            check(actual.flicks() == listOf("_", "test${panel.ordinal}", "", "⭐")) { panel }
            if (KeyboardLayout.japanese(panel)) check(Direction.UP in actual.literalFlicks)
            options.setKeyFlicks(panel, key, key.flicks())
            check(restored.assignedKey(panel, key) == key)
        }

        // A change made for either look-alike English flick panel shows on both.
        val at = letter(Panel.LATIN_FLICK, "@")
        options.setKeyFlicks(Panel.LATIN_FLICK, at, listOf("1", "2", "3", "4"))
        check(restored.assignedKey(Panel.ROMAJI_FLICK, at).flicks() == listOf("1", "2", "3", "4"))
        options.setKeyFlicks(Panel.ROMAJI_FLICK, at, at.flicks())
        check(restored.assignedKey(Panel.LATIN_FLICK, at) == at)
        // Assignments saved for English flick alone move over once; romaji's own win a clash.
        options.prefs.edit().putString("flick_LATIN_FLICK_a", "x\ny\nz\nw").putString("flick_LATIN_FLICK_d", "l\nl\nl\nl")
            .putString("flick_ROMAJI_FLICK_d", "r\nr\nr\nr").remove("latin_flicks_shared_with_romaji").commit()
        val moved = Options(context)
        check(moved.assignedKey(Panel.LATIN_FLICK, letter(Panel.LATIN_FLICK, "a")).flicks() == listOf("x", "y", "z", "w"))
        check(moved.assignedKey(Panel.LATIN_FLICK, letter(Panel.LATIN_FLICK, "d")).flicks() == listOf("r", "r", "r", "r"))
        check(moved.prefs.all.keys.none { it.startsWith("flick_LATIN_FLICK_") })
        for (label in listOf("a", "d")) {
            options.setKeyFlicks(Panel.ROMAJI_FLICK, letter(Panel.ROMAJI_FLICK, label), letter(Panel.ROMAJI_FLICK, label).flicks())
        }
        // The layout editor opens on the panel the keyboard showed last.
        options.lastPanel = Panel.LATIN_FLICK
        check(Options(context).lastPanel == Panel.LATIN_FLICK)

        val digit = letter(Panel.NUMPAD, "2")
        options.setKeyFlicks(Panel.NUMPAD, digit, listOf("指", "", "定", ""))
        options.numberSymbols = true
        check(restored.assignedKey(Panel.NUMPAD, digit).flicks() == listOf("指", "", "定", ""))
        options.setKeyFlicks(Panel.NUMPAD, digit, options.defaultFlicks(Panel.NUMPAD, digit))
        check(restored.assignedKey(Panel.NUMPAD, digit).flicks() == KeyboardLayout.numberFlicks["2"])
        options.numberSymbols = false
        check(restored.assignedKey(Panel.NUMPAD, digit) == digit)

        val en = Panel.ALPHABET
        val jp = Panel.KANA_QWERTY
        val u = letter(en, "u")
        val legacy = listOf("", "7", "", "旧")
        options.setQwertyFlicks('u', legacy)
        check(restored.assignedKey(en, u).flicks() == legacy && restored.assignedKey(jp, u).flicks() == legacy)
        options.setKeyFlicks(en, u, u.flicks())
        check(restored.assignedKey(en, u) == u && restored.assignedKey(jp, u).flicks() == legacy)

        val romaji = Panel.ROMAJI_FLICK
        options.setKeyFlicks(romaji, letter(romaji, "a"), listOf("b", "z", "_", "Aa"))
        val upper = restored.assignedKey(romaji, letter(romaji, "A", true))
        check(upper.flicks() == listOf("B", "z", "_", "Aa"))
        check(upper.literalFlicks == setOf(Direction.RIGHT, Direction.DOWN))
        val kana = letter(Panel.KANA_FLICK, "あ")
        options.setKeyFlicks(Panel.KANA_FLICK, kana, listOf("き", "_", "よろしく", "お"))
        check(restored.assignedKey(Panel.KANA_FLICK, kana).literalFlicks == setOf(Direction.UP, Direction.RIGHT))

        val base = ControlLayout(position = ControlPosition.TOP)
        val num = base.copy(position = ControlPosition.BOTTOM, pairArrows = true)
        options.saveControls(mapOf(null to base, Panel.NUMPAD to num))
        check(restored.controls == base && restored.controlOverride(Panel.NUMPAD) == num)
        check(restored.controlOverride(Panel.SYMBOL_1) == null)
        options.saveControls(mapOf(Panel.NUMPAD to null))
        check(restored.controlOverride(Panel.NUMPAD) == null && restored.controls == base)

        // A shared layout edited by an older build now belongs to the Japanese panels only.
        val japaneseEdit = ControlLayout.fourRowSides()
        options.saveControls(Panel.entries.associateWith<Panel?, ControlLayout?> { null } + (null to japaneseEdit))
        options.prefs.edit().remove("controls_scoped_per_panel").apply()
        val scoped = Options(context)
        check(Options.japanesePanels.all { scoped.controlOverride(it) == japaneseEdit })
        check(scoped.controls == ControlLayout() && scoped.controlOverride(Panel.ALPHABET) == null)
        options.saveControls(Options.japanesePanels.associateWith<Panel?, ControlLayout?> { null })
        check(Options(context).controls == ControlLayout())
    }

    private fun dictionary(context: Context) {
        val old = UserDictionary.Entry.newBuilder().setKey("ふぉるど").setValue("Fold").setComment("kept").build()
        val external = UserDictionary.newBuilder().setId(100).setName("別の辞書").addEntries(old).build()
        val local = UserDictionary.newBuilder().setId(200).setName("Mozkey").addEntries(old).build()
        val file = File(context.filesDir, "profile/user_dictionary.db")
        file.parentFile!!.mkdirs()
        file.writeBytes(UserDictionaryStorage.newBuilder().addDictionaries(external).addDictionaries(local).build().toByteArray())
        check(Words.entries(context) == listOf(old))
        val edited = old.toBuilder().setValue("Fold6").build()
        Words.update(context, 0, old, edited)
        check(Words.entries(context).single().comment == "kept")
        check(UserDictionaryStorage.parseFrom(file.readBytes()).getDictionaries(0) == external)
        try { Words.update(context, 0, old, null); error("stale edit accepted") } catch (_: IOException) { }
        check(Options(context).dictionaryGeneration == 1)
        val key = Words.normalize(" Ｆｏｌｄ６テスト ")
        check(key == "Fold6てすと" && Words.error(key, "Fold6 テスト") == null)
        check(Words.error("読", "語") != null && Words.error("よみ", "a\nb") != null)
        Words.update(context, 0, edited, null)
        check(Words.entries(context).isEmpty())
        Words.update(context, -1, null, edited)
        check(Words.entries(context) == listOf(edited))
    }
}
