package jp.mozkey.fold6

import android.content.Context
import android.os.SystemClock

object EngineChecks {
    /** Exercises Mozkey's delayed callback, its C++ worker, and real GGUF inference together. */
    fun run(context: Context) {
        Engine(context).use { engine ->
            engine.start(privateMode = false, live = true, zenz = true, zenzTimeout = 3000)
            val before = Zenz.completions()
            try {
                for (phrase in listOf("きょうはいいてんきですね", "わたしはとうきょうにいきます")) {
                    var state = engine.type(phrase)
                    val deadline = SystemClock.elapsedRealtime() + 10000
                    while (state.callbackDelayMs != null && SystemClock.elapsedRealtime() < deadline) {
                        SystemClock.sleep(state.callbackDelayMs!!.toLong().coerceAtMost(3000))
                        state = engine.callback()
                    }
                    engine.reset()
                    if (Zenz.completions() > before) break
                }
                check(Zenz.completions() > before) { "Live callback did not complete Zenz inference" }
            } finally {
                engine.reset()
                engine.releaseModel()
            }
        }
    }
}
