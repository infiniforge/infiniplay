package com.infiniplay

import android.content.Context
import android.os.SystemClock
import com.infinifolder.archive.RangeCachedBlockDevice
import com.infinifolder.audio.*
import com.infinifolder.audio.stream.*
import com.infiniplay.core.*
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.SelectionItem
import android.net.Uri
import org.json.*
import java.io.*
import java.nio.file.*
import java.util.concurrent.atomic.AtomicBoolean

/** One readiness/transfer contract for all CD cores. Paths in the plan are relative to its private import. */
internal class CdLoading private constructor(val root:File,val tracks:List<Track>,private val item:SelectionItem,private val selected:String,val external:Boolean=false) : Closeable {
 data class Track(val path:String,val number:Int,val encodedBytes:Long,val waveFrames:Long,val raw:Boolean,val bigEndian:Boolean) {
  val length get()=if(raw)encodedBytes else waveFrames*4
 }
 private val cancelled=AtomicBoolean()
 private val monitor=Object()
 private val queue=java.util.ArrayDeque(tracks)
 private val errors=java.util.concurrent.ConcurrentHashMap<String,Throwable>()
 @Volatile private var worker:Thread?=null
 @Volatile var onReady:(Track)->Unit={}
 @Volatile var onError:(Track,Throwable)->Unit={_,_->}
 fun file(track:Track)=File(root,track.path)
 fun ready(track:Track)=file(track).isFile && if(external)file(track).length()>0 else file(track).length()==track.encodedBytes
 fun track(path:String)=tracks.firstOrNull {it.path==path}
 fun prioritize(track:Track)=synchronized(monitor) {if(queue.remove(track))queue.addFirst(track);monitor.notifyAll()}
 fun start() {
  if(worker!=null)return
  publish()
  worker=Thread({
   val lock=locks.computeIfAbsent(root.canonicalPath) {java.util.concurrent.locks.ReentrantLock()}
   var held=false
   try {
    lock.lockInterruptibly();held=true
    if(cancelled.get())return@Thread
    if(external) {
     val announced=mutableSetOf<String>()
     while(!cancelled.get()) {
      tracks.filter {ready(it) && announced.add(it.path)}.forEach(onReady)
      publish()
      val missing=tracks.filter {!ready(it)}
      if(missing.isEmpty())break
      if(!root.isDirectory || File(root,".favorite-failed").exists()) {
       missing.forEach {errors[it.path]=IOException("Favorite audio preparation stopped");onError(it,errors.getValue(it.path))}
       publish();break
      }
      Thread.sleep(250)
     }
     return@Thread
    }
    if(tracks.all {ready(it)}) {tracks.forEach(onReady);return@Thread}
    MediaSources(context!!,item,selected.endsWith(MediaSources.ESTIMATED_SUFFIX)).use {source ->
     val first=source.entry()
     require(first.name==selected) {"The archive's selected disc changed since import"}
     val prefix=selected.substringBeforeLast('/',"").let {if(it.isEmpty())"" else "$it/"}
     while(!cancelled.get()) {
      val track=synchronized(monitor) {queue.pollFirst()} ?: break
      if(ready(track)) {onReady(track);continue}
      try {
       check(track.path.startsWith(prefix))
       CdActivity.loading=CdActivity.Loading(root.absolutePath,track.number,0,track.encodedBytes)
       val node=first.relative(track.path.removePrefix(prefix))
       node.use {
        val target=file(track);target.parentFile!!.mkdirs();val part=File(target.parentFile,target.name+".part")
        try {
         val copied=MediaSources.copyBounded(it,part,track.encodedBytes) {done,total -> CdActivity.loading=CdActivity.Loading(root.absolutePath,track.number,done,total)}
         require(copied==track.encodedBytes) {"Track ${track.number} changed since its disc layout was read"}
         Files.move(part.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
        } finally {part.delete()}
       }
       PlayDiagnostics.event("cd.track.materialized","track=${track.number} file=${track.path} bytes=${track.encodedBytes}")
       if(CdActivity.loading?.owner==root.absolutePath)CdActivity.loading=null
       publish();onReady(track)
      } catch(error:Throwable) {
       if(cancelled.get())break
       errors[track.path]=error;publish();PlayDiagnostics.failure("cd.track.failed number=${track.number}",error);onError(track,error)
      }
     }
    }
   } catch(error:Throwable) {
    if(!cancelled.get()) {
     PlayDiagnostics.failure("cd.loading.failed",error)
     tracks.filter {!file(it).isFile}.forEach {errors[it.path]=error;onError(it,error)}
     publish()
    }
   }
   finally {if(CdActivity.loading?.owner==root.absolutePath)CdActivity.loading=null;if(held)lock.unlock()}
  },"CD track loading").apply {start()}
 }
 private fun publish() {
  if(cancelled.get())return
  val missing=tracks.filter {!ready(it)}
  CdActivity.backgroundRemaining=missing.size
  context?.let {ctx->PlayDiagnostics.snapshot("cd-loading",mapOf("directory" to root.relativeTo(File(ctx.filesDir,"games")).path,
   "pending_tracks" to missing.map {it.number},"materialized_tracks" to tracks.size-missing.size,"failed_tracks" to tracks.filter {errors.containsKey(it.path)}.map {it.number}))}
 }
 private var context:Context?=null
 fun attach(context:Context):CdLoading {this.context=context.applicationContext;return this}
 override fun close() {cancelled.set(true);worker?.interrupt();synchronized(monitor){monitor.notifyAll()}}
 companion object {
  private val locks=java.util.concurrent.ConcurrentHashMap<String,java.util.concurrent.locks.ReentrantLock>()
  const val NAME=".cd-loading.json"
  val systems=setOf(Console.SEGACD,Console.PCECD,Console.SATURN,Console.PSX,Console.THREEDO)
  fun save(root:File,item:SelectionItem,selected:String,tracks:List<Track>,external:Boolean=false) {
   if(tracks.isEmpty())return
   val json=JSONObject().put("version",1).put("external",external).put("name",item.name).put("content",item.contentUri.toString())
    .put("source",item.authoritativeUri.toString()).put("selected",selected).put("tracks",JSONArray().apply {
     for(t in tracks)put(JSONObject().put("path",t.path).put("number",t.number).put("bytes",t.encodedBytes)
      .put("frames",t.waveFrames).put("raw",t.raw).put("bigEndian",t.bigEndian))
    })
   File(root,NAME).writeText(json.toString())
  }
  fun saveExternal(root:File,tracks:List<Track>)=save(root,SelectionItem(Uri.EMPTY,"Favorite audio"),"disc.cue",tracks,true)
  fun load(context:Context,entry:File):CdLoading? {
   val games=File(context.filesDir,"games").canonicalFile
   var dir=entry.canonicalFile.parentFile
   while(dir!=null && dir.toPath().startsWith(games.toPath()) && dir!=games) {
    val plan=File(dir,NAME)
    if(plan.isFile) {
     require(plan.length()<=1024*1024)
     val j=JSONObject(plan.readText());require(j.getInt("version")==1)
     val selected=MediaManifest.path(j.getString("selected"))
     if(File(dir,selected).canonicalFile!=entry.canonicalFile) {dir=dir.parentFile;continue}
     val records=j.getJSONArray("tracks");require(records.length()<=MediaManifest.MAX_FILES)
     val tracks=(0 until records.length()).map {index ->val t=records.getJSONObject(index)
      Track(MediaManifest.path(t.getString("path")),t.getInt("number"),t.getLong("bytes"),t.getLong("frames"),t.getBoolean("raw"),t.getBoolean("bigEndian")).also {
       require(it.number in 1..99 && it.encodedBytes in 1..4L*1024*1024*1024 && (it.raw || it.waveFrames>0))
      }
     }
     return CdLoading(dir,tracks,SelectionItem(Uri.parse(j.getString("content")),j.getString("name"),sourceReference=j.getString("source")),selected,j.optBoolean("external")).attach(context)
    }
    dir=dir.parentFile
   }
   return null
  }
  /** Parse only the CUE FILE/TRACK structure; data-bearing files always materialize before launch. */
  fun audioFiles(text:String):Map<String,Triple<Int,Boolean,Boolean>> {
   val file=Regex("(?i)^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))\\s+(\\S+)\\s*$")
   val track=Regex("(?i)^\\s*TRACK\\s+(\\d+)\\s+(\\S+)\\s*$")
   val result=linkedMapOf<String,Triple<Int,Boolean,Boolean>>();val data=mutableSetOf<String>();var current:String?=null
   var binary=false;var bigEndian=false
   for(line in text.lineSequence()) {
    file.matchEntire(line)?.let {m->current=MediaManifest.path(m.groupValues[1].ifEmpty {m.groupValues[2]});binary=m.groupValues[3].equals("BINARY",true);bigEndian=m.groupValues[3].equals("MOTOROLA",true)}
    track.matchEntire(line)?.let {m->current?.let {name ->
     if(m.groupValues[2].equals("AUDIO",true)) {val n=m.groupValues[1].toInt();require(n in 1..99) {"CD track number must be 1–99"};result.putIfAbsent(name,Triple(n,binary,bigEndian))} else data.add(name)
    }}
   }
   data.forEach {result.remove(it)};return result
  }
  fun inspect(context:Context,source:MediaSources.Node,target:File,number:Int,raw:Boolean,bigEndian:Boolean,progress:(Long,Long?)->Unit={_,_->}):Track {
   val device=source.device()
   if(device==null) {MediaSources.copyBounded(source,target,4L*1024*1024*1024,progress);return inspectFile(context,target,number,raw,bigEndian)}
   require(device.size in 1..4L*1024*1024*1024) {"CD track exceeds import limit"}
   val cached=RangeCachedBlockDevice(device,maxCachedBlocks=16)
   try {
    if(raw)return Track("",number,cached.size,0,true,false)
    AudioProcessing.initialize(context)
    val input=object:AudioInput {
     override val name=source.name+if(bigEndian)".cdda-be" else ""
     override fun open():AudioBytes=object:AudioBytes {
      override val size=cached.size
      override fun readAt(position:Long,buffer:ByteArray,offset:Int,length:Int):Int {
       if(Thread.currentThread().isInterrupted)throw InterruptedIOException("CD layout cancelled")
       if(position>=size)return -1
       return cached.readAt(position,buffer,offset,length)
      }
      override fun close() {} // Borrow the single inspection lease, not one provider descriptor per decoder open.
     }
    }
    val scratch=File(context.cacheDir,"cd-layout-${java.util.UUID.randomUUID()}.cache")
    try {
     CdAudio.open(input,scratch,4L*1024*1024*1024).use {wave ->return Track("",number,cached.size,wave.preparation.format.totalFrames!!,false,bigEndian)}
    } finally {scratch.delete()}
   } finally {cached.close()}
  }
  fun lengthCache(context:Context,file:File,bigEndian:Boolean):File {
   val key=file.canonicalPath+if(bigEndian)"#be" else ""
   val digest=java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") {"%02x".format(it.toInt() and 255)}
   return File(context.cacheDir,"cd-lengths/$digest.txt")
  }
  private fun inspectFile(context:Context,file:File,number:Int,raw:Boolean,bigEndian:Boolean):Track {
   if(raw)return Track("",number,file.length(),0,true,false)
   AudioProcessing.initialize(context)
   val scratch=File(context.cacheDir,"cd-layout-${java.util.UUID.randomUUID()}.cache")
   try {CdAudio.open(FileAudioInput(file,file.name+if(bigEndian)".cdda-be" else ""),scratch,4L*1024*1024*1024,frameCountCache=lengthCache(context,file,bigEndian)).use {return Track("",number,file.length(),it.preparation.format.totalFrames!!,false,bigEndian)}}
   finally {scratch.delete()}
  }
 }
}
