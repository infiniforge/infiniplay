package com.infiniplay

/** A separate launcher/task in the library process, reachable while the emulator is stalled. */
class PlayDebugActivity:android.app.Activity() {
 override fun onCreate(state:android.os.Bundle?) {
  super.onCreate(state)
  PlayDiagnostics.initialize(this)
  val box=android.widget.LinearLayout(this).apply {
   orientation=android.widget.LinearLayout.VERTICAL;gravity=android.view.Gravity.CENTER
   setBackgroundColor(PlayUi.background);setPadding(24,24,24,24)
  }
  box.addView(PlayUi.label(this,"InfiniPlay Debug",24f))
  box.addView(org.infiniforge.bug.InfiniBug.button(this).apply {setOnClickListener {PlayDiagnostics.share(this@PlayDebugActivity)}})
  setContentView(box)
  if(state==null)window.decorView.post {if(!isFinishing)PlayDiagnostics.share(this)}
 }
}
