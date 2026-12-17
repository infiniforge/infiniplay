package com.infiniplay

import android.view.KeyEvent

/** Uses the Android aliases already translated by the PicoDrive keyboard adapter. */
internal fun sc3000KeyCode(id: String): Int {
    val key = id.removePrefix("key-")
    if (key.length == 1) {
        val char = key.single()
        if (char in 'a'..'z') return KeyEvent.KEYCODE_A + (char - 'a')
        if (char in '0'..'9') return KeyEvent.KEYCODE_0 + (char - '0')
    }
    return when (key) {
        "minus" -> KeyEvent.KEYCODE_MINUS
        "caret" -> KeyEvent.KEYCODE_EQUALS
        "sterling" -> KeyEvent.KEYCODE_GRAVE
        "at" -> KeyEvent.KEYCODE_BACKSLASH
        "left-bracket" -> KeyEvent.KEYCODE_LEFT_BRACKET
        "right-bracket" -> KeyEvent.KEYCODE_RIGHT_BRACKET
        "semicolon" -> KeyEvent.KEYCODE_SEMICOLON
        "colon" -> KeyEvent.KEYCODE_APOSTROPHE
        "comma" -> KeyEvent.KEYCODE_COMMA
        "period" -> KeyEvent.KEYCODE_PERIOD
        "slash" -> KeyEvent.KEYCODE_SLASH
        "unmarked" -> KeyEvent.KEYCODE_ALT_LEFT
        "control" -> KeyEvent.KEYCODE_CTRL_LEFT
        "shift-left" -> KeyEvent.KEYCODE_SHIFT_LEFT
        "shift-right" -> KeyEvent.KEYCODE_SHIFT_RIGHT
        "carriage-return" -> KeyEvent.KEYCODE_ENTER
        "graph" -> KeyEvent.KEYCODE_MOVE_END
        "eng-diers" -> KeyEvent.KEYCODE_PAGE_UP
        "space" -> KeyEvent.KEYCODE_SPACE
        "home-clear" -> KeyEvent.KEYCODE_HOME
        "delete" -> KeyEvent.KEYCODE_DEL
        "break" -> KeyEvent.KEYCODE_ESCAPE
        "cursor-up" -> KeyEvent.KEYCODE_DPAD_UP
        "cursor-left" -> KeyEvent.KEYCODE_DPAD_LEFT
        "cursor-right" -> KeyEvent.KEYCODE_DPAD_RIGHT
        "cursor-down" -> KeyEvent.KEYCODE_DPAD_DOWN
        else -> error("No SC-3000 keyboard input for $id")
    }
}
