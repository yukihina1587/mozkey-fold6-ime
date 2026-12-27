package jp.mozkey.fold6

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.InputType
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.TextAttribute
import android.widget.Toast

/** Android IME adapter. Native sessions and their delayed callbacks share a single work queue. */
open class FoldIme : InputMethodService() {
    private lateinit var options: Options
    private lateinit var worker: Handler
    private lateinit var thread: HandlerThread
    private val main = Handler(Looper.getMainLooper())
    private val engine by lazy { Engine(applicationContext) }
    private val phrases by lazy { SuggestionsHistory(filesDir) }

    @Volatile private var editorId = 0L
    private var strip: KeyboardBoard? = null
    private val composition = EditorComposition()
    private var forcedPanel: Panel? = null
    private var enterLabel = "確定"
    private var isPrivate = false
    private var passwordField = false
    private var connection: InputConnection? = null
    private val visibility = EditorVisibility()
    private var monitoringCursor = false

    // Worker-thread state. The revision identifies the user's input, not the index of a candidate.
    private var state: Engine.State? = null
    private var revision = 0L
    private var lastKana = ""
    private var callback: Runnable? = null
    private var privateSession = false
    private var failNotice = false

    override fun onCreate() {
        super.onCreate()
        window.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        options = Options(this)
        thread = HandlerThread("MozkeyConversion").apply { start() }
        worker = Handler(thread.looper)
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val decor = window.window?.decorView ?: return
        val board = strip ?: return
        if (!isInputViewShown || !board.floatingTouchRegion(outInsets.touchableRegion)) return
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        if (options.editorLayout == EditorLayout.AUTO) {
            val origin = IntArray(2)
            board.getLocationOnScreen(origin)
            if (!visibility.canOverlay(origin[1], px(48))) return
        }
        outInsets.contentTopInsets = decor.height
        outInsets.visibleTopInsets = decor.height
    }

    override fun onUpdateCursorAnchorInfo(info: CursorAnchorInfo?) {
        super.onUpdateCursorAnchorInfo(info)
        if (monitoringCursor && visibility.update(info)) strip?.requestLayout()
    }

    private fun stopCursorMonitoring() {
        if (monitoringCursor) connection?.requestCursorUpdates(0)
        monitoringCursor = false
        visibility.reset()
    }

    private val keyboardListener = object : KeyboardListener {
        override fun key(panel: Panel, key: Key, direction: Direction) = dispatchKey(panel, key, direction)
        override fun longKey(command: Command) { if (command == Command.PICK_IME) picker() }
        override fun edit(action: EditAction, select: Boolean, steps: Int) {
            if (isPrivate && (action == EditAction.COPY || action == EditAction.CUT)) return
            val id = editorId
            execute(id) { finishAnd(id) { action.perform(it, select, steps) } }
        }
        override fun expression(text: String) = literal(text)
        override fun pick(choice: Suggestion) = select(choice)
        override fun feedback() = playFeedback()
    }

