package jp.mozkey.fold6

import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.InputConnection

internal enum class EditAction(val label: String, val keyCode: Int = 0, val menuId: Int = 0) {
    LEFT("←", KeyEvent.KEYCODE_DPAD_LEFT), UP("↑", KeyEvent.KEYCODE_DPAD_UP),
    DOWN("↓", KeyEvent.KEYCODE_DPAD_DOWN), RIGHT("→", KeyEvent.KEYCODE_DPAD_RIGHT),
    SELECT_ALL("全選択", menuId = android.R.id.selectAll), COPY("コピー", menuId = android.R.id.copy),
    CUT("切り取り", menuId = android.R.id.cut), PASTE("貼り付け", menuId = android.R.id.paste);

    fun perform(ic: InputConnection, extend: Boolean, steps: Int) {
        if (menuId != 0) {
            ic.performContextMenuAction(menuId)
            return
        }
        val meta = if (extend) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        fun send(code: Int, action: Int, state: Int) {
            val now = SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, action, code, 0, state, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE))
        }
        if (extend) send(KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.ACTION_DOWN, meta)
        try {
            repeat(steps.coerceIn(1, 64)) {
                send(keyCode, KeyEvent.ACTION_DOWN, meta)
                send(keyCode, KeyEvent.ACTION_UP, meta)
            }
        } finally {
            if (extend) send(KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.ACTION_UP, 0)
        }
    }
}
