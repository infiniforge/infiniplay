package com.infiniplay

import android.content.Context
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
     while(!cancelled.get()) {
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
    if(tracks.all {ready(it)})return@Thread
    MediaSources(context!!,item,selected.endsWith(MediaSources.ESTIMATED_SUFFIX)).use {source ->
     val first=source.entry()
     require(first.name==selected) {"The archive's selected disc changed since import"}
     val prefix=selected.substringBeforeLast('/',"").let {if(it.isEmpty())"" else "$it/"}
     while(!cancelled.get()) {
      val track=synchronized(monitor) {queue.pollFirst()} ?: break
      if(ready(track))continue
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
       publish()
      } catch(error:Throwable) {
       if(cancelled.get())break
       if(CdActivity.loading?.owner==root.absolutePath)CdActivity.loading=null
       errors[track.path]=error;publish();PlayDiagnostics.failure("cd.track.failed number=${track.number}",error);onError(track,error)
      }
     }
    }
   } catch(error:Throwable) {
    if(!cancelled.get()) {
     PlayDiagnostics.failure("cd.loading.failed",error)
     tracks.filter {!ready(it)}.forEach {errors[it.path]=error;onError(it,error)}
     publish()
    }
   }
   finally {if(CdActivity.loading?.owner==root.absolutePath)CdActivity.loading=null;if(held)lock.unlock()}
  },"CD track loading").apply {start()}
 }
 private fun publish() {
  if(cancelled.get())return
  val missing=tracks.filter {!ready(it)}
  CdActivity.backgroundRemaining=missing.count {!errors.containsKey(it.path)}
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
  /** CUE needs a fixed timeline at startup. Use previously decoded timing or the declared file size. */
  fun playbackFrames(context: Context, file: File, bigEndian: Boolean): Long {
   val bytes = file.length()
   if (bigEndian) return bytes / 2352 * 588
   val cached = timingFile(context, file).takeIf { it.isFile && it.length() <= 24 }
       ?.let { runCatching { it.readText().trim().toLong() }.getOrNull() }
   if (cached != null && cached in 1..MAX_PCM_FRAMES) return minOf((cached + 587) / 588, MAX_PCM_FRAMES / 588) * 588
   val bytesPerSecond = when (file.extension.lowercase(java.util.Locale.ROOT)) {
    "wav", "wave", "aiff", "aif" -> 176_400
    "flac", "wv" -> 88_200
    "opus" -> 12_000
    else -> 16_000
   }
   return ((bytes * 75 + bytesPerSecond - 1) / bytesPerSecond)
       .coerceIn(1, MAX_PCM_FRAMES / 588) * 588
  }

  private const val MAX_PCM_FRAMES = (0xffffffffL - 36) / 4

  private fun timingFile(context: Context, file: File): File {
   val source = RemoteMedia.reference(file)
   val fields = if (source != null) listOf(source.source, source.sourceSize, source.offset, source.length)
       else listOf(file.canonicalPath, file.length(), file.lastModified())
   val key = fields.joinToString("\n")
   val hash = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
       .joinToString("") { "%02x".format(it.toInt() and 255) }
   return File(context.cacheDir, "cd-lengths/$hash.frames")
  }

  fun rememberPlaybackFrames(context: Context, file: File, frames: Long) {
   if (frames !in 1..MAX_PCM_FRAMES) return
   runCatching {
    val target = timingFile(context, file)
    target.parentFile!!.mkdirs()
    val temp = File.createTempFile("frames-", ".tmp", target.parentFile)
    try {
     temp.writeText(frames.toString())
     Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally { temp.delete() }
   }
  }


 }
}
