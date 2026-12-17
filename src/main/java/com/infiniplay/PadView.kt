package com.infiniplay

import android.content.Context
import android.graphics.*
import android.view.*
import com.infiniplay.core.*
import kotlin.math.*

class PadView(context: Context) : View(context) {
    var system = Console.NES
    var controls: List<PadLayout.Control> = emptyList()
    var screens: List<ScreenLayout.Screen> = emptyList()
    var controlsVisible = true
    var lightGun = false
    var pairedGunAim = false
    var onLightGun: (Float,Float,Boolean) -> Unit = { _,_,_ -> }
    var preview = true
    var editing = false
    var selectedId: String? = null
    var pressed: Set<Int> = emptySet()
    var onKeys: (String, Set<Int>) -> Unit = { _, _ -> }
    var onAnalog: (Float, Float) -> Unit = { _, _ -> }
    var onFrameButton: (Int, Int, TouchController.ButtonState, Boolean) -> Unit = { _, _, _, _ -> }
    var onFramePad: (Int, Float, Float) -> Unit = { _, _, _ -> }
    var onFrameInputReset: () -> Unit = {}

    var onStylus: (Float, Float) -> Unit = { _, _ -> }
    var onChanged: () -> Unit = {}
    var onSelected: () -> Unit = {}
    var onGeometry: () -> Unit = {}
    private val artwork = ControllerArtwork(context.assets)

    fun defaults(portrait: Boolean): List<PadLayout.Control> =
        ControllerPlacement.fit(
            PadLayout.defaults(system, portrait),
            artwork.surfaces(system).mapValues { it.value.bounds },
            width.toDouble(), height.toDouble(), portrait, system.dual(),
        )

    fun screenFooter(portrait: Boolean): Double =
        if (system.dual() && artwork.surfaces(system).isNotEmpty())
            ControllerPlacement.footerHeight(width.toDouble(), height.toDouble(), portrait)
        else 0.0

    private val touch: TouchController = TouchController(object : TouchController.Output {
        override fun button(slot: Int, key: Int, state: TouchController.ButtonState, cancelTap: Boolean) {
            onFrameButton(slot, key, state, cancelTap)
        }

        override fun direction(pointer: Int, control: PadLayout.Control, displacement: TouchController.Point) {
            val x = displacement.x()
            val y = displacement.y()
            when {
                control.kind() == PadLayout.Kind.STICK -> onAnalog(x, y)
                touchSettings().analogSimulation() -> onFramePad(if (control.key() == 2) 1 else 0, x, y)
                else -> onKeys("fluid:$pointer", directionKeys(control, x, y, 0f))
            }
        }

        override fun reset() {
            updateButtonLamps(0, 0)
            onFrameInputReset()
        }
    })

    private fun touchSettings(): TouchController.Settings = touch.settings()

    fun configureTouch(settings: TouchController.Settings) {
        if (touchSettings() == settings) return
        releaseLegacyPointers()
        touch.configure(settings)
        invalidate()
    }

    fun hasPersistentInput() = touch.hasPersistentButtons()

    private var pressedButtonSlots = 0L
    private var litRateSlots = 0L

    fun updateButtonLamps(pressedSlots: Long, rateSlots: Long) {
        if (pressedButtonSlots == pressedSlots && litRateSlots == rateSlots) return
        pressedButtonSlots = pressedSlots
        litRateSlots = rateSlots
        if (controlsVisible) invalidate()
    }

