package jp.mozkey.fold6

import android.content.Context
import android.graphics.Paint
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout

/** Sizes for the candidate bar, in dp unless noted. */
internal object CandidateMetrics {
    const val MIN_ROWS = 1
    const val MAX_ROWS = 3
    const val DEFAULT_ROWS = 2
    private const val SINGLE_HEIGHT = 44
    private const val ROW_HEIGHT = 28
    private const val ROWS_PADDING = 4
    /** Text may fill at most this share of a row's height. */
    private const val TEXT_SHARE = .55f
    const val SINGLE_PADDING = 14
    const val ROWS_CHIP_PADDING = 9
    const val MIN_CHIP = 36

    /** Header height: one row keeps the original 44 dp, more rows stack 28 dp rows. */
    fun headerHeight(rows: Int) = if (rows <= MIN_ROWS) SINGLE_HEIGHT else rows * ROW_HEIGHT + ROWS_PADDING

    /** Candidate text size in sp: the user's size, shrunk only as much as the row height needs. */
    fun textSp(rows: Int, preferred: Int) =
        if (rows <= MIN_ROWS) preferred.toFloat() else minOf(preferred.toFloat(), ROW_HEIGHT * TEXT_SHARE)
}

/**
 * Splits candidates into [rows] lines that each fit [visible] pixels, reading row by row.
 * Once every row is full the next "page" starts to the right, so scrolling reveals more in the same order.
 * Returns, per row, the candidates with the gap to leave before each one (non-zero only at a page start).
 */
internal fun <T> arrangeRows(items: List<T>, widthOf: (T) -> Int, rows: Int, visible: Int): List<List<Pair<T, Int>>> {
    val lines = List(rows) { mutableListOf<Pair<T, Int>>() }
    val used = IntArray(rows)
    var page = 1
    var row = 0
    for (item in items) {
        val width = widthOf(item)
        val limit = page * visible
        if (used[row] + width > limit && lines[row].any()) {
            row += 1
            if (row == rows) { row = 0; page += 1 }
        }
        val pageStart = (page - 1) * visible
        val gap = (pageStart - used[row]).coerceAtLeast(0)
        lines[row] += item to gap
        used[row] += gap + width
    }
    return lines
}

/** Width a candidate chip will take, measured before it is laid out. */
internal fun Context.chipWidth(text: String, textSp: Float, paddingDp: Int): Int {
    val paint = Paint().apply { textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp, resources.displayMetrics) }
    return maxOf(px(CandidateMetrics.MIN_CHIP), paint.measureText(text).toInt() + 2 * px(paddingDp))
}

/** A fixed-width blank used to start a new page of candidates. */
internal fun Context.candidateGap(width: Int) = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(width, 1)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}
