package com.infiniplay

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.LinearLayout
import com.infiniplay.core.*
import kotlin.math.*

class PadView(context: Context) : ViewGroup(context) {
    init { setWillNotDraw(false); isMotionEventSplittingEnabled = true }
    var onScreenLongPress: (Int, View, Float, Float) -> Unit = { _, _, _, _ -> }
    private var shaderLongPressConsumed = false
    private val screenGestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onLongPress(event: MotionEvent) {
            val index = screens.indexOfFirst { it.destination().contains(event.x.toDouble(), event.y.toDouble()) }
            if (index >= 0) {
                shaderLongPressConsumed = true
                release()
                onScreenLongPress(index, this@PadView, event.x, event.y)
            }
        }
    })
    var system = Console.NES
        set(value) {if(field!=value) {release();directionConfigs.clear();field=value}}
    var gameId: String? = null
    var onDirectionalEditor: (Boolean) -> Unit = {}
    var onVmuTap: () -> Unit = {}
    private val vmuPointers = mutableSetOf<Int>()
    private val vmuBitmap = Bitmap.createBitmap(48,32,Bitmap.Config.ARGB_8888)
    private var vmuPixels = ByteArray(48*32)
    fun updateVmu(pixels:ByteArray) {
        if(pixels.size!=48*32 || pixels.contentEquals(vmuPixels))return
        vmuPixels=pixels.copyOf()
        vmuBitmap.setPixels(IntArray(pixels.size) {if(pixels[it].toInt()!=0)0xff32365d.toInt() else 0xff879f86.toInt()},0,48,0,0,48,32)
        if(controlsVisible)invalidate()
    }
    private fun drawVmu(canvas:Canvas,r:RectF) {
        paint.style=Paint.Style.FILL;paint.color=0xffd5d5cf.toInt()
        canvas.drawRoundRect(r,r.height()*.12f,r.height()*.12f,paint)
        val w=min(r.width()*.86f,r.height()*.82f*1.5f);val h=w/1.5f
        val lcd=RectF(r.centerX()-w/2,r.centerY()-h/2,r.centerX()+w/2,r.centerY()+h/2)
        paint.color=0xff879f86.toInt();canvas.drawRect(lcd,paint)
        if(vmuPixels.any {it.toInt()!=0}) {
            paint.isFilterBitmap=false
            // Flycast's LCD rows run bottom to top; preserve the horizontal order.
            canvas.save()
            canvas.scale(1f,-1f,lcd.centerX(),lcd.centerY())
            canvas.drawBitmap(vmuBitmap,null,lcd,paint)
            canvas.restore()
        }
        paint.style=Paint.Style.STROKE;paint.strokeWidth=max(1f,r.height()*.02f);paint.color=0xff555851.toInt();canvas.drawRect(lcd,paint)
        paint.style=Paint.Style.FILL
    }
    var controls: List<PadLayout.Control> = emptyList()
        set(value) { field=value; directionalCache=null; rebuildDirectionBars(); requestLayout(); invalidate() }
    private var directionalCache: List<PadLayout.Control>? = null
    private val directionConfigs = mutableMapOf<String, DirectionalGate.Config>()
    private val gates = mutableMapOf<String, DirectionalGate>()
    private val directionBars = mutableMapOf<String, LinearLayout>()
    private var directionBits = 0L
    private val directionStore by lazy { PlayStore(context) }

    private fun lane(c: PadLayout.Control) = when(c.key()) {2->1;3->2;4->3;else->0}

    private fun compositeGroup(c: PadLayout.Control): String? = when {
        c.id().matches(Regex("[XY][1-4]"))->c.id().first().toString()
        c.key() in 1001..1004 -> "C"
        else -> null
    }
    fun directionalControls(): List<PadLayout.Control> {
        directionalCache?.let {return it}
        val result=controls.filter {it.kind()==PadLayout.Kind.DPAD}.toMutableList()
        for(group in listOf("X","Y","C")) {
            val members=controls.filter {compositeGroup(it)==group}
            if(members.size==4) {
                val bounds=RectF(decoratedBounds(members.first()))
                members.drop(1).forEach {bounds.union(decoratedBounds(it))}
                result.add(PadLayout.Control("group:$group", "$group directions", PadLayout.Kind.DPAD,
                    if(group=="Y")3 else if(group=="C")4 else 0, 0xff444444.toInt(),
                    (bounds.centerX()/max(1,width)).toDouble(),(bounds.centerY()/max(1,height)).toDouble(),
                    (max(bounds.width(),bounds.height())/max(1,min(width,height))).toDouble().coerceIn(.01,1.0)))
            }
        }
        directionalCache=result
        return result
    }

    private fun config(c: PadLayout.Control) = directionConfigs.getOrPut(c.id()) { directionStore.direction(system,c.id(),gameId) }

    fun editDirection(c: PadLayout.Control) {
        val activity=context as? android.app.Activity ?: return
        release();onDirectionalEditor(true)
        val override=gameId!=null && directionStore.hasDirectionOverride(system,c.id(),gameId!!)
        directionalEditor(activity,config(c),gameId!=null,override,{value,perGame ->
            directionStore.direction(system,c.id(),if(perGame) gameId else null,value)
            if(!perGame && gameId!=null) directionStore.direction(system,c.id(),gameId,null)
            directionConfigs[c.id()]=directionStore.direction(system,c.id(),gameId)
            gates.clear();rebuildDirectionBars();invalidate()
        },{onDirectionalEditor(false)})
    }

    private fun rebuildDirectionBars() {
        directionBars.values.forEach {removeView(it)};directionBars.clear()
        if(width<=0 || height<=0)return
        for(c in directionalControls()) {
            val bar=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL}
            val current=config(c)
            val standard=DirectionalGate.Config.standard(current.fourWay())
            val mode=if(!current.widths().contentEquals(standard.widths()) || abs(current.offset()-standard.offset())>.01)0 else if(current.fourWay())4 else 8
            bar.addView(DirectionIcon(context,mode) {
                val choices=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL}
                val popup=android.widget.PopupWindow(choices,dp(144),dp(48),true).apply {
                    setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xff17232c.toInt()))
                    elevation=dp(8).toFloat()
                }
                for(choice in listOf(4,8,0)) choices.addView(DirectionIcon(context,choice) {
                    popup.dismiss()
                    if(choice==0)editDirection(c) else {
                        release()
                        val old=config(c)
                        val value=DirectionalGate.Config.standard(choice==4).tuning(old.deadZone(),old.hysteresis(),old.symmetry())
                        val override=gameId?.takeIf {directionStore.hasDirectionOverride(system,c.id(),it)}
                        directionStore.direction(system,c.id(),override,value)
                        directionConfigs[c.id()]=value
                        rebuildDirectionBars();requestLayout();invalidate()
                    }
                },LinearLayout.LayoutParams(dp(48),dp(48)))
                popup.showAsDropDown(bar)
            }.apply {contentDescription="${c.label()} · ${if(mode==4) "Four-way" else if(mode==8) "Eight-way" else "Custom"} · mode and directional editor"},LinearLayout.LayoutParams(dp(48),dp(48)))
            directionBars[c.id()]=bar;addView(bar)
        }
    }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onMeasure(wSpec:Int,hSpec:Int) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec),MeasureSpec.getSize(hSpec))
        directionBars.values.forEach {it.measure(MeasureSpec.makeMeasureSpec(dp(48),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(dp(48),MeasureSpec.EXACTLY))}
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        for(c in directionalControls()) {
            val bar=directionBars[c.id()]?:continue
            bar.visibility=if(controlsVisible && !editing)View.VISIBLE else View.GONE
            val bounds=inputRect(c)
            val x=(bounds.right+dp(4)).toInt().coerceIn(0,max(0,width-dp(48)))
            val y=(bounds.centerY()-dp(24)).toInt().coerceIn(0,max(0,height-dp(48)))
            bar.layout(x,y,x+dp(48),y+dp(48))
        }
    }
    override fun dispatchDraw(canvas:Canvas) {
        directionBars.values.forEach {it.visibility=if(controlsVisible && !editing)View.VISIBLE else View.GONE}
        super.dispatchDraw(canvas)
    }

    var screens: List<ScreenLayout.Screen> = emptyList()
    var controlsVisible = true
    var lightGun = false
    var pairedGunAim = false
    var onLightGun: (Float,Float,Boolean) -> Unit = { _,_,_ -> }
    var preview = true
    var editing = false
    var editClusters = true
    var selectedId: String? = null
    var pressed: Set<Int> = emptySet()
    var onKeys: (String, Set<Int>) -> Unit = { _, _ -> }
    var onRightAnalog: (Float, Float) -> Unit = { _, _ -> }
    private fun stick(control: PadLayout.Control, x: Float, y: Float) {
        if(control.key()==2) onRightAnalog(x,y) else onAnalog(x,y)
    }
    var onAnalog: (Float, Float) -> Unit = { _, _ -> }
    var onFrameButton: (Int, Int, TouchController.ButtonState, Boolean) -> Unit = { _, _, _, _ -> }
    var onFramePad: (Int, Float, Float, Boolean) -> Unit = { _, _, _, _ -> }
    var onFrameInputReset: () -> Unit = {}

    var onStylus: (Float, Float) -> Unit = { _, _ -> }
    var onChanged: () -> Unit = {}
    var onSelected: () -> Unit = {}
    var onGeometry: () -> Unit = {}
    private val artwork = ControllerArtwork(context.assets)

    fun defaults(portrait: Boolean): List<PadLayout.Control> {
        val density=resources.displayMetrics.density.toDouble()
        val bottom=ScreenLayout.fit(system,max(1,width).toDouble(),max(1,height).toDouble(),portrait,directionStore.gap(system)).last().destination().bottom()
        return ControllerPlacement.fit(PadLayout.defaults(system, portrait),artwork.surfaces(system).mapValues {it.value.bounds},
            width/density,height/density,portrait,system.dual(),bottom/density,artwork.decorations(system).mapValues {it.value.bounds})
    }

    fun screenFooter(portrait: Boolean): Double {
        if(!portrait)return 0.0
        val controlsTop=controllerBounds()?.top?.toDouble()?:height.toDouble()
        val needed=(height-controlsTop+dp(8)).coerceIn(0.0,height*.60)
        val dual=if(system.dual())ControllerPlacement.footerHeight(width.toDouble(),height.toDouble(),true) else 0.0
        return max(needed,dual)
    }

    private val touch: TouchController = TouchController(object : TouchController.Output {
        override fun button(slot: Int, key: Int, state: TouchController.ButtonState, cancelTap: Boolean) {
            onFrameButton(slot, key, state, cancelTap)
        }

        override fun rawDirections() = true
        override fun direction(pointer: Int, control: PadLayout.Control, displacement: TouchController.Point) {
            if(control.kind()==PadLayout.Kind.STICK) {stick(control,displacement.x(),displacement.y());return}
            val settings=touchSettings()
            val gate=gates.getOrPut(control.id()) { DirectionalGate() }
            val value=gate.evaluate(config(control),displacement.x().toDouble(),displacement.y().toDouble(),
                settings.analogSimulation(),settings.sensitivity(),settings.curve())
            onFramePad(lane(control),value.x(),value.y(),config(control).fourWay())
            if(value.sector()<0) gates.remove(control.id())
            invalidate()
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

    fun restoreTouchButtonStates(states: Map<String, TouchController.ButtonState>) {
        touch.restoreButtonStates(states, controls)
        controls.forEachIndexed { slot, control ->
            val state = touch.button(control.id())
            if (state.latched() || state.rate() > 0) onFrameButton(slot, control.key(), state, true)
        }
        invalidate()
    }

    fun persistentTouchButtonStates() = touch.persistentButtonStates()
    fun hasPersistentInput() = touch.hasPersistentButtons()

    fun updateDirectionFeedback(bits: Long) {
        if(directionBits!=bits) {directionBits=bits;if(controlsVisible)invalidate()}
    }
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
    private val decorationPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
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

    private fun decorationRect(c: PadLayout.Control): RectF? {
        val cap=artwork.surfaces(system)[c.id()]?.bounds?:return null
        val trim=artwork.decorations(system)[c.id()]?.bounds?:return null
        val r=rect(c)
        val scale=r.width()/cap.width().toFloat()
        val x=r.centerX()+(trim.x()-cap.centerX()).toFloat()*scale
        val y=r.centerY()+(trim.y()-cap.centerY()).toFloat()*scale
        return RectF(x,y,x+trim.width().toFloat()*scale,y+trim.height().toFloat()*scale)
    }

    private fun decoratedBounds(c: PadLayout.Control) = rect(c).apply {decorationRect(c)?.let {union(it)}}
    private fun inputRect(c: PadLayout.Control) =
        if(c.kind()==PadLayout.Kind.DPAD || c.kind()==PadLayout.Kind.STICK)decoratedBounds(c) else rect(c)

    private fun floatingOffset(c: PadLayout.Control): PointF {
        val grouped=compositeGroup(c)?.let {g->directionalControls().firstOrNull {it.id()=="group:$g"}}
        val direction=grouped?:c
        val origin=touch.floatingOrigin(direction.id())?:return PointF(0f,0f)
        val base=rect(direction)
        return PointF(origin.x()-base.centerX(),origin.y()-base.centerY())
    }

    fun controllerBounds(): RectF? {
        val first = controls.firstOrNull() ?: return null
        return decoratedBounds(first).apply {
            for (i in 1 until controls.size) union(decoratedBounds(controls[i]))
        }
    }

    fun selected() = controls.firstOrNull { it.id() == selectedId }

    fun replace(c: PadLayout.Control) {
        val old=controls.firstOrNull {it.id()==c.id()}?:return
        val keypadOnly=controls.size==16 && controls.all {it.kind()==PadLayout.Kind.BUTTON}
        val group=ControllerPlacement.cluster(old,keypadOnly)
        val members=controls.filter {it.id()==old.id() || editClusters && ControllerPlacement.cluster(it,keypadOnly)==group}
        val scale=(c.size()/old.size()).coerceAtMost(members.minOf {1.0/it.size()})
        val short=min(width,height).toDouble()
        var dx=c.x()-old.x();var dy=c.y()-old.y()
        val xs=members.map {old.x()+(it.x()-old.x())*scale}
        val ys=members.map {old.y()+(it.y()-old.y())*scale}
        val rx=members.map {it.size()*scale*short/(2*max(1,width))}
        val ry=members.map {it.size()*scale*short/(2*max(1,height))}
        val minDx=members.indices.maxOf {rx[it]-xs[it]};val maxDx=members.indices.minOf {1-rx[it]-xs[it]}
        val minDy=members.indices.maxOf {ry[it]-ys[it]};val maxDy=members.indices.minOf {1-ry[it]-ys[it]}
        if(minDx<=maxDx)dx=dx.coerceIn(minDx,maxDx)
        if(minDy<=maxDy)dy=dy.coerceIn(minDy,maxDy)
        val moved=members.mapIndexed {i,v->v.id() to v.move(xs[i]+dx,ys[i]+dy).withSize(v.size()*scale)}.toMap()
        controls=controls.map {moved[it.id()]?:it}
        invalidate()
        onChanged()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        release()
        directionalCache=null
        rebuildDirectionBars()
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
        val decorations=artwork.decorations(system)
        // Fixed material and shell legends stay still when their moving keycap depresses.
        for(c in controls.sortedBy {decorations[it.id()]?.zIndex?:Int.MAX_VALUE}) {
            val decoration=decorations[c.id()]?:continue
            val r=decorationRect(c)?:continue
            val bitmap=artwork.decorationBitmap(decoration,max(r.width(),r.height()))?:continue
            val shift=floatingOffset(c);r.offset(shift.x,shift.y)
            val cap=rect(c).apply {offset(shift.x,shift.y)}
            val save=canvas.save();canvas.rotate(decoration.rotation,cap.centerX(),cap.centerY())
            canvas.drawBitmap(bitmap,null,r,decorationPaint);canvas.restoreToCount(save)
        }
        for (slot in controls.indices.sortedBy { surfaces[controls[it].id()]?.zIndex ?: Int.MAX_VALUE }) {
            val c = controls[slot]
            val r = rect(c)
            if(c.id()=="vmu-screen") {
                drawVmu(canvas,r)
                if(editing && c.id()==selectedId) {paint.style=Paint.Style.STROKE;paint.color=0xff65dbca.toInt();paint.strokeWidth=3f;canvas.drawRect(r,paint);paint.style=Paint.Style.FILL}
                continue
            }
            val grouped=compositeGroup(c)?.let {g->directionalControls().firstOrNull {it.id()=="group:$g"}}
            val origin = touch.floatingOrigin(c.id())
            val offset=floatingOffset(c);r.offset(offset.x,offset.y)
            val button = touch.button(c.id())
            val bitBase=lane(c)*4
            val directionMask=directionBits shr bitBase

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
            if(c.kind()==PadLayout.Kind.DPAD && !editing) {
                val dx=(if(directionMask and 2L != 0L)1 else 0)-(if(directionMask and 1L != 0L)1 else 0)
                val dy=(if(directionMask and 8L != 0L)1 else 0)-(if(directionMask and 4L != 0L)1 else 0)
                if(dx!=0 || dy!=0) {
                    paint.color=0xee66ffbb.toInt()
                    canvas.drawCircle(r.centerX()+dx*r.width()*.30f,r.centerY()+dy*r.height()*.30f,dp(8).toFloat(),paint)
                }
            }
            if(grouped!=null && !editing) {
                val mask=directionBits shr (lane(grouped)*4)
                val bit=if(c.key() in 1001..1004) when(c.key()) {1001->2;1002->3;1003->0;else->1} else when(c.id().last()) {'1'->2;'2'->1;'3'->3;else->0}
                if(mask and (1L shl bit)!=0L) {paint.color=0x9966ffbb.toInt();canvas.drawOval(r,paint)}
            }
            if (isButton && grouped==null && !preview && !editing) {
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

    fun isControlAt(x: Float, y: Float) = hit(x,y) != null || directionBars.values.any {
        it.visibility==View.VISIBLE && x>=it.left && x<=it.right && y>=it.top && y<=it.bottom
    }

    private fun hit(x: Float, y: Float): PadLayout.Control? {
        if (!controlsVisible) return null
        val ordered = controls.asReversed()
        // Composite directional footprints include the spaces between separate keycaps.
        if(!editing) directionalControls().firstOrNull {inputRect(it).contains(x,y)}?.let {return it}
        ordered.firstOrNull { inputRect(it).contains(x, y) }?.let { return it }
        val fluid = !editing && touchSettings().mode() == TouchController.Mode.FLUID
        if (!editing && (lightGun || system.dual()) &&
            screens.lastOrNull()?.destination()?.contains(x.toDouble(), y.toDouble()) == true) return null
        if (lightGun && !editing && !fluid) return null

        val density = resources.displayMetrics.density
        val minimumRadius = 24 * density
        val fluidRadius = 56 * density
        var closest: PadLayout.Control? = null
        var distance = Float.POSITIVE_INFINITY
        var closestDirection: PadLayout.Control? = null
        var directionDistance = Float.POSITIVE_INFINITY
        for (control in ordered + directionalControls().filter {it.id().startsWith("group:")}) {
            if(control.id()=="vmu-screen")continue
            val bounds = inputRect(control)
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
        screenGestures.onTouchEvent(event)
        if (shaderLongPressConsumed) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
                shaderLongPressConsumed = false
            return true
        }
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
                if (c?.id()=="vmu-screen") {vmuPointers.add(id);return true}
                if (c != null) {
                    if (touch.manages(c)) {
                        val bounds = inputRect(c)
                        val cap=rect(c)
                        val rx=max(cap.centerX()-bounds.left,bounds.right-cap.centerX())
                        val ry=max(cap.centerY()-bounds.top,bounds.bottom-cap.centerY())
                        touch.begin(id, controls.indexOf(c), c,
                            TouchController.Point(event.getX(i), event.getY(i)),
                            TouchController.Point(cap.centerX(), cap.centerY()),
                            if(c.kind()==PadLayout.Kind.DPAD)max(rx,ry) else rx,
                            if(c.kind()==PadLayout.Kind.DPAD)max(rx,ry) else ry,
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
                if(vmuPointers.remove(id)) {
                    val screen=controls.firstOrNull {it.id()=="vmu-screen"}
                    if(screen!=null && inputRect(screen).contains(event.getX(i),event.getY(i))) {performClick();onVmuTap()}
                    return true
                }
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
                        stick(c,x.coerceIn(-1f, 1f), y.coerceIn(-1f, 1f))
                        analog = true
                    }
                    PadLayout.Kind.DPAD -> Unit // Every D-pad is owned by TouchController's angular path.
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
        if (!analog && !touch.hasAnalogPointer()) {onAnalog(0f, 0f);onRightAnalog(0f,0f)}
        invalidate()
        return true
    }

    fun release() {
        vmuPointers.clear()
        touch.clear()
        gates.clear()
        updateDirectionFeedback(0)
        releaseLegacyPointers()
        invalidate()
    }

    private fun releaseLegacyPointers() {
        for (id in fingers.keys) onKeys("finger:$id", emptySet())
        fingers.clear()
        stylus = null
        onAnalog(0f, 0f)
        onRightAnalog(0f,0f)
        if(lightGun) onLightGun(-1f,-1f,false) else onStylus(-10f,-10f)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
