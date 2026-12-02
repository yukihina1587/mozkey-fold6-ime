package jp.mozkey.fold6

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow.Category
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands as Protocol
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.Input.CommandType as InputType
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.SessionCommand.CommandType as Action

/** JNI entry points implemented by the pinned Mozkey source. */
internal object Mozc {
    @JvmStatic external fun initialize(): Boolean
    @JvmStatic external fun onPostLoad(profile: String, data: String): Boolean
    @JvmStatic external fun getDataVersion(): String
    @JvmStatic external fun evalCommand(bytes: ByteArray): ByteArray
}

internal object Zenz {
    @JvmStatic external fun load(path: String?): Boolean
    @JvmStatic external fun completions(): Long
    @JvmStatic external fun lastBudgetMs(): Int
}

/** Process-local counts and versions only; no text from the editor is stored. */
object EngineStats {
    internal val commands = AtomicLong()
    internal val sessions = AtomicLong()
    internal val corrections = AtomicLong()
    @Volatile internal var version = ""
    @Volatile internal var model = false

    fun snapshot() = listOf(
        "Mozc 辞書 " + version.ifEmpty { "未ロード" },
        "開始したセッション ${sessions.get()} 回",
        "変換エンジンの呼び出し ${commands.get()} 回",
        "Zenz モデル " + if (model) "ロード済み" else "未ロード",
        "直近の Zenz 推論の制限時間 " + (if (model) Zenz.lastBudgetMs() else 0) + " ms",
        "Zenz の推論完了 " + (if (model) Zenz.completions() else 0L) + " 回",
        "Zenz 補正を適用した応答 ${corrections.get()} 回",
    ).joinToString("\n")
}

/** One session per editor. All calls are made sequentially on the IME worker. */
class Engine(context: Context) : AutoCloseable {
    data class Candidate(val id: Int, val value: String, internal val revision: Long = 0)
    data class State(
        val preedit: String = "", val committed: String = "",
        val candidates: List<Candidate> = emptyList(), val callbackDelayMs: Int? = null,
        val consumed: Boolean = false, val reading: String = "",
        val zenzApplied: Boolean = false, val zenzPending: Boolean = false,
        val selectingConversion: Boolean = false,
    )

    private val app = context.applicationContext
    private var session = 0L
    private var revision = 0L
    private var last = State()
    private var nextCommand: Protocol.SessionCommand? = null
    private var environment = Protocol.Context.getDefaultInstance()

    private companion object {
        var booted = false
        var modelReady = false
        var loadedDictionary = -1
        const val MODEL = "zenz/zenz-v3.2-small-Q5_K_M.gguf"
    }

    private fun unpack(path: String): File {
        val target = File(app.filesDir, path)
        val stamp = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
        val manifest = app.getSharedPreferences("fold_asset_revisions", Context.MODE_PRIVATE)
        val length = app.assets.openFd(path).use { it.length }
        if (target.length() == length && manifest.getLong(path, -1) == stamp) return target
        check(target.parentFile!!.isDirectory || target.parentFile!!.mkdirs())
        val file = AtomicFile(target)
        val out = file.startWrite()
        try {
            app.assets.open(path).use { check(it.copyTo(out) == length) }
            file.finishWrite(out)
        } catch (error: Throwable) {
            file.failWrite(out)
            throw error
        }
        manifest.edit().putLong(path, stamp).apply()
        return target
    }

    fun start(privateMode: Boolean, live: Boolean, zenz: Boolean, zenzTimeout: Int = 700,
              leftContext: String = "", rightContext: String = ""): State = synchronized(Mozc) {
        close()
        if (!booted) {
            System.loadLibrary("mozc")
            check(Mozc.initialize())
            val profile = File(app.filesDir, "profile")
            check(profile.isDirectory || profile.mkdirs())
            check(Mozc.onPostLoad(profile.path, unpack("mozc/mozc.data").path))
            EngineStats.version = Mozc.getDataVersion()
            check(EngineStats.version.isNotBlank())
            booted = true
        }
        if (zenz && live && !privateMode && !modelReady) {
            modelReady = try {
                System.loadLibrary("foldzenz")
                Zenz.load(unpack(MODEL).path)
            } catch (error: IOException) {
                Log.w("Fold6", "Zenz model could not be opened", error)
                false
            } catch (error: LinkageError) {
                Log.w("Fold6", "Zenz runtime could not be loaded", error)
                false
            }
            EngineStats.model = modelReady
        }
        val generation = Options(app).dictionaryGeneration
        if (loadedDictionary != generation) {
            exchange(InputType.RELOAD_AND_WAIT)
            loadedDictionary = generation
        }
        environment = Protocol.Context.newBuilder().apply {
            isPrivateInput = privateMode
            if (!privateMode) {
                precedingText = leftContext.takeLast(128)
                followingText = rightContext.take(128)
            }
        }.build()
        val current = exchange(InputType.GET_CONFIG).config
        val options = current.toBuilder().setUseLiveConversion(live)
            .setUseZenzLiveCorrection(live && zenz && modelReady && !privateMode)
            .setZenzLiveCorrectionTimeoutMsec(zenzTimeout.coerceIn(100, 3000))
            .build()
        if (options != current) exchange(InputType.SET_CONFIG) { config = options }
        session = exchange(InputType.CREATE_SESSION).id
        check(session != 0L)
        EngineStats.sessions.incrementAndGet()
        exchange(InputType.SET_REQUEST) {
            request = Protocol.Request.newBuilder()
                .setSpecialRomanjiTable(Protocol.Request.SpecialRomanjiTable.QWERTY_MOBILE_TO_HIRAGANA)
                .setMixedConversion(true).setCandidatePageSize(60).setZeroQuerySuggestion(!privateMode)
                .setIsIncognitoMode(privateMode).setUpdateInputModeFromSurroundingText(false).build()
        }
        display(exchange(InputType.SEND_COMMAND) {
            command = Protocol.SessionCommand.newBuilder().setType(Action.TURN_ON_IME)
                .setCompositionMode(Protocol.CompositionMode.HIRAGANA).build()
        })
    }

