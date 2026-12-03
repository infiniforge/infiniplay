package com.infiniplay

import android.content.Context
import android.os.*
import com.infinifolder.audio.*
import com.infinifolder.audio.stream.FileAudioInput
import com.infiniplay.core.*
import java.io.*
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

/** Owns playback-only CD views. Encoded files are retained, PCM is pulled on demand. */
internal class CdAudioSession private constructor(private val context:Context,private val original:File,
    private val cancelled:()->Boolean,private val allowVorbis:Boolean,private val rawPcm:Boolean,private val onProgress:(String)->Unit):Closeable {
    private val closed=AtomicBoolean()
    private val directory=File(context.cacheDir,"cd-live-${java.util.UUID.randomUUID().toString().take(8)}")
    private val descriptors=mutableListOf<ParcelFileDescriptor>()
    private val nativeInputs=mutableListOf<RandomAccessFile>()
    private val virtualFiles=linkedMapOf<String,Pair<ParcelFileDescriptor,Long>>()
    private var registered=false
    private val audioLock=Any()
    private val activeSources=linkedMapOf<String,AudioWaveSource>()
    private var audioCount=0
    private val prepared=mutableMapOf<String,File>()
    private var handler:HandlerThread?=null
    lateinit var entry:File
        private set
    private fun callbackHandler():Handler {
        val thread=handler ?: HandlerThread("CD audio reads").apply {start();handler=this}
        return Handler(thread.looper)
    }
    private fun checkOpen() {if(closed.get() || cancelled() || Thread.currentThread().isInterrupted)throw InterruptedIOException("CD playback preparation cancelled")}
    private fun inside(parent:File,ref:String):File {
        val file=File(parent,MediaManifest.path(ref)).canonicalFile
        val parent=original.parentFile!!
        val root=if(parent.name.startsWith(".play-cd-"))parent.parentFile!! else parent
        require(file.toPath().startsWith(root.canonicalFile.toPath()) && file.isFile) {"Missing or unsafe CD track: $ref"}
        return file
    }
    private fun link(source:File,name:String):File {
        val dest=File(directory,name)
        if(!dest.exists())Files.createSymbolicLink(dest.toPath(),source.toPath())
        return dest
    }
    private fun audio(source:File,bigEndian:Boolean):CueAudio.FileRef {
        checkOpen()
        onProgress("Checking disc audio…")
        val input=FileAudioInput(source,if(bigEndian)source.name+".cdda-be" else source.name)
        val native=(if(bigEndian)null else CdAudio.nativeFileType(input))?.takeIf {it!="OGG" || allowVorbis}
        if(native=="WAVE" && rawPcm) {
            val range=CdAudio.nativePcmRange(input) ?: throw IOException("WAVE PCM range changed")
            val length=((range.length+2351)/2352)*2352
            val file=RandomAccessFile(source,"r");nativeInputs.add(file)
            val alias=File(directory,"native${++audioCount}.bin")
            val descriptor=AudioPcmDescriptor.openReadOnly(context,length,callbackHandler(),readAt={offset,data,size ->
                checkOpen()
                val n=minOf(size.toLong(),(range.length-offset).coerceAtLeast(0)).toInt()
                synchronized(file) {if(n>0){file.seek(range.offset+offset);file.readFully(data,0,n)}}
                java.util.Arrays.fill(data,n,size,0.toByte());size
            },onError={error,offset,size->PlayDiagnostics.failure("audio.native.read.failed offset=$offset count=$size",error)})
            descriptors.add(descriptor);virtualFiles[alias.absolutePath]=descriptor to length
            PlayDiagnostics.event("audio.native.pcm","file=${source.name} offset=${range.offset} bytes=${range.length}; no decoding/cache")
            return CueAudio.FileRef(alias.name,"BINARY")
        }
        if(native!=null) {
            val alias=link(source,"native${prepared.size+audioCount}-${source.name}")
            PlayDiagnostics.event("audio.native","file=${source.name} type=$native encoded bytes=${source.length()}")
            return CueAudio.FileRef(alias.name,native)
        }
        val key=source.canonicalPath+if(bigEndian)"#be" else ""
        prepared[key]?.let {return CueAudio.FileRef(it.name,if(rawPcm)"BINARY" else "WAVE")}
        val trackNumber=++audioCount
        val scratch=File(directory,"pcm$trackNumber.cache")
        val cacheKey=java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") {"%02x".format(it.toInt() and 255)}
        var lastProgress=0L
        fun openWave()=CdAudio.open(input,scratch,4L*1024*1024*1024,cancelled={closed.get() || cancelled()},
            frameCountCache=File(context.cacheDir,"cd-lengths/$cacheKey.txt"),onLengthScan={frames ->
                val now=SystemClock.elapsedRealtime()
                if(frames==0L || now-lastProgress>=1000) {
                    PlayDiagnostics.event("audio.length.scan","file=${source.name} frames=$frames; counting only, no PCM file")
                    onProgress("Checking audio duration · ${frames/44100}s…")
                    lastProgress=now
                }
            })
        // Inspect/measure one track at a time. Do not retain a decoder for every
        // track on a disc; the proxy reopens one only when its bytes are requested.
        val plan=openWave()
        val waveLength=plan.metadata.length ?: throw IOException("CD audio has no exact byte length")
        val length=waveLength-if(rawPcm)44 else 0
        val format=plan.preparation.format
        PlayDiagnostics.event("audio.streaming","file=${source.name} decoder=${plan.preparation.decoder} encoded=${source.length()} virtual=$length progressive=${plan.progressive} cache=${scratch.length()} format=$format")
        plan.close()
        fun read(offset:Long,size:Int,data:ByteArray):Int=synchronized(audioLock) {
            checkOpen()
            val existing=activeSources.remove(key)
            val wave=existing ?: run {
                while(activeSources.size>=2) {
                    val first=activeSources.entries.first();activeSources.remove(first.key);first.value.close()
                }
                openWave().also {
                    if(it.metadata.length!=waveLength || it.preparation.format!=format) {it.close();throw IOException("CD audio format changed after inspection")}
                }
            }
            activeSources[key]=wave
            wave.readAt(offset+if(rawPcm)44 else 0,data,0,size).coerceAtLeast(0)
        }
        val descriptor=AudioPcmDescriptor.openReadOnly(context,length,callbackHandler(),
            readAt={offset,data,size->read(offset,size,data)},onError={error,offset,size->
                PlayDiagnostics.failure("audio.read.failed file=${source.name} offset=$offset count=$size",error)
            })
        descriptors.add(descriptor)
        val alias=File(directory,"audio$trackNumber.${if(rawPcm)"bin" else "wav"}")
        virtualFiles[alias.absolutePath]=descriptor to length
        prepared[key]=alias
        return CueAudio.FileRef(alias.name,if(rawPcm)"BINARY" else "WAVE")
    }
    private fun manifest(file:File):File {
        checkOpen()
        prepared[file.canonicalPath]?.let {return it}
        val dest=File(directory,"disc${prepared.size}.${file.extension.lowercase()}")
        prepared[file.canonicalPath]=dest
        require(file.length()<=1024*1024) {"CD descriptor exceeds 1 MiB"}
        val text=file.readText()
        val output=if(file.extension.equals("m3u",true)) text.lineSequence().joinToString("\n") {line ->
            val trimmed=line.trim()
            if(trimmed.isEmpty() || trimmed.startsWith("#"))line else {
                val source=inside(file.parentFile!!,trimmed)
                if(source.extension.lowercase() in setOf("cue","m3u"))manifest(source).name else link(source,source.name).name
            }
        } else {
            // Raw BINARY tracks stay unchanged. Encoded audio is native or a positional WAVE view.
            for(ref in MediaManifest.references(file.name,text)) {
                val source=inside(file.parentFile!!,ref)
                link(source,ref)
            }
            CueAudio.rewriteFiles(text) {ref,be ->audio(inside(file.parentFile!!,ref),be)}
        }
        dest.writeText(output)
        PlayDiagnostics.event("cd.runtime.manifest","${dest.name}\n$output")
        return dest
    }
    /** Register before core creation, so even retro_set_environment can negotiate the VFS. */
    fun registerNativeFiles() {
        checkOpen()
        NativeScreens.privateFiles(virtualFiles.keys.toTypedArray(),virtualFiles.values.map {it.first.fd}.toIntArray(),virtualFiles.values.map {it.second}.toLongArray())
        registered=true
    }
    override fun close() {
        if(!closed.compareAndSet(false,true))return
        if(registered)NativeScreens.privateFiles(null,null,null)
        descriptors.forEach {runCatching {it.close()}}
        nativeInputs.forEach {runCatching {it.close()}}
        synchronized(audioLock) {activeSources.values.forEach {runCatching {it.close()}};activeSources.clear()}
        handler?.quitSafely()
        directory.deleteRecursively()
    }
    companion object {
        private val cleaned=mutableSetOf<String>()
        fun prepare(context:Context,entry:File,cancelled:()->Boolean={false},allowVorbis:Boolean=false,rawPcm:Boolean=false,onProgress:(String)->Unit={}):CdAudioSession {
            synchronized(cleaned) {
                if(cleaned.add(context.cacheDir.absolutePath))context.cacheDir.listFiles().orEmpty()
                    .filter {it.name.startsWith("cd-live-") && it.isDirectory}.forEach {it.deleteRecursively()}
            }
            val session=CdAudioSession(context,entry,cancelled,allowVorbis,rawPcm,onProgress)
            try {
                if(entry.extension.lowercase() in setOf("cue","m3u")) {
                    session.directory.mkdirs()
                    AudioProcessing.initialize(context)
                    session.entry=session.manifest(entry)
                } else session.entry=entry
                return session
            } catch(error:Throwable) {session.close();throw error}
        }
    }
}
