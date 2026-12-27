package jp.mozkey.fold6

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewConfiguration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Region
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

internal interface KeyboardListener {
    fun key(panel: Panel, key: Key, direction: Direction)
    fun longKey(command: Command)
    fun edit(action: EditAction, select: Boolean = false, steps: Int = 1)
    fun expression(text: String)
    fun pick(choice: Suggestion)
    fun feedback()
}

internal class KeyboardBoard private constructor(
    context: Context, private val options: Options, private val listener: KeyboardListener?,
    private val editor: SwapDisplay?,
) : LinearLayout(context) {
    constructor(context: Context, options: Options, listener: KeyboardListener) : this(context, options, listener, null)
    constructor(context: Context, options: Options, editor: SwapDisplay) : this(context, options, null, editor)

    private var colors = options.palette()
    private val sizeBar = LinearLayout(context)
    private var sizing = false
    private var quickOpen = false
    private var quickPanel: QuickSettingsPanel? = null
    private val strip = Suggestions(context, options, { listener?.pick(it) }, {
        if (editor == null) { paletteOpen = !paletteOpen; render() }
    }, if (editor == null) ({ quickOpen = true; paletteOpen = false; render() }) else null)
    private val guide = FlickGuide(context)
    private val dockBar = LinearLayout(context)
    private val dockScroller = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(dockBar)
    }
    private val surfaces = mutableListOf<View>()
    private var floating = false
    private var layoutWidth = -1
    private val header = FrameLayout(context)
    private val frame = LinearLayout(context)
    private var modeSide = editor?.side ?: 0
    private val current = mutableMapOf<Int, Panel>()
    private val caps = mutableSetOf<Int>()
    private val lockedCaps = mutableSetOf<Int>()
    private var lastShiftSlot: Int? = null
    private var lastShiftTime = 0L
    private var forced: Panel? = null
    private var enter = if (editor == null) "確定" else "改行"
    private var composing = false
    private val enterKeys = mutableListOf<TextView>()
    private var privateInput = false
    private var paletteOpen = false
    private var paletteState = PaletteState()

    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        header.addView(strip, FrameLayout.LayoutParams(-1, -1))
        header.addView(dockScroller, FrameLayout.LayoutParams(-2, -1))
        header.addView(guide, FrameLayout.LayoutParams(-1, -1))
        header.addView(sizeBar, FrameLayout.LayoutParams(-1, -1))
        addView(header, LayoutParams(-1, context.px(CandidateMetrics.headerHeight(options.candidateRows))))
        addView(frame, LayoutParams(-1, -2))
        render()
    }

    fun begin(panel: Panel?, action: String, sensitive: Boolean) {
        requestApplyInsets()
        sizing = false
        forced = panel
        enter = action
        composing = false
        privateInput = sensitive
        quickOpen = false
        paletteOpen = false
        paletteState = paletteState.copy(tab = PaletteState.EMOJI_TAB)
        modeSide = 0
        current.clear()
        caps.clear()
        lockedCaps.clear()
        lastShiftSlot = null
        strip.update(emptyList())
        render()
    }

    fun showComposing(value: Boolean) {
        composing = value
        for (key in enterKeys) key.text = if (value) "確定" else enter
    }

    fun candidates(entries: List<Suggestion>) = strip.update(entries)
    fun status(pending: Boolean, applied: Boolean) = strip.status(pending, applied)
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && available != layoutWidth) {
            layoutWidth = available
            render()
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun render() {
        val widthDp = ((layoutWidth - paddingLeft - paddingRight) / resources.displayMetrics.density).toInt().coerceAtLeast(0)
        val deviceWidth = if (editor == null) widthDp else resources.configuration.screenWidthDp
        val largeScreen = options.split && minOf(deviceWidth, resources.configuration.screenHeightDp) >= options.splitThreshold
        val inner = if (editor == null) largeScreen else editor.split || (largeScreen && options.dock != Dock.SPLIT)
        val dock = if (editor?.split == true) Dock.SPLIT else if (inner) options.dock else options.coverDock
        val oneHand = dock != Dock.SPLIT
        if (!oneHand || !options.handButtons) sizing = false
        val twoPanes = inner && dock == Dock.SPLIT && forced == null
        colors = options.palette()
        surfaces.clear()
        enterKeys.clear()
        val independent = twoPanes && options.independent
        val slot = if (independent) modeSide else if (inner && oneHand) ONE_HAND else -1
        val modePanel = panelAt(slot)
        if (editor == null && options.lastPanel != modePanel) options.lastPanel = modePanel
        val controls = editor?.layout ?: options.controlOverride(modePanel) ?: options.controls
        val customControls = controls.position != ControlPosition.STANDARD
        strip.showingPalette(paletteOpen)
        frame.removeAllViews()
        frame.orientation = HORIZONTAL
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val normal = if (landscape) 178 else 216
        val max = (resources.configuration.screenHeightDp * .49).toInt().coerceAtLeast(118)
        val keyHeight = (normal * options.heightPercent / 100).coerceIn(110, max)
        val placed = when {
            oneHand && !inner -> compactPanes(widthDp, keyHeight, options.coverWidth)
            oneHand || (twoPanes && (!paletteOpen || options.showAppInGaps)) ->
                options.placement.position(widthDp, keyHeight, max, dock)
            else -> null
        }
        // The hand buttons always sit beside a one-hand keyboard, never in the bar above it.
        val positioned = if (oneHand && options.handButtons)
            placed?.keepGutter(widthDp, dock, HandMetrics.RAIL_MIN_GUTTER) else placed
        fun changeDock(target: Dock) {
            if (inner && !oneHand && target != Dock.SPLIT) {
                current[ONE_HAND] = modePanel
                copyShift(slot, ONE_HAND)
            } else if (inner && oneHand && target == Dock.SPLIT) {
                val destination = if (options.independent && forced == null) modeSide else -1
                current[destination] = modePanel
                copyShift(slot, destination)
            }
            sizing = false
            if (inner) options.dock = target else options.coverDock = target
            quickOpen = false
            listener?.feedback()
            render()
        }
        quickPanel?.let(::removeView)
        quickPanel = null
        header.visibility = if (quickOpen) GONE else VISIBLE
        header.layoutParams.height = context.px(CandidateMetrics.headerHeight(options.candidateRows))
        frame.visibility = header.visibility
        if (quickOpen) {
            floating = false
            setBackgroundColor(colors.background)
            quickPanel = QuickSettingsPanel(context, options, dock, inner, forced == null, modeSide, modePanel, privateInput, { action, select -> listener?.edit(action, select) }, ::changeDock, { side, panel ->
                if (side >= 0) {
                    if (side == 0) options.left = panel else options.right = panel
                    modeSide = side
                } else {
                    options.coverMode = when (panel) {
                        in Options.japanesePanels -> { options.coverJapanese = panel; CoverMode.JAPANESE }
                        in Options.englishPanels -> { options.coverEnglish = panel; CoverMode.ENGLISH }
                        Panel.NUMPAD -> CoverMode.NUMBER
                        else -> CoverMode.SYMBOL
                    }
                }
                val target = if (side >= 0) side else if (inner && oneHand) ONE_HAND else -1
                current[target] = panel
                clearShift(target)
                quickOpen = false
                render()
            }) {
                quickOpen = false
                requestApplyInsets()
                render()
            }.also { addView(it, LayoutParams(-1, context.px(44 + (positioned?.height ?: keyHeight)))) }
            return
        }
        floating = positioned != null && options.showAppInGaps && (oneHand || positioned.left.x > 0 ||
            positioned.left.x + positioned.left.width < positioned.right.x ||
            positioned.right.x + positioned.right.width < widthDp || positioned.left.height < positioned.height)
        val splitHeader = floating && twoPanes
        setBackgroundColor(if (floating) Color.TRANSPARENT else colors.background)
        strip.setBackgroundColor(colors.background)
        dockBar.setBackgroundColor(colors.background)
        frame.layoutParams = (frame.layoutParams as LayoutParams).also {
            it.height = context.px(positioned?.height ?: keyHeight)
        }
        guide.hide()
        val hasQwerty = if (independent) KeyboardLayout.qwerty(panelAt(0)) || KeyboardLayout.qwerty(panelAt(1))
            else KeyboardLayout.qwerty(modePanel)
        val space = if (hasQwerty) KeyboardLayout.space
            else KeyboardLayout.space.copy(outputs = listOf(" ") + options.shortcuts)
        val individual = if (controls.position == ControlPosition.INDIVIDUAL) controls.displayedKeys(independent) else null
        fun action(key: ControlKey) = boardKey(key.key(modePanel, enter, space), slot, modePanel)
        fun presetCell(key: ControlKey) = controls.cell(controls.actionAt(key, independent), independent)
        fun cellView(cell: ControlCell, rail: ControlKey? = null): View {
            val right = cell.second ?: return action(cell.first)
            return LinearLayout(context).apply {
                addView(action(cell.first), LayoutParams(0, -1, cell.leftPercent.toFloat()))
                addView(action(right), LayoutParams(0, -1, (100 - cell.leftPercent).toFloat()).apply {
                    leftMargin = context.px(1)
                })
                editor?.bindPair(this, cell, rail, colors)
            }
        }
        fun presetKey(spec: Key, paneSlot: Int, panel: Panel, dense: Boolean = false): View {
            val source = ControlKey.from(spec.command) ?: return boardKey(spec, paneSlot, panel, dense)
            val cell = presetCell(source) ?: return android.widget.Space(context)
            return if (cell.second == null && cell.first == source) boardKey(spec, paneSlot, panel, dense)
                else cellView(cell)
        }
        fun presetControl(key: ControlKey) = presetKey(key.key(modePanel, enter, space), slot, modePanel)
        fun controlView(key: ControlKey) = cellView(requireNotNull(controls.cell(key, independent)))
        val outerRails = independent || KeyboardLayout.twelveKeys(modePanel)
        val railSlot = if (independent) ControlKey.PANE_LEFT else ControlKey.LEFT
        val railCells = if (individual == null && outerRails && (independent || !customControls)) {
            val other = if (independent) ControlKey.PANE_RIGHT else ControlKey.RIGHT
            val cells = listOfNotNull(presetCell(railSlot), presetCell(other))
            if (cells.size == 2 && cells.all { it.second == null } && railSlot !in controls.separatedRails)
                listOf(ControlCell(cells[0].first, cells[1].first))
            else cells.sortedBy { it.second == null }
        } else emptyList()
        val singleRect = if (!oneHand) null else if (dock == Dock.LEFT) positioned?.left else positioned?.right
        val candidateRect = if (splitHeader) positioned?.left else singleRect
        fun headerParams() = FrameLayout.LayoutParams(candidateRect?.let { context.px(it.width) } ?: -1, -1,
            Gravity.TOP or Gravity.LEFT).apply { leftMargin = context.px(candidateRect?.x ?: 0) }
        surfaces += strip
        strip.layoutParams = headerParams()
        guide.layoutParams = headerParams()
        dockBar.removeAllViews()
        val tools = mutableListOf<View>()
        val gutterWidth = when {
            singleRect == null -> widthDp
            dock == Dock.LEFT -> widthDp - singleRect.x - singleRect.width
            else -> singleRect.x
        }
        var outsideWidth = 0
        fun addTool(button: View, outside: Boolean, width: Int) {
            if ((outside && gutterWidth >= 36) || splitHeader) {
                dockBar.addView(button, LayoutParams(context.px(width), -1))
                outsideWidth += width
            } else {
                button.minimumWidth = maxOf(button.minimumWidth, context.px(width))
                tools += button
            }
        }
        val direct = options.handButtons && editor == null
        val outsideHand = direct && oneHand && gutterWidth >= HandMetrics.RAIL_MIN_GUTTER
        val opposite = if (dock == Dock.LEFT) Dock.RIGHT else Dock.LEFT
        val normalDock = Dock.SPLIT.labelFor(inner && forced == null)
        fun flip() = changeDock(opposite)
        fun openSize() { sizing = true; render() }
        fun handIcon(icon: Int, description: String, click: () -> Unit) =
            context.handIconButton(icon, description, colors, click = click)
        val flipIcon = if (dock == Dock.LEFT) R.drawable.ic_hand_right else R.drawable.ic_hand_left
        val flipDescription = "キーボードを" + opposite.label
        val restoreDescription = normalDock + "に戻す"
        strip.setHandButtons(when {
            !direct -> emptyList()
            !oneHand -> listOf(handIcon(R.drawable.ic_hand_one, "片手入力に切り替える") { changeDock(options.lastHand(inner)) })
            oneHand && !outsideHand -> listOf(
                handIcon(flipIcon, flipDescription, ::flip).apply { setOnLongClickListener { openSize(); true } },
                handIcon(R.drawable.ic_hand_expand, restoreDescription) { changeDock(Dock.SPLIT) })
            else -> emptyList()
        })
        if (!paletteOpen && individual != null) {
            // The candidate bar draws a toolbar emoji key in its own ☺ slot, see below.
            for (placed in individual.filter { it.zone == KeyZone.TOOLBAR && it.key != ControlKey.EMOJI }) {
                val width = (48 * placed.size / 100).coerceAtLeast(36)
                val button = controlView(placed.key).apply { minimumWidth = context.px(width) }
                addTool(button, singleRect != null && singleRect.width < 242, width)
            }
        }
        val narrowPane = singleRect != null && singleRect.width < 242
        if (!paletteOpen && !customControls && (independent || !outerRails)) {
            for (key in listOf(ControlKey.LEFT, ControlKey.RIGHT)) {
                val cell = presetCell(key) ?: continue
                val button = if (cell.first == key && cell.second == null) toolbarKey(key.key(modePanel, enter), slot, modePanel)
                    else cellView(cell)
                addTool(button, narrowPane, 36)
            }
        }
        // A rail row holds at most two actions. Keep a displaced action available above the keys.
        if (!paletteOpen) for (extra in railCells.drop(1)) addTool(cellView(extra), narrowPane, 48)
        if (!paletteOpen && options.globe) addTool(toolbarKey(KeyboardLayout.globe, slot, modePanel), narrowPane, 36)
        strip.placeEmoji(if (splitHeader) dockBar else strip)
        // The ☺ slot shows the emoji key while it is in the toolbar, and always offers a way out of the palette.
        // In the editor the slot holds the real control so it can be tapped or dragged like any other key.
        val emojiInToolbar = controls.emojiInToolbar(independent)
        strip.showEmoji(paletteOpen || (editor == null && emojiInToolbar))
        strip.setEmojiKey(if (editor != null && emojiInToolbar && !paletteOpen) controlView(ControlKey.EMOJI) else null)
        if (splitHeader) outsideWidth += 48
        dockScroller.visibility = if (outsideWidth > 0) VISIBLE else GONE
        if (outsideWidth > 0) {
            val right = positioned?.right
            val available = if (splitHeader && right != null) right.width else gutterWidth
            val barWidth = minOf(outsideWidth, available, widthDp)
            val start = when {
                splitHeader && right != null -> right.x + right.width - barWidth
                singleRect != null && dock == Dock.LEFT -> singleRect.x + singleRect.width
                singleRect != null -> singleRect.x - barWidth
                else -> 0
            }
            dockScroller.layoutParams = FrameLayout.LayoutParams(context.px(barWidth), -1, Gravity.TOP or Gravity.LEFT)
                .apply { leftMargin = context.px(start.coerceIn(0, widthDp - barWidth)) }
            surfaces += dockScroller
        }
        strip.setControls(tools)
        val host = FrameLayout(context)
        frame.addView(host, LayoutParams(-1, -1))
        sizeBar.visibility = if (sizing) VISIBLE else GONE
        strip.visibility = if (sizing) INVISIBLE else VISIBLE
        if (sizing) {
            dockScroller.visibility = GONE
            showSizeControls(inner, dock)
            surfaces += sizeBar
        } else sizeBar.removeAllViews()
        if (outsideHand && singleRect != null && !sizing) {
            val buttons = listOf(
                handIcon(flipIcon, flipDescription, ::flip),
                handIcon(R.drawable.ic_hand_expand, restoreDescription) { changeDock(Dock.SPLIT) },
                handIcon(R.drawable.ic_hand_resize, "片手キーボードのサイズを調整", ::openSize))
            val rail = context.handRail(colors, buttons)
            // Centre the card in the band next to the keys, however wide the free side is.
            val inset = (minOf(gutterWidth, HandMetrics.RAIL_BAND) - HandMetrics.RAIL_WIDTH) / 2
            val x = if (dock == Dock.LEFT) singleRect.x + singleRect.width + inset
                else singleRect.x - inset - HandMetrics.RAIL_WIDTH
            val height = minOf(handRailHeight(buttons.size), singleRect.height)
            host.addView(rail, FrameLayout.LayoutParams(context.px(HandMetrics.RAIL_WIDTH), context.px(height),
                Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = context.px(x)
                topMargin = context.px(singleRect.y + (singleRect.height - height) / 2)
            })
            surfaces += rail
        }
        if (paletteOpen) { renderPalette(host, if (splitHeader) positioned?.right else singleRect); return }
        val paneCount = if (twoPanes) 2 else 1
        // A QWERTY half keeps its whole width for letters: its controls go in rows, the shared columns to the other half.
        // When the keys are freely placed, both halves show their own side of that layout instead.
        val wideSides = KeyboardLayout.wideQwertySides(independent && twoPanes && individual == null,
            (0 until paneCount).map(::panelAt))
        val railSides = (0 until paneCount) - wideSides
        for (side in 0 until paneCount) {
            val paneSlot = if (independent) side else slot
            val panel = panelAt(paneSlot)
            val wide = side in wideSides
            val pane = vertical()
            val rect = if (side == 1 || dock == Dock.RIGHT) positioned?.right else positioned?.left
            pane.setBackgroundColor(colors.background)
            host.addView(pane, paneParams(rect))
            surfaces += pane
            val paneWidth = rect?.width ?: widthDp
            val railWidth = context.px(minOf(if (twoPanes) 60 else 66, (paneWidth * (if (twoPanes) .25f else .185f)).toInt()))
            if (individual != null && !wide) {
                val keys = KeyboardLayout.characters(panel, paneSlot in caps, options::assignedKey)
                val rows = if (twoPanes && !independent) KeyboardLayout.splitRows(keys, side == 1) else keys
                val placed = individual.filter { !twoPanes || it.side == side }
                pane.fillIndividualPane(placed, rows, railWidth, { controls.cell(it, independent)?.second != null }, ::controlView) { key, dense -> boardKey(key, paneSlot, panel, dense) }
                continue
            }
            val body = LinearLayout(context)
            pane.addView(body, LayoutParams(-1, 0, 4f))
            if (customControls) {
                val row = LinearLayout(context)
                val index = if (controls.position == ControlPosition.TOP) 0 else 1
                pane.addView(row, index, LayoutParams(-1, 0, 1f))
                for (control in controls.pane(twoPanes, side)) {
                    val key = control.key.key(modePanel, enter)
                    row.addView(presetKey(key, slot, modePanel), weightedParams(control.width.toFloat(), horizontal = true))
                }
            }
            if (outerRails && side == railSides.firstOrNull()) body.addView(modeRail(independent, customControls, ::presetControl) {
                railCells.firstOrNull()?.let { cellView(it, railSlot) } ?: android.widget.Space(context)
            }, LayoutParams(railWidth, -1))

            val keys = when {
                wide -> KeyboardLayout.wideRows(panel, paneSlot in caps, enter, space, controls, options::assignedKey)
                outerRails -> KeyboardLayout.characters(panel, paneSlot in caps, options::assignedKey)
                else -> KeyboardLayout.wideRows(panel, paneSlot in caps, enter, space, controls, options::assignedKey)
            }
            val rows = if (twoPanes && !independent) KeyboardLayout.splitRows(keys, side == 1) else keys
            val column = vertical()
            body.addView(column, LayoutParams(0, -1, 1f))
            for (row in rows) {
                val line = LinearLayout(context)
                column.addView(line, LayoutParams(-1, 0, 1f))
                for (spec in row) {
                    line.addView(presetKey(spec, paneSlot, panel, row.size > 6),
                        weightedParams(spec.weight, horizontal = true, dense = row.size > 6))
                }
            }
            if (outerRails && side == railSides.lastOrNull()) {
                val edits = vertical()
                val editWidth = if (customControls) railWidth else
                    minOf(railWidth * controls.enterWidth / 100, context.px(paneWidth * 2 / 5))
                body.addView(edits, LayoutParams(editWidth, -1))
                val editKeys = if (customControls) listOf(KeyboardLayout.back, space)
                    else listOf(KeyboardLayout.back, space, KeyboardLayout.enter(enter))
                for (spec in editKeys) {
                    edits.addView(presetKey(spec, paneSlot, panel), weightedParams(if (spec.command == Command.ENTER) 2f else 1f))
                }
            }
        }
    }

    private fun showSizeControls(inner: Boolean, dock: Dock) =
        context.fillSizeBar(sizeBar, colors, options.sizeSteps(inner, dock, ::render)) { sizing = false; render() }

    /** The framework expects coordinates relative to the IME window, including the board's offset. */
    fun floatingTouchRegion(region: Region): Boolean {
        if (!floating || width == 0 || height == 0) return false
        region.setEmpty()
        val rect = Rect()
        for (surface in surfaces) {
            if (surface.visibility != VISIBLE || surface.width == 0 || surface.height == 0) continue
            surface.getDrawingRect(rect)
            offsetDescendantRectToMyCoords(surface, rect)
            region.op(rect, Region.Op.UNION)
        }
        if (region.isEmpty) return false
        val origin = IntArray(2)
        getLocationInWindow(origin)
        region.translate(origin[0], origin[1])
        return true
    }

    private fun paneParams(rect: PaneBounds?) = if (rect == null) FrameLayout.LayoutParams(-1, -1) else
        FrameLayout.LayoutParams(context.px(rect.width), context.px(rect.height), Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = context.px(rect.x)
            topMargin = context.px(rect.y)
        }

    private fun panelAt(slot: Int) = current[slot] ?: when (slot) {
        0 -> editor?.left ?: options.left
        1 -> editor?.right ?: options.right
        else -> forced ?: editor?.single ?: options.startPanel
    }

    private fun vertical() = LinearLayout(context).apply { orientation = VERTICAL }

    private fun modeRail(independent: Boolean, custom: Boolean, control: (ControlKey) -> View, lastRow: () -> View): View = vertical().apply {
        val keys = if (custom) listOf(ControlKey.SYMBOLS, ControlKey.NUMBER)
            else listOf(ControlKey.SYMBOLS, ControlKey.NUMBER, ControlKey.LANGUAGE)
        for (key in keys) addView(control(key), weightedParams(1f))
        if (custom && !independent) return@apply
        addView(lastRow(), weightedParams(1f))
    }

    private fun sideButton(side: Int): TextView {
        val label = if (side == 0) "左" else "右"
        val selected = side == modeSide
        return keyButton(label, if (selected) colors.accent else utilityColor(), options.borders).apply {
            textSize = 14f
            isSelected = selected
            contentDescription = label + "側の文字種を切り替える"
            if (editor == null) setOnClickListener { modeSide = side; listener?.feedback(); render() }
            else editor.bind(this, if (side == 0) ControlKey.PANE_LEFT else ControlKey.PANE_RIGHT, colors)
        }
    }

    private fun utilityColor(): Int {
        fun mix(a: Int, b: Int) = (a + b) / 2
        return Color.rgb(mix(Color.red(colors.key), Color.red(colors.background)),
            mix(Color.green(colors.key), Color.green(colors.background)), mix(Color.blue(colors.key), Color.blue(colors.background)))
    }

    private fun boardKey(spec: Key, slot: Int, panel: Panel, dense: Boolean = false): TextView {
        if (spec.command == Command.PANE_LEFT) return sideButton(0)
        if (spec.command == Command.PANE_RIGHT) return sideButton(1)
        val shiftKey = spec.command == Command.SHIFT && panel != Panel.SYMBOL_1 && panel != Panel.SYMBOL_2
        val fill = when {
            spec.command == Command.ENTER -> colors.accent
            shiftKey && slot in caps -> colors.accent
            spec.command == Command.LETTER -> colors.key
            else -> utilityColor()
        }
        val values = spec.outputs
        val style = options.flickLabels(panel)
        val digit = if (options.holdDigits) KeyboardLayout.holdDigit(panel, spec) else null
        val inline = inlineFlicks(panel, spec, style)
        val label = if (inline) inlineLabel(values) else spec.label
        val button = keyButton(label, fill, options.borders, values, style, digit, inline)
        // Letters keep their size in narrow keys; only longer labels shrink to fit a dense row.
        val singleLetter = spec.command == Command.LETTER && label.length == 1
        button.textSize = when {
            dense && !singleLetter -> 17f
            spec.label.length > 1 -> 15f
            spec.command == Command.LETTER -> 22f
            else -> 18f
        }
        if (shiftKey) {
            button.isSelected = slot in caps
            if (slot in lockedCaps) button.text = "⇪"
            button.stateDescription = if (slot in lockedCaps) "大文字固定" else if (slot in caps) "次の1文字は大文字" else "小文字"
        }
        if (spec.command == Command.ENTER) {
            enterKeys += button
            if (composing) button.text = "確定"
        }
        markLanguage(button, spec)
        if (editor == null) installTouch(button, spec, slot, panel, values, digit)
        else editor.bind(button, ControlKey.from(spec.command), colors)
        return button
    }

    private fun toolbarKey(spec: Key, slot: Int, panel: Panel): TextView = keyButton(spec.label, colors.background, false).apply {
        textSize = 17f
        markLanguage(this, spec)
        if (editor == null) installTouch(this, spec, slot, panel, emptyList())
        else editor.bind(this, ControlKey.from(spec.command), colors)
    }

    /** The あA key shows which of Japanese and English is being typed now. */
    private fun markLanguage(button: TextView, spec: Key) {
        if (spec.command != Command.ENGLISH && spec.command != Command.JAPANESE) return
        val japanese = spec.command == Command.ENGLISH
        button.text = languageLabel(japanese, colors.accent)
        button.stateDescription = if (japanese) "日本語入力中" else "英字入力中"
    }

    private fun keyButton(label: String, fill: Int, rounded: Boolean, values: List<String> = emptyList(),
                          style: FlickLabels = FlickLabels.DIRECTIONS, digit: String? = null, inline: Boolean = false): TextView =
        (if (digit != null || values.drop(1).any { it.isNotEmpty() }) FlickKeyView(context, values, style, digit, inline)
        else TextView(context)).apply {
            text = label
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val paint = if (!rounded && fill == colors.key) colors.background else fill
            setTextColor(colors.foreground(paint))
            includeFontPadding = false
            background = GradientDrawable().apply {
                cornerRadius = context.px(if (rounded) 7 else 0).toFloat()
                setColor(paint)
            }
            isFocusable = true
        }

    private fun copyShift(from: Int, to: Int) {
        if (from in caps) caps.add(to) else caps.remove(to)
        if (from in lockedCaps) lockedCaps.add(to) else lockedCaps.remove(to)
        lastShiftSlot = null
    }

    private fun clearShift(slot: Int) {
        caps.remove(slot)
        lockedCaps.remove(slot)
        lastShiftSlot = null
    }

    private fun lockShift(slot: Int) {
        caps.add(slot)
        lockedCaps.add(slot)
        lastShiftSlot = null
    }

    // あA opens the chosen English layout on a single keyboard; a split pane keeps its own shape.
    private fun englishPanel(slot: Int, panel: Panel): Panel = when {
        slot < 0 -> options.coverEnglish
        KeyboardLayout.twelveKeys(panel) -> Panel.LATIN_FLICK
        else -> Panel.ALPHABET
    }

    private fun toggleShift(slot: Int) {
        val now = SystemClock.uptimeMillis()
        val lockWindow = maxOf(ViewConfiguration.getDoubleTapTimeout().toLong(), SHIFT_LOCK_WINDOW_MS)
        if (slot !in caps) {
            caps.add(slot)
            lastShiftSlot = slot
            lastShiftTime = now
        } else if (lastShiftSlot == slot && now - lastShiftTime <= lockWindow) {
            lockShift(slot)
        } else clearShift(slot)
    }

    private fun fire(spec: Key, slot: Int, panel: Panel, drag: Direction) {
        if (spec.command != Command.SHIFT) lastShiftSlot = null
        if (drag != Direction.TAP && spec.command == Command.NUMBER) {
            val shortcut = spec.value(drag)
            if (shortcut.isNotEmpty()) { listener?.feedback(); listener?.expression(shortcut) }
            return
        }
        if ((drag != Direction.TAP || spec.command == Command.LETTER) && spec.value(drag).isEmpty()) return
        listener?.feedback()
        when (spec.command) {
            Command.JAPANESE -> {
                val configured = when (slot) { 0 -> options.left; 1 -> options.right; else -> options.coverJapanese }
                current[slot] = if (KeyboardLayout.japanese(configured)) configured else options.coverJapanese
                clearShift(slot)
                render()
            }
            Command.NUMBER -> { current[slot] = Panel.NUMPAD; clearShift(slot); render() }
            Command.ENGLISH -> {
                current[slot] = englishPanel(slot, panel)
                clearShift(slot)
                render()
            }
            Command.SYMBOLS -> { current[slot] = if (panel == Panel.SYMBOL_1) Panel.SYMBOL_2 else Panel.SYMBOL_1; render() }
            Command.EMOJI -> { paletteOpen = !paletteOpen; render() }
            Command.SHIFT -> {
                when (panel) {
                    Panel.SYMBOL_1 -> current[slot] = Panel.SYMBOL_2
                    Panel.SYMBOL_2 -> current[slot] = Panel.SYMBOL_1
                    else -> toggleShift(slot)
                }
                render()
            }
            else -> {
                listener?.key(panel, spec, drag)
                if (spec.command == Command.LETTER && slot !in lockedCaps && caps.remove(slot)) render()
            }
        }
    }

    private fun installTouch(view: TextView, spec: Key, slot: Int, panel: Panel, choices: List<String>, digit: String? = null) {
        var startX = 0f
        var startY = 0f
        var held = false
        var pointer = -1
        val isMode = spec.command in listOf(Command.JAPANESE, Command.ENGLISH, Command.SYMBOLS, Command.NUMBER)
        val cursorMode = if (spec.command == Command.SPACE) options.spaceCursor else SpaceCursor.OFF
        var scrubbing = false
        var cursorX = 0f
        val originalLabel = view.text
        fun startCursor() {
            scrubbing = true
            held = true
            guide.hide(view)
            view.text = "↔"
            listener?.feedback()
        }
        fun slide(x: Float) {
            val stride = context.px(12).coerceAtLeast(1)
            val steps = ((x - cursorX) / stride).toInt()
            if (steps != 0) {
                listener?.edit(if (steps < 0) EditAction.LEFT else EditAction.RIGHT, steps = kotlin.math.abs(steps))
                cursorX += steps * stride
            }
        }
        val shiftKey = spec.command == Command.SHIFT && panel != Panel.SYMBOL_1 && panel != Panel.SYMBOL_2
        val holdable = cursorMode == SpaceCursor.HOLD || digit != null || isMode || shiftKey ||
            spec.command == Command.GLOBE || spec.command == Command.BACK
        if (holdable) view.setOnLongClickListener {
            when {
                cursorMode == SpaceCursor.HOLD -> if (pointer >= 0) startCursor() else return@setOnLongClickListener false
                digit != null -> { listener?.feedback(); listener?.expression(digit); guide.hide(view) }
                isMode -> { listener?.feedback(); current.remove(slot); clearShift(slot); render() }
                shiftKey -> { listener?.feedback(); lockShift(slot); render() }
                spec.command == Command.GLOBE -> listener?.longKey(Command.PICK_IME)
                else -> fire(spec, slot, panel, Direction.TAP)
            }
            true
        }
        val longAction = object : Runnable {
            override fun run() {
                if (pointer < 0) return
                held = true
                view.performLongClick()
                if (spec.command == Command.BACK) view.postDelayed(this, 80)
            }
        }
        val flick = view as? FlickKeyView
        view.contentDescription = when (spec.command) {
            Command.CURSOR_LEFT -> "カーソルを左へ"
            Command.CURSOR_RIGHT -> "カーソルを右へ"
            Command.BACK -> "削除"
            Command.GLOBE -> "キーボード切替"
            Command.SHIFT -> if (shiftKey) "シフト、2回タップか長押しで大文字固定" else null
            Command.NUMBER -> "数字入力"
            Command.JAPANESE -> "日本語に切替"
            Command.ENGLISH -> "英字に切替"
            else -> null
        }
        val hasFlicks = choices.drop(1).any { it.isNotEmpty() }
        if (hasFlicks || digit != null || cursorMode != SpaceCursor.OFF) {
            view.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    if (cursorMode != SpaceCursor.OFF) {
                        info.addAction(AccessibilityNodeInfo.AccessibilityAction(CURSOR_PREV, "カーソルを左へ"))
                        info.addAction(AccessibilityNodeInfo.AccessibilityAction(CURSOR_NEXT, "カーソルを右へ"))
                    }
                    if (digit != null) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_LONG_CLICK, "長押しで" + digit))
                    if (view.text != spec.label && spec.command == Command.LETTER)
                        info.contentDescription = view.text.toString() + "、タップで" + spec.value(Direction.TAP)
                    for (i in 1 until choices.size) if (choices[i].isNotEmpty()) {
                        info.addAction(AccessibilityNodeInfo.AccessibilityAction(FLICK_ACTIONS[i-1],
                            DIRECTION_NAMES[i-1] + "にフリック " + choices[i]))
                    }
                }
                override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                    if (cursorMode != SpaceCursor.OFF && (action == CURSOR_PREV || action == CURSOR_NEXT)) {
                        listener?.edit(if (action == CURSOR_PREV) EditAction.LEFT else EditAction.RIGHT)
                        return true
                    }
                    val i = FLICK_ACTIONS.indexOf(action)
                    if (i >= 0 && !choices.getOrNull(i+1).isNullOrEmpty()) {
                        fire(spec, slot, panel, Direction.entries[i+1])
                        return true
                    }
                    return super.performAccessibilityAction(host, action, args)
                }
            }
        }
        fun preview(dir: Direction) {
            flick?.selectedDirection = dir
            if (hasFlicks && options.preview && !sizing) guide.show(view, choices, dir, colors)
        }
        fun restore() {
            view.removeCallbacks(longAction)
            if (scrubbing) view.text = originalLabel
            scrubbing = false
            flick?.selectedDirection = Direction.TAP
            guide.hide(view)
            view.alpha = 1f
        }
        view.setOnClickListener { fire(spec, slot, panel, Direction.TAP) }
        view.setOnTouchListener { _, event ->
            val which = direction(event.rawX - startX, event.rawY - startY, context.px(options.distance).toFloat())
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointer = event.getPointerId(0); startX = event.rawX; startY = event.rawY; held = false
                    cursorX = startX
                    view.alpha = .69f
                    preview(Direction.TAP)
                    if (holdable) view.postDelayed(longAction, options.longPress.toLong())
                }
                MotionEvent.ACTION_MOVE -> if (pointer >= 0) {
                    if (!held && which != Direction.TAP) view.removeCallbacks(longAction)
                    if (!held && cursorMode == SpaceCursor.SLIDE && (which == Direction.LEFT || which == Direction.RIGHT))
                        startCursor()
                    if (scrubbing) slide(event.rawX) else if (!held) preview(which)
                }
                MotionEvent.ACTION_UP -> {
                    if (!held && cursorMode == SpaceCursor.SLIDE && (which == Direction.LEFT || which == Direction.RIGHT))
                        startCursor()
                    if (scrubbing) slide(event.rawX)
                    restore()
                    if (pointer == event.getPointerId(0) && !held) {
                        if (which == Direction.TAP) view.performClick() else fire(spec, slot, panel, which)
                    }
                    pointer = -1
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    restore(); held = true; pointer = -1
                }
            }
            true
        }
    }

    private fun renderPalette(host: FrameLayout, rect: PaneBounds?) {
        val actions = PaletteActions(
            button = { label, fill -> keyButton(label, fill, true) },
            changed = { paletteState = it; render() },
            insert = { item ->
                listener?.feedback()
                listener?.expression(item)
                if (!privateInput && options.expressionHistory) options.remember(item)
            },
            favoriteChanged = { added ->
                announceForAccessibility(if (added) "お気に入りに登録しました" else "お気に入りから削除しました")
                if (paletteState.tab == PaletteState.FAVORITES_TAB) render()
            })
        val widthPx = rect?.let { context.px(it.width) } ?: width
        val column = context.expressionPalette(options, colors, paletteState, privateInput, widthPx, actions)
        host.addView(column, paneParams(rect))
        surfaces += column
    }
    companion object {
        private const val ONE_HAND = -2
        /** Double-tap window for caps lock; the system default (300 ms) is too tight for thumbs. */
        private const val SHIFT_LOCK_WINDOW_MS = 500L
        private val DIRECTION_NAMES = listOf("左", "上", "右", "下")
        private val CURSOR_PREV = View.generateViewId()
        private val CURSOR_NEXT = View.generateViewId()
        private val FLICK_ACTIONS = List(4) { View.generateViewId() }
    }
}
