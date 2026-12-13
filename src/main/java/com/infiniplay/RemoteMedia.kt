package com.infiniplay

import android.content.Context
import android.os.ParcelFileDescriptor
import android.system.Os
import com.infinifolder.audio.AudioInput
import com.infinifolder.audio.AudioBytes
import io.github.gretchycat.infiniselect.*
import org.json.JSONObject
import java.io.*
import java.util.LinkedHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Private emulator path metadata. All external byte access remains in InfiniSelect. */
internal object RemoteMedia {
    private const val MAP = ".remote-media-v1.json"
    data class Reference(val source: String, val sourceSize: Long, val offset: Long, val length: Long)
    private fun json(root: File) = File(root,MAP).takeIf {it.isFile}?.let {JSONObject(it.readText())} ?: JSONObject()
    private fun save(root: File, file: File, ref: Reference) {
        val key=root.canonicalFile.toPath().relativize(file.canonicalFile.toPath()).toString()
        require(!key.startsWith(".."))
        val map=json(root).put(key,JSONObject().put("source",ref.source).put("size",ref.sourceSize).put("offset",ref.offset).put("length",ref.length))
        val temp=File(root,"$MAP.part");temp.writeText(map.toString())
        java.nio.file.Files.move(temp.toPath(),File(root,MAP).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }
    fun reference(file: File): Reference? {
        val canonical=file.canonicalFile
        var root=canonical.parentFile
        repeat(12) {
            if(root==null)return null
            val current=root!!
            if(File(current,MAP).isFile) {
                val key=current.toPath().relativize(canonical.toPath()).toString()
                val value=json(current).optJSONObject(key) ?: return null
                return Reference(value.getString("source"),value.getLong("size"),value.getLong("offset"),value.getLong("length"))
            }
            root=current.parentFile
        }
        return null
    }
    /** Sparse private scaffolding lets existing metadata parsers keep their local path contract. */
    fun prepare(node: MediaSources.Node, target: File, root: File): Boolean {
        val source=node.reference ?: return false
        val device=node.device() ?: return false
        require(device.size in 1..(4L*1024*1024*1024))
        target.parentFile!!.mkdirs()
        RandomAccessFile(target,"rw").use { it.setLength(device.size) }
        save(root,target,Reference(source,device.size,0,device.size))
        PlayDiagnostics.event("media.range.ready","file=${target.name} bytes=${device.size} header=0; payload stays with InfiniSelect")
        return true
    }
    fun slice(context: Context, source: File, target: File, root: File, offset: Long, length: Long) {
        val original=reference(source) ?: throw IOException("TOC source has no random-access reference")
        require(offset>=0 && length>0 && offset<=original.length-length)
        val ref=original.copy(offset=Math.addExact(original.offset,offset),length=length)
        target.parentFile!!.mkdirs()
        RandomAccessFile(target,"rw").use {it.setLength(length)}
        save(root,target,ref)
    }
    fun readFully(context: Context, file: File, offset: Long, bytes: ByteArray) {
        val ref=reference(file)
        if(ref==null) {RandomAccessFile(file,"r").use {it.seek(offset);it.readFully(bytes)};return}
        require(offset>=0 && offset<=ref.length-bytes.size)
        val resolved=InfiniSelect.requireSource(context,ref.source)
        require(resolved.sizeBytes==null || resolved.sizeBytes==ref.sourceSize) {"Source media changed size since preparation"}
        StorageAccess.openRandomAccess(context,resolved.contentUri).use {input ->
            var at=0
            while(at<bytes.size) {val n=input.readAt(ref.offset+offset+at,bytes,at,bytes.size-at);if(n<=0)throw EOFException("Short source header");at+=n}
        }
    }
    fun hydrate(context: Context, file: File, offset: Long, length: Int) {
        val ref=reference(file) ?: return
        require(offset>=0 && length>=0 && offset<=ref.length-length)
        val resolved=InfiniSelect.requireSource(context,ref.source)
        require(resolved.sizeBytes==null || resolved.sizeBytes==ref.sourceSize) {"Source media changed size since preparation"}
        StorageAccess.openRandomAccess(context,resolved.contentUri).use {input ->
            val bytes=ByteArray(length);var at=0
            while(at<length) {val n=input.readAt(ref.offset+offset+at,bytes,at,length-at);if(n<0)throw EOFException("Short source header");at+=n}
            RandomAccessFile(file,"rw").use {it.seek(offset);it.write(bytes)}
        }
    }
    fun open(context: Context, file: File): ParcelFileDescriptor? {
        val ref=reference(file) ?: return null
        val resolved=InfiniSelect.requireSource(context,ref.source)
        require(resolved.sizeBytes==null || resolved.sizeBytes==ref.sourceSize) {"Source media changed size since preparation"}
        val descriptor=StorageAccess.openReadWindow(context,resolved,ref.offset,ref.length)
        PlayDiagnostics.event("media.range.open","file=${file.name} offset=${ref.offset} length=${ref.length}")
        return descriptor
    }
    /** Bounded direct readers for native VFS files backed by InfiniSelect references. */
    class RandomAccessReaders(private val context:Context, private val maxOpen:Int=4):Closeable {
        private val sources=LinkedHashMap<String,RandomAccessSource>(maxOpen,0.75f,true)
        private data class Pending(val path:String,val position:Long,val count:Int,val started:Long,
            val reported:AtomicBoolean=AtomicBoolean())
        private val pending=AtomicReference<Pending?>()
        private var watchdog:ScheduledExecutorService?=null
        init {require(maxOpen>0)}

        @Synchronized fun read(path:String,ref:Reference,position:Long,data:ByteArray,length:Int):Int {
            require(position>=0 && length>=0 && length<=data.size) {"Invalid virtual media read"}
            if(position>=ref.length)return 0
            val count=minOf(length.toLong(),ref.length-position).toInt()
            if(count==0)return 0
            startWatchdog()
            val operation=Pending(File(path).name,position,count,System.nanoTime())
            pending.set(operation)
            try {
                val input=sources[ref.source] ?: open(path,ref)
                val result=input.readAt(Math.addExact(ref.offset,position),data,0,count)
                val elapsed=(System.nanoTime()-operation.started)/1_000_000
                if(operation.reported.get())PlayDiagnostics.event("media.random-access.resumed",
                    "file=${operation.path} offset=$position requested=$count returned=$result elapsed_ms=$elapsed")
                else if(elapsed>=250)PlayDiagnostics.event("media.random-access.slow",
                    "file=${operation.path} offset=$position requested=$count returned=$result elapsed_ms=$elapsed")
                if(result<0)throw EOFException("Random-access source ended inside ${operation.path} at $position")
                return result
            } finally {pending.compareAndSet(operation,null)}
        }

        private fun startWatchdog() {
            if(watchdog!=null)return
            watchdog=Executors.newSingleThreadScheduledExecutor {task->Thread(task,"InfiniSelect random-read watch").apply {isDaemon=true}}
                .also {executor->executor.scheduleAtFixedRate({
                    val operation=pending.get()
                    if(operation!=null) {
                        val elapsed=(System.nanoTime()-operation.started)/1_000_000
                        if(elapsed>=1000 && operation.reported.compareAndSet(false,true))
                            PlayDiagnostics.event("media.random-access.wait",
                                "file=${operation.path} offset=${operation.position} count=${operation.count} elapsed_ms=$elapsed")
                    }
                },1,1,TimeUnit.SECONDS)}
        }

        private fun open(path:String,ref:Reference):RandomAccessSource {
            val resolved=InfiniSelect.requireSource(context,ref.source)
            require(resolved.sizeBytes==null || resolved.sizeBytes==ref.sourceSize) {"Source media changed size since preparation"}
            val input=StorageAccess.openRandomAccess(context,resolved.contentUri)
            try {
                require(input.size==null || input.size==ref.sourceSize) {"Random-access source changed size since preparation"}
                sources[ref.source]=input
                while(sources.size>maxOpen) {
                    val eldest=sources.entries.iterator().next()
                    sources.remove(eldest.key)?.close()
                }
                PlayDiagnostics.event("media.random-access.open",
                    "file=${File(path).name} offset=${ref.offset} length=${ref.length} source_size=${ref.sourceSize}")
                return input
            } catch(error:Throwable) {
                input.close()
                throw error
            }
        }

        @Synchronized override fun close() {
            watchdog?.shutdownNow();watchdog=null
            pending.set(null)
            sources.values.forEach {runCatching {it.close()}}
            sources.clear()
        }
    }

    fun audioInput(context: Context, file: File, bigEndian: Boolean): AudioInput? {
        val ref=reference(file) ?: return null
        return object: AudioInput {
            override val name=file.name+if(bigEndian)".cdda-be" else ""
            override fun open(): AudioBytes {
                val descriptor=checkNotNull(RemoteMedia.open(context,file))
                return object: AudioBytes {
                    override val size=ref.length
                    override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
                        Os.pread(descriptor.fileDescriptor,buffer,offset,length,position).let {if(it==0 && length>0)-1 else it}
                    override fun close() = descriptor.close()
                }
            }
        }
    }
}
