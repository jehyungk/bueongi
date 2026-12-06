package local.underline.phoneai

import android.view.KeyEvent

/** 3.3: hardware keyboard on the talk screen (see TalkActivity.onKeyUp for the official lines). Pure, JVM-tested. */
object Keys {
    enum class Act { TALK, STOP, TYPE, COPY, PASTE, BIGGER, SMALLER }

    /** Ctrl shortcuts (Tier 2 Keyboard_Shortcuts "copy, paste …", Content_Zoom with Ctrl): copy the last answer,
     *  paste into the typing row, make the caption text bigger or smaller. */
    fun ctrl(keyCode: Int): Act? = when (keyCode) {
        KeyEvent.KEYCODE_C -> Act.COPY
        KeyEvent.KEYCODE_V -> Act.PASTE
        KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> Act.BIGGER
        KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> Act.SMALLER
        else -> null
    }

    /** Caption text size after one zoom step, kept between 14 and 32 sp. */
    fun zoom(sp: Float, bigger: Boolean): Float = (sp + if (bigger) 2f else -2f).coerceIn(14f, 32f)

    fun action(keyCode: Int, modifier: Boolean): Act? = if (modifier) null else when (keyCode) {
        KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Act.TALK
        KeyEvent.KEYCODE_ESCAPE -> Act.STOP
        KeyEvent.KEYCODE_SLASH -> Act.TYPE
        else -> null
    }
}
