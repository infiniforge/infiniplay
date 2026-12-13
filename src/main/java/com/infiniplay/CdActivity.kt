package com.infiniplay

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/** UI-neutral drive activity. Controller themes may replace the view without replacing this state. */
internal object CdActivity {
 data class Track(val number:Int,val pending:()->Boolean,val failed:()->Boolean={false},val requested:()->Unit={})
 private val tracks=ConcurrentHashMap<String,Track>()
 @Volatile var readAt=0L
 @Volatile var waitingTrack=0
 @Volatile var waitingAt=0L
 @Volatile var failed=false
 data class Loading(val owner:String,val track:Int,val bytes:Long,val total:Long?)
 @Volatile var loading:Loading?=null
 @Volatile var backgroundRemaining=0
 fun touch() {readAt=SystemClock.elapsedRealtime()}
 fun reset() {loading=null;tracks.clear();readAt=0;waitingTrack=0;waitingAt=0;failed=false;backgroundRemaining=0}
 fun unregister(path:String) {tracks.remove(path)}
 fun register(path:String,track:Track) {tracks[path]=track}
 @JvmStatic fun read(path:String,pending:Boolean) {
  val now=SystemClock.elapsedRealtime();readAt=now
  tracks[path]?.let {track ->
   if(pending) {waitingTrack=track.number;waitingAt=now;failed=track.failed();track.requested()}
   else if(waitingTrack==track.number){waitingTrack=0;failed=false}
  }
 }
}
