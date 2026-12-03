package com.infiniplay

import android.content.Context
import com.infinifolder.archive.*
import com.infiniplay.core.*
import io.github.gretchycat.infiniselect.*
import java.io.*

/** Owns provider handles and any stream-only archive staging for one import/probe. */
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
    private val scratch = File(context.cacheDir, "media-import-${java.util.UUID.randomUUID()}")
    val source = InfiniSelect.requireSelectedSource(context,item.contentUri,item.authoritativeUri.toString(),item.name,item.mimeType,item.sizeBytes)
    private val root = Direct(source)
    private var archive: Archive? = null
    fun entry(): Node = if(isArchive(root.name)) (archive ?: Archive(root).also { archive=it }).entry() else root
    private fun borrow(dev: BlockDevice) = object: BlockDevice by dev { override fun close() {} }
    private inner class Direct(private val source: ResolvedSource): Node {
        override val name = MediaManifest.path((source.displayName ?: "game.rom").substringAfterLast('/').substringAfterLast('\\'))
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
            val uri=InfiniSelect.resolveRelativeLocation(context,source.authoritativeUri,MediaManifest.path(reference))
                ?: error("Cannot resolve $reference; select this set from a directory accessible through InfiniFolder")
            return Direct(InfiniSelect.requireSource(context,uri.toString(),reference))
        }
    }
    private inner class Archive(outer: Node) {
        private val reader: ArchiveReader
        private val dev: BlockDevice
        private val tree: ArchiveTree
        private val entries: Map<String,ArchiveEntry>
        private val outerName=outer.name
        init {
            scratch.mkdirs()
            dev=outer.device() ?: run {
                val staged=File(scratch,"archive")
                copyBounded(outer,staged,4L*1024*1024*1024)
                FileBlockDevice(RandomAccessFile(staged,"r"),true,ownsFile=true).also { handles.add(it) }
            }
            reader=ArchiveReader(File(scratch,"reader").apply {mkdirs()})
            PlayDiagnostics.event("archive.catalog.begin","archive=$outerName bytes=${dev.size}")
            tree=reader.catalogForImport(outerName,{BlockDeviceInputStream(dev)},device=borrow(dev))
            PlayDiagnostics.event("archive.catalog.done","archive=$outerName warnings=${tree.warnings}")
            val all=tree.entriesByParent.values.flatten().filter { !it.isDirectory }
            require(all.size<=200000) {"Archive has too many entries"}
            entries=all.filter { !it.isSymbolicLink && runCatching {MediaManifest.path(it.path)==it.path}.getOrDefault(false) }.associateBy {it.path}
        }
        fun entry(): Node {
            val descriptors=entries.keys.filter {it.endsWith(".cue",true)||it.endsWith(".m3u",true)}
            require(descriptors.size<=MediaManifest.MAX_FILES) {"Too many media descriptors"}
            var descriptorBytes=0L
            val texts=descriptors.associateWith {path ->
                if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Import cancelled")
                val bytes=member(path,1024*1024L).open().use {it.readBytes()}
                descriptorBytes+=bytes.size
                require(descriptorBytes<=8*1024*1024) {"Archive descriptors exceed 8 MiB"}
                String(bytes,Charsets.UTF_8)
            }
            val selected=ArchiveMedia.first(entries.keys,texts)
            PlayDiagnostics.event("archive.selected","archive=$outerName selected=$selected members=${entries.size}")
            return member(selected)
        }
        private fun member(path: String,limit: Long=4L*1024*1024*1024): Node {
            val info=entries[path] ?: error("Missing archive member: $path")
            require(info.readError==null) { info.readError ?: "Unreadable archive entry" }
            require(info.sizeBytes==null || info.sizeBytes!!<=limit) {"Archive entry exceeds import limit: $path"}
            return object:Node {
                override val name=path
                override val size=info.sizeBytes
                override fun device(): BlockDevice?=runCatching {reader.getEntryBlockDevice(outerName,path,borrow(dev))}.getOrNull()
                override fun open(): InputStream=device()?.let { member ->
                    try {
                        require(member.size<=limit) {"Archive entry exceeds import limit"}
                        object:FilterInputStream(BlockDeviceInputStream(member)) {
                            override fun close() {try {super.close()} finally {member.close()}}
                        }
                    } catch(error:Throwable) {member.close();throw error}
                }
                    ?: reader.openImportEntry(outerName,path,{BlockDeviceInputStream(dev)},limit,device=borrow(dev))
                override fun relative(reference: String)=member(ArchiveMedia.resolve(entries.keys,path,reference))
            }
        }
    }
    override fun close() {
        handles.asReversed().forEach { runCatching { it.close() } }
        scratch.deleteRecursively()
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
