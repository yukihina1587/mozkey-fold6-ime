package jp.mozkey.fold6

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

class DeviceChecks : Instrumentation() {
    private var upgrade = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        upgrade = arguments?.getString("upgrade") == "true"
        start()
    }

    override fun onStart() {
        val result = runCatching {
            var keyboard: Result<Unit>? = null
            runOnMainSync { keyboard = runCatching { KeyboardChecks.run(targetContext) } }
            keyboard!!.getOrThrow()
            SettingsChecks.run(targetContext)
            if (upgrade) {
                // This record is entered in beta 3 before installing the signed update.
                check(Options(targetContext).distance == 12) { "Beta 3 flick setting was lost" }
                check(Words.entries(targetContext).any { it.key == "foldtest" && it.value == "FoldUpgradeEntry" })
            }
            engineChecks()
            EngineChecks.run(targetContext)
        }
        val message = result.exceptionOrNull()?.stackTraceToString()
            ?: "PASS: keyboard, settings, dictionary, native kana/romaji conversion, candidate selection and model loading"
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("stream", message) })
    }

    private fun engineChecks() {
        Engine(targetContext).use { engine ->
            engine.start(privateMode = true, live = false, zenz = false)
            check(engine.type("か").preedit == "か")
            val kana = engine.type("い")
            check(kana.preedit == "かい") { "Kana composing text: ${kana.preedit}" }
            val choices = if (kana.candidates.any { it.value == "海" }) kana else engine.convert()
            val sea = choices.candidates.first { it.value == "海" }
            check(engine.choose(sea).committed == sea.value)

            engine.start(privateMode = true, live = false, zenz = false)
            val romaji = engine.type("nihon")
            val conversion = if (romaji.candidates.any { it.value == "日本" }) romaji else engine.convert()
            val japan = conversion.candidates.first { it.value == "日本" }
            check(engine.choose(japan).committed == japan.value)
            check(engine.choose(sea).committed.isEmpty())

            engine.start(privateMode = false, live = true, zenz = true)
            val model = File(targetContext.filesDir, "zenz/zenz-v3.2-small-Q5_K_M.gguf")
            check(model.isFile && Zenz.load(model.path)) { "Zenz model failed to initialize" }
        }
        val dataPath = "mozc/mozc.data"
        val actual = File(targetContext.filesDir, dataPath).inputStream().use(::sha256)
        val expected = targetContext.assets.open(dataPath).use(::sha256)
        check(actual.contentEquals(expected)) { "Private dictionary differs from the packaged dictionary" }
    }

    private fun sha256(input: InputStream): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n == -1) return digest.digest()
            digest.update(buf, 0, n)
        }
    }
}
