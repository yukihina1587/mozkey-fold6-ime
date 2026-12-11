package jp.mozkey.fold6

internal enum class ControlPosition(val label: String) {
    STANDARD("標準の位置"), INDIVIDUAL("キーごとに自由配置"), TOP("文字キーの上"), BOTTOM("文字キーの下")
}

internal enum class ControlKey(val label: String) {
    LEFT("←"), RIGHT("→"), LANGUAGE("あA"), ENTER("Enter"), SYMBOLS("記号"), NUMBER("123"), BACK("削除"), SPACE("空白"),
    PANE_LEFT("左"), PANE_RIGHT("右"),
    // Appended last: saved preset orders index this enum by ordinal.
    EMOJI("絵文字");

    fun key(panel: Panel, enterLabel: String, space: Key = KeyboardLayout.space) = when (this) {
        LEFT -> KeyboardLayout.cursorLeft
        RIGHT -> KeyboardLayout.cursorRight
        LANGUAGE -> KeyboardLayout.language(panel)
        ENTER -> KeyboardLayout.enter(enterLabel)
        SYMBOLS -> KeyboardLayout.symbols
        NUMBER -> KeyboardLayout.number
        BACK -> KeyboardLayout.back
        SPACE -> space
        PANE_LEFT -> Key(label, Command.PANE_LEFT)
        PANE_RIGHT -> Key(label, Command.PANE_RIGHT)
        EMOJI -> KeyboardLayout.emoji
    }

    val selectsPane get() = this == PANE_LEFT || this == PANE_RIGHT

    companion object {
        fun from(command: Command): ControlKey? = when (command) {
            Command.CURSOR_LEFT -> LEFT
            Command.CURSOR_RIGHT -> RIGHT
            Command.JAPANESE, Command.ENGLISH -> LANGUAGE
            Command.ENTER -> ENTER
            Command.SYMBOLS -> SYMBOLS
            Command.NUMBER -> NUMBER
            Command.BACK -> BACK
            Command.SPACE -> SPACE
            Command.PANE_LEFT -> PANE_LEFT
            Command.PANE_RIGHT -> PANE_RIGHT
            Command.EMOJI -> EMOJI
            else -> null
        }

        val rowKeys = listOf(LEFT, RIGHT, LANGUAGE, ENTER)
    }
}

internal enum class KeyZone(val label: String, val row: Int = -1) {
    TOOLBAR("ツールバー"), LEFT("左列"), RIGHT("右列"), TOP("上段"), BOTTOM("下段"),
    ROW1("文字キーの1行目", 0), ROW2("文字キーの2行目", 1), ROW3("文字キーの3行目", 2), ROW4("文字キーの4行目", 3)
}

internal data class PlacedKey(val key: ControlKey, val side: Int, val zone: KeyZone,
                             val afterLetters: Int = 0, val size: Int = 100) {
    fun samePlace(other: PlacedKey) = zone == other.zone && (zone == KeyZone.TOOLBAR || side == other.side) && afterLetters == other.afterLetters

    /** Side columns grow downwards; every other place grows sideways. */
    val vertical get() = zone == KeyZone.LEFT || zone == KeyZone.RIGHT

    /** Whole cells for block sizes, null for a free percentage. */
    val cells get() = if (size % ControlLayout.CELL == 0) size / ControlLayout.CELL else null
}

internal data class ControlSlot(val key: ControlKey, val width: Int = 100)

internal data class ControlCell(val first: ControlKey, val second: ControlKey? = null, val leftPercent: Int = 50) {
    val label get() = if (second == null) first.label else first.label + " " + second.label
    fun contains(key: ControlKey) = first == key || second == key
    fun available(independent: Boolean) = independent || (!first.selectsPane && second?.selectsPane != true)

    companion object {
        fun validPairs(cells: List<ControlCell>): Boolean {
            val keys = cells.flatMap { listOf(it.first, it.second) }
            return cells.all { it.second != null && it.leftPercent in 10..90 } && keys.distinct().size == keys.size
        }

        fun decode(saved: String?): List<ControlCell> {
            if (saved.isNullOrEmpty()) return emptyList()
            val cells = saved.split(';').map { entry ->
                val fields = entry.split(',')
                if (fields.size != 3) return emptyList()
                val left = ControlKey.entries.find { it.name == fields[0] } ?: return emptyList()
                val right = ControlKey.entries.find { it.name == fields[1] } ?: return emptyList()
                ControlCell(left, right, fields[2].toIntOrNull() ?: return emptyList())
            }
            return cells.takeIf(::validPairs).orEmpty()
        }
    }
}

