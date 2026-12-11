package jp.mozkey.fold6

import android.graphics.RectF
import android.os.Build
import android.view.inputmethod.CursorAnchorInfo

/** Only a known clear cursor can opt an editor out of the normal IME resize. */
internal class EditorVisibility {
    private var cursorBottom: Float? = null
    private var reserveUntilNextField = false

    fun update(info: CursorAnchorInfo?): Boolean {
        if (reserveUntilNextField) return false
        val bottom = info?.let(::screenBottom)
        if (cursorBottom == bottom) return false
        cursorBottom = bottom
        return true
    }

    fun canOverlay(keyboardTop: Int, clearance: Int): Boolean {
        val bottom = cursorBottom ?: return false
        // Resizing moves a bottom-aligned field above the keyboard. Don't switch back and oscillate.
        if (bottom >= keyboardTop - clearance) reserveUntilNextField = true
        return !reserveUntilNextField
    }

    fun reset() {
        cursorBottom = null
        reserveUntilNextField = false
    }

    private fun screenBottom(info: CursorAnchorInfo): Float? {
        if (info.insertionMarkerFlags and CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION != 0) return null
        val x = info.insertionMarkerHorizontal
        val top = info.insertionMarkerTop
        val bottom = info.insertionMarkerBottom
        val rect = if (x.isFinite() && top.isFinite() && bottom.isFinite()) RectF(x, top, x, bottom)
            else if (Build.VERSION.SDK_INT >= 33) info.editorBoundsInfo?.editorBounds?.let(::RectF) else null
        if (rect == null) return null
        info.matrix.mapRect(rect)
        return rect.bottom.takeIf { it.isFinite() }
    }
}
