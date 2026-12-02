package jp.mozkey.fold6

import android.content.Context
import android.os.SystemClock

object EngineChecks {
    /** Exercises Mozkey's delayed callback, its C++ worker, and real GGUF inference together. */
    fun run(context: Context) {
        val timeoutMs = 3000
        Engine(context).use { engine ->
            engine.start(privateMode = false, live = true, zenz = true, zenzTimeout = timeoutMs)
            val before = Zenz.completions()
            var callbacks = 0
            try {
                for (phrase in listOf("いいてんきですね", "わたしはとうきょうにいきます")) {
                    var state = engine.type(phrase)
                    val deadline = SystemClock.elapsedRealtime() + 10000
                    while (state.callbackDelayMs != null && SystemClock.elapsedRealtime() < deadline) {
                        SystemClock.sleep(state.callbackDelayMs!!.toLong().coerceAtMost(3000))
                        state = engine.callback()
                        callbacks++
                    }
                    engine.reset()
                    if (Zenz.completions() > before) break
                }
                check(Zenz.lastBudgetMs() == timeoutMs) {
                    "Expected a ${timeoutMs}ms inference budget, received ${Zenz.lastBudgetMs()}ms ($callbacks callbacks)"
                }
                check(Zenz.completions() > before) { "Zenz inference did not complete ($callbacks callbacks)" }
            } finally {
                engine.reset()
                engine.releaseModel()
            }
        }
    }
}
