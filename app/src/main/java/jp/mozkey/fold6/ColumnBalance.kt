package jp.mozkey.fold6

/** Keeps a side column exactly as tall as the character rows beside it after one key is resized. */
internal object ColumnBalance {
    /** Every character panel has four rows. */
    const val ROWS = 4

    /**
     * Grow or shrink the block-sized neighbours of [changed], nearest first (below, then above),
     * so the column fills its rows without a gap. Keys sized as free percentages are left alone.
     */
    fun balance(keys: List<PlacedKey>, changed: ControlKey, follows: (ControlKey) -> Boolean): List<PlacedKey> {
        val target = keys.find { it.key == changed } ?: return keys
        if (!target.vertical) return keys
        val column = keys.filter { it.zone == target.zone && it.side == target.side && !follows(it.key) }
        val start = column.indexOfFirst { it.key == changed }
        val nearest = column.drop(start + 1) + column.take(start).reversed()
        val smallest = ControlLayout.blockSizes.first()
        val largest = ControlLayout.blockSizes.last()
        var excess = column.sumOf { it.size } - ROWS * ControlLayout.CELL
        val resized = buildMap {
            for (neighbour in nearest) {
                if (excess == 0) break
                if (neighbour.size !in ControlLayout.blockSizes) continue
                val next = (neighbour.size - excess).coerceIn(smallest, largest)
                excess -= neighbour.size - next
                put(neighbour.key, next)
            }
        }
        return keys.map { placed -> resized[placed.key]?.let { placed.copy(size = it) } ?: placed }
    }
}
