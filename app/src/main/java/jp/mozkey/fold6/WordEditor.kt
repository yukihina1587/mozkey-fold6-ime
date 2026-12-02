package jp.mozkey.fold6

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.util.AtomicFile
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionary
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.SecureRandom
import java.text.Normalizer

internal object Words {
    private fun target(context: Context) = AtomicFile(File(context.filesDir, "profile/user_dictionary.db"))

    private fun read(file: AtomicFile): UserDictionaryStorage = try {
        file.openRead().use { UserDictionaryStorage.parseFrom(it) }
    } catch (missing: FileNotFoundException) {
        if (file.baseFile.exists()) throw missing
        UserDictionaryStorage.getDefaultInstance()
    }

    @Synchronized
    fun entries(context: Context): List<UserDictionary.Entry> =
        read(target(context)).dictionariesList.firstOrNull { it.name == "Mozkey" }?.entriesList.orEmpty()

    // Re-read before mutation and check the exact prior record, including fields that
    // this editor doesn't display. This preserves other dictionaries and concurrent edits.
    @Synchronized
    fun update(context: Context, index: Int, expected: UserDictionary.Entry?, replacement: UserDictionary.Entry?) {
        val file = target(context)
        val storage = read(file).toBuilder()
        val dictionaryIndex = storage.dictionariesList.indexOfFirst { it.name == "Mozkey" }
        val dictionary = if (dictionaryIndex < 0) {
            val ids = storage.dictionariesList.map { it.id }.toSet()
            val random = SecureRandom()
            val id = generateSequence { random.nextLong() }.first { it != 0L && it !in ids }
            UserDictionary.newBuilder().setId(id).setName("Mozkey")
        } else storage.getDictionaries(dictionaryIndex).toBuilder()

        if (expected != null && dictionary.entriesList.getOrNull(index) != expected) throw IOException("辞書が更新されました。開き直してください。")
        when {
            replacement == null && expected != null -> dictionary.removeEntries(index)
            replacement == null -> return
            expected == null -> dictionary.addEntries(replacement)
            else -> dictionary.setEntries(index, replacement)
        }
        if (dictionaryIndex < 0) storage.addDictionaries(dictionary) else storage.setDictionaries(dictionaryIndex, dictionary)
        val stream = file.startWrite()
        try {
            storage.build().writeTo(stream)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        val options = Options(context)
        options.prefs.edit().putInt("dictionary_generation", options.dictionaryGeneration + 1).apply()
    }

    fun normalize(input: String): String {
        val s = Normalizer.normalize(input.trim(), Normalizer.Form.NFKC)
        return s.map { if (it in 'ァ'..'ヶ') it - 0x60 else it }.joinToString("")
    }

    fun error(reading: String, word: String): String? = when {
        reading.isEmpty() -> "よみを入力してください"
        reading.any { it !in '!'..'~' && it !in 'ぁ'..'ゖ' && it !in "゛゜・ー、。「」『』〜" } -> "よみにはかな・英数字・記号を使えます"
        word.isBlank() || word.any(Char::isISOControl) -> "単語は空白や制御文字だけにせず、改行は取り除いてください"
        word.toByteArray().size > 300 || reading.toByteArray().size > 300 -> "よみと単語はそれぞれ UTF-8 で300バイトまでです"
        else -> null
    }
}

internal class WordEditor(private val activity: SettingsActivity) {
    private val posLabels = listOf(
        "品詞なし", "名詞", "短縮よみ", "サジェストのみ", "固有名詞", "人名", "姓", "名", "組織", "地名",
        "名詞サ変", "名詞形動", "数", "アルファベット", "記号", "顔文字", "副詞", "連体詞", "接続詞", "感動詞",
        "接頭語", "助数詞", "接尾一般", "接尾人名", "接尾地名", "動詞ワ行五段", "動詞カ行五段", "動詞サ行五段",
        "動詞タ行五段", "動詞ナ行五段", "動詞マ行五段", "動詞ラ行五段", "動詞ガ行五段", "動詞バ行五段", "動詞ハ行四段",
        "動詞一段", "動詞カ変", "動詞サ変", "動詞ザ変", "動詞ラ変", "形容詞", "終助詞", "句読点", "独立語", "抑制単語"
    )

    fun open() {
        val entries = try { Words.entries(activity) } catch (_: IOException) {
            activity.message("ユーザー辞書を読み込めませんでした。元のファイルは保持されています。")
            return
        }
        val dialog = AlertDialog.Builder(activity).setTitle("ユーザー辞書").setPositiveButton("単語を追加") { _, _ -> edit(-1, null) }
            .setNegativeButton("閉じる", null)
        if (entries.isEmpty()) dialog.setMessage("よみと単語を登録すると、次の入力から変換に使えます。")
        else dialog.setItems(entries.map { "${it.key}　　${it.value}" }.toTypedArray()) { _, i -> edit(i, entries[i]) }
        dialog.show()
    }

    private fun edit(index: Int, old: UserDictionary.Entry?) {
        val form = activity.dialogColumn()
        fun field(caption: String, initial: String?): EditText {
            form.addView(TextView(activity).apply { text = caption })
            return EditText(activity).apply {
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT
                contentDescription = caption
                setText(initial.orEmpty())
                form.addView(this)
            }
        }
        val reading = field("よみ", old?.key)
        val word = field("単語", old?.value)
        form.addView(TextView(activity).apply { text = "品詞" })
        val pos = Spinner(activity).apply {
            contentDescription = "品詞"
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, posLabels)
            setSelection(old?.pos?.number?.coerceIn(posLabels.indices) ?: UserDictionary.PosType.NOUN.number)
        }
        form.addView(pos)
        val prompt = AlertDialog.Builder(activity).setView(activity.scroll(form)).setTitle(if (old == null) "単語を追加" else "単語を編集")
            .setPositiveButton("保存", null).setNegativeButton("戻る") { _, _ -> open() }
        if (old != null) prompt.setNeutralButton("削除") { _, _ ->
            AlertDialog.Builder(activity).setTitle("この単語を削除しますか？").setMessage(old.value)
                .setPositiveButton("削除") { _, _ -> write(index, old, null); open() }
                .setNegativeButton("キャンセル") { _, _ -> edit(index, old) }.show()
        }
        val dialog = prompt.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val kana = Words.normalize(reading.text.toString())
            val value = word.text.toString()
            val problem = Words.error(kana, value)
            if (problem != null) {
                activity.message(problem)
                return@setOnClickListener
            }
            val item = (old?.toBuilder() ?: UserDictionary.Entry.newBuilder()).setKey(kana).setValue(value)
                .setPos(UserDictionary.PosType.forNumber(pos.selectedItemPosition)).build()
            if (write(index, old, item)) { dialog.dismiss(); open() }
        }
    }

    private fun write(index: Int, old: UserDictionary.Entry?, value: UserDictionary.Entry?): Boolean = try {
        Words.update(activity, index, old, value)
        true
    } catch (_: IOException) {
        activity.message("辞書を保存できませんでした。辞書を開き直してもう一度お試しください。")
        false
    }
}
