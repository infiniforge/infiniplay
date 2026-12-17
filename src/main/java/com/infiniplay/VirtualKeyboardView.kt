package com.infiniplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Picture
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** Compact multi-touch keyboard for computer peripherals and console expansion keyboards. */
internal class VirtualKeyboardView(
    context: Context,
    sc3000: Boolean,
    private val send: (action: Int, keyCode: Int) -> Unit,
) : LinearLayout(context) {
    private data class Key(val label: String, val code: Int, val weight: Float = 1f)
    private val artwork = ControllerArtwork(context.assets)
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
        val surfaces = if (sc3000) artwork.surfaces("sc3000-keyboard") else emptyMap()
        if (surfaces.isEmpty()) {
            addStandardKeyboard()
        } else {
            addView(MeasuredKeys(surfaces), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    private fun addStandardKeyboard() {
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
                row.addView(keyButton(spec).apply {
                    layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight).apply {
                        setMargins(dp(1), dp(1), dp(1), dp(1))
                    }
                })
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun keyButton(spec: Key, surface: ControllerArtwork.Surface? = null) =
        Button(context).apply {
            text = if (surface == null) spec.label else ""
            textSize = 10f
            isAllCaps = false
            minWidth = 0
            minHeight = 0
            setPadding(dp(1), 0, dp(1), 0)
            contentDescription = spec.label
            background = object : Drawable() {
                override fun draw(canvas: Canvas) {
                    val picture: Picture = surface?.let(artwork::picture)
                        ?: artwork.fallback("pill", 0xff3c4655.toInt()) ?: return
                    val state = canvas.save()
                    if (isPressed) canvas.scale(.92f, .92f, bounds.exactCenterX(), bounds.exactCenterY())
                    canvas.drawPicture(picture, bounds)
                    canvas.restoreToCount(state)
                }

                override fun setAlpha(alpha: Int) = Unit
                override fun setColorFilter(colorFilter: ColorFilter?) = Unit
                @Deprecated("Deprecated by Android")
                override fun getOpacity() = PixelFormat.TRANSLUCENT
            }
            setOnClickListener {
                val owner = "${id}:click"
                press(owner, spec.code)
                release(owner)
            }
            setOnTouchListener { view, event ->
                val prefix = "${view.hashCode()}:"
                val owner = prefix + event.getPointerId(event.actionIndex)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> press(owner, spec.code)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> release(owner)
                    MotionEvent.ACTION_CANCEL -> activePointers.keys.filter { it.startsWith(prefix) }.forEach(::release)
                }
                view.isPressed = activePointers.keys.any { it.startsWith(prefix) }
                view.invalidate()
                true
            }
        }

    private inner class MeasuredKeys(surfaces: Map<String, ControllerArtwork.Surface>) : ViewGroup(context) {
        private val keys = surfaces.entries.sortedBy { it.value.zIndex }.associate { (id, surface) ->
            val label = if (id == "key-unmarked") "Function" else id.removePrefix("key-").replace('-', ' ')
            keyButton(Key(label, sc3000KeyCode(id)), surface) to surface.bounds
        }
        private val leftEdge = keys.values.minOf { it.x() }
        private val topEdge = keys.values.minOf { it.y() }
        private val span = keys.values.maxOf { it.right() } - leftEdge
        private val rise = keys.values.maxOf { it.bottom() } - topEdge

        init {
            keys.keys.forEach { addView(it, ViewGroup.LayoutParams(0, 0)) }
        }

        private fun scale(width: Int, height: Int) = minOf(width / span, height / rise)

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = View.MeasureSpec.getSize(widthMeasureSpec)
            val height = View.MeasureSpec.getSize(heightMeasureSpec)
            val scale = scale(width, height)
            keys.forEach { (view, box) ->
                view.measure(
                    View.MeasureSpec.makeMeasureSpec((box.width() * scale).roundToInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((box.height() * scale).roundToInt(), View.MeasureSpec.EXACTLY),
                )
            }
            setMeasuredDimension(width, height)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val scale = scale(width, height)
            val x = (width - span * scale) / 2
            val y = (height - rise * scale) / 2
            keys.forEach { (view, box) ->
                val l = (x + (box.x() - leftEdge) * scale).roundToInt()
                val t = (y + (box.y() - topEdge) * scale).roundToInt()
                view.layout(l, t, l + view.measuredWidth, t + view.measuredHeight)
            }
        }
    }

    fun releaseAll() {
        activePointers.keys.toList().forEach(::release)
        fun clearPressed(view: View) {
            view.isPressed = false
            view.invalidate()
            if (view is ViewGroup) for (i in 0 until view.childCount) clearPressed(view.getChildAt(i))
        }
        clearPressed(this)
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