internal data class ControlLayout(
    val position: ControlPosition = ControlPosition.STANDARD,
    val slots: List<ControlSlot> = ControlKey.rowKeys.map { ControlSlot(it) },
    val leftCount: Int = 2,
    val individual: List<PlacedKey>? = null,
    val pairArrows: Boolean = false,
    val pairSelectors: Boolean = false,
    val presetOrder: List<ControlKey> = ControlKey.entries,
    val pairs: List<ControlCell> = emptyList(),
    val separatedRails: Set<ControlKey> = emptySet(),
) {
    val enterWidth get() = slots.first { it.key == ControlKey.ENTER }.width

    // The cover has no pane selectors. Skip their slots when following a saved exchange.
    fun actionAt(slot: ControlKey, independent: Boolean): ControlKey {
        var key = presetOrder[slot.ordinal]
        while (!independent && key.selectsPane && !slot.selectsPane) key = presetOrder[key.ordinal]
        return key
    }

    fun exchange(first: ControlKey, second: ControlKey): ControlLayout {
        if (position == ControlPosition.INDIVIDUAL) return swap(first, second)
        return copy(presetOrder = presetOrder.map { when (it) {
            first -> second
            second -> first
            else -> it
        } })
    }

    fun pane(twoPanes: Boolean, side: Int): List<ControlSlot> = when {
        !twoPanes -> slots
        side == 0 -> slots.take(leftCount)
        else -> slots.drop(leftCount)
    }

    fun placements(): List<PlacedKey> {
        individual?.let { return it }
        val mode = listOf(PlacedKey(ControlKey.SYMBOLS, 0, KeyZone.LEFT), PlacedKey(ControlKey.NUMBER, 0, KeyZone.LEFT))
        val edits = listOf(PlacedKey(ControlKey.BACK, 1, KeyZone.RIGHT), PlacedKey(ControlKey.SPACE, 1, KeyZone.RIGHT))
        if (position == ControlPosition.TOP || position == ControlPosition.BOTTOM) {
            val zone = if (position == ControlPosition.TOP) KeyZone.TOP else KeyZone.BOTTOM
            return selectors + mode + edits + slots.mapIndexed { i, key -> PlacedKey(key.key, if (i < leftCount) 0 else 1, zone, size = key.width) } + emoji
        }
        // The standard side column ends with the arrows, which share one block.
        return selectors + mode + PlacedKey(ControlKey.LANGUAGE, 0, KeyZone.LEFT) +
            PlacedKey(ControlKey.LEFT, 0, KeyZone.LEFT) + PlacedKey(ControlKey.RIGHT, 0, KeyZone.LEFT) + edits +
            PlacedKey(ControlKey.ENTER, 1, KeyZone.RIGHT, size = ENTER_CELLS * CELL) + emoji
    }

    /** Whether the emoji key sits in the toolbar, where the candidate bar draws it as ☺. */
    fun emojiInToolbar(independent: Boolean): Boolean =
        displayedKeys(independent).any { it.key == ControlKey.EMOJI && it.zone == KeyZone.TOOLBAR }

    // Betas 11–14 stored the two fixed combinations as flags for the free layout.
    val activePairs: List<ControlCell> = buildList {
        addAll(pairs)
        if (position == ControlPosition.INDIVIDUAL) {
            if (pairArrows && pairs.none { it.contains(ControlKey.LEFT) || it.contains(ControlKey.RIGHT) })
                add(ControlCell(ControlKey.LEFT, ControlKey.RIGHT))
            if (pairSelectors && pairs.none { it.contains(ControlKey.PANE_LEFT) || it.contains(ControlKey.PANE_RIGHT) })
                add(ControlCell(ControlKey.PANE_LEFT, ControlKey.PANE_RIGHT))
        }
    }

    fun configureCell(cell: ControlCell, rail: ControlKey? = null): ControlLayout {
        require(cell.second != cell.first && cell.leftPercent in 10..90)
        val others = activePairs.filterNot { pair -> pair.contains(cell.first) || (cell.second != null && pair.contains(cell.second)) }
        // After editing a built-in split cell, only an explicitly assigned pair may share it.
        val nextRails = separatedRails.toMutableSet()
        if (rail != null) nextRails += rail
        if (position != ControlPosition.INDIVIDUAL && cell.second != null) {
            if (cell.available(false) && (cell.contains(actionAt(ControlKey.LEFT, false)) ||
                    cell.contains(actionAt(ControlKey.RIGHT, false)))) nextRails += ControlKey.LEFT
            if (cell.contains(actionAt(ControlKey.PANE_LEFT, true)) ||
                cell.contains(actionAt(ControlKey.PANE_RIGHT, true))) nextRails += ControlKey.PANE_LEFT
        }
        return copy(pairArrows = false, pairSelectors = false, separatedRails = nextRails,
            pairs = if (cell.second == null) others else others + cell)
    }

    fun exchangeCells(a: ControlCell, b: ControlCell, members: Boolean): ControlLayout {
        // Presets have no slot for the emoji key, so moving it switches to the free layout first.
        val movesEmoji = a.contains(ControlKey.EMOJI) || b.contains(ControlKey.EMOJI)
        if (movesEmoji && position != ControlPosition.INDIVIDUAL) return toIndividual().exchangeCells(a, b, members)
        fun rename(key: ControlKey) = when (key) { a.first -> b.first; b.first -> a.first; else -> key }
        var layout = this
        if (!members) {
            for (cell in listOf(a, b)) {
                if (cell.second == null || cell in activePairs) continue
                layout = layout.configureCell(cell)
            }
        }
        // Exchange the contents of physical slots while retaining their dimensions.
        val exchanged = if (position == ControlPosition.INDIVIDUAL)
            layout.copy(individual = placements().map { it.copy(key = rename(it.key)) })
        else layout.exchange(a.first, b.first)
        if (!members) return exchanged
        return exchanged.copy(pairArrows = false, pairSelectors = false, pairs = activePairs.map {
            ControlCell(rename(it.first), it.second?.let(::rename), it.leftPercent)
        })
    }

    fun cell(key: ControlKey, independent: Boolean): ControlCell? {
        if (!independent && key.selectsPane) return null
        val pair = activePairs.firstOrNull { it.available(independent) && it.contains(key) } ?: return ControlCell(key)
        return pair.takeIf { it.first == key }
    }

    fun partner(key: ControlKey) = activePairs.find { it.first == key }?.second
    fun label(key: ControlKey) = activePairs.find { it.first == key }?.label ?: key.label
    fun followsPair(key: ControlKey) = activePairs.any { it.second == key }

    fun displayedKeys(independent: Boolean = true) = placements().filter { cell(it.key, independent) != null }

    /** The free layout that looks like this one, following exchanged preset slots and the shared arrow block. */
    fun toIndividual(): ControlLayout {
        if (individual != null) return copy(position = ControlPosition.INDIVIDUAL)
        val free = copy(position = ControlPosition.INDIVIDUAL,
            individual = placements().map { it.copy(key = actionAt(it.key, true)) })
        val left = actionAt(ControlKey.LEFT, true)
        val right = actionAt(ControlKey.RIGHT, true)
        val shared = position == ControlPosition.STANDARD && ControlKey.LEFT !in separatedRails &&
            activePairs.none { it.contains(left) || it.contains(right) }
        return if (shared) free.configureCell(ControlCell(left, right)) else free
    }

    fun resolvedPlacements(): List<PlacedKey> = requireNotNull(toIndividual().individual)

    fun placementOf(key: ControlKey): PlacedKey? = resolvedPlacements().find { it.key == key }

    /** Resize one key, switching to the free layout so the rest keeps its current place. */
    fun withSize(key: ControlKey, size: Int): ControlLayout {
        require(size in widths)
        val free = toIndividual()
        val resized = free.resolvedPlacements().map { if (it.key == key) it.copy(size = size) else it }
        return free.copy(individual = ColumnBalance.balance(resized, key, free::followsPair))
    }

    fun move(placed: PlacedKey, index: Int): ControlLayout {
        val others = placements().filter { it.key != placed.key }.toMutableList()
        val peers = others.withIndex().filter { !followsPair(it.value.key) && it.value.samePlace(placed) }
        val at = peers.getOrNull(index)?.index ?: peers.lastOrNull()?.index?.plus(1) ?: others.size
        others.add(at, placed)
        return copy(position = ControlPosition.INDIVIDUAL, individual = others)
    }

    fun swap(first: ControlKey, second: ControlKey): ControlLayout {
        val keys = placements()
        val a = keys.first { it.key == first }
        val b = keys.first { it.key == second }
        val swapSlots = partner(first) != null || partner(second) != null
        return copy(position = ControlPosition.INDIVIDUAL, individual = keys.map {
            when (it.key) {
                first -> it.copy(key = second, size = if (swapSlots) it.size else b.size)
                second -> it.copy(key = first, size = if (swapSlots) it.size else a.size)
                else -> it
            }
        })
    }

    companion object {
        private val selectors = listOf(PlacedKey(ControlKey.PANE_LEFT, 0, KeyZone.TOOLBAR),
            PlacedKey(ControlKey.PANE_RIGHT, 1, KeyZone.TOOLBAR))
        /** The emoji key starts where the ☺ button has always been: the right end of the toolbar. */
        private val emoji = PlacedKey(ControlKey.EMOJI, 1, KeyZone.TOOLBAR)
        fun fourRowSides(): ControlLayout {
            val left = listOf(ControlKey.SYMBOLS, ControlKey.LEFT, ControlKey.NUMBER, ControlKey.LANGUAGE)
            val right = listOf(ControlKey.BACK, ControlKey.RIGHT, ControlKey.SPACE, ControlKey.ENTER)
            return ControlLayout(position = ControlPosition.INDIVIDUAL, individual = selectors +
                left.map { PlacedKey(it, 0, KeyZone.LEFT) } + right.map { PlacedKey(it, 1, KeyZone.RIGHT) } + emoji)
        }

        /** Layouts saved before the emoji key existed get it back in the toolbar; everything else is kept. */
        fun withEmoji(keys: List<ControlKey>): List<ControlKey> =
            if (ControlKey.EMOJI in keys) keys else keys + ControlKey.EMOJI

        val widths = (50..300 step 25).toList()
        /** One block: the size of a character key, or one character row in a side column. */
        const val CELL = 100
        val blockSizes = listOf(CELL, 2 * CELL)
        /** The standard layout draws Enter over two character rows. */
        private const val ENTER_CELLS = 2
        const val ROW_END = 10

        fun valid(keys: List<PlacedKey>) = keys.size == ControlKey.entries.size &&
            keys.map { it.key }.toSet() == ControlKey.entries.toSet() && keys.all {
                it.side in 0..1 && it.size in widths && it.afterLetters in 0..ROW_END &&
                    (it.zone.row >= 0 || it.afterLetters == 0)
            }

        fun decode(saved: String?): List<PlacedKey>? {
            if (saved == null) return null
            val records = saved.split(';')
            val keys = records.map { record ->
                val parts = record.split(',')
                if (parts.size != 5) return null
                PlacedKey(ControlKey.entries.find { it.name == parts[0] } ?: return null,
                    parts[1].toIntOrNull() ?: return null, KeyZone.entries.find { it.name == parts[2] } ?: return null,
                    parts[3].toIntOrNull() ?: return null, parts[4].toIntOrNull() ?: return null)
            }
            // Beta 10 kept the two input-side selectors in the toolbar, outside the saved key list.
            val withSelectors = if (keys.none { it.key.selectsPane }) selectors + keys else keys
            // Layouts saved before beta 18 had no emoji key.
            val migrated = if (withSelectors.none { it.key == ControlKey.EMOJI }) withSelectors + emoji else withSelectors
            return migrated.takeIf(::valid)
        }

        fun encode(keys: List<PlacedKey>) = keys.joinToString(";") {
            listOf(it.key.name, it.side, it.zone.name, it.afterLetters, it.size).joinToString(",")
        }
    }
}
