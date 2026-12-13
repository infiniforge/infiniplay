package com.infiniplay

import android.content.Context
import com.infinifolder.audio.*
import com.infinifolder.audio.stream.FileAudioInput
import java.io.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

/** Nonblocking PCM projection. Silence is an explicit frontend policy only while requested audio is pending. */
internal class QueuedCdAudio(private val context:Context,private val directory:File,private val loading:CdLoading?):Closeable {
 data class View(val path:String,val spec:CdLoading.Track,val file:File,val wave:Boolean,val header:ByteArray)
 private val closed=AtomicBoolean()
 private val executor=Executors.newSingleThreadExecutor {r->Thread(r,"CD audio preparation")}
 private val views=ConcurrentHashMap<String,View>()
 private val pending=ConcurrentHashMap.newKeySet<String>()
 private val failed=ConcurrentHashMap<String,Throwable>()
 private val sources=linkedMapOf<String,AudioWaveSource>()
 private val cache=object:LinkedHashMap<String,ByteArray>(128,0.75f,true) {override fun removeEldestEntry(e:MutableMap.MutableEntry<String,ByteArray>?)=size>128}
 private val blockSize=16384L
 fun add(path:String,spec:CdLoading.Track,file:File,wave:Boolean):Long {
  val header=if(wave)CdAudio.waveHeader(spec.waveFrames) else byteArrayOf()
  val view=View(path,spec,file,wave,header);views[path]=view
  CdActivity.register(path,CdActivity.Track(spec.number,{!isReady(view)},{failed.containsKey(path)},{loading?.prioritize(spec)}))
  if(loading?.ready(spec) ?: (file.isFile && file.length()==spec.encodedBytes))warm(view)
  return spec.length+header.size
 }
 val isPreparing get()=pending.isNotEmpty()
 fun readers()=views.values.toList()
 private fun isReady(v:View)=v.file.isFile && synchronized(cache) {cache.containsKey("${v.path}:0")}
 private fun warm(v:View) {request(v,0);request(v,1);request(v,2)}
 fun materialized(spec:CdLoading.Track) {views.values.filter {it.spec.path==spec.path}.forEach(::warm)}
 fun materializationFailed(spec:CdLoading.Track,error:Throwable) {views.values.filter {it.spec.path==spec.path}.forEach {failed[it.path]=error}}
 private fun request(v:View,block:Long) {
  if(closed.get() || block*blockSize>=v.spec.length || !(loading?.ready(v.spec) ?: (v.file.isFile && v.file.length()==v.spec.encodedBytes)))return
  val key="${v.path}:$block"
  if(synchronized(cache){cache.containsKey(key)} || failed.containsKey(v.path) || !pending.add(key))return
  executor.execute {
   try {
    if(closed.get())return@execute
    val position=block*blockSize
    val count=minOf(blockSize,v.spec.length-position).toInt();val data=ByteArray(count)
    if(v.spec.raw) {
     RemoteMedia.readFully(context,v.file,position,data)
    } else {
     val wave=sources.remove(v.path) ?: run {
      while(sources.size>=2) {val first=sources.entries.first();sources.remove(first.key);first.value.close()}
      val input=RemoteMedia.audioInput(context,v.file,v.spec.bigEndian) ?: FileAudioInput(v.file,v.file.name+if(v.spec.bigEndian)".cdda-be" else "")
      val digest=java.security.MessageDigest.getInstance("SHA-256").digest(v.path.toByteArray()).take(16).joinToString("") {"%02x".format(it.toInt() and 255)}
      val scratch=File(directory,"queued-$digest.cache")
      CdAudio.open(input,scratch,4L*1024*1024*1024,cancelled={closed.get()},frameCountCache=CdLoading.lengthCache(context,v.file,v.spec.bigEndian)).also {
       if(it.metadata.length!=44+v.spec.length){it.close();throw IOException("Track ${v.spec.number} has changed since its disc layout was read")}
      }
     }
     sources[v.path]=wave
     var done=0
     while(done<count) {val n=wave.readAt(44+position+done,data,done,count-done);if(n<=0)throw EOFException("CD PCM ended early");done+=n}
    }
    if(!closed.get())synchronized(cache){cache[key]=data}
   } catch(error:Throwable) {
    if(!closed.get()){failed[v.path]=error;PlayDiagnostics.failure("cd.audio.failed track=${v.spec.number}",error)}
   } finally {pending.remove(key)}
  }
 }
 fun read(path:String,offset:Long,data:ByteArray,size:Int):Int {
  if(closed.get())throw IOException("CD audio session is closed")
  val v=views[path] ?: throw FileNotFoundException(path)
  val length=v.spec.length+v.header.size
  if(offset>=length)return 0
  val n=minOf(size.toLong(),length-offset).toInt()
  java.util.Arrays.fill(data,0,n,0.toByte())
  var done=0
  if(offset<v.header.size) {
   val take=minOf(n,v.header.size-offset.toInt());v.header.copyInto(data,0,offset.toInt(),offset.toInt()+take);done=take
  }
  var waiting=false
  while(done<n) {
   val position=offset+done-v.header.size;val block=position/blockSize;val inBlock=(position%blockSize).toInt()
   val take=minOf(n-done,(blockSize-inBlock).toInt())
   val available=synchronized(cache){cache["$path:$block"]}
   if(available==null) {waiting=true;loading?.prioritize(v.spec);request(v,block)}
   else available.copyInto(data,done,inBlock,inBlock+take)
   request(v,block+1);request(v,block+2)
   done+=take
  }
  if(offset+n>v.header.size)CdActivity.read(path,waiting)
  return n
 }
 override fun close() {
  if(!closed.compareAndSet(false,true))return
  executor.shutdownNow()
  views.clear();synchronized(cache){cache.clear()}
  // Release codecs on their owning worker, after an in-flight positional read observes cancellation.
  Thread({while(!executor.awaitTermination(1,TimeUnit.SECONDS)) {}
   sources.values.forEach {runCatching {it.close()}};sources.clear()},"CD decoder cleanup").start()
 }
}

/** JNI-facing registry uses session-owned Java readers, avoiding kernel caching of temporary silence. */
internal object CdTrackReads {
 @Volatile var session:CdAudioSession?=null
 @JvmStatic fun read(path:String,offset:Long,data:ByteArray,size:Int):Int=session?.readPrivate(path,offset,data,size) ?: -1
}