    fun type(text: String): State {
        if (text.isEmpty()) return unchanged()
        revision++
        val committed = StringBuilder()
        text.codePoints().toArray().forEach { cp ->
            val key = Protocol.KeyEvent.newBuilder()
            if (cp in 32..126) key.keyCode = cp
            else key.setKeyString(String(Character.toChars(cp))).setInputStyle(Protocol.KeyEvent.InputStyle.AS_IS)
            committed.append(display(exchange(InputType.SEND_KEY) { this.key = key.build() }).committed)
        }
        return last.copy(committed = committed.toString())
    }

    fun backspace(): State {
        revision++
        return special(Protocol.KeyEvent.SpecialKey.BACKSPACE)
    }

    fun convert(): State = special(Protocol.KeyEvent.SpecialKey.SPACE)
    fun accept(): State {
        revision++
        return send(Action.SUBMIT)
    }
    fun reset(): State {
        revision++
        return send(Action.RESET_CONTEXT)
    }

    fun choose(candidate: Candidate): State {
        if (candidate.revision != revision) return unchanged()
        val now = last.candidates.firstOrNull { it == candidate }
            ?: last.candidates.firstOrNull { it.value == candidate.value } ?: return unchanged()
        val selected = display(exchange(InputType.SEND_COMMAND) {
            command = Protocol.SessionCommand.newBuilder().setType(Action.SUBMIT_CANDIDATE).setId(now.id).build()
        })
        if (selected.committed == now.value) return selected
        // Some live windows show corrected text while the underlying segment
        // IDs still index the original Mozc conversion. Honor the displayed chip.
        reset()
        return last.copy(committed = now.value, consumed = true)
    }

    fun callback(): State {
        val pending = nextCommand ?: return unchanged()
        return display(exchange(InputType.SEND_COMMAND) { command = pending })
    }

    private fun special(key: Protocol.KeyEvent.SpecialKey): State = display(exchange(InputType.SEND_KEY) {
        this.key = Protocol.KeyEvent.newBuilder().setSpecialKey(key).build()
    })

    private fun send(action: Action): State = display(exchange(InputType.SEND_COMMAND) {
        command = Protocol.SessionCommand.newBuilder().setType(action).build()
    })

    private fun unchanged() = last.copy(committed = "", consumed = false)

    private fun display(output: Protocol.Output): State {
        if (output.zenzLiveCorrectionApplied) EngineStats.corrections.incrementAndGet()
        val words = if (output.hasCandidateWindow()) output.candidateWindow.candidateList
            .filter { it.hasId() }.map { Candidate(it.id, it.value, revision) }
        else if (!output.liveConversion) output.allCandidateWords.candidatesList
            .filter { it.hasId() }.map { Candidate(it.id, it.value, revision) }
        else emptyList()
        nextCommand = output.callback.takeIf { it.hasSessionCommand() }?.sessionCommand
        val segments = output.preedit.segmentList
        last = State(segments.joinToString("") { it.value }, output.result.value,
            words.distinctBy { it.value }, nextCommand?.let { output.callback.delayMillisec },
            output.consumed, segments.joinToString("") { it.key.ifEmpty { it.value } },
            output.zenzLiveCorrectionApplied, output.zenzLiveCorrectionPending,
            (output.candidateWindow.hasFocusedIndex() && output.candidateWindow.category == Category.CONVERSION) ||
                segments.any { it.annotation == Protocol.Preedit.Segment.Annotation.HIGHLIGHT })
        return last
    }

    private fun exchange(type: InputType, configure: Protocol.Input.Builder.() -> Unit = {}): Protocol.Output {
        val input = Protocol.Input.newBuilder().setType(type).setId(session).setContext(environment).apply(configure)
        val command = Protocol.Command.newBuilder().setInput(input).build()
        EngineStats.commands.incrementAndGet()
        // JNI owns a process-wide SessionHandler. Old and new service workers
        // can briefly overlap during recreation, even with one worker per editor.
        val reply = synchronized(Mozc) { Mozc.evalCommand(command.toByteArray()) }
        return Protocol.Command.parseFrom(reply).output
    }

    fun releaseModel(): Unit = synchronized(Mozc) {
        if (modelReady) {
            Zenz.load(null)
            modelReady = false
            EngineStats.model = false
        }
    }

    override fun close() {
        if (session != 0L) {
            exchange(InputType.DELETE_SESSION)
            exchange(InputType.SYNC_DATA)
        }
        session = 0
        revision++
        nextCommand = null
        environment = Protocol.Context.getDefaultInstance()
        last = State()
    }
}
