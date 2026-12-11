package jp.mozkey.fold6

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Wraps the key preview so an operation key can be picked up and dropped on another one.
 * The drag starts as soon as the finger moves on a key (no long press), the key follows the finger
 * slightly above it, and the place it will land on is outlined in the accent colour.
 * Plain taps still reach the keys, so tap-to-swap keeps working.
 */
internal class KeyDragHost(context: Context, private val palette: KeyColors,
                           private val drop: (ControlCell, ControlCell) -> Unit) : FrameLayout(context) {
    private val targets = mutableListOf<Pair<View, ControlCell>>()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var source: Pair<View, ControlCell>? = null
    private var hover: Pair<View, ControlCell>? = null
    private var dragging = false
    private var ghost: BitmapDrawable? = null
    private val outline = GradientDrawable().apply {
        cornerRadius = context.px(OUTLINE_CORNER).toFloat()
        setColor(Color.argb(OUTLINE_FILL_ALPHA, Color.red(palette.accent), Color.green(palette.accent), Color.blue(palette.accent)))
        setStroke(context.px(OUTLINE_STROKE), palette.accent)
    }

    /** Called by the preview for every operation key it draws. */
    fun register(view: View, cell: ControlCell) {
        targets += view to cell
    }

    /** Forget keys from an earlier drawing. */
    fun clearTargets() {
        targets.clear()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                source = targetAt(event.x, event.y)
                // A finger that lands on an operation key belongs to the key, not to the dialog's scrolling.
                if (source != null) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (!dragging && source != null && moved(event)) begin(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!dragging) source = null
        }
        return dragging
    }

    /** Also reached when the key under the finger does not take touches itself. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> when {
                dragging -> follow(event)
                source != null && moved(event) -> begin(event)
            }
            MotionEvent.ACTION_UP -> if (dragging) finish(dropped = true) else source = null
            MotionEvent.ACTION_CANCEL -> if (dragging) finish(dropped = false) else source = null
        }
        return dragging || source != null
    }

    private fun begin(event: MotionEvent) {
        val picked = source ?: return
        dragging = true
        parent?.requestDisallowInterceptTouchEvent(true)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        ghost = snapshot(picked.first)?.also(overlay::add)
        picked.first.alpha = SOURCE_ALPHA
        follow(event)
    }

    private fun follow(event: MotionEvent) {
        val picked = source ?: return
        val image = ghost
        if (image != null) {
            val width = (picked.first.width * GHOST_SCALE).roundToInt()
            val height = (picked.first.height * GHOST_SCALE).roundToInt()
            // Keep the key above the finger so the finger does not hide what is being moved.
            val left = event.x.roundToInt() - width / 2
            val top = event.y.roundToInt() - height - context.px(GHOST_LIFT)
            image.setBounds(left, top, left + width, top + height)
        }
        val under = targetAt(event.x, event.y)?.takeIf { it.second != picked.second }
        if (under?.second != hover?.second) {
            hover = under
            overlay.remove(outline)
            if (under != null) {
                outline.bounds = boundsInHost(under.first)
                overlay.add(outline)
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        invalidate()
    }

    private fun finish(dropped: Boolean) {
        val picked = source
        val landing = hover
        ghost?.let(overlay::remove)
        overlay.remove(outline)
        picked?.first?.alpha = 1f
        ghost = null
        hover = null
        source = null
        dragging = false
        if (dropped && picked != null && landing != null) drop(picked.second, landing.second)
    }

    private fun moved(event: MotionEvent) = hypot(event.x - downX, event.y - downY) > slop

    /** Coordinates are this view's own, so scrolling parents and an unattached view both work. */
    private fun targetAt(x: Float, y: Float): Pair<View, ControlCell>? = targets.firstOrNull { (view, _) ->
        view.visibility == View.VISIBLE && view.width > 0 && boundsInHost(view).contains(x.roundToInt(), y.roundToInt())
    }

    private fun boundsInHost(view: View): Rect = Rect(0, 0, view.width, view.height).also {
        if (view.parent != null) offsetDescendantRectToMyCoords(view, it)
    }

    private fun snapshot(view: View): BitmapDrawable? {
        if (view.width <= 0 || view.height <= 0) return null
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return BitmapDrawable(resources, bitmap).apply { alpha = GHOST_ALPHA }
    }

    private companion object {
        const val GHOST_SCALE = 1.15f
        const val GHOST_ALPHA = 230
        const val GHOST_LIFT = 12
        const val SOURCE_ALPHA = .3f
        const val OUTLINE_CORNER = 8
        const val OUTLINE_STROKE = 3
        const val OUTLINE_FILL_ALPHA = 0x40
    }
}
