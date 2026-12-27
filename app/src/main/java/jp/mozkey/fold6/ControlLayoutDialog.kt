package jp.mozkey.fold6

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

internal class ControlLayoutDialog(private val activity: Activity, private val options: Options) {
    // Edits apply to the layout being looked at; the shared layout is an explicit, last choice.
    // Open on the layout the keyboard showed last, so changes land where the user expects them.
    private var scope: Panel? = options.lastPanel ?: options.startPanel
    private var editingPreset = false
    private val changes = mutableMapOf<Panel?, ControlLayout?>()
    private val common get() = changes[null] ?: options.controls
    private var draft: ControlLayout
        get() {
            val panel = scope ?: return common
            return if (changes.containsKey(panel)) changes[panel] ?: common else options.controlOverride(panel) ?: common
        }
        set(value) { changes[scope] = value }
    private val preview = ControlSwapPreview(activity, options) { updated ->
        draft = updated
        render()
    }
    private val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(activity.px(12), activity.px(8), activity.px(12), 0)
    }

    fun show() {
        preview.showPanel(scope)
        render()
        val dialog = AlertDialog.Builder(activity).setTitle("操作キーの配置と幅")
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton("キャンセル", null)
            .setNeutralButton("標準に戻す", null)
            .setPositiveButton("保存") { _, _ -> options.saveControls(changes) }.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            draft = ControlLayout()
            render()
        }
    }

    private fun choice(title: String, labels: List<String>, index: Int, update: (Int) -> Unit) {
        AlertDialog.Builder(activity).setTitle(title).setSingleChoiceItems(labels.toTypedArray(), index) { dlg, i ->
            update(i)
            dlg.dismiss()
        }.setNegativeButton("キャンセル", null).show()
    }

    private fun button(label: String, click: () -> Unit) = Button(activity).apply {
        text = label
        minimumWidth = 0
        minWidth = 0
        activity.outlinedButton(this)
        setOnClickListener { click() }
    }

    private fun widthButton(index: Int): Button {
        val slot = draft.slots[index]
        return button("${slot.key.label}の幅　${slot.width}%") {
            choice(slot.key.label + "の幅", ControlLayout.widths.map { "$it%" },
                ControlLayout.widths.indexOf(slot.width)) { selected ->
                val slots = draft.slots.toMutableList()
                slots[index] = slot.copy(width = ControlLayout.widths[selected])
                draft = draft.copy(slots = slots)
                render()
            }
        }.apply { contentDescription = slot.key.label + "の幅 ${slot.width}%" }
    }

    private fun changePosition(position: ControlPosition) {
        editingPreset = false
        draft = if (position == ControlPosition.INDIVIDUAL) draft.toIndividual() else draft.copy(position = position)
        render()
    }

    private fun scopeLabel(panel: Panel?) = panel?.label ?: SHARED_LABEL

    private fun sideLabel(side: Int) = if (side == 0) "左面" else "右面"

    private fun anchorLabel(index: Int) = when (index) {
        0 -> "行頭"
        ControlLayout.ROW_END -> "行末"
        else -> "${index}個目の文字キーの後"
    }

    private fun editKey(original: PlacedKey) {
        val keys = draft.displayedKeys()
        var placed = original
        fun peers() = keys.filter { it.key != placed.key && it.samePlace(placed) }
        var rank = keys.filter { it.samePlace(original) }.indexOf(original)
        val fields = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        fun refresh() {
            fields.removeAllViews()
            fun field(label: String, choices: List<String>, selected: Int, update: (Int) -> Unit) {
                fields.addView(button(label + "　" + choices[selected]) {
                    choice(label, choices, selected) { update(it); refresh() }
                })
            }
            if (placed.zone != KeyZone.TOOLBAR) field("分割時のパネル", listOf("左面", "右面"), placed.side) {
                if (placed.side != it) { placed = placed.copy(side = it); rank = peers().size }
            }
            field("置き場所", KeyZone.entries.map { it.label }, placed.zone.ordinal) {
                val zone = KeyZone.entries[it]
                if (placed.zone != zone) { placed = placed.copy(zone = zone, afterLetters = 0); rank = peers().size }
            }
            if (placed.zone.row >= 0) {
                field("文字の間の位置", (0..ControlLayout.ROW_END).map(::anchorLabel), placed.afterLetters) {
                    if (placed.afterLetters != it) { placed = placed.copy(afterLetters = it); rank = peers().size }
                }
            }
            val group = peers()
            if (group.isNotEmpty()) {
                field("同じ場所での順番", listOf("先頭") + group.map { draft.label(it.key) + "の後" }, rank) { rank = it }
            }
            val sizeLabel = if (placed.vertical) "列の中での高さ（100%＝1マス）" else "キーの幅（100%＝1マス）"
            field(sizeLabel, ControlLayout.widths.map { "$it%" }, ControlLayout.widths.indexOf(placed.size)) {
                placed = placed.copy(size = ControlLayout.widths[it])
            }
        }
        refresh()
        val dialog = AlertDialog.Builder(activity).setTitle(draft.label(original.key) + "の配置")
            .setView(ScrollView(activity).apply { addView(fields) })
            .setNegativeButton("キャンセル", null)
            .setNeutralButton("場所を交換", null)
            .setPositiveButton("この位置に置く") { _, _ -> draft = draft.move(placed, rank); render() }.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val others = keys.filter { it.key != original.key }
            AlertDialog.Builder(activity).setTitle(draft.label(original.key) + "と交換するキー")
                .setItems(others.map { draft.label(it.key) }.toTypedArray()) { _, index ->
                    draft = draft.swap(original.key, others[index].key)
                    dialog.dismiss()
                    render()
                }.setNegativeButton("キャンセル", null).show()
        }
    }

    private fun render() {
        content.removeAllViews()
        content.addView(TextView(activity).apply { text = "編集する配列"; textSize = 13f })
        content.addView(activity.choiceRow(scopes, scope, options.palette(), ::scopeLabel,
            { scopeLabel(it) + "の操作キーを編集" }) {
            scope = it
            preview.showPanel(scope)
            render()
        })
        val panel = scope
        content.addView(TextView(activity).apply {
            text = if (panel == null) "個別に配置を作っていない配列すべてに使われます。"
            else "ここでの変更は「${panel.label}」だけに使われます。ほかの配列には影響しません。"
            textSize = 13f
            setPadding(0, activity.px(6), 0, activity.px(4))
        })
        if (panel != null) {
            val override = if (changes.containsKey(panel)) changes[panel] else options.controlOverride(panel)
            content.addView(button("「${SHARED_LABEL}」と同じ配置に戻す") { changes[panel] = null; render() }.apply {
                isEnabled = override != null
            })
        }
        content.addView(button("操作キーの位置　" + draft.position.label) {
            choice("操作キーの位置", ControlPosition.entries.map { it.label }, draft.position.ordinal) {
                changePosition(ControlPosition.entries[it])
            }
        })
        content.addView(button("左右に4段ずつ配置") {
            draft = ControlLayout.fourRowSides()
            render()
        })
        if (draft.position == ControlPosition.INDIVIDUAL) {
            fun pairToggle(label: String, value: Boolean, update: (Boolean) -> Unit) {
                content.addView(Switch(activity).apply {
                    text = label
                    isChecked = value
                    minimumHeight = activity.px(44)
                    setOnCheckedChangeListener { _, checked -> update(checked); render() }
                })
            }
            pairToggle("「左」「右」を1キー分にまとめる", draft.partner(ControlKey.PANE_LEFT) == ControlKey.PANE_RIGHT) {
                draft = draft.configureCell(ControlCell(ControlKey.PANE_LEFT, if (it) ControlKey.PANE_RIGHT else null))
            }
            pairToggle("「←」「→」を1キー分にまとめる", draft.partner(ControlKey.LEFT) == ControlKey.RIGHT) {
                draft = draft.configureCell(ControlCell(ControlKey.LEFT, if (it) ControlKey.RIGHT else null))
            }
            content.addView(preview)
            preview.show(draft)
            content.addView(TextView(activity).apply { text = "キーごとの位置と大きさ" })
            val placements = draft.displayedKeys()
            for (placed in placements) {
                val key = placed.key
                val peers = placements.filter { it.samePlace(placed) }
                val order = if (peers.size > 1) "・${peers.indexOf(placed) + 1}番目" else ""
                val anchor = if (placed.zone.row >= 0) "・" + anchorLabel(placed.afterLetters) else ""
                val location = if (placed.zone == KeyZone.TOOLBAR) placed.zone.label else sideLabel(placed.side) + "・" + placed.zone.label
                val size = placed.cells?.let { "・${it}マス" } ?: "・${placed.size}%"
                content.addView(button("${draft.label(key)}　$location$anchor$order$size") {
                    editKey(placed)
                }.apply { contentDescription = draft.label(key) + "の配置を編集" })
            }
            return
        }
        if (editingPreset) {
            content.addView(preview)
            preview.show(draft)
            content.addView(button("位置・幅を個別に編集") { changePosition(ControlPosition.INDIVIDUAL) })
        } else {
            content.addView(button("キーボードをタップして入れ替え") { editingPreset = true; render() })
        }
        if (draft.position == ControlPosition.STANDARD) {
            content.addView(widthButton(draft.slots.indexOfFirst { it.key == ControlKey.ENTER }))
            content.addView(TextView(activity).apply {
                text = "縦に並ぶ配列では、Enter・削除・空白の列幅が一緒に変わります。"
            })
            return
        }
        content.addView(button("分割時に左に置くキー　${draft.leftCount}個") {
            choice("分割時に左に置くキー", (1..3).map { "左 ${it}個　右 ${4 - it}個" }, draft.leftCount - 1) {
                draft = draft.copy(leftCount = it + 1)
                render()
            }
        })
        content.addView(TextView(activity).apply {
            text = "上から順に左から並びます。幅は同じ側に並ぶキー同士の比率です。"
        })
        for ((index, slot) in draft.slots.withIndex()) {
            val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
            content.addView(row)
            row.addView(TextView(activity).apply {
                text = slot.key.label
                textSize = 18f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, -2, 1f))
            for (step in listOf(-1, 1)) {
                val to = index + step
                row.addView(button(if (step < 0) "↑" else "↓") {
                    val order = draft.slots.toMutableList()
                    order.add(to, order.removeAt(index))
                    draft = draft.copy(slots = order)
                    render()
                }.apply {
                    isEnabled = to in draft.slots.indices
                    contentDescription = slot.key.label + if (step < 0) "を前へ" else "を後ろへ"
                }, LinearLayout.LayoutParams(activity.px(48), -2))
            }
            row.addView(widthButton(index).apply { text = "${slot.width}%" })
        }
    }

    companion object {
        private const val SHARED_LABEL = "すべての配列（共通）"

        /** Japanese layouts first (they are edited most), then English, the rest, and the shared layout last. */
        private val scopes: List<Panel?> = (Options.japanesePanels + Options.englishPanels).let { first ->
            first + Panel.entries.filter { it !in first }
        } + listOf(null)
    }
}
