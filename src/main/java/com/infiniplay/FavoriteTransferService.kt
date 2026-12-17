package com.infiniplay

import android.app.*
import android.content.Intent
import android.os.*
import com.infiniplay.core.Console
import com.infinifolder.audio.encode.CdAudioEncoder
import io.github.gretchycat.infiniselect.FileShortcut
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** App-owned media work remains independent of Activity navigation and emulator lifetime. */
internal object FavoriteTransfers {
 data class State(val name:String,val system:Console,val step:String="Preparing favorite…",val done:Long?=null,val total:Long?=null,
  val running:Boolean=true,val game:PlayStore.Game?=null,val target:FileShortcut?=null,val notice:String?=null,val error:String?=null)
 private val main=Handler(Looper.getMainLooper())
 private val listeners=CopyOnWriteArraySet<(State?)->Unit>()
 @Volatile var state:State?=null
  private set
 internal var job:Job?=null
 internal var service:FavoriteTransferService?=null
 fun observe(listener:(State?)->Unit){listeners.add(listener);listener(state)}
 fun unobserve(listener:(State?)->Unit){listeners.remove(listener)}
 private fun dispatch(){main.post {listeners.forEach {it(state)};service?.refresh()}}
 @Synchronized internal fun update(owner:Job,change:(State)->State) {if(job===owner){state=change(checkNotNull(state));dispatch()}}
 @Synchronized fun start(context:android.content.Context,prepared:FavoriteMedia.Prepared?,existing:PlayStore.OfflineFavorite?,system:Console,original:FileShortcut,format:CdAudioEncoder.Format?) {
  check(state?.running!=true) {"A Favorite transfer is already running"}
  val next=Job(context.applicationContext,prepared,existing,system,original,format)
  job=next;state=State(original.displayName,system);dispatch()
  try {context.startForegroundService(Intent(context,FavoriteTransferService::class.java))}
  catch(error:Throwable){job=null;state=null;dispatch();throw error}
 }
 fun cancel(){val current=job ?: return;if(current.task.request())update(current){it.copy(step="Canceling…",done=null,total=null)}}
 @Synchronized fun dismiss(){if(state?.running!=true){job=null;state=null;dispatch()}}
 internal class Job(private val context:android.content.Context,private val prepared:FavoriteMedia.Prepared?,private val existing:PlayStore.OfflineFavorite?,
  private val system:Console,private val original:FileShortcut,private val format:CdAudioEncoder.Format?) {
  val task=WorkCancellation()
  private val store=PlayStore(context)
  private val collections=PlayCollections(context)
  private val initial=prepared?.let {store.findGame(it.source,system)}
  private val gameId=initial?.id ?: UUID.randomUUID().toString()
  private val live=if(format!=null)File(context.filesDir.canonicalFile,"games/$gameId/.favorite-live-${UUID.randomUUID()}") else null
  private var playback:PlayStore.Game?=null
  private var previous:PlayStore.Game?=null
  private var progressAt=0L
  private var lastStep=""
  private fun progress(step:String,done:Long?,total:Long?) {
   if(task.cancelled)return
   val now=SystemClock.elapsedRealtime()
   if(step==lastStep && done!=total && now-progressAt<150)return
   lastStep=step;progressAt=now
   update(this){it.copy(step=step,done=done,total=total)}
  }
  private fun restorePlayback() {
   playback?.let {store.restoreGame(it,previous)};playback=null
   update(this){it.copy(game=null)}
  }
  private fun ready(cue:File,audio:List<org.infiniforge.vault.disc.DiscFavoriteExport.PendingAudio>) {
   task.check()
   CdLoading.saveExternal(cue.parentFile!!,audio.map {CdLoading.Track(it.path(),it.number(),1,it.frames(),false,false)})
   previous=store.games().firstOrNull {it.id==gameId}
   val source=checkNotNull(prepared)
   val game=PlayStore.Game(gameId,source.name.substringBeforeLast('.'),system,"$gameId/${cue.parentFile!!.name}/${cue.name}",source.source,source.name)
   store.addGame(game);playback=game
   PlayDiagnostics.event("favorite.data.ready","game=$gameId audio_pending=${audio.size}")
   update(this){it.copy(game=game)}
  }
  fun run() {
   var cleanup:(()->Unit)?=null
   var created:FileShortcut?=null
   var completed=false
   var failure:Throwable?=null
   try {task.run { synchronized(PlayStore.favoriteLock) {
    task.check()
    live?.parentFile?.mkdirs()
    val copier=FavoriteMedia(context,::progress)
    val oldFavorite=store.offlineFavorite(original.targetUri)
    val target=existing?.let {FileShortcut(it.source,it.name,it.mime,it.system.name)}
     ?: copier.publish(checkNotNull(prepared),system,format,unavailable={ reason ->
      restorePlayback()
      val explanation=when {
       reason.startsWith("Using lossless CHD") -> reason
       reason.contains("R-W subchannels") ->
        "This disc contains extra CD subchannel data that the converted format cannot preserve."
       reason.contains("Q CRC") || reason.contains("Q position") ->
        "This disc has invalid subchannel timing records."
       else -> reason.take(300)
      }
      update(this){it.copy(notice=if(reason.startsWith("Using lossless CHD")) explanation
       else "$explanation Copying the complete original media.")}
     },registerCleanup={cleanup=it},liveDirectory=live,onDataReady=::ready)
    created=target
    task.commit {
     collections.favorite(target,system,true)
     store.offlineFavorite(store.originalSource(original.targetUri),
      (existing ?: copier.published ?: error("Offline publication metadata is missing"))
       .copy(system=system,originalName=original.displayName,originalMime=original.mimeType))
     completed=true
     oldFavorite?.takeIf { it.source!=target.targetUri && !store.favoriteReferenced(it.source) }?.let {
      runCatching { copier.removePersistent(it) }.onFailure { error ->
       PlayDiagnostics.failure("favorite.superseded.cleanup",error)
      }
     }
     if(target.targetUri!=original.targetUri)runCatching {collections.favorite(original,system,false)}.onFailure {PlayDiagnostics.failure("favorite.old-link.cleanup",it)}
     update(this){it.copy(target=target)}
    }
   }}}catch(error:Throwable){failure=error}
   finally {
    if(!completed) {
     val interrupted=Thread.interrupted()
     try {
      restorePlayback()
      if(cleanup!=null){created?.let {collections.favorite(it,system,false)};cleanup?.invoke()}
     }catch(error:Throwable){failure=FavoriteMedia.CleanupFailure(error)}
     finally {
      try {if(live?.exists()==true && !live.deleteRecursively())throw java.io.IOException("Cannot remove canceled playback files")
       if(initial==null && live?.parentFile?.listFiles()?.isEmpty()==true)live.parentFile?.delete()}
      catch(error:Throwable){failure=FavoriteMedia.CleanupFailure(error)}
      if(interrupted)Thread.currentThread().interrupt()
     }
    }
    try {prepared?.close()}catch(error:Throwable){failure=error}
    Thread.interrupted()
   }
   val error=failure
   if(error!=null)PlayDiagnostics.failure("favorite.transfer.failed",error)
   val canceled=task.cancelled && error !is FavoriteMedia.CleanupFailure
   update(this){it.copy(running=false,step=when {completed && error!=null->"Favorite saved; temporary cleanup failed";completed->"Favorite saved on device";canceled->"Favorite transfer canceled";else->"Favorite transfer failed"},done=null,total=null,
    game=if(completed)it.game else null,error=if(error!=null && !canceled)error.message ?: error.javaClass.simpleName else null)}
  }
 }
}

