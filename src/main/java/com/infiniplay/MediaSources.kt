package com.infiniplay

import android.content.Context
import com.infinifolder.archive.ArchiveFormats
import com.infinifolder.archive.BlockDevice
import com.infinifolder.archive.BlockDeviceInputStream
import com.infinifolder.archive.ContentUriBlockDevice
import android.net.Uri
import android.os.SystemClock
import com.infiniplay.core.*
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.*
import java.io.*

/** Owns InfiniSelect access handles for one import/probe. Container storage stays in Folder. */
internal class MediaSources(private val context: Context, item: SelectionItem) : Closeable {
    interface Node : Closeable {
        override fun close() {}
        val name: String
        val size: Long?
        fun device(): BlockDevice?
        fun open(): InputStream
        fun relative(reference: String): Node
    }
    private val handles = mutableListOf<Closeable>()
    init { PlayDiagnostics.event("source.resolve.begin", "name=${item.name}") }
    val source = InfiniSelect.requireSelectedSource(context,item.contentUri,item.authoritativeUri.toString(),item.name,item.mimeType,item.sizeBytes)
    init { PlayDiagnostics.event("source.resolve.done", "name=${item.name}") }
    private val root = Direct(source)
    private var container: Container? = null
    fun entry(system:Console?=null): Node {
        val selected=if(isArchive(root.name)) (container ?: Container().also {container=it}).entry() else root
        if(system==null || !MediaSystem.needsDiscManifest(system,selected.name))return selected
        val stem=selected.name.substringAfterLast('/').substringBeforeLast('.')
        var missing:FileNotFoundException?=null
        for(extension in listOf("cue","CUE","toc","TOC","ccd","CCD")) {
            var descriptor:Node?=null
            try {
                descriptor=selected.relative("$stem.$extension")
                require(descriptor.size==null || descriptor.size!!<=1024*1024) {"Disc descriptor exceeds 1 MiB"}
                val text=descriptor.open().use {input ->
                    val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
                    while(out.size()<=1024*1024) {
                        val n=input.read(buffer,0,minOf(buffer.size,1024*1024+1-out.size()))
                        if(n<0)break
                        if(n==0)throw IOException("Disc descriptor read made no progress")
                        out.write(buffer,0,n)
                    }
                    require(out.size()<=1024*1024) {"Disc descriptor exceeds 1 MiB"}
                    out.toString("UTF-8")
                }
                MediaManifest.references(descriptor.name,text)
                PlayDiagnostics.event("disc.companion","selected=" + selected.name + " descriptor=" + descriptor.name)
                return descriptor
            } catch(error:FileNotFoundException) {missing=error}
              finally {descriptor?.close()}
        }
        throw IOException("Select the CUE/TOC/CCD descriptor for " + selected.name + "; a raw track does not describe its CD layout. " + missing?.message.orEmpty(),missing)
    }
    private fun borrow(dev: BlockDevice) = object: BlockDevice by dev { override fun close() {} }
    private inner class Direct(private val source: ResolvedSource, private val path: String? = null, private val siblings: ((String) -> Node)? = null): Node {
        override val name = path ?: MediaManifest.path((source.displayName ?: "game.rom").substringAfterLast('/').substringAfterLast('\\'))
        override val size get() = source.sizeBytes
        private var attempted=false
        private var opened: BlockDevice?=null
        override fun device(): BlockDevice? {
            if(!attempted) {
                attempted=true
                val descriptor=runCatching { StorageAccess.openDescriptor(context,source.contentUri,false) }.getOrNull()
                if(descriptor!=null) {
                    try {
                        if(StorageAccess.seekable(descriptor)==StorageAccess.Support.SUPPORTED) {
                            val dev=ContentUriBlockDevice(descriptor,true)
                            PlayDiagnostics.event("source.positional","file=$name bytes=${dev.size}")
                            if(dev.size>0) {opened=dev;handles.add(dev)} else dev.close()
                        } else {PlayDiagnostics.event("source.sequential","file=$name");descriptor.close()}
                    } catch(error:Exception) {PlayDiagnostics.event("source.descriptor.failed","file=$name ${error.message}");descriptor.close()}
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
            handles.remove(dev)
            try {dev.close()} finally {PlayDiagnostics.event("source.closed","file=$name retained=${handles.size}")}
        }
        override fun relative(reference: String): Node {
            siblings?.let { return it(reference) }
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
        init {
            PlayDiagnostics.event("container.list.begin", "name=${source.displayName}")
            val visited = mutableSetOf<String>()
            var count = 0
            fun visit(uri: Uri, prefix: String, depth: Int) {
                require(depth <= 64 && visited.size < 4096) { "Container has too many directories" }
                require(visited.add(uri.toString())) { "Container directory cycle" }
                val deadline = SystemClock.elapsedRealtime() + 120000
                var listing: FolderStorage.Listing
                do {
                    if(Thread.currentThread().isInterrupted) throw InterruptedIOException("Import cancelled")
                    listing = FolderStorage.list(context, uri)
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
        fun entry(): Node {
            val descriptors = entries.keys.filter { it.endsWith(".cue",true) || it.endsWith(".ccd",true) || it.endsWith(".toc",true) || it.endsWith(".m3u",true) }
            require(descriptors.size <= MediaManifest.MAX_FILES) { "Too many media descriptors" }
            var descriptorBytes = 0L
            val texts = descriptors.associateWith { path ->
                val bytes = member(path).use { node ->
                    require(node.size == null || node.size!! <= 1024*1024) { "Manifest is too large" }
                    node.open().use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while(out.size() <= 1024*1024) {
                            if(Thread.currentThread().isInterrupted) throw InterruptedIOException("Import cancelled")
                            val n = input.read(buffer, 0, minOf(buffer.size, 1024*1024 + 1 - out.size()))
                            if(n < 0) break
                            if(n == 0) throw IOException("Source read made no progress")
                            out.write(buffer, 0, n)
                        }
                        out.toByteArray()
                    }
                }
                require(bytes.size <= 1024*1024) { "Manifest is too large" }
                descriptorBytes += bytes.size
                require(descriptorBytes <= 8*1024*1024) { "Container descriptors exceed 8 MiB" }
                String(bytes, Charsets.UTF_8)
            }
            PlayDiagnostics.event("container.inventory",entries.keys.take(64).joinToString(" | ").take(4096))
            val selected = ArchiveMedia.first(entries.keys, texts)
            PlayDiagnostics.event("container.selected", "selected=$selected members=${entries.size}")
            return member(selected)
        }
        private fun member(path: String): Node {
            val info = entries[path] ?: error("Missing container member: $path")
            require(info.readError == null) { info.readError ?: "Unreadable container entry" }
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
        fun isArchive(name: String)=ArchiveFormats.isArchive(name) && !ArchiveFormats.isDiscImage(name) && !ArchiveFormats.isPlaylist(name)
        fun copyBounded(source: Node,target: File,limit: Long): Long {
            require(source.size==null || source.size!!<=limit) {"File exceeds the import limit"}
            target.parentFile!!.mkdirs()
            var total=0L
            val start=System.nanoTime()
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
                    if(total/(16*1024*1024)!=before/(16*1024*1024)) {
                        PlayDiagnostics.event("copy.progress","file=${source.name} bytes=$total expected=${source.size} elapsed_ms=${(System.nanoTime()-start)/1000000} free=${target.parentFile!!.usableSpace}")
                        PlayDiagnostics.snapshot("copy-progress",mapOf("file" to source.name,"bytes" to total,"expected" to source.size,"elapsed_ms" to (System.nanoTime()-start)/1000000))
                    }
                    require(total<=limit) {"File exceeds the import limit"}
                    require(target.parentFile!!.usableSpace>16*1024*1024) {"Not enough free space"}
                    output.write(buffer,0,n)
                }
            } }
            require(total>0) {"Selected file is empty"}
            PlayDiagnostics.event("copy.done","file=${source.name} bytes=$total elapsed_ms=${(System.nanoTime()-start)/1000000}")
            return total
        }
    }
}
