package com.infiniplay

import android.content.Context
import android.os.*
import com.infiniplay.core.*
import java.io.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Owns playback-only CD views. Encoded files are retained, PCM is pulled on demand. */
internal class CdAudioSession private constructor(private val context:Context,private val original:File,
    private val cancelled:()->Boolean,private val rawPcm:Boolean):Closeable {
    private val closed=AtomicBoolean()
    private val loading=CdLoading.load(context,original)
    private var queued:QueuedCdAudio?=null
    val isPreparing get()=queued?.isPreparing==true
    private var dataCount=0
    private val directory=File(context.cacheDir,"cd-live-${java.util.UUID.randomUUID().toString().take(8)}")
    private val descriptors=mutableListOf<ParcelFileDescriptor>()
    private val virtualFiles=linkedMapOf<String,Pair<ParcelFileDescriptor,Long>>()
    private val remoteFiles=ConcurrentHashMap<String,RemoteMedia.Reference>()
    private data class AudioTail(val offset: Long, val queuePath: String)
    private val mixedAudio = mutableMapOf<String, AudioTail>()
    private val dataReaders = RemoteMedia.RandomAccessReaders(context, maxOpen = 3, maxWindows = 64, showWaiting = true)
    private val rawAudioReaders = RemoteMedia.RandomAccessReaders(context, maxOpen = 1, maxWindows = 128, windowSize = 4096)
    private val dataReadFailed = AtomicBoolean()
    @Volatile var onDataReadFailure: ((Exception) -> Unit)? = null

    fun stopRemoteReads() {
        dataReaders.close()
        rawAudioReaders.close()
    }
    private var registered=false
    private var audioCount=0
    private val prepared=mutableMapOf<String,File>()
    lateinit var entry:File
        private set
    private fun checkOpen() {if(closed.get() || cancelled() || Thread.currentThread().isInterrupted)throw InterruptedIOException("CD playback preparation cancelled")}
    private fun inside(parent:File,ref:String,required:Boolean=true):File {
        val file=File(parent,MediaManifest.path(ref)).canonicalFile
        val parent=original.parentFile!!
        val root=if(parent.name.startsWith(".play-cd-"))parent.parentFile!! else parent
        require(file.toPath().startsWith(root.canonicalFile.toPath()) && (!required || file.isFile)) {"Missing or unsafe CD track: $ref"}
        return file
    }
    private fun silentTrack(sectors:Long):CueAudio.FileRef {
        val source=File(directory,"silent${++audioCount}.bin")
        RandomAccessFile(source,"rw").use {it.setLength(sectors*2352)}
        registerData(source,source)
        return CueAudio.FileRef(source.name,"BINARY")
    }

    private fun audio(file:File,ref:String,bigEndian:Boolean,raw:Boolean,sectors:Long):CueAudio.FileRef {
        checkOpen()
        pending(file,ref)?.let {return it}
        val source=inside(file.parentFile!!,ref,required=false)
        try {
            if(!source.isFile || source.length()==0L)return silentTrack(sectors)
            if(raw) {
                if(source.length()/2352<sectors)return silentTrack(sectors)
                val reference = RemoteMedia.reference(source) ?: return data(source)
                val alias = File(directory, "audio${++audioCount}.bin")
                queueRawAudio(alias.absolutePath, source, reference)
                return CueAudio.FileRef(alias.name, "BINARY")
            }
            val key=source.canonicalPath+if(bigEndian)"#be" else ""
            val type=if(rawPcm)"BINARY" else "WAVE"
            prepared[key]?.let {return CueAudio.FileRef(it.name,type)}
            val alias=File(directory,"audio${++audioCount}.${if(rawPcm)"bin" else "wav"}")
            val frames = maxOf(sectors * 588, CdLoading.playbackFrames(context, source, bigEndian))
            val queue=queued ?: QueuedCdAudio(context,directory,loading,rawAudioReaders).also {queued=it}
            queue.add(alias.absolutePath,CdLoading.Track(source.absolutePath,0,source.length(),frames,false,bigEndian),source,!rawPcm,fixedLength=false)
            prepared[key]=alias
            return CueAudio.FileRef(alias.name,type)
        } catch(error:Exception) {
            if(error is InterruptedException)throw error
            checkOpen()
            PlayDiagnostics.failure("cd.audio.layout file=${source.name}",error)
        } catch(error:LinkageError) {
            PlayDiagnostics.failure("cd.audio.layout file=${source.name}",error)
        }
        return silentTrack(sectors)
    }

    private fun registerData(alias:File,source:File) {
        val reference=RemoteMedia.reference(source)
        if(reference!=null) remoteFiles[alias.absolutePath]=reference
        else {
            val descriptor=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY)
            descriptors.add(descriptor);virtualFiles[alias.absolutePath]=descriptor to source.length()
        }
        CdActivity.register(alias.absolutePath,CdActivity.Track(0))
    }
    private fun data(source:File):CueAudio.FileRef {
        val alias=File(directory,"data${++dataCount}.${source.extension.ifEmpty {"bin"}}")
        registerData(alias,source)
        return CueAudio.FileRef(alias.name,"BINARY")
    }
    private fun queueRawAudio(path: String, source: File, reference: RemoteMedia.Reference) {
        val queue = queued ?: QueuedCdAudio(context, directory, loading, rawAudioReaders).also { queued = it }
        val track = CdLoading.Track(source.absolutePath, 0, reference.length, 0, raw = true, bigEndian = false)
        queue.add(path, track, source, wave = false, remote = reference)
    }

    private fun mixedData(source: File, audioStart: Long?): CueAudio.FileRef {
        val alias = data(source)
        val path = File(directory, alias.path()).absolutePath
        val reference = remoteFiles[path]
        if (reference != null && audioStart != null && audioStart in 1 until reference.length) {
            val queuePath = "$path.cdda"
            val audio = reference.copy(offset = reference.offset + audioStart, length = reference.length - audioStart)
            queueRawAudio(queuePath, source, audio)
            mixedAudio[path] = AudioTail(audioStart, queuePath)
        }
        return alias
    }

    private fun pending(file:File,reference:String):CueAudio.FileRef? {
        val plan=loading ?: return null
        val path=File(file.canonicalFile.parentFile,MediaManifest.path(reference)).absoluteFile.toPath().normalize()
        require(path.startsWith(plan.root.toPath())) {"Unsafe pending CD path"}
        val relative=plan.root.toPath().relativize(path).toString()
        val spec=plan.track(relative) ?: return null
        val wave=!rawPcm && !spec.raw
        val alias=File(directory,"audio${++audioCount}.${if(wave)"wav" else "bin"}")
        val queue=queued ?: QueuedCdAudio(context,directory,loading,rawAudioReaders).also {queued=it}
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
        val audioSectors=if(file.extension.equals("cue",true))CueAudio.audioOnlySectors(text) else emptyMap()
        val audioTails = if (file.extension.equals("cue", true)) CueAudio.trailingRawAudio(text) else emptyMap()
        val output=if(file.extension.equals("gdi",true)) {
            MediaManifest.rewriteGdi(text) {ref->data(inside(file.parentFile!!,ref)).path()}
        } else if(file.extension.equals("m3u",true)) text.lineSequence().joinToString("\n") {line ->
            val trimmed=line.trim()
            if(trimmed.isEmpty() || trimmed.startsWith("#"))line else {
                val source=inside(file.parentFile!!,trimmed)
                if(source.extension.lowercase() in setOf("cue","m3u","gdi"))manifest(source).name else data(source).path()
            }
        } else {
            CueAudio.rewriteFiles(text,
                {ref,be ->audio(file,ref,be,false,audioSectors[ref] ?: 1)},
                {ref,_ ->audioSectors[ref]?.let {audio(file,ref,false,true,it)} ?: mixedData(inside(file.parentFile!!,ref), audioTails[ref])})
        }
        dest.writeText(output)
        PlayDiagnostics.event("cd.runtime.manifest","${dest.name}\n$output")
        return dest
    }
    /** Register before core creation, so even retro_set_environment can negotiate the VFS. */
    fun registerNativeFiles() = synchronized(registrationLock) {
        checkOpen()
        NativeScreens.privateFiles(virtualFiles.keys.toTypedArray(),virtualFiles.values.map {it.first.fd}.toIntArray(),virtualFiles.values.map {it.second}.toLongArray())
        CdTrackReads.session=this
        val lengths=linkedMapOf<String,Long>()
        remoteFiles.forEach {(path,reference)->lengths[path]=reference.length}
        val hiddenAudioViews = mixedAudio.values.mapTo(hashSetOf()) { it.queuePath }
        queued?.readers().orEmpty().filterNot { it.path in hiddenAudioViews }
            .forEach { lengths[it.path] = it.spec.length + it.header.size }
        if(lengths.isEmpty())NativeScreens.privateReaders(null,null,null)
        else NativeScreens.privateReaders(CdTrackReads::class.java,lengths.keys.toTypedArray(),lengths.values.toLongArray())
        NativeScreens.discEvents(CdActivity::class.java)
        registrationOwner=this
        registered=true
    }

    internal fun readPrivate(path:String,offset:Long,data:ByteArray,size:Int):Int {
        if(closed.get())throw IOException("CD media session is closed")
        val reference=remoteFiles[path]
        if (reference != null) {
            val audio = mixedAudio[path]
            if (audio != null && offset >= audio.offset) {
                return checkNotNull(queued).read(audio.queuePath, offset - audio.offset, data, size)
            }
            if (dataReadFailed.get()) return -1
            val dataSize = if (audio == null) size else minOf(size.toLong(), audio.offset - offset).toInt()
            try {
                CdActivity.read(path, false)
                val dataReference = if (audio == null) reference else reference.copy(length = audio.offset)
                val read = dataReaders.read(path, dataReference, offset, data, dataSize)
                if (audio == null || read != dataSize || dataSize == size) return read
                val audioRead = checkNotNull(queued).read(audio.queuePath, 0, data, size - read, into = read)
                return read + audioRead
            } catch (error: Exception) {
                if (dataReadFailed.compareAndSet(false, true)) {
                    PlayDiagnostics.failure("media.random-access.failed file=${File(path).name} offset=$offset count=$size", error)
                    onDataReadFailure?.invoke(error)
                }
                return -1
            }
        }
        return queued?.read(path,offset,data,size) ?: -1
    }
    override fun close() {
        if(!closed.compareAndSet(false,true))return
        stopRemoteReads()
        loading?.close()
        (virtualFiles.keys+remoteFiles.keys+queued?.readers().orEmpty().map {it.path}).forEach(CdActivity::unregister)
        queued?.close()
        synchronized(registrationLock) {
            if(registered && registrationOwner===this) {
                NativeScreens.privateFiles(null,null,null)
                NativeScreens.privateReaders(null,null,null);NativeScreens.discEvents(null)
                CdTrackReads.session=null
                registrationOwner=null
            }
        }
        descriptors.forEach {runCatching {it.close()}}
        directory.deleteRecursively()
    }
    companion object {
        private val registrationLock=Any()
        private var registrationOwner:CdAudioSession?=null
        private val cleaned=mutableSetOf<String>()
        fun prepare(context:Context,entry:File,cancelled:()->Boolean={false},rawPcm:Boolean=false,cdSystem:Boolean=false):CdAudioSession {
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
            val session=CdAudioSession(context,entry,cancelled,rawPcm)
            try {
                if(entry.extension.lowercase() in setOf("cue","m3u","gdi")) {
                    session.directory.mkdirs()
                    session.entry=session.manifest(entry)
                } else if(cdSystem) {
                    session.directory.mkdirs()
                    session.entry=File(session.directory,"disc.${entry.extension.ifEmpty {"bin"}}")
                    session.registerData(session.entry,entry)
                } else session.entry=entry
                session.loading?.let {plan ->
                    plan.onError={track,error->session.queued?.materializationFailed(track,error)}
                    plan.start()
                }
                return session
            } catch(error:Throwable) {session.close();throw error}
        }
    }
}
