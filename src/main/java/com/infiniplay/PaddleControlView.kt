package com.infiniplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.max

/** Touch slider for the Master System's analog paddle position. */
class PaddleControlView(context: Context) : View(context) {
    var onPosition: (Float) -> Unit = {}
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var position = 0f
    private var activePointer = MotionEvent.INVALID_POINTER_ID
    private val track = RectF()

    init {
        contentDescription = "Master System paddle control"
        isClickable = true
    }

    private fun updatePosition(x: Float) {
        val radius = 14f * density
        val half = max(radius, width / 2f - 22f * density)
        position = ((x - width / 2f) / half).coerceIn(-1f, 1f)
        onPosition(position)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = 14f * density
        val half = max(radius, width / 2f - 22f * density)
        val center = width / 2f
        val cy = height / 2f
        paint.color = 0xdd101820.toInt()
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 13f * density, 13f * density, paint)
        track.set(center - half, cy - 3f * density, center + half, cy + 3f * density)
        paint.color = 0xff71808c.toInt()
        canvas.drawRoundRect(track, 3f * density, 3f * density, paint)
        paint.color = 0xffa8b5c0.toInt()
        canvas.drawCircle(center - half, cy, 3f * density, paint)
        canvas.drawCircle(center + half, cy, 3f * density, paint)
        paint.color = 0xff6dd9c8.toInt()
        canvas.drawCircle(center + position * half, cy, radius, paint)
        paint.color = 0xffffffff.toInt()
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 11f * resources.displayMetrics.scaledDensity
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        canvas.drawText("PADDLE", center, 14f * density, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointer = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                updatePosition(event.getX(0))
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointer) {
                    val replacement = if (event.actionIndex == 0) 1 else 0
                    activePointer = if (replacement < event.pointerCount) event.getPointerId(replacement)
                    else MotionEvent.INVALID_POINTER_ID
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointer)
                if (index >= 0) updatePosition(event.getX(index))
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePointer = MotionEvent.INVALID_POINTER_ID
                performClick()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
