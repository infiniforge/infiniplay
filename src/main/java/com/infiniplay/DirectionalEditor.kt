package com.infiniplay

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.*
import com.infiniplay.core.DirectionalGate
import com.infiniplay.core.TouchController
import kotlin.math.*

/** These are drawn paths, not font glyphs; each icon has a 48dp accessible touch target. */
internal class DirectionIcon(context: Context, private val mode: Int, action: () -> Unit) : View(context) {
    var active = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    init {
        contentDescription = when(mode) {4 -> "Four-way D-pad";8 -> "Eight-way D-pad";else -> "Edit directional sectors"}
        isClickable=true;isFocusable=true
        setOnClickListener { action() }
    }
    override fun onDraw(c: Canvas) {
        val cx=width/2f;val cy=height/2f;val radius=min(width,height)*.25f
        paint.color=if(active) 0xdd376e75.toInt() else 0xdd17232c.toInt()
        c.drawRoundRect(1f,1f,width-1f,height-1f,8f,8f,paint)
        paint.color=Color.WHITE;paint.style=Paint.Style.STROKE;paint.strokeWidth=2*resources.displayMetrics.density
        if(mode==0) {
            for(i in 0..2) {
                val y=cy+(i-1)*radius*.7f
                c.drawLine(cx-radius,y,cx+radius,y,paint)
                c.drawCircle(cx+radius*(if(i%2==0) -.4f else .5f),y,radius*.18f,paint)
            }
        } else {
            for(i in 0 until mode) {
                val angle=i*2*PI/mode
                val x=cx+(cos(angle)*radius).toFloat();val y=cy+(sin(angle)*radius).toFloat()
                c.drawLine(cx,cy,x,y,paint)
                val path=Path().apply {
                    moveTo(x-(cos(angle-.55)*radius*.40).toFloat(),y-(sin(angle-.55)*radius*.40).toFloat())
                    lineTo(x,y)
                    lineTo(x-(cos(angle+.55)*radius*.40).toFloat(),y-(sin(angle+.55)*radius*.40).toFloat())
                };c.drawPath(path,paint)
            }
        }
        paint.style=Paint.Style.FILL
    }
}

private class SectorPreview(context: Context, var config: DirectionalGate.Config) : View(context) {
    var test = true
    var selected = 0
    var change: (DirectionalGate.Config) -> Unit = {}
    private val gate=DirectionalGate()
    private var point: PointF?=null
    private var result=DirectionalGate.Result(-1,0f,0f)
    private var draggingDead=false
    private var dragging=-1
    private var lastAngle=0.0
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val colors=intArrayOf(0x665ec7ff,0x66f0b94e,0x667ce095,0x66dc8edf,0x665ec7ff,0x66f0b94e,0x667ce095,0x66dc8edf)
    private val radius get()=min(width,height)*.39f
    private val cx get()=width/2f
    private val cy get()=height/2f
    override fun onDraw(c: Canvas) {
        val r=radius
        val bounds=RectF(cx-r,cy-r,cx+r,cy+r)
        for(i in 0..7) {
            paint.color=if(result.sector()==i) 0xbb68efbf.toInt() else colors[i]
            c.drawArc(bounds,config.boundary(i).toFloat(),config.widths()[i].toFloat(),true,paint)
            val angle=Math.toRadians(config.boundary(i))
            paint.color=if(selected==i) Color.WHITE else 0x99ffffff.toInt()
            paint.strokeWidth=if(selected==i) 3f else 1f
            c.drawLine(cx,cy,cx+(cos(angle)*r).toFloat(),cy+(sin(angle)*r).toFloat(),paint)
            if(config.widths()[i]>10) {
                val mid=Math.toRadians(config.boundary(i)+config.widths()[i]/2)
                paint.textSize=13*resources.displayMetrics.scaledDensity
                paint.textAlign=Paint.Align.CENTER
                c.drawText(arrayOf("R","DR","D","DL","L","UL","U","UR")[i],cx+(cos(mid)*r*.76).toFloat(),cy+(sin(mid)*r*.76).toFloat()+5,paint)
            }
        }
        paint.color=0xff18212b.toInt();c.drawCircle(cx,cy,(r*config.deadZone()).toFloat(),paint)
        paint.color=Color.WHITE;paint.style=Paint.Style.STROKE;paint.strokeWidth=2f
        c.drawCircle(cx,cy,(r*config.deadZone()).toFloat(),paint);paint.style=Paint.Style.FILL
        point?.let { paint.color=Color.WHITE;c.drawCircle(it.x,it.y,7*resources.displayMetrics.density,paint) }
        paint.color=Color.WHITE;paint.textSize=14*resources.displayMetrics.scaledDensity;paint.textAlign=Paint.Align.CENTER
        c.drawText(if(test) "Test · ${if(result.sector()<0) "Neutral" else DirectionalGate.LABELS[result.sector()]}" else "Drag a divider or the dead zone edge",cx,height-8f,paint)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val dx=(e.x-cx)/radius;val dy=(e.y-cy)/radius
        val angle=DirectionalGate.normalize(Math.toDegrees(atan2(dy.toDouble(),dx.toDouble())))
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            parent.requestDisallowInterceptTouchEvent(true)
            gate.reset();dragging=-1;draggingDead=false
            if(!test) {
                draggingDead=abs(hypot(dx,dy)-config.deadZone())*radius<24*resources.displayMetrics.density
                if(!draggingDead) {
                    val choices=(0..7).filter { !config.fourWay() || it%2==0 }
                    dragging=choices.minByOrNull { abs(((angle-config.boundary(it)+540)%360)-180) }?:0
                    selected=dragging
                }
            }
            lastAngle=angle
        }
        if(e.actionMasked==MotionEvent.ACTION_DOWN || e.actionMasked==MotionEvent.ACTION_MOVE) {
            point=PointF(e.x,e.y)
            if(test) result=gate.evaluate(config,dx.toDouble(),dy.toDouble(),false,100,TouchController.Curve.LINEAR)
            else if(draggingDead) change(config.tuning(hypot(dx,dy).toDouble(),config.hysteresis(),config.symmetry()))
            else if(dragging>=0 && e.actionMasked==MotionEvent.ACTION_MOVE) {
                val delta=((angle-lastAngle+540)%360)-180
                change(config.moveBoundary(dragging,delta));lastAngle=angle
            }
        }
        if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL) {
            point=null;result=DirectionalGate.Result(-1,0f,0f);gate.reset()
            parent.requestDisallowInterceptTouchEvent(false);performClick()
        }
        invalidate();return true
    }
    override fun performClick():Boolean {super.performClick();return true}
}

