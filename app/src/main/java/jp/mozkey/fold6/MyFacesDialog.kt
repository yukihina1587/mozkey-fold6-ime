package jp.mozkey.fold6

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import java.io.IOException

private const val BYTE_ORDER_MARK = 0xFEFF.toChar()

private object MyFacesLimits {
    /** Larger files are almost certainly not a kaomoji list. */
    const val MAX_FILE_BYTES = 512 * 1024
    const val MIN_LINES = 6
    const val MAX_LINES = 12
    const val PADDING = 20
    const val TOP_PADDING = 8
}

/** Edit the user's own kaomoji, one per line, or pick a text file to add from. */
internal fun SettingsActivity.myFacesDialog(options: Options, requestCode: Int) {
    val input = EditText(this).apply {
        setText(options.customFaces.joinToString("\n"))
        hint = "1行に1つずつ（例：(｀・ω・´)ゞ）"
        gravity = Gravity.TOP or Gravity.START
        minLines = MyFacesLimits.MIN_LINES
        maxLines = MyFacesLimits.MAX_LINES
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    val box = FrameLayout(this).apply {
        setPadding(dp(MyFacesLimits.PADDING), dp(MyFacesLimits.TOP_PADDING), dp(MyFacesLimits.PADDING), 0)
        addView(input)
    }
    AlertDialog.Builder(this)
        .setTitle("マイ顔文字")
        .setMessage("キーボードの「顔文字」→「マイ」に表示します。1行に1つずつ書いてください（最大 ${Options.MAX_CUSTOM_FACES} 個）。")
        .setView(box)
        .setPositiveButton("保存") { _, _ -> message("${options.saveCustomFaces(input.text.lines())} 個の顔文字を保存しました") }
        .setNeutralButton("ファイルから追加") { _, _ -> pickFacesFile(requestCode) }
        .setNegativeButton("キャンセル", null)
        .show()
}

private fun SettingsActivity.pickFacesFile(requestCode: Int) {
    val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/*")
    try {
        @Suppress("DEPRECATION")
        startActivityForResult(picker, requestCode)
    } catch (_: ActivityNotFoundException) {
        message("端末にファイルを選べるアプリが見つかりません")
    }
}

/** Add the lines of the text file at [uri] to the user's kaomoji and say how many were new. */
internal fun SettingsActivity.importFaces(uri: Uri, options: Options): String {
    val text = try {
        contentResolver.openInputStream(uri)?.use { stream ->
            val buffer = ByteArray(MyFacesLimits.MAX_FILE_BYTES + 1)
            var size = 0
            while (size < buffer.size) {
                val read = stream.read(buffer, size, buffer.size - size)
                if (read < 0) break
                size += read
            }
            if (size > MyFacesLimits.MAX_FILE_BYTES) return "ファイルが大きすぎます（512 KB まで）"
            String(buffer, 0, size, Charsets.UTF_8)
        } ?: return "ファイルを開けませんでした"
    } catch (_: IOException) {
        return "ファイルを読み込めませんでした"
    } catch (_: SecurityException) {
        return "ファイルを読み込む許可がありません"
    }
    val before = options.customFaces
    val total = options.saveCustomFaces(before + text.removePrefix(BYTE_ORDER_MARK.toString()).lines())
    return "${total - before.size} 個の顔文字を追加しました（合計 $total 個）"
}
