package com.infiniplay

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Button
import android.widget.LinearLayout

/** Compact multi-touch keyboard for computer peripherals and console expansion keyboards. */
internal class VirtualKeyboardView(
    context: Context,
    private val send: (action: Int, keyCode: Int) -> Unit,
) : LinearLayout(context) {
    private data class Key(val label: String, val code: Int, val weight: Float = 1f)
    private val activePointers = mutableMapOf<String, Int>()
    private val owners = mutableMapOf<Int, MutableSet<String>>()

    init {
        orientation = VERTICAL
        setPadding(dp(4), dp(3), dp(4), dp(3))
        background = GradientDrawable().apply {
            setColor(0xe6151922.toInt())
            cornerRadius = dp(9).toFloat()
            setStroke(dp(1), 0x663c4655)
        }
        val rows = listOf(
            (1..8).map { key("F$it", KeyEvent.KEYCODE_F1 + it - 1) },
            listOf(
                key("Esc", KeyEvent.KEYCODE_ESCAPE, .9f),
                *"1234567890".map { key(it.toString(), KeyEvent.KEYCODE_0 + it.digitToInt()) }.toTypedArray(),
                key("-", KeyEvent.KEYCODE_MINUS),
                key("=", KeyEvent.KEYCODE_EQUALS),
                key("⌫", KeyEvent.KEYCODE_DEL, 1.35f),
            ),
            "QWERTYUIOP".map { key(it.toString(), letterCode(it)) } + listOf(
                key("[", KeyEvent.KEYCODE_LEFT_BRACKET),
                key("]", KeyEvent.KEYCODE_RIGHT_BRACKET),
            ),
            listOf(key("↵", KeyEvent.KEYCODE_ENTER, 1.35f)) +
                "ASDFGHJKL".map { key(it.toString(), letterCode(it)) } + listOf(
                    key(";", KeyEvent.KEYCODE_SEMICOLON),
                    key("'", KeyEvent.KEYCODE_APOSTROPHE),
                ),
            listOf(key("⇧", KeyEvent.KEYCODE_SHIFT_LEFT, 1.45f)) +
                "ZXCVBNM".map { key(it.toString(), letterCode(it)) } + listOf(
                    key(",", KeyEvent.KEYCODE_COMMA),
                    key(".", KeyEvent.KEYCODE_PERIOD),
                    key("/", KeyEvent.KEYCODE_SLASH),
                    key("⇧", KeyEvent.KEYCODE_SHIFT_RIGHT, 1.45f),
                ),
            listOf(
                key("Ctrl", KeyEvent.KEYCODE_CTRL_LEFT, 1.15f),
                key("Alt", KeyEvent.KEYCODE_ALT_LEFT, 1.05f),
                key("Home", KeyEvent.KEYCODE_HOME, 1.1f),
                key("Graph", KeyEvent.KEYCODE_MOVE_END, 1.1f),
                key("Kana", KeyEvent.KEYCODE_PAGE_UP, 1.05f),
                key("Space", KeyEvent.KEYCODE_SPACE, 3.4f),
                key("←", KeyEvent.KEYCODE_DPAD_LEFT),
                key("↓", KeyEvent.KEYCODE_DPAD_DOWN),
                key("↑", KeyEvent.KEYCODE_DPAD_UP),
                key("→", KeyEvent.KEYCODE_DPAD_RIGHT),
            ),
        )
        rows.forEach { specs ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                weightSum = specs.sumOf { it.weight.toDouble() }.toFloat()
            }
            specs.forEach { spec ->
                val button = Button(context).apply {
                    text = spec.label
                    textSize = 10f
                    isAllCaps = false
                    minWidth = 0
                    minHeight = 0
                    setPadding(dp(1), 0, dp(1), 0)
                    contentDescription = spec.label
                    layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight).apply {
                        setMargins(dp(1), dp(1), dp(1), dp(1))
                    }
                    setOnTouchListener { view, event ->
                        val pointer = event.getPointerId(event.actionIndex)
                        val owner = view.hashCode().toString() + ":" + pointer
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                                press(owner, spec.code)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                                release(owner)
                            MotionEvent.ACTION_CANCEL ->
                                activePointers.keys.filter { it.startsWith(view.hashCode().toString() + ":") }
                                    .toList().forEach(::release)
                        }
                        true
                    }
                }
                row.addView(button)
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    fun releaseAll() {
        activePointers.keys.toList().forEach(::release)
    }

    private fun press(owner: String, keyCode: Int) {
        if (owner in activePointers) return
        activePointers[owner] = keyCode
        val heldBy = owners.getOrPut(keyCode) { linkedSetOf() }
        if (heldBy.isEmpty()) send(KeyEvent.ACTION_DOWN, keyCode)
        heldBy += owner
    }

    private fun release(owner: String) {
        val keyCode = activePointers.remove(owner) ?: return
        val heldBy = owners[keyCode] ?: return
        heldBy -= owner
        if (heldBy.isEmpty()) {
            owners.remove(keyCode)
            send(KeyEvent.ACTION_UP, keyCode)
        }
    }

    private fun key(label: String, code: Int, weight: Float = 1f) = Key(label, code, weight)

    private fun letterCode(letter: Char) =
        KeyEvent.KEYCODE_A + letter.uppercaseChar().code - 'A'.code

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