internal fun directionalEditor(activity: Activity, initial: DirectionalGate.Config, hasGame: Boolean,
    overrideInitially: Boolean, save: (DirectionalGate.Config?,Boolean)->Unit, done:()->Unit) {
    val d=activity.resources.displayMetrics.density
    fun dp(n:Int)=(n*d).toInt()
    val box=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(8),dp(16),dp(8)) }
    var config=initial
    var inherit=false
    val preview=SectorPreview(activity,config)
    val summary=TextView(activity)
    fun update(c:DirectionalGate.Config) {
        inherit=false
        config=c;preview.config=c;preview.invalidate()
        summary.text="Dead zone ${(c.deadZone()*100).roundToInt()}% · Hysteresis ${c.hysteresis().roundToInt()}°\nDivider ${preview.selected+1}: ${DirectionalGate.normalize(c.boundary(preview.selected)).roundToInt()}° · sector ${c.widths()[preview.selected].roundToInt()}°"
    }
    preview.change=::update
    box.addView(preview,LinearLayout.LayoutParams(-1,dp(280)))
    box.addView(summary)
    box.addView(Switch(activity).apply {text="Test touch (off to edit dividers)";isChecked=true;minHeight=dp(48);setOnCheckedChangeListener {_,v->preview.test=v;preview.invalidate()} })
    val symmetric=Switch(activity).apply {text="Rotational symmetry";isChecked=config.symmetry();minHeight=dp(48);setOnCheckedChangeListener {_,v->update(config.tuning(config.deadZone(),config.hysteresis(),v))} }
    box.addView(symmetric)
    val sectors=Spinner(activity).apply {
        contentDescription="Directional divider"
        adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,DirectionalGate.LABELS.toList())
        onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p:AdapterView<*>?,v:View?,position:Int,id:Long) {preview.selected=if(config.fourWay())position/2*2 else position;update(config)}
            override fun onNothingSelected(p:AdapterView<*>?)=Unit
        }
    };box.addView(sectors)
    fun adjust(label:String, action:(Int)->Unit) {
        val row=LinearLayout(activity)
        row.addView(TextView(activity).apply {text=label;gravity=Gravity.CENTER_VERTICAL},LinearLayout.LayoutParams(0,dp(48),1f))
        for(sign in listOf(-1,1))row.addView(Button(activity).apply {text=if(sign<0) "−" else "+";contentDescription="$label ${if(sign<0) "decrease" else "increase"}";setOnClickListener {action(sign)}},LinearLayout.LayoutParams(dp(64),dp(48)))
        box.addView(row)
    }
    adjust("Divider · 1°") {update(config.moveBoundary(preview.selected,it.toDouble()))}
    adjust("Diagonal width · 1°") { sign ->
        if(config.symmetry())update(config.diagonals(config.widths()[1]+sign))
        else { val i=if(preview.selected%2==1)preview.selected else (preview.selected+1)%8;update(config.moveBoundary((i+1)%8,sign.toDouble())) }
    }
    adjust("Dead zone · 1%") {update(config.tuning(config.deadZone()+it*.01,config.hysteresis(),config.symmetry()))}
    adjust("Hysteresis · 1°") {update(config.tuning(config.deadZone(),config.hysteresis()+it,config.symmetry()))}
    val reset=LinearLayout(activity)
    for(four in listOf(true,false))reset.addView(Button(activity).apply {text=if(four)"Reset 4-way" else "Reset 8-way";setOnClickListener {update(DirectionalGate.Config.standard(four));symmetric.isChecked=true}},LinearLayout.LayoutParams(0,dp(48),1f))
    box.addView(reset)
    val perGame=Switch(activity).apply {text="Override for this game";isChecked=overrideInitially;isEnabled=hasGame;minHeight=dp(48)}
    box.addView(perGame)
    box.addView(Button(activity).apply {text="Use controller defaults for this game";isEnabled=hasGame;setOnClickListener {inherit=true;perGame.isChecked=true;summary.text="Controller defaults will be restored when saved"}})
    update(config)
    AlertDialog.Builder(activity).setTitle("Directional sectors").setView(ScrollView(activity).apply {addView(box)})
        .setPositiveButton("Save") {_,_->save(if(inherit && perGame.isChecked)null else config,perGame.isChecked)}
        .setNegativeButton("Cancel",null).setOnDismissListener {done()}.show()
}
