package jp.mozkey.fold6

import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.IOException

/** Worker-thread store. Four columns are compatible with the existing on-device dictionary of choices. */
internal class SuggestionsHistory(directory: File) {
    private data class Record(val query: String, val value: String, val count: Int, val last: Long)
    private val file = AtomicFile(File(directory, "phrase_history.tsv"))
    private val entries by lazy {
        val loaded = mutableMapOf<Pair<String, String>, Record>()
        if (file.baseFile.isFile) try {
            file.openRead().bufferedReader().useLines { lines -> lines.forEach { line ->
                val fields = line.split('\t')
                if (fields.size == 4) {
                    val query = unescape(fields[0])
                    val value = unescape(fields[1])
                    val count = fields[2].toIntOrNull()
                    val time = fields[3].toLongOrNull()
                    if (count != null && time != null && query.isNotEmpty() && value.isNotEmpty())
                        loaded[query to value] = Record(query, value, count, time)
                }
            } }
        } catch (_: IOException) { Log.w("FoldIme", "フレーズ履歴を読み込めません") }
        loaded
    }
    fun candidates(query: String): List<String> = if (query.isEmpty()) emptyList() else
        entries.values.asSequence().filter { it.query.startsWith(query) && it.value != query }
            .sortedWith(compareByDescending<Record> { it.count }.thenByDescending { it.last })
            .map { it.value }.distinct().take(3).toList()

    fun learn(query: String, value: String) {
        if (query.length !in 2..128 || value.length !in 2..256 || query == value) return
        val key = query to value
        entries[key] = Record(query, value, (entries[key]?.count ?: 0).coerceAtMost(Int.MAX_VALUE - 1) + 1,
            System.currentTimeMillis())
        if (entries.size > 1000) entries.values.minByOrNull { it.last }?.let { entries.remove(it.query to it.value) }
        try {
            val stream = file.startWrite()
            try {
                val writer = stream.bufferedWriter()
                for (record in entries.values) {
                    writer.append(escape(record.query)).append('\t').append(escape(record.value)).append('\t')
                        .append(record.count.toString()).append('\t').append(record.last.toString()).append('\n')
                }
                writer.flush()
                file.finishWrite(stream)
            } catch (failure: IOException) {
                file.failWrite(stream)
                throw failure
            }
        } catch (_: IOException) { Log.w("FoldIme", "フレーズ履歴を保存できません") }
    }
    private fun escape(text: String): String = text.replace("\\", "\\\\").replace("\t", "\\t")
        .replace("\n", "\\n").replace("\r", "\\r")
    private fun unescape(text: String): String {
        val result = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c == '\\' && i < text.length) result.append(when (val n = text[i++]) {
                't' -> '\t'
                'n' -> '\n'
                'r' -> '\r'
                else -> n
            }) else result.append(c)
        }
        return result.toString()
    }
}
