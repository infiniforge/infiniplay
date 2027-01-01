package com.infiniplay

import android.content.Context
import com.infiniplay.core.*
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.*
import java.io.*
import java.util.*

class MediaImport(
    private val context: Context,
    private val listings: FolderStorage.ListingCache? = null,
    private val progress: (String, Long?, Long?) -> Unit = { _, _, _ -> },
) {
    init {PlayDiagnostics.initialize(context)}
    fun copy(source: ResolvedSource, target: File, limit: Long): Long {
        require(source.sizeBytes == null || source.sizeBytes!! <= limit) {
            "File exceeds the import limit"
        }
        target.parentFile!!.mkdirs()
        val tmp = File(target.parentFile, target.name + ".part")
        var total = 0L
        var lastProgress=0L
        progress("Copying ${source.displayName ?: target.name}…",0,source.sizeBytes)
        try {
            StorageAccess.openRead(context, source.contentUri).use { input ->
                tmp.outputStream().use { out ->
                    val b = ByteArray(128 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted)
                            throw InterruptedIOException("Import cancelled")
                        val n = input.read(b)
                        if (n < 0) break
                        total += n
                        val now=android.os.SystemClock.elapsedRealtime()
                        if(now-lastProgress>=150){lastProgress=now;progress("Copying ${source.displayName ?: target.name}…",total,source.sizeBytes)}
                        require(total <= limit) { "File exceeds the import limit" }
                        if (total % (8 * 1024 * 1024) < b.size)
                            require(target.parentFile!!.usableSpace > 16 * 1024 * 1024) {
                                "Not enough free space"
                            }
                        out.write(b, 0, n)
                    }
                }
            }
            require(total > 0) { "Selected file is empty" }
            java.nio.file.Files.move(
                tmp.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
            return total
        } finally {
            tmp.delete()
        }
    }

    /** Identify the chosen archive member rather than guessing from the outer archive. */
    fun identify(item: SelectionItem): Console? = MediaSources(context, item, listings = listings, progress = progress).use { media ->
        val entry=media.entry(probe=true)
        // Generic disc formats require the existing system chooser. Never decode a huge
        // compressed disc just to read its first few bytes during the opening probe.
        val generic=entry.name.substringAfterLast('.').lowercase() in setOf("iso","cue","toc","ccd","m3u","nrg","chd","img","3do","opera")
        val extensionSystem=MediaSystem.fromFilename(entry.name,null)
        val needsHeader=extensionSystem==Console.NGP || (extensionSystem==null && !generic &&
            (!MediaSources.isArchive(item.name) || (entry.size ?: Long.MAX_VALUE)<=1024*1024))
        val header=if(!needsHeader) byteArrayOf() else entry.open().use { input ->
            val buffer=ByteArray(512);var count=0
            while(count<buffer.size) {val n=input.read(buffer,count,buffer.size-count);if(n<0)break;if(n==0)throw IOException("Source read made no progress");count+=n}
            buffer.copyOf(count)
        }
        MediaSystem.identify(entry.name,header)
    }

    fun needsPreparation(previous: PlayStore.Game): Boolean {
        val file=File(context.filesDir,"games/${previous.file}")
        val root=File(context.filesDir,"games/${previous.id}")
        CdLoading.load(context,file)?.let {return !it.external}
        return (previous.system in CdLoading.systems && NumberedDisc.firstIso(file.name) && !File(root,".numbered-disc-v1").isFile) || MediaSystem.needsDiscManifest(previous.system,file.name) || file.extension.equals("toc",true) || file.extension.equals("ccd",true) || file.extension.equals("nrg",true) || MediaSources.isArchive(file.name) ||
            (file.extension.lowercase() in setOf("cue","m3u") && (!File(root,".media-import-v4").isFile || !previous.file.contains("/.play-cd-")))
    }

    /** Replace cached imports without changing IDs, settings, URI identity or saves. */
    fun refresh(item: SelectionItem, previous: PlayStore.Game, store: PlayStore,allowEstimatedDisc:Boolean=false): PlayStore.Game {
        val source = item.authoritativeUri.toString()
        if (previous.system in CdLoading.systems && previous.source != source) {
            if (!needsPreparation(previous)) store.rememberPreparedDisc(previous)
            store.preparedDisc(previous, source)?.takeUnless(::needsPreparation)?.let { prepared ->
                store.addGame(prepared)
                PlayDiagnostics.event("import.cached.source", "game=${prepared.id} entry=${prepared.file}")
                return prepared
            }
        }
        val existingRoot=File(context.filesDir,"games/${previous.id}")
        val existing=File(context.filesDir,"games/${previous.file}")
        val oldMarkers=existingRoot.walkTopDown().maxDepth(2).any {it.name==".media-import-v2"}
        if(previous.source == source && existing.isFile && existing.extension.lowercase() in setOf("cue","m3u") && oldMarkers && CdLoading.load(context,existing)==null) {
            progress("Preparing cached disc layout…",null,null)
            val boot=CdBootMedia.prepare(existingRoot,previous.file.substringAfter('/'),0,true)
            val updated=previous.copy(file="${previous.id}/${boot.entry()}")
            store.addGame(updated)
            File(existingRoot,".media-import-v4").writeText("4\n")
            PlayDiagnostics.event("import.cached.cd.prepare","entry=${boot.entry()} links=${boot.links()}; encoded originals reused")
            return updated
        }
        val replacement=game(item,previous.system,allowEstimatedDisc)
        val staged=File(context.filesDir,"games/${replacement.id}")
        val root=File(context.filesDir,"games/${previous.id}")
        val destination=File(root,"media-import-${replacement.id}")
        try {
            java.nio.file.Files.move(staged.toPath(),destination.toPath())
            val updated=previous.copy(file="${previous.id}/${destination.name}/${replacement.file.substringAfter('/')}", source=replacement.source, sourceName=replacement.sourceName)
            File(root,".media-import-v4").writeText("4\n")
            File(root,".numbered-disc-v1").writeText("1\n")
            store.addGame(updated)
            PlayDiagnostics.snapshot("import",mapOf("directory" to previous.id,"entry" to updated.file,"stage" to "cached","system" to previous.system.name))
            return updated
        } catch(error:Exception) {
            staged.deleteRecursively();destination.deleteRecursively();throw error
        }
    }

    fun game(item: SelectionItem, system: Console,allowEstimatedDisc:Boolean=false): PlayStore.Game {
        val id=UUID.randomUUID().toString()
        val directory=File(context.filesDir,"games/$id").apply {mkdirs()}
        PlayDiagnostics.snapshot("import",mapOf("directory" to id,"name" to item.name,"system" to system.name,"source" to PlayDiagnostics.source(item.authoritativeUri),"stage" to "starting"))
        PlayDiagnostics.event("import.start","name=${item.name} system=$system bytes=${item.sizeBytes}")
        val maxBytes=8L*1024*1024*1024
        val maxFile=if(system==Console.VMU) 131104L else if(system in setOf(Console.PS2,Console.WII,Console.XBOX)) maxBytes else 4L*1024*1024*1024
        var bytes=0L
        var count=0
        val replacements=mutableMapOf<String,String>()
        val stagedAudio=mutableMapOf<String,Long>()
        fun claim(n: Int=1) {count+=n;require(count<=MediaManifest.MAX_FILES) {"Too many media files"}}
        try {
            return MediaSources(context, item, allowEstimatedDisc, listings, progress).use { media ->
                val first=media.entry(system,optionalAudio=system in CdLoading.systems)
                fun visit(relative: String, src: MediaSources.Node, depth: Int): String {
                    try {
                        require(depth<=3) {"Media references are nested too deeply"}
                        val safe=MediaManifest.path(relative)
                        replacements[safe]?.let {return it}
                        val previouslyStaged=stagedAudio.remove(safe)
                        if(previouslyStaged==null)claim() else bytes-=previouslyStaged
                        replacements[safe]=safe
                        progress("Preparing $safe…",null,null)
                        PlayDiagnostics.event("import.file","file=$safe source bytes=${src.size}")
                        val target=File(directory,safe)
                        val extension=safe.substringAfterLast('.').lowercase()
                        require(system!=Console.XBOX || extension!="chd") {"This Xbox core requires ISO/XISO for random-access streaming; CHD is not supported through its VFS"}
                        val positional=system in (CdLoading.systems + setOf(Console.DREAMCAST,Console.GAMECUBE,Console.WII,Console.PS2,Console.XBOX)) && extension !in setOf("cue","toc","ccd","m3u","gdi","nrg","sub","elf","dol")
                        if(positional) {
                            progress("Opening random-access media $safe…",null,null)
                            require(RemoteMedia.prepare(src,target,directory,maxBytes=maxFile)) {"The selected source cannot provide random access to $safe through InfiniSelect"}
                            if(media.estimatedDisc && extension=="iso")require(target.length()%2048==0L) {"Estimated ISO track must use 2048-byte sectors"}
                            bytes+=target.length();require(bytes<=maxBytes) {"Media set exceeds 8 GiB"}
                            return safe
                        }
                        if(safe.endsWith(".nrg",true)) {
                            require(system in setOf(Console.PSX,Console.SATURN,Console.SEGACD,Console.PCECD,Console.THREEDO)) {"NRG requires a supported CD system"}
                            val device=src.device()
                            require(device!=null) {"Nero media needs random access through InfiniSelect"}
                            val source=object:org.infiniforge.vault.disc.NrgImage.Source {
                                override fun size()=device.size
                                override fun readAt(position:Long,data:ByteArray,offset:Int,length:Int)=device.readAt(position,data,offset,length)
                            }
                            progress("Reading Nero disc layout…",null,null)
                            val layout=org.infiniforge.vault.disc.NrgImage.inspect(source)
                            PlayDiagnostics.event("import.nrg.layout",layout.toString())
                            require(RemoteMedia.prepare(src,target,directory)) {"Nero media needs random access through InfiniSelect"}
                            val output=File(directory,"$safe.tracks").apply {mkdirs()}
                            progress("Preparing Nero track references…",null,null)
                            layout.tracks().forEachIndexed {index,track ->
                                RemoteMedia.slice(context,target,File(output,"track%02d.bin".format(java.util.Locale.ROOT,index+1)),directory,track.offset(),track.bytes())
                            }
                            val cue=File(output,"disc.cue").apply {writeText(org.infiniforge.vault.disc.NrgImage.cueText(layout))}
                            claim(layout.tracks().size+1)
                            bytes+=layout.tracks().sumOf {it.bytes()}+cue.length()
                            require(bytes<=maxBytes) {"Media set exceeds 8 GiB"}
                            replacements[safe]=directory.toPath().relativize(cue.toPath()).toString()
                            return replacements.getValue(safe)
                        }
                        if (extension !in setOf("cue", "toc", "ccd", "m3u", "gdi")) {
                            bytes += MediaSources.copyBounded(src, target, minOf(maxFile, maxBytes - bytes)) { done, total ->
                                progress("Copying $safe…", done, total)
                            }
                            if (media.estimatedDisc && extension == "iso")
                                require(target.length() % 2048 == 0L) { "Estimated ISO track must use 2048-byte sectors" }
                        } else {
                            progress("Reading disc descriptor $safe…", null, null)
                            val descriptor = MediaSources.readDescriptor(src)
                            bytes += descriptor.size
                            require(bytes <= maxBytes) { "Media set exceeds 8 GiB" }
                            target.parentFile!!.mkdirs()
                            target.writeBytes(descriptor)
                            val originalText = String(descriptor, Charsets.UTF_8)
                            var text = originalText
                            val ccd=target.extension.equals("ccd",true)
                            val cloneLayout = if (ccd) org.infiniforge.vault.disc.CloneCd.parse(target.name, text) else null
                            val cloneTocOnly = cloneLayout != null && system == Console.SEGACD &&
                                (media.source.authoritativeUri.scheme == "archive" ||
                                    MediaSources.isArchive(media.source.displayName ?: item.name))
                            val toc=!ccd && org.infiniforge.vault.disc.CdrdaoToc.recognizes(text)
                            val tocLayout=if(toc)org.infiniforge.vault.disc.CdrdaoToc.parse(text) else null
                            val audioFiles=when {
                                system !in CdLoading.systems -> emptySet()
                                tocLayout!=null -> CueAudio.audioOnlySources(tocLayout)
                                target.extension.equals("cue",true) -> CueAudio.audioOnlySectors(text).keys
                                else -> emptySet()
                            }
                            val references = if (cloneTocOnly) listOf(checkNotNull(cloneLayout).imageName())
                                else MediaManifest.references(target.name, text)
                            for (ref in references.sortedBy { it in audioFiles }) {
                                val prefix=safe.substringBeforeLast('/',"")
                                val child=if(prefix.isEmpty())ref else "$prefix/$ref"
                                if(ref in audioFiles) {
                                    if(child in replacements || child in stagedAudio)continue
                                    claim()
                                    val track=File(directory,MediaManifest.path(child))
                                    val ready=try {
                                        src.relative(ref).use {RemoteMedia.prepare(it,track,directory,trustSourceSize=true)}
                                    } catch(error:Exception) {
                                        if(error is InterruptedException || Thread.currentThread().isInterrupted)throw error
                                        PlayDiagnostics.failure("cd.audio.source file=$child",error)
                                        false
                                    }
                                    if(ready) {
                                        bytes+=track.length()
                                        require(bytes<=maxBytes) {"Media set exceeds 8 GiB"}
                                        stagedAudio[child]=track.length()
                                    } else {
                                        // Keep a path for aliases. The session supplies silent sectors using the CUE indices.
                                        track.parentFile!!.mkdirs()
                                        track.outputStream().close()
                                        stagedAudio[child]=0
                                    }
                                    continue
                                }
                                val prepared=visit(child,src.relative(ref),depth+1)
                                if(target.extension.equals("m3u",true) && prepared!=child) {
                                    val local=MediaManifest.path(target.parentFile!!.toPath().relativize(File(directory,prepared).toPath()).toString())
                                    text=text.lineSequence().joinToString("\n") {if(it.trim().removePrefix("\uFEFF")==ref)local else it}
                                }
                            }
                            if (cloneLayout != null) {
                                val parent = target.parentFile!!
                                val image = File(parent, cloneLayout.imageName())
                                progress("Reading CloneCD data headers…", null, null)
                                for (track in cloneLayout.tracks().filter { it.control() and 4 != 0 }) {
                                    val offset = track.start() * 2352
                                    val header = MediaSources.readCloneMetadata(image.name) {
                                        ByteArray(16).also { RemoteMedia.readFully(context, image, offset, it) }
                                    }
                                    RandomAccessFile(image, "rw").use { it.seek(offset); it.write(header) }
                                }
                                val cueText = if (cloneTocOnly) {
                                    PlayDiagnostics.event("import.ccd.layout", "file=$safe timing=ccd-toc")
                                    org.infiniforge.vault.disc.CloneCd.cueFromToc(cloneLayout, image)
                                } else {
                                    progress("Preparing CloneCD layout…", null, null)
                                    org.infiniforge.vault.disc.CloneCd.prepare(cloneLayout, image,
                                        File(parent, cloneLayout.subName()), system in setOf(Console.SEGACD, Console.THREEDO)).also {
                                        PlayDiagnostics.event("import.ccd.layout", "file=$safe timing=sub " +
                                            "unmapped_rw=${it.unmappedRwSectors()} skipped_q=${it.skippedQRecords()}")
                                    }.cueText()
                                }
                                val cue = File.createTempFile(".play-ccd-", ".cue", parent)
                                val metadata = cueText.toByteArray(Charsets.UTF_8)
                                claim();bytes+=metadata.size
                                require(bytes<=maxBytes) { "Media set exceeds 8 GiB" }
                                cue.writeBytes(metadata)
                                replacements[safe] = directory.toPath().relativize(cue.toPath()).toString()
                                PlayDiagnostics.event("import.ccd.ready", "file=$safe tracks=${cloneLayout.tracks().size} sectors=${cloneLayout.sectors()}")
                                return replacements.getValue(safe)
                            }
                            if(tocLayout!=null) {
                                val output=File(directory,"$safe.toc-tracks")
                                PlayDiagnostics.event("import.toc.begin","file=$safe tracks=" + tocLayout.tracks().size)
                                progress("Preparing TOC tracks…",null,null)
                                val lengths=tocLayout.references().associateWith {File(target.parentFile,it).length()}.toMutableMap()
                                for(track in tocLayout.tracks()) {
                                    if(MediaManifest.path(track.source()) !in audioFiles)continue
                                    val firstIndex=if(track.zeroFrames()>0)0L else track.startFrames()
                                    val sectors=firstIndex+(track.indices().maxOrNull() ?: 0)+1
                                    val minimum=track.bytes() ?: Math.multiplyExact(sectors,track.sectorSize().toLong())
                                    val end=Math.addExact(track.offset(),minimum)
                                    lengths.merge(track.source(),end,::maxOf)
                                }
                                val plan=org.infiniforge.vault.disc.CdrdaoToc.plan(text,lengths,maxBytes)
                                output.mkdirs()
                                for(window in plan.windows()) {
                                    val source=File(target.parentFile,window.source())
                                    val track=File(output,window.name())
                                    if(MediaManifest.path(window.source()) in audioFiles && window.offset()>source.length()-window.length()) {
                                        // A declared TOC window has its own length even if its source is absent.
                                        RandomAccessFile(track,"rw").use {it.setLength(window.length())}
                                    } else RemoteMedia.slice(context,source,track,directory,window.offset(),window.length())
                                }
                                val cue=File(output,"disc.cue").apply {writeText(plan.cue())}
                                claim(plan.windows().size+1);bytes+=cue.length()
                                replacements[safe]=directory.toPath().relativize(cue.toPath()).toString()
                                PlayDiagnostics.event("import.toc.done","file=$safe entry=" + replacements.getValue(safe) + " bytes=$bytes")
                                return replacements.getValue(safe)
                            }
                            if (text != originalText) {
                                val updated = text.toByteArray(Charsets.UTF_8)
                                bytes += updated.size - descriptor.size
                                target.writeBytes(updated)
                            }
                        }
                        require(bytes<=maxBytes) {"Media set exceeds 8 GiB"}
                        return safe
                    } finally {src.close()}
                }
                val imported=visit(MediaManifest.path(first.name),first,0)
                progress(if(system in CdLoading.systems) "Finalizing disc layout…" else "Finishing game import…",null,null)
                val boot=CdBootMedia.prepare(directory,imported,maxBytes-bytes)
                PlayDiagnostics.event("import.cd.paths","entry=${boot.entry()} links=${boot.links()} copied=${boot.copiedBytes()} files=${boot.files()}")
                var entry=boot.entry()
                if(system==Console.VMU) {
                    val source=File(directory,entry)
                    require(source.length()<=131104L) {"VMU media exceeds 128 KiB plus its header"}
                    val program=VmuMedia.program(source.name,source.readBytes())
                    entry="standalone/program.vms"
                    File(directory,entry).apply {parentFile!!.mkdirs();writeBytes(program.bytes())}
                }
                File(directory,".media-import-v4").writeText("4\n")
                File(directory,".numbered-disc-v1").writeText("1\n")
                PlayDiagnostics.snapshot("import",mapOf("directory" to id,"entry" to entry,"stage" to "ready","system" to system.name))
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Import cancelled")
                PlayStore.Game(id,first.name.removeSuffix(MediaSources.ESTIMATED_SUFFIX).substringAfterLast('/').substringBeforeLast('.'),MediaSystem.fromFilename(first.name,system),"$id/$entry",media.source.authoritativeUri.toString(), media.source.displayName ?: item.name)
            }
        } catch(error:Exception) {
            PlayDiagnostics.failure("import.failed",error)
            directory.deleteRecursively()
            throw error
        }
    }
}
