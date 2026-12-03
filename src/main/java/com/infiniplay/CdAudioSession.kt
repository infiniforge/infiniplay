package com.infiniplay

import android.content.Context
import android.os.*
import com.infinifolder.audio.*
import com.infinifolder.audio.stream.FileAudioInput
import com.infiniplay.core.*
import java.io.*
import java.util.concurrent.atomic.AtomicBoolean

/** Owns playback-only CD views. Encoded files are retained, PCM is pulled on demand. */
internal class CdAudioSession private constructor(private val context:Context,private val original:File,
    private val cancelled:()->Boolean,private val allowVorbis:Boolean,private val rawPcm:Boolean,private val onProgress:(String)->Unit):Closeable {
    private val closed=AtomicBoolean()
    private val loading=CdLoading.load(context,original)
    private var queued:QueuedCdAudio?=null
    private var dataCount=0
    private val directory=File(context.cacheDir,"cd-live-${java.util.UUID.randomUUID().toString().take(8)}")
    private val descriptors=mutableListOf<ParcelFileDescriptor>()
    private val nativeInputs=mutableListOf<RandomAccessFile>()
    private val virtualFiles=linkedMapOf<String,Pair<ParcelFileDescriptor,Long>>()
    private var registered=false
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
    private fun audio(source:File,bigEndian:Boolean,trackNumber:Int):CueAudio.FileRef {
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
            val alias=data(source)
            PlayDiagnostics.event("audio.native","file=${source.name} type=$native encoded bytes=${source.length()}")
            return CueAudio.FileRef(alias.path(),native)
        }
        val key=source.canonicalPath+if(bigEndian)"#be" else ""
        prepared[key]?.let {return CueAudio.FileRef(it.name,if(rawPcm)"BINARY" else "WAVE")}
        val aliasNumber=++audioCount
        val scratch=File(directory,"pcm$aliasNumber.cache")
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
        // track on a disc; background readers keep at most two active decoders.
        val plan=openWave()
        val waveLength=plan.metadata.length ?: throw IOException("CD audio has no exact byte length")
        val length=waveLength-if(rawPcm)44 else 0
        val format=plan.preparation.format
        PlayDiagnostics.event("audio.streaming","file=${source.name} decoder=${plan.preparation.decoder} encoded=${source.length()} virtual=$length progressive=${plan.progressive} cache=${scratch.length()} format=$format")
        plan.close()
        scratch.delete()
        val alias=File(directory,"audio$aliasNumber.${if(rawPcm)"bin" else "wav"}")
        val queue=queued ?: QueuedCdAudio(context,directory,loading).also {queued=it}
        queue.add(alias.absolutePath,CdLoading.Track(source.name,trackNumber,source.length(),format.totalFrames!!,false,bigEndian),source,!rawPcm)
        prepared[key]=alias
        return CueAudio.FileRef(alias.name,if(rawPcm)"BINARY" else "WAVE")
    }

    private fun data(source:File):CueAudio.FileRef {
        val alias=File(directory,"data${++dataCount}.${source.extension.ifEmpty {"bin"}}")
        val descriptor=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY)
        descriptors.add(descriptor);virtualFiles[alias.absolutePath]=descriptor to source.length()
        CdActivity.register(alias.absolutePath,CdActivity.Track(0,{false}))
        return CueAudio.FileRef(alias.name,"BINARY")
    }
    private fun pending(file:File,reference:String):CueAudio.FileRef? {
        val plan=loading ?: return null
        val path=File(file.canonicalFile.parentFile,MediaManifest.path(reference)).absoluteFile.toPath().normalize()
        require(path.startsWith(plan.root.toPath())) {"Unsafe pending CD path"}
        val relative=plan.root.toPath().relativize(path).toString()
        val spec=plan.track(relative) ?: return null
        val wave=!rawPcm && !spec.raw
        val alias=File(directory,"audio${++audioCount}.${if(wave)"wav" else "bin"}")
        val queue=queued ?: QueuedCdAudio(context,directory,loading).also {queued=it}
        queue.add(alias.absolutePath,spec,plan.file(spec),wave)
        return CueAudio.FileRef(alias.name,if(wave)"WAVE" else "BINARY")
    }
    private fun manifest(file:File):File {
        checkOpen()
        prepared[file.canonicalPath]?.let {return it}
        val dest=File(directory,"disc${prepared.size}.${file.extension.lowercase()}")
        prepared[file.canonicalPath]=dest
        require(file.length()<=1024*1024) {"CD descriptor exceeds 1 MiB"}
        val text=file.readText()
        val audioNumbers=if(file.extension.equals("cue",true))CdLoading.audioFiles(text) else emptyMap()
        val output=if(file.extension.equals("m3u",true)) text.lineSequence().joinToString("\n") {line ->
            val trimmed=line.trim()
            if(trimmed.isEmpty() || trimmed.startsWith("#"))line else {
                val source=inside(file.parentFile!!,trimmed)
                if(source.extension.lowercase() in setOf("cue","m3u"))manifest(source).name else data(source).path()
            }
        } else {
            CueAudio.rewriteFiles(text,
                {ref,be ->pending(file,ref) ?: audio(inside(file.parentFile!!,ref),be,audioNumbers[ref]?.first ?: 1)},
                {ref,_ ->pending(file,ref) ?: data(inside(file.parentFile!!,ref))})
        }
        dest.writeText(output)
        PlayDiagnostics.event("cd.runtime.manifest","${dest.name}\n$output")
        return dest
    }
    /** Register before core creation, so even retro_set_environment can negotiate the VFS. */
    fun registerNativeFiles() {
        checkOpen()
        NativeScreens.privateFiles(virtualFiles.keys.toTypedArray(),virtualFiles.values.map {it.first.fd}.toIntArray(),virtualFiles.values.map {it.second}.toLongArray())
        queued?.let {queue ->
            CdTrackReads.session=queue
            val readers=queue.readers()
            NativeScreens.privateReaders(CdTrackReads::class.java,readers.map {it.path}.toTypedArray(),readers.map {it.spec.length+it.header.size}.toLongArray())
        }
        NativeScreens.discEvents(CdActivity::class.java)
        registered=true
    }
    override fun close() {
        if(!closed.compareAndSet(false,true))return
        loading?.close()
        (virtualFiles.keys+queued?.readers().orEmpty().map {it.path}).forEach(CdActivity::unregister)
        queued?.close()
        if(registered) {
            NativeScreens.privateFiles(null,null,null)
            NativeScreens.privateReaders(null,null,null);NativeScreens.discEvents(null)
            CdTrackReads.session=null
        }
        descriptors.forEach {runCatching {it.close()}}
        nativeInputs.forEach {runCatching {it.close()}}
        handler?.quitSafely()
        directory.deleteRecursively()
    }
    companion object {
        private val cleaned=mutableSetOf<String>()
        fun prepare(context:Context,entry:File,cancelled:()->Boolean={false},allowVorbis:Boolean=false,rawPcm:Boolean=false,cdSystem:Boolean=false,onProgress:(String)->Unit={}):CdAudioSession {
            synchronized(cleaned) {
                if(cleaned.add(context.cacheDir.absolutePath))context.cacheDir.listFiles().orEmpty()
                    .filter {it.name.startsWith("cd-live-") && it.isDirectory}.forEach {it.deleteRecursively()}
            }
            val games=File(context.filesDir,"games").canonicalFile.toPath()
            val path=entry.canonicalFile.toPath()
            if(path.startsWith(games) && games.relativize(path).nameCount>1) {
                val root=games.resolve(games.relativize(path).getName(0)).toFile()
                val repaired=CdBootMedia.repairRelocatedLinks(root)
                if(repaired>0)PlayDiagnostics.event("cd.cached.links.repaired","game=${root.name} aliases=$repaired; no source download")
            }
            val session=CdAudioSession(context,entry,cancelled,allowVorbis,rawPcm,onProgress)
            try {
                if(entry.extension.lowercase() in setOf("cue","m3u")) {
                    session.directory.mkdirs()
                    AudioProcessing.initialize(context)
                    session.entry=session.manifest(entry)
                } else if(cdSystem) {
                    session.directory.mkdirs()
                    session.entry=File(session.directory,"disc.${entry.extension.ifEmpty {"bin"}}")
                    val descriptor=ParcelFileDescriptor.open(entry,ParcelFileDescriptor.MODE_READ_ONLY)
                    session.descriptors.add(descriptor);session.virtualFiles[session.entry.absolutePath]=descriptor to entry.length()
                    CdActivity.register(session.entry.absolutePath,CdActivity.Track(0,{false}))
                } else session.entry=entry
                session.loading?.let {plan ->
                    plan.onReady={session.queued?.materialized(it)}
                    plan.onError={track,error->session.queued?.materializationFailed(track,error)}
                    plan.start()
                }
                return session
            } catch(error:Throwable) {session.close();throw error}
        }
    }
}
