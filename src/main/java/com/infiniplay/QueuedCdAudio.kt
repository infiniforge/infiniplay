package com.infiniplay

import android.content.Context
import com.infinifolder.audio.*
import com.infinifolder.audio.stream.FileAudioInput
import java.io.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

/** Nonblocking PCM projection. Unavailable or pending audio reads as silence. */
internal class QueuedCdAudio(private val context:Context,private val directory:File,private val loading:CdLoading?,
    private val rawReaders: RemoteMedia.RandomAccessReaders):Closeable {
 data class View(val path:String,val spec:CdLoading.Track,val file:File,val header:ByteArray,val materializing:Boolean,val fixedLength:Boolean,val remote:RemoteMedia.Reference?) {
  // Only the audio worker updates this. A timing write follows publication of the PCM block.
  var observedFrames: Long? = null
 }
 private val closed=AtomicBoolean()
 private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "CD audio preparation") }
 private data class Request(val view: View, val block: Long)
 private val requests = linkedMapOf<String, Request>()
 private val dispatch = Any()
 private var draining = false
 private val views=ConcurrentHashMap<String,View>()
 private val pending=ConcurrentHashMap.newKeySet<String>()
 private val wanted = ConcurrentHashMap<String, Long>()
 private val failed=ConcurrentHashMap<String,Throwable>()
 private val sources=linkedMapOf<String,AudioWaveSource>()
 private val processor by lazy {
  AudioProcessing.initialize(context)
  AudioFileProcessor()
 }
 private val blockSize = 4096L
 private val memoryBudget = (Runtime.getRuntime().maxMemory() / 16)
  .coerceIn(4L * 1024 * 1024, 32L * 1024 * 1024)
 private val maxCachedBlocks = (memoryBudget / blockSize).toInt()
 private val cache=object:LinkedHashMap<String,ByteArray>(maxCachedBlocks,0.75f,true) {
  override fun removeEldestEntry(e:MutableMap.MutableEntry<String,ByteArray>?)=size>maxCachedBlocks
 }
 fun add(path:String,spec:CdLoading.Track,file:File,wave:Boolean,fixedLength:Boolean=true,remote:RemoteMedia.Reference?=null):Long {
  val header=if(wave)CdAudio.waveHeader(spec.waveFrames) else byteArrayOf()
  val view=View(path,spec,file,header,loading?.track(spec.path)==spec,fixedLength,remote);views[path]=view
  CdActivity.register(path,CdActivity.Track(spec.number))
  return spec.length+header.size
 }
 val isPreparing get() = wanted.any { (path, block) -> pending.contains("$path:$block") }
 fun readers()=views.values.toList()
 fun materializationFailed(spec:CdLoading.Track,error:Throwable) {views.values.filter {it.spec.path==spec.path}.forEach {failed[it.path]=error}}
 private fun request(v:View,block:Long) {
  if(closed.get() || block*blockSize>=v.spec.length || (v.materializing && loading?.ready(v.spec)!=true))return
  val key="${v.path}:$block"
  if(synchronized(cache){cache.containsKey(key)} || failed.containsKey(v.path) || !pending.add(key))return
  synchronized(dispatch) {
   if (closed.get()) { pending.remove(key); return }
   requests[key] = Request(v, block)
   if (!draining) {
    draining = true
    executor.execute(::drain)
   }
  }
 }

 private fun drain() {
  while (!closed.get()) {
   val next = synchronized(dispatch) {
    // Current playback wins, then nearby read-ahead, then missed blocks in arrival order.
    val current = requests.entries.firstOrNull { (_, request) ->
     wanted[request.view.path] == request.block
    } ?: requests.entries.firstOrNull { (_, request) ->
     wanted[request.view.path]?.let { request.block in it + 1..it + 2 } == true
    } ?: requests.entries.firstOrNull()
    if (current == null) { draining = false; return }
    requests.remove(current.key)
    current.key to current.value
   }
   val (key, request) = next
   val v = request.view
   val block = request.block
   try {
    if (failed.containsKey(v.path)) continue
    val position=block*blockSize
    val count=minOf(blockSize,v.spec.length-position).toInt();val data=ByteArray(count)
    if(v.spec.raw) {
     val remote = v.remote
     if (remote == null) RemoteMedia.readFully(context, v.file, position, data)
     else if (rawReaders.read(v.path, remote, position, data, count) != count)
      throw EOFException("CD audio ended early")
    } else {
     val wave=sources.remove(v.path) ?: run {
      while(sources.size>=2) {val first=sources.entries.first();sources.remove(first.key);first.value.close()}
      val input=RemoteMedia.audioInput(v.file,v.spec.bigEndian,rawReaders) ?: FileAudioInput(v.file,v.file.name+if(v.spec.bigEndian)".cdda-be" else "")
      val digest=java.security.MessageDigest.getInstance("SHA-256").digest(v.path.toByteArray()).take(16).joinToString("") {"%02x".format(it.toInt() and 255)}
      val scratch=File(directory,"queued-$digest.cache")
      CdAudio.openForPlayback(input, scratch, v.spec.waveFrames, processor, cancelled = { closed.get() }) { frames ->
       if (!v.fixedLength) v.observedFrames = frames
      }
     }
     sources[v.path]=wave
     var done=0
     val available=minOf(count.toLong(),(wave.metadata.length!!-44-position).coerceAtLeast(0)).toInt()
     while(done<available) {
      val n=wave.readAt(44+position+done,data,done,available-done)
      if(n<=0)throw EOFException("CD PCM ended early")
      done+=n
     }
    }
    if (!closed.get()) {
     synchronized(cache) { cache[key] = data }
     v.observedFrames?.let { frames ->
      v.observedFrames = null
      CdLoading.rememberPlaybackFrames(context, v.file, frames)
     }
    }
   } catch(error:Throwable) {
    if(!closed.get()){failed[v.path]=error;PlayDiagnostics.failure("cd.audio.failed track=${v.spec.number}",error)}
   } finally {pending.remove(key)}
  }
 }

 fun read(path:String,offset:Long,data:ByteArray,size:Int,into:Int=0):Int {
  if(closed.get())throw IOException("CD audio session is closed")
  val v=views[path] ?: throw FileNotFoundException(path)
  val length=v.spec.length+v.header.size
  if(offset>=length)return 0
  val n=minOf(size.toLong(),length-offset).toInt()
  java.util.Arrays.fill(data,into,into+n,0.toByte())
  var done=0
  if(offset<v.header.size) {
   val take=minOf(n,v.header.size-offset.toInt());v.header.copyInto(data,into,offset.toInt(),offset.toInt()+take);done=take
  }
  var waiting=false
  while(done<n) {
   val position=offset+done-v.header.size;val block=position/blockSize;val inBlock=(position%blockSize).toInt()
   val take=minOf(n-done,(blockSize-inBlock).toInt())
   wanted[path] = block
   val available=synchronized(cache){cache["$path:$block"]}
   if(available!=null)available.copyInto(data,into+done,inBlock,inBlock+take)
   else if(!failed.containsKey(path)) {
    waiting=true
    if(v.materializing)loading?.prioritize(v.spec)
    request(v,block)
   }
   if (available != null || v.remote == null) {
    request(v,block+1);request(v,block+2)
   }
   done+=take
  }
  if(offset+n>v.header.size)CdActivity.read(path,waiting)
  return n
 }
 override fun close() {
  if(!closed.compareAndSet(false,true))return
  synchronized(dispatch) { requests.clear(); pending.clear() }
  executor.shutdownNow()
  views.clear();wanted.clear();synchronized(cache){cache.clear()}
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
