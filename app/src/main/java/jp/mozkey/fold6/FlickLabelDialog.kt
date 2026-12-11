package jp.mozkey.fold6

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Settings dialog that shows, per layout, how each flick label style looks on a real key. */
internal class FlickLabelDialog(private val context: Context, private val options: Options) {
    // The kana layout is what most people want to change, so it leads the tabs.
    private val panels = Panel.entries.sortedBy { it != Panel.KANA_FLICK }.filter { sampleKey(it) != null }
    private var panel = if (Panel.KANA_FLICK in panels) Panel.KANA_FLICK else panels.first()
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.px(PADDING), context.px(4), context.px(PADDING), context.px(8))
    }

    fun show() {
        AlertDialog.Builder(context).setTitle(TITLE)
            .setView(ScrollView(context).apply { addView(build()) })
            .setPositiveButton("閉じる", null).show()
    }

    /** The dialog body. Separate from [show] so device checks can inspect it without a window. */
    fun build(): View {
        render()
        return content
    }

    private fun sampleKey(panel: Panel): Key? = KeyboardLayout.characters(panel, false, options::assignedKey).flatten()
        .firstOrNull { it.command == Command.LETTER && it.outputs.drop(1).any(String::isNotEmpty) }

    private fun render() {
        content.removeAllViews()
        val colors = options.palette()
        content.addView(context.choiceRow(panels, panel, colors, Panel::label, { it.label + "の表示を設定" }) {
            panel = it
            render()
        })
        content.addView(TextView(context).apply {
            text = "キーボードを開いたまま変えるときは、歯車 →「入力・操作」からも選べます。"
            textSize = 13f
            setPadding(0, context.px(8), 0, context.px(4))
        })
        val spec = sampleKey(panel) ?: return
        for (style in FlickLabels.entries) content.addView(card(spec, style, colors),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.px(8) })
    }

    private fun card(spec: Key, style: FlickLabels, colors: KeyColors): View {
        val selected = options.flickLabels(panel) == style
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.px(12), context.px(10), context.px(12), context.px(10))
            background = context.outlined(Color.TRANSPARENT, if (selected) colors.accent else ChipMetrics.OUTLINE, CARD_CORNER,
                if (selected) SELECTED_STROKE else 1)
            isSelected = selected
            isFocusable = true
            contentDescription = (if (selected) "選択中、" else "") + style.label + "、" + style.description
            setOnClickListener { options.setFlickLabels(panel, style); render() }
            addView(preview(spec, style, colors), LinearLayout.LayoutParams(context.px(PREVIEW_WIDTH), context.px(PREVIEW_HEIGHT)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = if (selected) style.label + "（選択中）" else style.label
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                })
                addView(TextView(context).apply { text = style.description; textSize = 13f })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = context.px(12) })
        }
    }

    /** A real key view on a keyboard-coloured backdrop, so the preview matches the IME exactly. */
    private fun preview(spec: Key, style: FlickLabels, colors: KeyColors): View {
        val inline = inlineFlicks(panel, spec, style)
        val key = FlickKeyView(context, spec.outputs, style, null, inline).apply {
            text = if (inline) spec.outputs.joinToString("") else spec.label
            textSize = KEY_TEXT_SP
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(colors.foreground(colors.key))
            background = context.outlined(colors.key, colors.key, KEY_CORNER)
        }
        return FrameLayout(context).apply {
            background = context.outlined(colors.background, colors.background, KEY_CORNER + 2)
            val inset = context.px(4)
            setPadding(inset, inset, inset, inset)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(key, FrameLayout.LayoutParams(-1, -1))
        }
    }

    companion object {
        const val TITLE = "フリック文字（いうえお など）の表示"
        private const val PADDING = 20
        private const val CARD_CORNER = 12
        private const val SELECTED_STROKE = 2
        private const val PREVIEW_WIDTH = 76
        private const val PREVIEW_HEIGHT = 64
        private const val KEY_CORNER = 7
        private const val KEY_TEXT_SP = 22f

        /** One-line state for the settings row: only layouts that differ from the default are listed. */
        fun summary(options: Options): String {
            val changed = Panel.entries.filter { options.flickLabels(it) != FlickLabels.DIRECTIONS }
            if (changed.isEmpty()) return "すべての配列で四方向（標準）"
            return changed.joinToString("、") { it.label + "：" + options.flickLabels(it).label }
        }
    }
}