    override fun onCreateInputView(): View = KeyboardBoard(this, options, keyboardListener).also { board ->
        strip = board
        board.setOnApplyWindowInsetsListener { view, insets ->
            val safe = insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout())
            // Gesture navigation can still claim an upward flick when its bar is hidden.
            val gestures = insets.getInsetsIgnoringVisibility(WindowInsets.Type.mandatorySystemGestures())
            view.setPadding(safe.left, 0, safe.right, maxOf(safe.bottom, gestures.bottom, px(options.bottomClearance)))
            insets
        }
        board.begin(forcedPanel, enterLabel, isPrivate)
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        val id = ++editorId
        stopCursorMonitoring()
        connection = currentInputConnection
        setEditorComposing(false)
        val type = attribute.inputType
        val kind = type and InputType.TYPE_MASK_CLASS
        val variety = type and InputType.TYPE_MASK_VARIATION
        val password = (kind == InputType.TYPE_CLASS_TEXT && variety in listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (kind == InputType.TYPE_CLASS_NUMBER && variety == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        passwordField = password
        isPrivate = options.privateMode || password ||
            attribute.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        forcedPanel = fieldPanel(type, password, options.coverEnglish)
        enterLabel = if (attribute.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) "改行"
        else when (attribute.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "検索"
            EditorInfo.IME_ACTION_GO -> "移動"
            EditorInfo.IME_ACTION_SEND -> "送信"
            EditorInfo.IME_ACTION_NEXT -> "次へ"
            EditorInfo.IME_ACTION_PREVIOUS -> "前へ"
            EditorInfo.IME_ACTION_DONE -> "完了"
            else -> "改行"
        }
        val privateInput = isPrivate
        val useZenz = !privateInput && options.zenz && forcedPanel == null
        val live = options.live
        val timeout = options.zenzTimeout
        val left = if (useZenz) connection?.getTextBeforeCursor(64, 0)?.toString().orEmpty() else ""
        val right = if (useZenz) connection?.getTextAfterCursor(64, 0)?.toString().orEmpty() else ""
        strip?.begin(forcedPanel, enterLabel, privateInput)
        execute(id) {
            cancelCallback()
            state = null
            lastKana = ""
            failNotice = false
            privateSession = privateInput
            revision++
            apply(id, engine.start(privateInput, live, useZenz, timeout, left, right))
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        strip?.begin(forcedPanel, enterLabel, isPrivate)
        strip?.showComposing(composition.active)
        val ic = connection
        if (options.editorLayout == EditorLayout.AUTO && !passwordField && ic != null) {
            val mode = InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR
            monitoringCursor = true
            val filtered = Build.VERSION.SDK_INT >= 33 && ic.requestCursorUpdates(mode,
                InputConnection.CURSOR_UPDATE_FILTER_INSERTION_MARKER or InputConnection.CURSOR_UPDATE_FILTER_EDITOR_BOUNDS)
            if (!filtered) monitoringCursor = ic.requestCursorUpdates(mode)
        }
        // A view can be recreated after the session has already produced suggestions.
        val id = editorId
        execute(id) { state?.let { showCandidates(id, it) } }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopCursorMonitoring()
        super.onFinishInputView(finishingInput)
        if (!finishingInput && composition.active) forgetComposition()
    }

    override fun onFinishInput() {
        val id = ++editorId
        stopCursorMonitoring()
        connection = null
        setEditorComposing(false)
        execute(id) {
            cancelCallback()
            state = null
            lastKana = ""
            engine.close()
        }
        super.onFinishInput()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !isInputViewShown)
            execute { engine.releaseModel() }
    }

    @Deprecated("Use onTrimMemory")
    override fun onLowMemory() {
        super.onLowMemory()
        if (!isInputViewShown) execute { engine.releaseModel() }
    }

    override fun onDestroy() {
        editorId++
        connection = null
        worker.post { cancelCallback(); engine.close(); thread.quitSafely() }
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun cancelCallback() {
        callback?.let { worker.removeCallbacks(it) }
        callback = null
    }

    private fun execute(id: Long = editorId, task: () -> Unit) {
        worker.post {
            if (editorId != id) return@post
            try { task() }
            catch (error: Exception) { reportError(id, error) }
            catch (error: LinkageError) { reportError(id, error) }
        }
    }

    private fun reportError(id: Long, error: Throwable) {
        Log.w("FoldIme", "変換処理の失敗 (" + error.javaClass.simpleName + ")")
        if (failNotice) return
        failNotice = true
        main.post { if (editorId == id) Toast.makeText(this, "変換エンジンを読み込めません。配布APKを確認してください。", Toast.LENGTH_LONG).show() }
    }

    private fun changed(id: Long, operation: () -> Engine.State, after: ((InputConnection) -> Unit)? = null) {
        revision++
        cancelCallback()
        apply(id, operation(), after)
    }

    private fun apply(id: Long, next: Engine.State, after: ((InputConnection) -> Unit)? = null) {
        state = next
        main.post {
            if (editorId != id) return@post
            val ic = connection ?: return@post
            ic.beginBatchEdit()
            try {
                if (next.committed.isNotEmpty()) {
                    ic.commitText(next.committed, 1)
                    setEditorComposing(false)
                }
                if (next.preedit.isNotEmpty()) {
                    if (Build.VERSION.SDK_INT >= 37) {
                        val attributes = TextAttribute.Builder()
                            .setTextSuggestionSelected(next.selectingConversion).build()
                        ic.setComposingText(next.preedit, 1, attributes)
                    } else {
                        ic.setComposingText(next.preedit, 1)
                    }
                    setEditorComposing(true)
                } else if (composition.active) {
                    ic.setComposingText("", 1)
                    ic.finishComposingText()
                    setEditorComposing(false)
                }
                after?.invoke(ic)
            } finally { ic.endBatchEdit() }
        }
        showCandidates(id, next)
        cancelCallback()
        next.callbackDelayMs?.let { delay ->
            val ticket = revision
            val work = Runnable {
                if (editorId == id && revision == ticket) execute(id) {
                    if (revision == ticket) apply(id, engine.callback())
                }
            }
            callback = work
            worker.postDelayed(work, delay.toLong().coerceAtLeast(1L))
        }
    }

    private fun showCandidates(id: Long, result: Engine.State) {
        val custom = if (!privateSession && options.phrases) phrases.candidates(result.reading) else emptyList()
        val native = result.candidates.distinctBy { it.value }
        val items = buildList {
            native.take(1).forEach { add(Suggestion(it.value, it, revision)) }
            custom.filter { value -> native.none { it.value == value } }.forEach { add(Suggestion(it, null, revision)) }
            native.drop(1).forEach { add(Suggestion(it.value, it, revision)) }
        }.take(options.candidateCount)
        main.post { if (editorId == id) {
            strip?.candidates(items)
            strip?.status(result.zenzPending, result.zenzApplied)
        } }
    }

    private fun setEditorComposing(value: Boolean) {
        composition.active = value
        strip?.showComposing(value)
    }

    private fun clearSuggestions() {
        strip?.candidates(emptyList())
        strip?.status(false, false)
    }

    // An editor can send and clear its draft without starting a new input session.
    private fun forgetComposition() {
        val id = ++editorId
        setEditorComposing(false)
        clearSuggestions()
        execute(id) {
            revision++
            cancelCallback()
            lastKana = ""
            state = engine.reset()
        }
    }

    private fun select(choice: Suggestion) {
        val id = editorId
        execute(id) {
            val old = state ?: return@execute
            if (choice.revision != revision) return@execute
            val remember = !privateSession && options.phrases
            if (choice.native == null) {
                if (!remember || choice.value !in phrases.candidates(old.reading)) return@execute
                phrases.learn(old.reading, choice.value)
                changed(id, engine::reset) { it.commitText(choice.value, 1) }
            } else {
                val exact = old.candidates.firstOrNull { it == choice.native }
                    ?: old.candidates.firstOrNull { it.value == choice.value } ?: return@execute
                changed(id, {
                    engine.choose(exact).also {
                        if (remember && it.committed == choice.value) phrases.learn(old.reading, choice.value)
                    }
                })
            }
            lastKana = ""
        }
    }

    private fun accept(): Engine.State {
        val old = state
        return engine.accept().also { result ->
            if (!privateSession && options.phrases && old != null) phrases.learn(old.reading, result.committed)
            lastKana = ""
        }
    }

    private fun finishAnd(id: Long, action: (InputConnection) -> Unit) {
        if (state?.preedit.isNullOrEmpty()) {
            // No native request is needed to type into a PIN or a password field.
            revision++
            cancelCallback()
            main.post { if (editorId == id) connection?.let(action) }
        } else changed(id, ::accept, action)
        lastKana = ""
    }

    private fun literal(text: String) {
        if (text.isEmpty()) return
        val id = editorId
        execute(id) { finishAnd(id) { it.commitText(text, 1) } }
    }

    private fun dispatchKey(panel: Panel, key: Key, direction: Direction) {
        val id = editorId
        when (key.command) {
            Command.LETTER -> {
                val value = key.value(direction)
                if (value.isEmpty()) return
                val compose = KeyboardLayout.japanese(panel) && direction !in key.literalFlicks &&
                    (panel != Panel.KANA_QWERTY || direction == Direction.TAP)
                if (!passwordField && compose) execute(id) {
                    lastKana = if (panel == Panel.KANA_FLICK) value else ""
                    changed(id, { engine.type(value) })
                } else literal(value)
            }
            Command.MODIFY -> execute(id) {
                val replacement = KeyboardLayout.modified(lastKana) ?: return@execute
                if (state?.preedit.isNullOrEmpty()) return@execute
                lastKana = replacement
                changed(id, { engine.backspace(); engine.type(replacement) })
            }
            Command.SPACE -> if (direction != Direction.TAP) literal(key.value(direction))
                else execute(id) {
                    if (state?.preedit.isNullOrEmpty()) finishAnd(id) { it.commitText(" ", 1) }
                    else changed(id, engine::convert)
                }
            Command.BACK -> execute(id) {
                lastKana = ""
                if (!state?.preedit.isNullOrEmpty()) changed(id, engine::backspace)
                else finishAnd(id) { ic ->
                    if (!ic.getSelectedText(0).isNullOrEmpty()) ic.commitText("", 1)
                    else if (!ic.deleteSurroundingTextInCodePoints(1, 0)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
            }
            Command.ENTER -> execute(id) {
                if (!state?.preedit.isNullOrEmpty()) changed(id, ::accept)
                else {
                    finishAnd(id) { ic ->
                        ic.finishComposingText()
                        setEditorComposing(false)
                        clearSuggestions()
                        if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                    }
                    if (state != null) state = engine.reset()
                }
            }
            Command.CURSOR_LEFT, Command.CURSOR_RIGHT -> execute(id) {
                finishAnd(id) { sendDownUpKeyEvents(if (key.command == Command.CURSOR_LEFT) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT) }
            }
            Command.GLOBE -> if (!switchToNextInputMethod(false)) picker()
            else -> Unit
        }
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (!composition.endedByEditor(oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)) return
        if (candidatesStart >= 0) connection?.finishComposingText()
        forgetComposition()
    }

    private fun picker() { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
    private fun playFeedback() {
        if (options.volume > 0) getSystemService(AudioManager::class.java)
            .playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, options.volume / 100f)
        if (!options.haptic) return
        if (options.strength == 0) strip?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        else {
            @Suppress("DEPRECATION")
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            val amplitude = listOf(0, 50, 125, 230)[options.strength]
            vibrator?.vibrate(VibrationEffect.createOneShot(15L, amplitude))
        }
    }
}

/**
 * The layout a field asks for: digits for number fields, and the user's chosen English layout
 * (flick or QWERTY) for passwords, URLs and email addresses. Other fields use the normal start layout.
 */
internal fun fieldPanel(type: Int, password: Boolean, english: Panel): Panel? {
    val kind = type and InputType.TYPE_MASK_CLASS
    val variety = type and InputType.TYPE_MASK_VARIATION
    val addresses = listOf(InputType.TYPE_TEXT_VARIATION_URI,
        InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
    return when {
        kind in listOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME) -> Panel.NUMPAD
        password || (kind == InputType.TYPE_CLASS_TEXT && variety in addresses) -> english
        else -> null
    }
}
