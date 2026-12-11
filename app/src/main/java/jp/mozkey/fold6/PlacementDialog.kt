package jp.mozkey.fold6

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.min

internal class PlacementDialog(private val activity: Activity, private val options: Options) {
    private var draft = options.placement
    private val sliders = mutableListOf<() -> Unit>()
    private val preview = object : View(activity) {
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val palette = options.palette()
            val config = resources.configuration
            val innerWidth = if (min(config.screenWidthDp, config.screenHeightDp) >= options.splitThreshold)
                config.screenWidthDp else 700
            val maxHeight = if (min(config.screenWidthDp, config.screenHeightDp) >= options.splitThreshold)
                (config.screenHeightDp * .49).toInt().coerceAtLeast(118) else 380
            val normal = if (config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) 178 else 216
            val base = (normal * options.heightPercent / 100).coerceIn(110, maxHeight)
            val bounds = draft.position(innerWidth, base, maxHeight, options.dock)
            val scale = min(width.toFloat() / innerWidth, height.toFloat() / min(maxHeight, base + 72))
            canvas.save()
            canvas.translate((width - innerWidth * scale) / 2f, height - bounds.height * scale)
            canvas.scale(scale, scale)
            ink.color = palette.background
            canvas.drawRect(0f, -72f, innerWidth.toFloat(), bounds.height.toFloat(), ink)
            fun drawPane(rect: PaneBounds, label: String) {
                ink.color = palette.accent
                canvas.drawRoundRect(rect.x.toFloat(), rect.y.toFloat(), (rect.x + rect.width).toFloat(),
                    (rect.y + rect.height).toFloat(), 8f, 8f, ink)
                ink.color = palette.accentText
                ink.textSize = 30f
                ink.textAlign = Paint.Align.CENTER
                canvas.drawText(label, rect.x + rect.width / 2f,
                    rect.y + (rect.height - ink.ascent() - ink.descent()) / 2f, ink)
            }
            if (options.dock != Dock.RIGHT) drawPane(bounds.left, "左")
            if (options.dock != Dock.LEFT) drawPane(bounds.right, "右")
            canvas.restore()
        }
    }

    fun show() {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.px(14), 0, activity.px(14), 0)
        }
        body.addView(preview, LinearLayout.LayoutParams(-1, activity.px(90)))
        val fields = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        body.addView(ScrollView(activity).apply { addView(fields) },
            LinearLayout.LayoutParams(-1, -2, 1f))
        fun slider(title: String, range: IntRange, unit: String, get: () -> Int, change: (Int) -> Unit) {
            val label = TextView(activity).apply { gravity = Gravity.CENTER_VERTICAL }
            val bar = SeekBar(activity).apply { max = range.last - range.first; contentDescription = title }
            fields.addView(label)
            fields.addView(bar, LinearLayout.LayoutParams(-1, activity.px(38)))
            fun refresh() { label.text = "$title　${get()} $unit"; bar.progress = get() - range.first }
            sliders += ::refresh
            refresh()
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(view: SeekBar) {}
                override fun onStopTrackingTouch(view: SeekBar) {}
                override fun onProgressChanged(view: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) { change(value + range.first); refresh(); preview.invalidate() }
                }
            })
        }
        slider("中央の間隔", 0..144, "dp", { draft.gap }) { draft = draft.copy(gap = it) }
        slider("左側に割り当てる幅", 35..65, "%", { draft.share }) { draft = draft.copy(share = it) }
        for (left in listOf(true, false)) {
            fun pane() = if (left) draft.left else draft.right
            fun update(p: PanePlacement) { draft = if (left) draft.copy(left = p) else draft.copy(right = p) }
            val side = if (left) "左" else "右"
            slider(side + "のキー面の幅", 55..100, "%", { pane().width }) { update(pane().copy(width = it)) }
            slider(side + "端からの距離", 0..96, "dp", { pane().inset }) { update(pane().copy(inset = it)) }
            slider(side + "の下端からの距離", 0..72, "dp", { pane().lift }) { update(pane().copy(lift = it)) }
        }
        val dialog = AlertDialog.Builder(activity).setTitle("左右の位置と大きさ").setView(body)
            .setPositiveButton("保存") { _, _ -> options.placement = draft }
            .setNeutralButton("初期値", null).setNegativeButton("キャンセル", null).show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            draft = SplitPlacement()
            sliders.forEach { it() }
            preview.invalidate()
        }
    }
}