    private val fingers = mutableMapOf<Int, String>()
    private var stylus: Int? = null
    private var dragX = 0f
    private var dragY = 0f
    private var pinchSpan = 0.0
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }

    private fun rect(c: PadLayout.Control): RectF {
        val size = c.size().toFloat() * min(width, height)
        val surface = artwork.surfaces(system)[c.id()]
        val (w, h) = if (surface != null) {
            val bounds = surface.bounds
            val scale = size / max(bounds.width(), bounds.height()).toFloat()
            bounds.width().toFloat() * scale to bounds.height().toFloat() * scale
        } else if (c.kind() == PadLayout.Kind.PILL) {
            size * 1.6f to size * .65f
        } else {
            size to size
        }
        val x = (c.x() * width).toFloat().coerceIn(w / 2, max(w / 2, width - w / 2))
        val y = (c.y() * height).toFloat().coerceIn(h / 2, max(h / 2, height - h / 2))
        return RectF(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
    }

    fun controllerBounds(): RectF? {
        val first = controls.firstOrNull() ?: return null
        return rect(first).apply {
            for (i in 1 until controls.size) union(rect(controls[i]))
        }
    }

    fun selected() = controls.firstOrNull { it.id() == selectedId }

    fun replace(c: PadLayout.Control) {
        controls = controls.map { if (it.id() == c.id()) c else it }
        invalidate()
        onChanged()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        release()
        onGeometry()
    }

    override fun onDraw(canvas: Canvas) {
        if (preview) canvas.drawColor(0xff111922.toInt())
        if (preview)
            for ((index, screen) in screens.withIndex()) {
                val d = screen.destination()
                val r =
                    RectF(
                        d.left().toFloat(),
                        d.top().toFloat(),
                        d.right().toFloat(),
                        d.bottom().toFloat(),
                    )
                paint.color = if (index == 0) 0xff1d3442.toInt() else 0xff253d48.toInt()
                canvas.drawRect(r, paint)
                paint.color = 0xffa7c9cf.toInt()
                paint.textSize = 14 * resources.displayMetrics.scaledDensity
                canvas.drawText(
                    if (system.dual()) if (index == 0) "Upper screen" else "Touch screen"
                    else system.title,
                    r.centerX(),
                    r.centerY(),
                    paint,
                )
            }
        if (!controlsVisible) return
        val surfaces = artwork.surfaces(system)
        for (slot in controls.indices.sortedBy { surfaces[controls[it].id()]?.zIndex ?: Int.MAX_VALUE }) {
            val c = controls[slot]
            val r = rect(c)
            val origin = touch.floatingOrigin(c.id())
            if (origin != null) r.offset(origin.x() - r.centerX(), origin.y() - r.centerY())
            val button = touch.button(c.id())
            val isButton = c.kind() == PadLayout.Kind.BUTTON || c.kind() == PadLayout.Kind.PILL
            val active = when (c.kind()) {
                PadLayout.Kind.DPAD -> {
                    val keys = if (c.key() == 2) 104..107 else 19..22
                    pressed.any { it in keys }
                }
                PadLayout.Kind.STICK -> origin != null || c.id() in fingers.values
                else -> button.held() || button.latched() && button.rate() == 0 || c.key() in pressed
            }
            val surface = surfaces[c.id()]
            val picture = surface?.let(artwork::picture)
            val state = canvas.save()
            if (surface != null && picture != null)
                canvas.rotate(surface.rotation, r.centerX(), r.centerY())
            if (active) canvas.scale(.90f, .90f, r.centerX(), r.centerY())
            val graphic = picture ?: artwork.fallback(c)
            if (graphic != null) canvas.drawPicture(graphic, r)
            if (picture == null && isButton) {
                paint.color = Color.WHITE
                paint.textSize = r.height() * .44f
                val labelWidth = paint.measureText(c.label())
                if (labelWidth > r.width() * .84f)
                    paint.textSize *= r.width() * .84f / labelWidth
                canvas.drawText(c.label(), r.centerX(),
                    r.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
            }
            canvas.restoreToCount(state)
            if (isButton && !preview && !editing) {
                val slotBit = if (slot < Long.SIZE_BITS) 1L shl slot else 0L
                val scheduled = (pressedButtonSlots and slotBit) != 0L
                val rateLit = (litRateSlots and slotBit) != 0L
                drawButtonLamp(canvas, r, scheduled || c.key() in pressed, button.rate() > 0, rateLit)
            }
            if (editing && c.id() == selectedId) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3 * resources.displayMetrics.density
                paint.color = 0xff65dbca.toInt()
                canvas.drawRect(RectF(r.left - 5, r.top - 5, r.right + 5, r.bottom + 5), paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    private fun drawButtonLamp(canvas: Canvas, bounds: RectF, pressed: Boolean, showRate: Boolean, rateLit: Boolean) {
        val density = resources.displayMetrics.density
        val radius = 3.5f * density
        val inset = 6.5f * density
        val x = (bounds.left + 2 * density).coerceIn(inset, max(inset, width - inset))
        val y = max(inset, bounds.top - 4 * density)
        paint.color = if (pressed) 0xff56ee69.toInt() else 0xa6444d53.toInt()
        canvas.drawCircle(x, y, radius, paint)
        if (showRate) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.25f * density
            paint.color = if (rateLit) 0xff56ee69.toInt() else 0x6656ee69
            canvas.drawCircle(x, y, 5.5f * density, paint)
            paint.style = Paint.Style.FILL
        }
    }

    private fun directionKeys(control: PadLayout.Control, x: Float, y: Float, deadZone: Float) =
        buildSet {
            val secondary = control.key() == 2
            if (x < -deadZone) add(if (secondary) 105 else 21)
            if (x > deadZone) add(if (secondary) 107 else 22)
            if (y < -deadZone) add(if (secondary) 104 else 19)
            if (y > deadZone) add(if (secondary) 106 else 20)
        }

    fun isControlAt(x: Float, y: Float) = hit(x,y) != null

    private fun hit(x: Float, y: Float): PadLayout.Control? {
        if (!controlsVisible) return null
        val ordered = controls.asReversed()
        ordered.firstOrNull { rect(it).contains(x, y) }?.let { return it }
        val fluid = !editing && touchSettings().mode() == TouchController.Mode.FLUID
        if (!editing && (lightGun || system.dual()) &&
            screens.lastOrNull()?.destination()?.contains(x.toDouble(), y.toDouble()) == true) return null
        if (lightGun && !editing && !fluid) return null

        val density = resources.displayMetrics.density
        val minimumRadius = 16 * density
        val fluidRadius = 56 * density
        var closest: PadLayout.Control? = null
        var distance = Float.POSITIVE_INFINITY
        var closestDirection: PadLayout.Control? = null
        var directionDistance = Float.POSITIVE_INFINITY
        for (control in ordered) {
            val bounds = rect(control)
            val dx = abs(x - bounds.centerX())
            val dy = abs(y - bounds.centerY())
            val squared = dx * dx + dy * dy
            if (dx <= max(minimumRadius, bounds.width() / 2) &&
                dy <= max(minimumRadius, bounds.height() / 2) && squared < distance) {
                closest = control
                distance = squared
            }
            if (fluid && (control.kind() == PadLayout.Kind.DPAD || control.kind() == PadLayout.Kind.STICK) &&
                touch.floatingOrigin(control.id()) == null &&
                dx <= max(fluidRadius, bounds.width()) && dy <= max(fluidRadius, bounds.height()) &&
                squared < directionDistance) {
                closestDirection = control
                directionDistance = squared
            }
        }
        return closest ?: closestDirection
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        if (editing) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    release()
                    selectedId = hit(event.x, event.y)?.id()
                    dragX = event.x
                    dragY = event.y
                    onSelected()
                    invalidate()
                }
                MotionEvent.ACTION_POINTER_DOWN ->
                    if (event.pointerCount >= 2)
                        pinchSpan =
                            hypot(
                                (event.getX(0) - event.getX(1)).toDouble(),
                                (event.getY(0) - event.getY(1)).toDouble(),
                            )
                MotionEvent.ACTION_MOVE -> {
                    val c = selected()
                    if (c != null) {
                        if (event.pointerCount >= 2) {
                            val span =
                                hypot(
                                    (event.getX(0) - event.getX(1)).toDouble(),
                                    (event.getY(0) - event.getY(1)).toDouble(),
                                )
                            if (pinchSpan > 4 && span > 4)
                                replace(c.resize(c.size() * span / pinchSpan))
                            pinchSpan = span
                        } else {
                            replace(
                                c.move(
                                    c.x() + (event.x - dragX) / max(1, width),
                                    c.y() + (event.y - dragY) / max(1, height),
                                )
                            )
                            dragX = event.x
                            dragY = event.y
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    pinchSpan = 0.0
                    val i = if (event.actionIndex == 0) 1 else 0
                    if (i < event.pointerCount) {
                        dragX = event.getX(i)
                        dragY = event.getY(i)
                    }
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    pinchSpan = 0.0
                    onChanged()
                    performClick()
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                val id = event.getPointerId(i)
                val c = hit(event.getX(i), event.getY(i))
                if (c != null) {
                    if (touch.manages(c)) {
                        val bounds = rect(c)
                        touch.begin(id, controls.indexOf(c), c,
                            TouchController.Point(event.getX(i), event.getY(i)),
                            TouchController.Point(bounds.centerX(), bounds.centerY()),
                            bounds.width() / 2, bounds.height() / 2,
                            18 * resources.displayMetrics.density)
                    } else fingers[id] = c.id()
                } else if (
                    stylus == null &&
                        screens.isNotEmpty() &&
                        (lightGun || screens
                            .last()
                            .destination()
                            .contains(event.getX(i).toDouble(), event.getY(i).toDouble()))
                )
                    stylus = id
            }
            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP -> {
                val i = event.actionIndex
                val id = event.getPointerId(i)
                touch.end(id, TouchController.Point(event.getX(i), event.getY(i)))
                if (fingers.remove(id) != null) onKeys("finger:$id", emptySet())
                if (stylus == id) {
                    stylus = null
                    if(lightGun) onLightGun(-1f,-1f,false) else onStylus(-10f,-10f)
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    releaseLegacyPointers()
                    performClick()
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                release()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        var analog = false
        for (i in 0 until event.pointerCount) {
            if (
                (event.actionMasked == MotionEvent.ACTION_POINTER_UP ||
                    event.actionMasked == MotionEvent.ACTION_UP) && i == event.actionIndex
            )
                continue
            val id = event.getPointerId(i)
            if (event.actionMasked == MotionEvent.ACTION_MOVE)
                touch.move(id, TouchController.Point(event.getX(i), event.getY(i)))
            val c = controls.firstOrNull { it.id() == fingers[id] }
            if (c != null) {
                val r = rect(c)
                val x = (event.getX(i) - r.centerX()) / (r.width() / 2)
                val y = (event.getY(i) - r.centerY()) / (r.height() / 2)
                when (c.kind()) {
                    PadLayout.Kind.STICK -> {
                        onAnalog(x.coerceIn(-1f, 1f), y.coerceIn(-1f, 1f))
                        analog = true
                    }
                    PadLayout.Kind.DPAD ->
                        onKeys("finger:$id", directionKeys(c, x, y, .25f))
                    else ->
                        onKeys(
                            "finger:$id",
                            if (r.contains(event.getX(i), event.getY(i)) ||
                                hit(event.getX(i), event.getY(i))?.id() == c.id()) setOf(c.key())
                            else emptySet(),
                        )
                }
            }
            if (stylus == id) {
                val p =
                    if(lightGun) TouchLightGun.aim(screens.last().destination(),event.getX(i).toDouble(),event.getY(i).toDouble(),pairedGunAim)
                    else ScreenLayout.touch(screens,event.getX(i).toDouble(),event.getY(i).toDouble())
                if(lightGun) onLightGun(p[0].toFloat(),p[1].toFloat(),true) else onStylus(p[0].toFloat(),p[1].toFloat())
            }
        }
        if (!analog && !touch.hasAnalogPointer()) onAnalog(0f, 0f)
        invalidate()
        return true
    }

    fun release() {
        touch.clear()
        releaseLegacyPointers()
        invalidate()
    }

    private fun releaseLegacyPointers() {
        for (id in fingers.keys) onKeys("finger:$id", emptySet())
        fingers.clear()
        stylus = null
        onAnalog(0f, 0f)
        if(lightGun) onLightGun(-1f,-1f,false) else onStylus(-10f,-10f)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
