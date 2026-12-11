package jp.mozkey.fold6

import kotlin.math.roundToInt

internal enum class Dock(val label: String) {
    LEFT("左寄せ"), SPLIT("分割"), RIGHT("右寄せ");
    fun labelFor(canSplit: Boolean) = if (this == SPLIT && !canSplit) "全幅" else label
}
internal data class PanePlacement(val width: Int = 100, val inset: Int = 0, val lift: Int = 0)
internal data class PaneBounds(val x: Int, val y: Int, val width: Int, val height: Int)
internal data class PositionedPanes(val height: Int, val left: PaneBounds, val right: PaneBounds)
/**
 * Narrow the one-hand pane on [dock]'s side so at least [gutter] dp stay free beside it for the hand buttons,
 * without making the pane narrower than [minimum].
 */
internal fun PositionedPanes.keepGutter(width: Int, dock: Dock, gutter: Int, minimum: Int = 180): PositionedPanes =
    when (dock) {
        Dock.LEFT -> {
            val limit = (width - gutter - left.x).coerceAtLeast(minOf(left.width, minimum))
            copy(left = left.copy(width = minOf(left.width, limit)))
        }
        Dock.RIGHT -> {
            val end = right.x + right.width
            val size = minOf(right.width, (end - gutter).coerceAtLeast(minOf(right.width, minimum)))
            copy(right = right.copy(x = end - size, width = size))
        }
        Dock.SPLIT -> this
    }

internal fun compactPanes(width: Int, height: Int, percent: Int): PositionedPanes {
    val paneWidth = (width * percent / 100f).roundToInt().coerceIn(minOf(width, 180), width)
    return PositionedPanes(height, PaneBounds(0, 0, paneWidth, height),
        PaneBounds(width - paneWidth, 0, paneWidth, height))
}

internal data class SplitPlacement(val gap: Int = 48, val share: Int = 50,
    val left: PanePlacement = PanePlacement(), val right: PanePlacement = PanePlacement()) {

    /** Work in dp so the settings preview and keyboard use exactly the same placement rules. */
    fun position(width: Int, keyHeight: Int, maxHeight: Int, dock: Dock): PositionedPanes {
        val minimum = minOf(160, width / 2)
        val usable = width - gap.coerceIn(0, (width - 2 * minimum).coerceAtLeast(0))
        val leftZone = (usable * share / 100f).roundToInt().coerceIn(minimum, usable - minimum)
        val lift = when (dock) {
            Dock.LEFT -> left.lift
            Dock.RIGHT -> right.lift
            Dock.SPLIT -> maxOf(left.lift, right.lift)
        }.coerceIn(0, (maxHeight - 110).coerceAtLeast(0))
        val height = minOf(keyHeight + lift, maxHeight)
        fun place(zone: Int, spec: PanePlacement, rightSide: Boolean): PaneBounds {
            val inset = spec.inset.coerceIn(0, zone - minimum)
            val size = ((zone - inset) * spec.width / 100f).roundToInt().coerceIn(minimum, zone - inset)
            return PaneBounds(if (rightSide) width - inset - size else inset,
                lift - spec.lift.coerceIn(0, lift), size, height - lift)
        }
        return PositionedPanes(height, place(leftZone, left, false), place(usable - leftZone, right, true))
    }
}

internal enum class CoverMode(val label: String) { JAPANESE("日本語"), ENGLISH("英字"), NUMBER("数字"), SYMBOL("記号") }