class FavoriteTransferService:Service() {
 private val executor=Executors.newSingleThreadExecutor {r->Thread(r,"PlayFavoriteTransfer")}
 private var started=false
 private var ownedJob:FavoriteTransfers.Job?=null
 override fun onBind(intent:Intent?)=null
 override fun onCreate() {
  super.onCreate();PlayDiagnostics.initialize(this);FavoriteTransfers.service=this
  getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"Favorite transfers",NotificationManager.IMPORTANCE_LOW))
 }
 private fun notification():Notification {
  val state=FavoriteTransfers.state
  val intent=Intent(this,PlayActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
  val open=PendingIntent.getActivity(this,71,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val cancel=PendingIntent.getService(this,72,Intent(this,FavoriteTransferService::class.java).setAction(CANCEL),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val builder=Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle(state?.name?.substringBeforeLast('.') ?: "Favorite transfer")
   .setContentText(state?.step ?: "Preparing…").setContentIntent(open).setOnlyAlertOnce(true).setOngoing(state?.running==true)
  if(state?.running==true)builder.addAction(Notification.Action.Builder(null,"Cancel",cancel).build())
  if(state?.game!=null) {
   val launch=PendingIntent.getActivity(this,73,Intent(intent).putExtra("favoriteLaunch",state.game.id),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   builder.addAction(Notification.Action.Builder(null,"Launch",launch).build())
  }
  if(state?.total!=null && state.done!=null && state.total>0)builder.setProgress(1000,(state.done.toDouble()/state.total*1000).toInt().coerceIn(0,1000),false)
  else builder.setProgress(0,0,state?.running==true)
  return builder.build()
 }
 internal fun refresh(){if(started && FavoriteTransfers.state?.running==true)getSystemService(NotificationManager::class.java).notify(ID,notification())}
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
  if(intent?.action==CANCEL){FavoriteTransfers.cancel();if(!started)stopSelf();return START_NOT_STICKY}
  val job=FavoriteTransfers.job ?: run {stopSelf();return START_NOT_STICKY}
  if(started && ownedJob===job)return START_NOT_STICKY
  ownedJob=job;started=true;startForeground(ID,notification())
  executor.execute {android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);job.run();Handler(mainLooper).post {if(ownedJob===job){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(startId)}}}
  return START_NOT_STICKY
 }
 override fun onTimeout(startId:Int,fgsType:Int){ownedJob?.task?.request();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(startId)}
 override fun onDestroy(){if(FavoriteTransfers.service===this)FavoriteTransfers.service=null;ownedJob?.task?.request();executor.shutdown();super.onDestroy()}
 companion object {private const val CHANNEL="favorite-transfers";private const val ID=71;private const val CANCEL="com.infiniplay.CANCEL_FAVORITE"}
}
