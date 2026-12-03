package com.infiniplay

import android.content.Context
import com.infiniplay.core.*
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.*
import java.io.*
import java.util.*

class MediaImport(private val context: Context) {
    fun copy(source: ResolvedSource, target: File, limit: Long): Long {
        require(source.sizeBytes == null || source.sizeBytes!! <= limit) {
            "File exceeds the import limit"
        }
        target.parentFile!!.mkdirs()
        val tmp = File(target.parentFile, target.name + ".part")
        var total = 0L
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
    fun identify(item: SelectionItem): Console? = MediaSources(context,item).use { media ->
        val entry=media.entry()
        // Generic disc formats require the existing system chooser. Never decode a huge
        // compressed disc just to read its first few bytes during the opening probe.
        val generic=entry.name.substringAfterLast('.').lowercase() in setOf("iso","cue","m3u","nrg","chd","img","3do","opera")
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
        val first=previous.file.substringAfter('/').substringBefore('/')
        val markerRoot=if(first.startsWith("media-import-"))File(root,first) else root
        return file.extension.equals("nrg",true) || MediaSources.isArchive(file.name) ||
            (file.extension.lowercase() in setOf("cue","m3u") && !File(markerRoot,".media-import-v2").isFile)
    }

    /** Replace cached imports without changing IDs, settings, URI identity or saves. */
    fun refresh(item: SelectionItem, previous: PlayStore.Game, store: PlayStore): PlayStore.Game {
        val replacement=game(item,previous.system)
        val staged=File(context.filesDir,"games/${replacement.id}")
        val root=File(context.filesDir,"games/${previous.id}")
        val destination=File(root,"media-import-${replacement.id}")
        try {
            java.nio.file.Files.move(staged.toPath(),destination.toPath())
            val updated=previous.copy(file="${previous.id}/${destination.name}/${replacement.file.substringAfter('/')}")
            store.addGame(updated)
            return updated
        } catch(error:Exception) {
            staged.deleteRecursively();destination.deleteRecursively();throw error
        }
    }

    fun game(item: SelectionItem, system: Console): PlayStore.Game {
        val id=UUID.randomUUID().toString()
        val directory=File(context.filesDir,"games/$id").apply {mkdirs()}
        val maxBytes=8L*1024*1024*1024
        val maxFile=4L*1024*1024*1024
        var bytes=0L
        var count=0
        val replacements=mutableMapOf<String,String>()
        val convertedAudio=mutableMapOf<String,String>()
        fun claim(n: Int=1) {count+=n;require(count<=MediaManifest.MAX_FILES) {"Too many media files"}}
        try {
            return MediaSources(context,item).use { media ->
                val first=media.entry()
                fun visit(relative: String, src: MediaSources.Node, depth: Int): String {
                    require(depth<=3) {"Media references are nested too deeply"}
                    val safe=MediaManifest.path(relative)
                    replacements[safe]?.let {return it}
                    claim()
                    replacements[safe]=safe
                    val target=File(directory,safe)
                    if(safe.endsWith(".nrg",true)) {
                        require(system in setOf(Console.PSX,Console.SATURN,Console.SEGACD,Console.PCECD,Console.THREEDO)) {"NRG requires a supported CD system"}
                        val device=src.device()
                        val source=if(device!=null) object:org.infiniforge.vault.disc.NrgImage.Source {
                            override fun size()=device.size
                            override fun readAt(position:Long,data:ByteArray,offset:Int,length:Int)=device.readAt(position,data,offset,length)
                        } else {
                            bytes+=MediaSources.copyBounded(src,target,minOf(maxFile,maxBytes-bytes))
                            null
                        }
                        val output=File(directory,"$safe.tracks")
                        val cue=if(source!=null) org.infiniforge.vault.disc.NrgImage.normalize(source,output,maxBytes-bytes)
                            else org.infiniforge.vault.disc.NrgImage.normalize(target,output,maxBytes-bytes)
                        val generated=output.listFiles()!!.filter {it.isFile}
                        claim(generated.size)
                        bytes+=generated.sumOf {it.length()}
                        replacements[safe]=directory.toPath().relativize(cue.toPath()).toString()
                        return replacements.getValue(safe)
                    }
                    bytes+=MediaSources.copyBounded(src,target,minOf(maxFile,maxBytes-bytes))
                    if(target.extension.lowercase() in setOf("cue","m3u")) {
                        require(target.length()<=1024*1024) {"Manifest is too large"}
                        var text=target.readText()
                        for(ref in MediaManifest.references(target.name,text)) {
                            val prefix=safe.substringBeforeLast('/',"")
                            val child=if(prefix.isEmpty())ref else "$prefix/$ref"
                            val prepared=visit(child,src.relative(ref),depth+1)
                            if(target.extension.equals("m3u",true) && prepared!=child) {
                                val local=MediaManifest.path(target.parentFile!!.toPath().relativize(File(directory,prepared).toPath()).toString())
                                text=text.lineSequence().joinToString("\n") {if(it.trim().removePrefix("\uFEFF")==ref)local else it}
                            }
                        }
                        if(target.extension.equals("cue",true)) {
                            com.infinifolder.audio.AudioProcessing.initialize(context)
                            text=CueAudio.rewrite(text) { ref,bigEndian ->
                                val original=File(target.parentFile,ref)
                                val key=original.canonicalPath+if(bigEndian)"#be" else "#encoded"
                                val converted=convertedAudio.getOrPut(key) {
                                    claim()
                                    val wav=File(original.parentFile,original.name+".cdda/track.wav")
                                    com.infinifolder.audio.CdAudio.prepare(
                                        com.infinifolder.audio.stream.FileAudioInput(original,if(bigEndian)original.name+".cdda-be" else original.name),
                                        wav,minOf(maxFile,maxBytes-bytes))
                                    bytes+=wav.length()
                                    directory.toPath().relativize(wav.toPath()).toString()
                                }
                                MediaManifest.path(target.parentFile!!.toPath().relativize(File(directory,converted).toPath()).toString())
                            }
                        }
                        val old=target.length()
                        target.writeText(text)
                        bytes+=target.length()-old
                    }
                    require(bytes<=maxBytes) {"Media set exceeds 8 GiB"}
                    return safe
                }
                val entry=visit(MediaManifest.path(first.name),first,0)
                File(directory,".media-import-v2").writeText("2\n")
                PlayStore.Game(id,first.name.substringAfterLast('/').substringBeforeLast('.'),MediaSystem.fromFilename(first.name,system),"$id/$entry",media.source.authoritativeUri.toString())
            }
        } catch(error:Exception) {
            directory.deleteRecursively()
            throw error
        }
    }
}
