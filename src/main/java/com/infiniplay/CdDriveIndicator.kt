package com.infiniplay

import android.content.Context
import android.graphics.Color
import android.os.*
import android.view.Gravity
import android.widget.*

/** Generic placeholder skin. A future controller theme supplies this palette/artwork; drive state stays shared. */
internal class CdDriveIndicator(context:Context):LinearLayout(context) {
 data class Palette(val idle:Int=0xff697480.toInt(),val reading:Int=0xff66e18b.toInt(),val waiting:Int=0xffffca66.toInt())
 var palette=Palette()
 private val lamp=TextView(context).apply {text="●";textSize=17f;contentDescription="Disc activity"}
 private val label=TextView(context).apply {textSize=12f;setTextColor(Color.WHITE);maxLines=1;accessibilityLiveRegion=android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE}
 private val handler=Handler(Looper.getMainLooper())
 private val refresh=object:Runnable {
  override fun run() {
   val now=SystemClock.elapsedRealtime();val waiting=CdActivity.waitingTrack.takeIf {now-CdActivity.waitingAt<1500} ?: 0
   lamp.setTextColor(if(waiting>0 || CdActivity.waitingForData)palette.waiting else if(now-CdActivity.readAt<220 || CdTrackReads.session?.isPreparing==true)palette.reading else palette.idle)
   val transfer=CdActivity.loading
   val percent=transfer?.let {state -> state.total?.takeIf {it>0}?.let {total -> ((state.bytes.toDouble()/total)*100).toInt().coerceIn(0,100)} }
   val transferLabel=transfer?.let {"Copying track ${it.track}"+(percent?.let {p->" · $p%"} ?: "")}
   val status=if(CdActivity.waitingForData) "Reading disc data…" else if(waiting>0)"Track $waiting ${if(transfer?.track==waiting && percent!=null)"loading · $percent%" else "is loading"}" else if(transferLabel!=null)transferLabel else if(CdActivity.backgroundRemaining>0)"Loading tracks · ${CdActivity.backgroundRemaining} remaining" else if(CdTrackReads.session?.isPreparing==true)"Preparing audio" else "Disc"
   if(label.text.toString()!=status)label.text=status
   handler.postDelayed(this,100)
  }
 }
 init {gravity=Gravity.CENTER_VERTICAL;setPadding(10,2,10,2);setBackgroundColor(0xb00b1017.toInt());addView(lamp);addView(label)}
 override fun onAttachedToWindow(){super.onAttachedToWindow();handler.post(refresh)}
 override fun onDetachedFromWindow(){handler.removeCallbacks(refresh);super.onDetachedFromWindow()}
}
