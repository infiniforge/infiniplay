package com.infiniplay

import android.content.Context
import com.infinifolder.archive.ArchiveFormats
import com.infinifolder.archive.BlockDevice
import com.infinifolder.archive.BlockDeviceInputStream
import android.net.Uri
import android.os.SystemClock
import com.infiniplay.core.*
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.*
import java.io.*
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Owns InfiniSelect access handles for one import/probe. Container storage stays in Folder. */
internal class MediaSources(
    private val context: Context,
    item: SelectionItem,
    private val allowEstimatedDisc: Boolean = false,
    private val listings: FolderStorage.ListingCache? = null,
    private val progress: (String, Long?, Long?) -> Unit = { _, _, _ -> },
) : Closeable {
    interface Node : Closeable {
        override fun close() {}
        val name: String
        val reference: String? get() = null
        val size: Long?
        fun device(): BlockDevice?
        fun open(): InputStream
        fun relative(reference: String): Node
    }
    private val handles = mutableListOf<Closeable>()
    init { progress("Resolving ${item.name}…",null,null); PlayDiagnostics.event("source.resolve.begin", "name=${item.name}") }
    val source = InfiniSelect.requireSelectedSource(context,item.contentUri,item.authoritativeUri.toString(),item.name,item.mimeType,item.sizeBytes)
    init { PlayDiagnostics.event("source.resolve.done", "name=${item.name}") }
    private val root = Direct(source)
    private var container: Container? = null
    var estimatedDisc=false;private set
    class EstimatedDisc(val tracks:List<String>):IOException("Numbered ISO/MP3 set needs layout confirmation")
    fun entry(system:Console?=null, probe:Boolean=false, optionalAudio:Boolean=probe): Node {
        val selected=if(isArchive(root.name)) (container ?: Container().also {container=it}).entry(probe,optionalAudio) else root
        val loose=NumberedDisc.firstIso(selected.name) && (system in CdLoading.systems || allowEstimatedDisc)
        val required=system!=null && MediaSystem.needsDiscManifest(system,selected.name)
        if(!required && !loose)return selected
        val stem=selected.name.substringAfterLast('/').substringBeforeLast('.')
        var missing:FileNotFoundException?=null
        for(extension in listOf("cue","CUE","toc","TOC","ccd","CCD")) {
            var descriptor:Node?=null
            try {
                val companion = selected.relative("$stem.$extension")
                descriptor = companion
                val bytes = readDescriptor(companion)
                MediaManifest.references(companion.name, String(bytes, Charsets.UTF_8))
                PlayDiagnostics.event("disc.companion","selected=" + selected.name + " descriptor=" + companion.name)
                return object : Node by companion {
                    override val size = bytes.size.toLong()
                    override fun device(): BlockDevice? = null
                    override fun open(): InputStream = ByteArrayInputStream(bytes)
                }
            } catch(error:FileNotFoundException) {missing=error}
              finally {descriptor?.close()}
        }
        if(loose) {
            val names=container?.siblings(selected.name) ?: siblingNames(selected)
            val existing=names.firstOrNull {candidate ->
                listOf("cue","toc","ccd").any {candidate.substringAfterLast('/').equals("$stem.$it",true)}
            }
            if(existing!=null)return selected.relative(existing.substringAfterLast('/'))
            val plan=NumberedDisc.propose(names,selected.name)
            if(plan!=null) {
                if(!allowEstimatedDisc)throw EstimatedDisc(plan.files())
                estimatedDisc=true
                PlayDiagnostics.event("disc.estimated","tracks=${plan.files().size} pregap_frames=150; original indices unavailable")
                val bytes=plan.cue().toByteArray(Charsets.UTF_8)
                return object:Node {
                    override val name=selected.name+ESTIMATED_SUFFIX
                    override val size=bytes.size.toLong()
                    override fun device():BlockDevice?=null
                    override fun open():InputStream=ByteArrayInputStream(bytes)
                    override fun relative(reference:String)=selected.relative(reference)
                }
            }
        }
        if(!required)return selected
        throw IOException("Select the CUE/TOC/CCD descriptor for " + selected.name + "; a raw track does not describe its CD layout. " + missing?.message.orEmpty(),missing)
    }
    private fun siblingNames(selected:Node):List<String> {
        if(!FolderStorage.available(context))return emptyList()
        val parent=InfiniSelect.resolveRelativeLocationText(context,source.authoritativeUri.toString(),".")
            ?: throw IOException("Cannot resolve disc directory through InfiniSelect")
        val deadline=SystemClock.elapsedRealtime()+120000
        var listing:FolderStorage.Listing
        do {
            if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Import cancelled")
            listing=listDirectory(Uri.parse(parent))
            if(listing.loading) {
                require(SystemClock.elapsedRealtime()<deadline) {listing.notice ?: "Disc directory listing timed out"}
                Thread.sleep(100)
            }
        }while(listing.loading)
        require(listing.entries.any {it.name.equals(selected.name.substringAfterLast('/'),true)}) {
            listing.notice ?: "Selected ISO is not present in the directory returned by InfiniSelect"
        }
        return listing.entries.filter {!it.symbolicLink && (!it.directory || it.fileUri!=null)}.map {
            require('/' !in it.name && '\\' !in it.name) {"Unsafe disc companion name"}
            MediaManifest.path(it.name)
        }
    }
    private fun listDirectory(directory: Uri): FolderStorage.Listing =
        listings?.list(directory) ?: FolderStorage.list(context, directory)

    private fun borrow(dev: BlockDevice) = object: BlockDevice by dev { override fun close() {} }
    private inner class Direct(private val source: ResolvedSource, private val path: String? = null,
        private val ownedHandles: MutableList<Closeable> = handles, private val siblings: ((String) -> Node)? = null): Node {
        override val name = path ?: MediaManifest.path((source.displayName ?: "game.rom").substringAfterLast('/').substringAfterLast('\\'))
        override val reference get() = source.authoritativeUri.toString()
        override val size get() = source.sizeBytes
        private var attempted=false
        private var opened: BlockDevice?=null
        override fun device(): BlockDevice? {
            if(!attempted) {
                attempted=true
                val reader = StorageAccess.openRandomAccessOrNull(context, source.contentUri)
                if (reader == null) {
                    PlayDiagnostics.event("source.sequential", "file=$name")
                } else {
                    val length = try { reader.size ?: source.sizeBytes }
                        catch (error: Throwable) { reader.close(); throw error }
                    if (length == null || length <= 0) reader.close()
                    else {
                        val device = object : BlockDevice {
                            override val size: Long = checkNotNull(length)
                            override val isReadOnly = true
                            override fun readAt(offset: Long, buffer: ByteArray, dstOffset: Int, length: Int): Int =
                                reader.readAt(offset, buffer, dstOffset, length).coerceAtLeast(0)
                            override fun writeAt(offset: Long, buffer: ByteArray, srcOffset: Int, length: Int) =
                                throw IOException("Selected source is read-only")
                            override fun close() = reader.close()
                        }
                        PlayDiagnostics.event("source.positional", "file=$name bytes=${device.size}")
                        opened = device
                        ownedHandles.add(device)
                    }
                }
            }
            return opened?.let(::borrow)
        }
        override fun open(): InputStream = device()?.let { dev ->
            // BlockDeviceInputStream borrows its device: close the owning node too.
            object:FilterInputStream(BlockDeviceInputStream(dev)) {
                override fun close() {try {super.close()} finally {this@Direct.close()}}
            }
        } ?: StorageAccess.openRead(context,source.contentUri)
        override fun close() {
            val dev=opened ?: return
            opened=null;attempted=false
            ownedHandles.remove(dev)
            try {dev.close()} finally {PlayDiagnostics.event("source.closed","file=$name retained=${handles.size}")}
        }
        fun readCloneDescriptor(): ByteArray = readCloneMetadata(name) {
            // The read worker owns the handle. Cancelling an import never waits on close of a
            // descriptor whose provider is still blocked inside pread.
            Direct(source, path, mutableListOf()).use(::readDescriptorPayload)
        }

        override fun relative(reference: String): Node {
            siblings?.let { return it(reference) }
            progress("Resolving companion $reference…",null,null)
            PlayDiagnostics.event("companion.resolve.begin","base=$name file=$reference scheme=" + source.authoritativeUri.scheme)
            val uri=InfiniSelect.resolveRelativeFile(context,source.authoritativeUri,MediaManifest.path(reference))
                ?: error("Cannot resolve companion $reference through InfiniSelect")
            val resolved=InfiniSelect.requireSource(context,uri.toString(),reference)
            PlayDiagnostics.event("companion.resolve.done","file=$reference")
            return Direct(resolved)
        }
    }
    /** Lists and reads exclusively through InfiniSelect; no archive bytes or URI syntax here. */
    private inner class Container {
        private val entries = linkedMapOf<String, FolderStorage.Entry>()
        private val descriptorCache = mutableMapOf<String,ByteArray>()
        init {
            progress("Reading archive contents…",null,null)
            PlayDiagnostics.event("container.list.begin", "name=${source.displayName}")
            val visited = mutableSetOf<String>()
            var count = 0
            fun visit(uri: Uri, prefix: String, depth: Int) {
                require(depth <= 64 && visited.size < 4096) { "Container has too many directories" }
                require(visited.add(uri.toString())) { "Container directory cycle" }
                val deadline = SystemClock.elapsedRealtime() + 120000
                var listing: FolderStorage.Listing
                progress("Reading archive directory ${prefix.ifEmpty { "/" }}…",null,null)
                do {
                    if(Thread.currentThread().isInterrupted) throw InterruptedIOException("Import cancelled")
                    listing = listDirectory(uri)
                    if(listing.loading) {
                        require(SystemClock.elapsedRealtime() < deadline) { listing.notice ?: "Container listing timed out" }
                        Thread.sleep(100)
                    }
                } while(listing.loading)
                PlayDiagnostics.event("container.list.done", "directory=$prefix entries=${listing.entries.size} notice=${listing.notice}")
                for(row in listing.entries) {
                    require(++count <= 200000) { "Container has too many entries" }
                    if(row.symbolicLink) continue
                    // Names are individual opaque components supplied by the storage owner.
                    require(row.name.isNotEmpty() && '/' !in row.name && '\\' !in row.name) { "Unsafe container entry name" }
                    val path = MediaManifest.path(prefix + row.name)
                    if(row.fileUri != null) {
                        if(!isArchive(row.name)) {
                            require(entries.put(path, row) == null) { "Duplicate container entry: $path" }
                        }
                    } else if(row.directory) {
                        // Preserve the existing policy: recurse into directories, not nested containers.
                        if(!isArchive(row.name)) visit(row.uri, "$path/", depth + 1)
                    } else {
                        require(entries.put(path, row) == null) { "Duplicate container entry: $path" }
                    }
                }
            }
            visit(source.authoritativeUri, "", 0)
        }
        fun siblings(path:String):List<String> {
            val prefix=path.substringBeforeLast('/',"").let {if(it.isEmpty())"" else "$it/"}
            return entries.keys.filter {it.startsWith(prefix) && '/' !in it.removePrefix(prefix)}
        }
        fun entry(probe:Boolean,optionalAudio:Boolean): Node {
            val descriptors = entries.keys.filter { it.endsWith(".gdi",true) || it.endsWith(".cue",true) || it.endsWith(".ccd",true) || it.endsWith(".toc",true) || it.endsWith(".m3u",true) }
            require(descriptors.size <= MediaManifest.MAX_FILES) { "Too many media descriptors" }
            if(probe && descriptors.size==1 && entries.keys.all { path ->
                path==descriptors.single() || !ArchiveMedia.playable(path) || path.substringAfterLast('.').lowercase() in
                    setOf("bin","img","iso","wav","mp3","flac","ogg","aiff","sub")
            }) return member(descriptors.single())
            var descriptorBytes = 0L
            val texts = descriptors.associateWith { path ->
                progress("Reading archive descriptor $path…",null,null)
                val bytes = descriptorCache[path] ?: member(path).use(::readDescriptor)
                descriptorBytes += bytes.size
                require(descriptorBytes <= 8*1024*1024) { "Container descriptors exceed 8 MiB" }
                descriptorCache[path]=bytes
                String(bytes, Charsets.UTF_8)
            }
            PlayDiagnostics.event("container.inventory",entries.keys.take(64).joinToString(" | ").take(4096))
            val selected = ArchiveMedia.first(entries.keys, texts, optionalAudio)
            PlayDiagnostics.event("container.selected", "selected=$selected members=${entries.size}")
            return member(selected)
        }
        private fun member(path: String): Node {
            val info = entries[path] ?: error("Missing container member: $path")
            require(info.readError == null) { info.readError ?: "Unreadable container entry" }
            descriptorCache[path]?.let { content ->
                return object:Node {
                    override val name=path
                    override val size=content.size.toLong()
                    override fun device():BlockDevice?=null
                    override fun open():InputStream=ByteArrayInputStream(content)
                    override fun relative(reference:String):Node = member(ArchiveMedia.find(entries.keys,path,reference)
                        ?: throw FileNotFoundException("Missing container companion: $reference"))
                }
            }
            PlayDiagnostics.event("container.entry.resolve", "file=$path")
            val resolved = InfiniSelect.requireSource(context, (info.fileUri ?: info.uri).toString(), info.name, info.mime.takeUnless { info.fileUri != null }, info.size)
            return Direct(resolved, path) { reference ->
                val selected=ArchiveMedia.find(entries.keys,path,reference) ?: throw FileNotFoundException("Missing container companion: $reference")
                member(selected)
            }
        }
    }
    override fun close() {
        handles.asReversed().forEach { runCatching { it.close() } }
    }
    companion object {
        const val ESTIMATED_SUFFIX=".play-iso-mp3.cue"
        fun isArchive(name: String)=ArchiveFormats.isArchive(name) && !ArchiveFormats.isDiscImage(name) && !ArchiveFormats.isPlaylist(name)
        private val cloneReaders = ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS, SynchronousQueue()) { task ->
            Thread(task, "CloneCD metadata read").apply { isDaemon = true }
        }

        fun <T> readCloneMetadata(name: String, read: () -> T): T {
            val future = try { cloneReaders.submit(Callable {
                PlayDiagnostics.event("clonecd.read.begin", "file=$name")
                read().also { PlayDiagnostics.event("clonecd.read.done", "file=$name") }
            }) } catch (error: RejectedExecutionException) {
                throw IOException("Storage is still responding to earlier CloneCD reads. Try opening the disc again when those reads finish.", error)
            }
            try { return future.get() }
            catch (error: InterruptedException) {
                future.cancel(true)
                Thread.currentThread().interrupt()
                throw InterruptedIOException("CloneCD metadata read canceled").apply { initCause(error) }
            } catch (error: ExecutionException) {
                throw (error.cause ?: error)
            }
        }

        fun readDescriptor(source: Node): ByteArray =
            if (source is Direct && source.name.endsWith(".ccd", true)) source.readCloneDescriptor()
            else readDescriptorPayload(source)

        private fun readDescriptorPayload(source: Node): ByteArray {
            val limit = 1024 * 1024
            require((source.size ?: 0) <= limit) { "Disc descriptor exceeds 1 MiB" }
            return source.open().use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (out.size() <= limit) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Import cancelled")
                    val count = input.read(buffer, 0, minOf(buffer.size, limit + 1 - out.size()))
                    if (count < 0) break
                    if (count == 0) throw IOException("Source read made no progress")
                    out.write(buffer, 0, count)
                }
                require(out.size() in 1..limit) { "Disc descriptor must contain 1 byte to 1 MiB" }
                out.toByteArray()
            }
        }

        fun copyBounded(source: Node,target: File,limit: Long, progress:(Long,Long?)->Unit={_,_->}): Long {
            require(source.size==null || source.size!!<=limit) {"File exceeds the import limit"}
            target.parentFile!!.mkdirs()
            var total=0L
            val start=System.nanoTime()
            var lastProgress=0L
            progress(0L,source.size)
            PlayDiagnostics.event("copy.begin","file=${source.name} expected=${source.size} limit=$limit")
            source.open().use { input -> target.outputStream().use {output ->
                val buffer=ByteArray(128*1024)
                while(true) {
                    if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Import cancelled")
                    val n=input.read(buffer)
                    if(n<0)break
                    if(n==0)throw IOException("Source read made no progress")
                    CdActivity.touch()
                    val before=total
                    total+=n
                    val now=SystemClock.elapsedRealtime()
                    if(now-lastProgress>=150) {lastProgress=now;progress(total,source.size)}
                    if(total/(16*1024*1024)!=before/(16*1024*1024)) {
                        PlayDiagnostics.event("copy.progress","file=${source.name} bytes=$total expected=${source.size} elapsed_ms=${(System.nanoTime()-start)/1000000} free=${target.parentFile!!.usableSpace}")
                        PlayDiagnostics.snapshot("copy-progress",mapOf("file" to source.name,"bytes" to total,"expected" to source.size,"elapsed_ms" to (System.nanoTime()-start)/1000000))
                    }
                    require(total<=limit) {"File exceeds the import limit"}
                    require(target.parentFile!!.usableSpace>16*1024*1024) {"Not enough free space"}
                    output.write(buffer,0,n)
                }
            } }
            progress(total,source.size)
            require(total>0) {"Selected file is empty"}
            PlayDiagnostics.event("copy.done","file=${source.name} bytes=$total elapsed_ms=${(System.nanoTime()-start)/1000000}")
            return total
        }
    }
}
