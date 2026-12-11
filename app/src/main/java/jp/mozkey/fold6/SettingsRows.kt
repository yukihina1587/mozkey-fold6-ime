package jp.mozkey.fold6

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.math.BigDecimal

/** A setting that only has an effect while [met] holds; [hint] tells the user how to turn it on. */
internal class Requirement(val met: () -> Boolean, val hint: String)

/**
 * Builds the rows of the settings page. Every row that opens something ends in a chevron, every row
 * can carry a one-line explanation, and rows whose [Requirement] is unmet are dimmed with the reason.
 */
internal class SettingsRows(private val context: Context, private val page: LinearLayout) {
    private val bindings = mutableListOf<() -> Unit>()
    private val primary = context.themeColor(android.R.attr.textColorPrimary)
    private val secondary = context.themeColor(android.R.attr.textColorSecondary)

    fun refresh() = bindings.forEach { it() }

    fun section(title: String) {
        page.addView(TextView(context).apply {
            text = title
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, context.px(24), 0, context.px(6))
            isAccessibilityHeading = true
        })
    }

    fun note(body: String) {
        page.addView(TextView(context).apply {
            text = body
            setTextColor(secondary)
            setPadding(context.px(PADDING), 0, context.px(PADDING), context.px(6))
        })
    }

    fun action(title: String, value: (() -> String)? = null, description: String? = null,
               requires: Requirement? = null, clicked: () -> Unit) {
        val trailing = TextView(context).apply {
            text = CHEVRON
            textSize = 24f
            setTextColor(secondary)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row(title, value, description, requires, trailing) { clicked() }
    }

    fun toggle(title: String, read: () -> Boolean, description: String? = null,
               requires: Requirement? = null, write: (Boolean) -> Unit) {
        val switch = Switch(context).apply {
            // The row carries the label; the switch only mirrors and changes the value.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnCheckedChangeListener { _, checked -> if (read() != checked) write(checked) }
        }
        val row = row(title, null, description, requires, switch) { switch.toggle() }
        bindings += {
            switch.isChecked = read()
            row.stateDescription = if (read()) "オン" else "オフ"
        }
    }

    fun <T> choose(title: String, values: List<T>, read: () -> T, label: (T) -> String,
                   description: String? = null, requires: Requirement? = null,
                   summary: (T) -> String = label, write: (T) -> Unit) {
        action(title, { summary(read()) }, description, requires) {
            val labels = values.map(label).toTypedArray()
            AlertDialog.Builder(context).setTitle(title).setSingleChoiceItems(labels, values.indexOf(read())) { dialog, i ->
                write(values[i])
                dialog.dismiss()
            }.setNegativeButton("閉じる", null).show()
        }
    }

    private fun row(title: String, value: (() -> String)?, description: String?, requires: Requirement?,
                    trailing: View, clicked: () -> Unit): LinearLayout {
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply { text = title; textSize = 17f; setTextColor(primary) })
        val detail = value?.let { TextView(context).apply { textSize = 14f; setTextColor(secondary) } }
        detail?.let(texts::addView)
        description?.let { texts.addView(smallText(it)) }
        val blocked = requires?.let { smallText(it.hint).apply { setTypeface(typeface, Typeface.ITALIC) } }
        blocked?.let(texts::addView)
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.px(MIN_HEIGHT)
            setPadding(context.px(PADDING), context.px(8), context.px(PADDING), context.px(8))
            isFocusable = true
            val typed = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, typed, true)
            setBackgroundResource(typed.resourceId)
            setOnClickListener { clicked() }
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            addView(trailing, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = context.px(12) })
        }
        page.addView(row)
        bindings += {
            detail?.text = value?.invoke()
            val usable = requires?.met?.invoke() ?: true
            row.isEnabled = usable
            trailing.isEnabled = usable
            texts.alpha = if (usable) 1f else DISABLED_ALPHA
            trailing.alpha = texts.alpha
            blocked?.visibility = if (usable) View.GONE else View.VISIBLE
        }
        return row
    }

    private fun smallText(body: String) = TextView(context).apply {
        text = body
        textSize = 13f
        setTextColor(secondary)
        setPadding(0, context.px(2), 0, 0)
    }

    companion object {
        private const val CHEVRON = "›"
        private const val PADDING = 10
        private const val MIN_HEIGHT = 52
        private const val DISABLED_ALPHA = .4f

        /** "標準（18 dp）", "短め（300 ms）": the word tells how it compares to the default. */
        fun level(value: Int, standard: Int, shown: String, lower: String, higher: String) =
            (if (value < standard) lower else if (value > standard) higher else "標準") + "（$shown）"

        /** Marks the default entry of a value list. */
        fun marked(value: Int, standard: Int, shown: String) = if (value == standard) "$shown（標準）" else shown

        /** 1500 → "1.5 秒". */
        fun seconds(milliseconds: Int) = BigDecimal(milliseconds).movePointLeft(3).stripTrailingZeros().toPlainString() + " 秒"
    }
}

/** Resolves a theme colour attribute such as textColorPrimary. */
internal fun Context.themeColor(attribute: Int): Int {
    val typed = TypedValue()
    theme.resolveAttribute(attribute, typed, true)
    return if (typed.resourceId != 0) getColor(typed.resourceId) else typed.data
}
