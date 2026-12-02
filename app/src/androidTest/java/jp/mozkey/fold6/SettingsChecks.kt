package jp.mozkey.fold6

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionary
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage
import java.io.File
import java.io.IOException

object SettingsChecks {
    fun run(target: Context) {
        val name = "fold6-test-${SystemClock.elapsedRealtimeNanos()}"
        val sandbox = File(target.cacheDir, name).apply { check(mkdir()) }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = sandbox
            override fun getSharedPreferences(file: String, mode: Int) = target.getSharedPreferences("$name-$file", mode)
        }
        try {
            val options = Options(context)
            options.prefs.edit().putString("left_panel_mode", "LATIN_FLICK")
                .putString("right_panel_mode", "ALPHABET").putString("kana_layout", "qwerty")
                .putInt("split_gap_dp", 20).putString("space_flick_2", "→").commit()
            check(options.left == Panel.LATIN_FLICK && options.right == Panel.ALPHABET && options.cover == Panel.KANA_QWERTY)
            check(options.gap == 20 && options.shortcuts == listOf("_", "@", "→", "/"))
            val colors = KeyColors(0xFF001122.toInt(), 0xFFABCDEF.toInt(), 0xFF987654.toInt())
            options.saveColors(colors)
            check(Options(context).palette() == colors)
            options.favorite("⭐")
            repeat(30) { options.remember(it.toString()) }
            check(options.recent.size == 24 && options.recent.first() == "29")
            options.privateMode = true
            options.remember("秘密")
            check("秘密" !in options.recent)
            options.expressionHistory = false
            check(options.recent.isEmpty() && options.favorites == listOf("⭐"))
            dictionary(context)
        } finally {
            target.deleteSharedPreferences("$name-mozkey")
            sandbox.deleteRecursively()
        }
    }

    private fun dictionary(context: Context) {
        val old = UserDictionary.Entry.newBuilder().setKey("ふぉるど").setValue("Fold").setComment("kept").build()
        val external = UserDictionary.newBuilder().setId(100).setName("別の辞書").addEntries(old).build()
        val local = UserDictionary.newBuilder().setId(200).setName("Mozkey").addEntries(old).build()
        val file = File(context.filesDir, "profile/user_dictionary.db")
        file.parentFile!!.mkdirs()
        file.writeBytes(UserDictionaryStorage.newBuilder().addDictionaries(external).addDictionaries(local).build().toByteArray())
        check(Words.entries(context) == listOf(old))
        val edited = old.toBuilder().setValue("Fold6").build()
        Words.update(context, 0, old, edited)
        check(Words.entries(context).single().comment == "kept")
        check(UserDictionaryStorage.parseFrom(file.readBytes()).getDictionaries(0) == external)
        try { Words.update(context, 0, old, null); error("stale edit accepted") } catch (_: IOException) { }
        check(Options(context).dictionaryGeneration == 1)
        val key = Words.normalize(" Ｆｏｌｄ６テスト ")
        check(key == "Fold6てすと" && Words.error(key, "Fold6 テスト") == null)
        check(Words.error("読", "語") != null && Words.error("よみ", "a\nb") != null)
        Words.update(context, 0, edited, null)
        check(Words.entries(context).isEmpty())
        Words.update(context, -1, null, edited)
        check(Words.entries(context) == listOf(edited))
    }
}
