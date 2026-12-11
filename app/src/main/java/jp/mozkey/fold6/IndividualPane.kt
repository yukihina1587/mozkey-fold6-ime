package jp.mozkey.fold6

import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams

internal fun View.weightedParams(weight: Float, horizontal: Boolean = false, dense: Boolean = false) =
    (if (horizontal) LayoutParams(0, -1, weight) else LayoutParams(-1, 0, weight)).apply {
        val x = context.px(if (dense) 1 else 2)
        setMargins(x, context.px(2), x, context.px(2))
    }

/** Shared geometry keeps the two-tap editor and the actual input keys in the same order. */
internal fun LinearLayout.fillIndividualPane(placements: List<PlacedKey>, rows: List<List<Key>>, railWidth: Int,
                                            paired: (ControlKey) -> Boolean, control: (ControlKey) -> View, character: (Key, Boolean) -> View) {
    val pane = this
    fun addControl(line: LinearLayout, placed: PlacedKey, horizontal: Boolean) {
        line.addView(control(placed.key), weightedParams(placed.size / 100f, horizontal))
    }
    fun band(host: LinearLayout, zone: KeyZone, horizontal: Boolean) {
        val keys = placements.filter { it.zone == zone }
        if (keys.isEmpty()) return
        val allPaired = keys.all { paired(it.key) }
        val weight = keys.sumOf { it.size } / 100f
        // A lone pair should occupy one normal key even when nothing else shares its band.
        val line = if (horizontal && allPaired) object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                weightSum = maxOf(weight, View.MeasureSpec.getSize(widthMeasureSpec).toFloat() / railWidth.coerceAtLeast(1))
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        } else LinearLayout(context).apply {
            if (!horizontal) {
                orientation = LinearLayout.VERTICAL
                // One block is one character row, so a two-block key lines up with the letters beside it.
                weightSum = maxOf(weight, rows.size.toFloat())
            }
        }
        host.addView(line, if (horizontal) LayoutParams(-1, 0, 1f) else LayoutParams(railWidth, -1))
        for (key in keys) addControl(line, key, horizontal)
    }

    band(pane, KeyZone.TOP, true)
    val body = LinearLayout(context)
    pane.addView(body, LayoutParams(-1, 0, rows.size.toFloat()))
    band(body, KeyZone.LEFT, false)
    val characters = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    body.addView(characters, LayoutParams(0, -1, 1f))
    for ((rowIndex, row) in rows.withIndex()) {
        val line = LinearLayout(context)
        characters.addView(line, LayoutParams(-1, 0, 1f))
        val inserted = placements.filter { it.zone.row == rowIndex }.groupBy { it.afterLetters.coerceAtMost(row.size) }
        val dense = row.size + inserted.values.sumOf { it.size } > 6
        for (index in 0..row.size) {
            for (placed in inserted[index].orEmpty()) addControl(line, placed, true)
            val key = row.getOrNull(index) ?: continue
            line.addView(character(key, dense), weightedParams(key.weight, horizontal = true, dense = dense))
        }
    }
    band(body, KeyZone.RIGHT, false)
    band(pane, KeyZone.BOTTOM, true)
}
