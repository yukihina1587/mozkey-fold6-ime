package jp.mozkey.fold6

internal class EditorComposition {
    var active = false
        set(value) {
            field = value
            if (!value) reportedBounds = false
        }
    private var reportedBounds = false

    fun endedByEditor(oldEnd: Int, start: Int, end: Int, composingStart: Int, composingEnd: Int): Boolean {
        if (!active) return false
        if (composingStart >= 0 && composingEnd >= composingStart) {
            reportedBounds = true
            return start !in composingStart..composingEnd || end !in composingStart..composingEnd
        }
        // Editors that never report composing spans still advance the cursor on every keystroke.
        return reportedBounds || (start == 0 && end == 0 && oldEnd > 0)
    }
}
