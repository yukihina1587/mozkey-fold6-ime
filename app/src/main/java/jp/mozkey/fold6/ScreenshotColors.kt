package jp.mozkey.fold6

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.IOException
import kotlin.math.roundToInt

internal class ScreenshotColors(private val activity: SettingsActivity, private val options: Options) {
    fun load(uri: Uri) {
        Thread({
            val bitmap = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(activity.contentResolver, uri)) { decoder, info, _ ->
                    val size = info.size
                    val scale = minOf(1f, 1400f / maxOf(size.width, size.height))
                    decoder.setTargetSize((size.width * scale).roundToInt().coerceAtLeast(1), (size.height * scale).roundToInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }.also { it.density = Bitmap.DENSITY_NONE }
            } catch (_: IOException) { null }
            catch (_: SecurityException) { null }
            catch (_: IllegalArgumentException) { null }

            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (bitmap == null) activity.message("画像を読み込めませんでした。スクリーンショットを選び直してください。")
                else sample(bitmap)
            }
        }, "fold6-theme-image").start()
    }

    private fun sample(bitmap: Bitmap) {
        val view = activity.dialogColumn()
        val prompt = TextView(activity).apply { textSize = 17f }
        view.addView(prompt)
        val picture = ImageView(activity).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "キーボード画像。案内された場所をタップして色を選びます。"
        }
        val maxHeight = (activity.resources.displayMetrics.heightPixels * 0.42f).roundToInt()
        view.addView(picture, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight))
        val sample = TextView(activity).apply { setPadding(0, activity.dp(8), 0, 0) }
        view.addView(sample)
        val colors = mutableListOf<Int>()
        val captions = listOf("背景", "通常キー", "確定キー")
        val dialog = AlertDialog.Builder(activity).setTitle("画像から配色を取り込む").setView(activity.scroll(view))
            .setPositiveButton("適用", null).setNeutralButton("選び直す", null).setNegativeButton("キャンセル", null).show()
        fun update() {
            prompt.text = if (colors.size < 3) "${captions[colors.size]}の色をタップしてください" else "選んだ3色を確認してください"
            sample.text = colors.mapIndexed { i, color -> "${captions[i]}　#%06X".format(color and 0xFFFFFF) }.joinToString("　")
            if (colors.isNotEmpty()) {
                sample.setBackgroundColor(colors.last())
                sample.setTextColor(if (Color.luminance(colors.last()) > .179f) Color.BLACK else Color.WHITE)
            } else sample.setBackgroundColor(Color.TRANSPARENT)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = colors.size == 3
        }
        update()
        picture.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP && colors.size < 3) {
                val inverse = Matrix()
                if (!picture.imageMatrix.invert(inverse)) return@setOnTouchListener false
                val point = floatArrayOf(event.x, event.y)
                inverse.mapPoints(point)
                if (point[0] >= 0f && point[0] < bitmap.width && point[1] >= 0f && point[1] < bitmap.height) {
                    val color = bitmap.getPixel(point[0].toInt(), point[1].toInt())
                    if (Color.alpha(color) < 255) activity.message("透明な部分を避けて、キーの色を選んでください")
                    else { colors.add(color); update() }
                }
                v.performClick()
            }
            true
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { colors.clear(); update() }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (colors.size == 3) {
                options.saveColors(KeyColors(colors[0], colors[1], colors[2]))
                dialog.dismiss()
            }
        }
    }
}
