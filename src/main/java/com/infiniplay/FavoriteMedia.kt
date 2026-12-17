package com.infiniplay

import android.content.Context
import android.net.Uri
import com.infiniplay.core.Console
import com.infiniplay.core.MediaManifest
import io.github.gretchycat.infiniselect.*
import org.infiniforge.vault.disc.DiscFavoriteExport
import com.infinifolder.audio.encode.CdAudioEncoder
import java.io.*
import java.util.UUID

/** Complete source copies for offline favorites. External I/O is exclusively InfiniSelect-owned. */
internal class FavoriteMedia(private val context:Context,private val progress:(String,Long?,Long?)->Unit) {
 class CleanupFailure(cause:Throwable):IOException("Could not remove all files from the canceled Favorite operation",cause)
 companion object {
  private fun discard(file:File) {if(file.exists() && !file.deleteRecursively())throw CleanupFailure(IOException("Cannot remove ${file.name}"))}
 }
 data class Prepared(val root:File,val entry:String,val files:List<String>,val source:String,val name:String,val mime:String,val archiveName:String?=null,val rangeConversion:Boolean=true):Closeable {
  var optimizationEntry:String?=null
  var subchannel:SubchannelDisc?=null
  var optimizationUnavailable:String?=null
  val convertible get()=rangeConversion && optimizationUnavailable==null && when(entry.substringAfterLast('.').lowercase()) {
   "ccd" -> runCatching {
    org.infiniforge.vault.disc.CloneCd.parse(entry,File(root,entry).readText()).tracks().any { it.control() and 4==0 }
   }.getOrDefault(false)
   "cue","toc" -> DiscFavoriteExport.canConvert(File(root,entry))
   else -> false
  }
  override fun close(){discard(root)}
 }
 fun prepare(item:SelectionItem,system:Console):Prepared {
  val root=File(context.cacheDir.canonicalFile,"favorite-${UUID.randomUUID()}").apply {check(mkdirs())}
  try {
   val selected=InfiniSelect.requireSelectedSource(context,item.contentUri,item.authoritativeUri.toString(),item.name,item.mimeType,item.sizeBytes)
   require(!(selected.displayName ?: item.name).endsWith(".iflink",true) && selected.mimeType!=FileShortcut.MIME) {
    "Open the linked game first, then add its Recent item to offline Favorites"
   }
   selected.sizeBytes?.let { bytes ->
    require(bytes <= root.usableSpace - 32L*1024*1024) { "Not enough space for the offline favorite" }
   }
   val archiveName=(selected.displayName ?: item.name).takeIf {MediaSources.isArchive(it)}?.let {MediaManifest.path(it.substringAfterLast('/'))}
   if(archiveName!=null && system !in CdLoading.systems)
    return Prepared(root,archiveName,emptyList(),selected.authoritativeUri.toString(),archiveName,selected.mimeType ?: item.mimeType,archiveName)
   return try {MediaSources(context,item,progress=progress).use {media ->
    val first=media.entry(system);val files=linkedSetOf<String>();var total=0L;var rangeConversion=true
    fun visit(path:String,node:MediaSources.Node,depth:Int) {
     node.use {
      val safe=MediaManifest.path(path)
      if(safe in files)return
      require(depth<=3 && files.size<MediaManifest.MAX_FILES) {"Too many favorite media references"}
      files.add(safe)
      val target=File(root,safe)
      val descriptor=safe.substringAfterLast('.').lowercase() in setOf("cue","toc","ccd","m3u")
      val remote=!descriptor && system in CdLoading.systems && RemoteMedia.prepare(it,target,root)
      if(!descriptor && system in CdLoading.systems && !remote)rangeConversion=false
      if(remote) {
       total+=target.length();require(total<=8L*1024*1024*1024) {"Favorite exceeds media budget"}
      } else total+=MediaSources.copyBounded(it,target,minOf(4L*1024*1024*1024,8L*1024*1024*1024-total)) {done,size -> progress("Copying favorite $safe…",done,size)}
      if(target.extension.lowercase() in setOf("cue","toc","ccd","m3u")) {
       require(target.length()<=1024*1024) {"Descriptor is too large"}
       val parent=safe.substringBeforeLast('/',"")
       for(ref in MediaManifest.references(target.name,target.readText()))visit(if(parent.isEmpty())ref else "$parent/$ref",it.relative(ref),depth+1)
      }
     }
    }
    val entry=MediaManifest.path(first.name);visit(entry,first,0)
    Prepared(root,entry,files.toList(),media.source.authoritativeUri.toString(),archiveName ?: entry.substringAfterLast('/'),media.source.mimeType ?: item.mimeType,archiveName,rangeConversion).also { prepared ->
     if(entry.endsWith(".ccd",true)) {
      progress("Inspecting disc subchannels…",null,null)
      try {
       prepared.optimizationEntry=conversionDescriptor(prepared).relativeTo(root).path
      } catch(disc:SubchannelDisc) {
       prepared.subchannel=disc
      } catch(error:IOException) {
       if(error is InterruptedIOException || Thread.currentThread().isInterrupted)throw error
       prepared.optimizationUnavailable=error.message
      }
     }
    }
   }} catch(error:Exception) {
    if(archiveName==null || error is InterruptedIOException || Thread.currentThread().isInterrupted)throw error
    PlayDiagnostics.failure("favorite.conversion.inspect",error)
    root.listFiles().orEmpty().forEach {it.deleteRecursively()}
    Prepared(root,archiveName,emptyList(),selected.authoritativeUri.toString(),archiveName,selected.mimeType ?: item.mimeType,archiveName)
   }
  }catch(error:Throwable){discard(root);throw error}
 }
 /** Every external read is positional and bounded to this track through InfiniSelect. */
 private fun rangeInput(file:File,offset:Long,length:Long,held:MutableMap<File,io.github.gretchycat.infiniselect.RandomAccessSource>?=null):InputStream {
  require(offset>=0 && length>=0 && offset<=file.length()-length)
  val reference = RemoteMedia.reference(file)
  val remote = reference?.let { ref ->
   if (held == null) RemoteMedia.openSource(context, ref)
   else held.getOrPut(file) { RemoteMedia.openSource(context, ref) }
  }
  val local=if(remote==null)RandomAccessFile(file,"r") else null
  return object:InputStream() {
   var position=0L
   override fun read():Int {val one=ByteArray(1);return if(read(one,0,1)<0)-1 else one[0].toInt() and 255}
   override fun read(bytes:ByteArray,start:Int,count:Int):Int {
    if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Favorite read cancelled")
    if(count==0)return 0
    if(position>=length)return -1
    val wanted=minOf(count.toLong(),length-position).toInt()
    val n=if(remote!=null)remote.readAt(checkNotNull(reference).offset+offset+position,bytes,start,wanted)
     else {local!!.seek(offset+position);local.read(bytes,start,wanted)}
    if(n<=0)throw EOFException("Truncated source track")
    position+=n;return n
   }
   override fun close(){if(held==null)remote?.close();local?.close()}
  }
 }
 data class Export(val entry:String,val files:List<Pair<String,File>>,val mime:String,private val scratch:File?,private val retained:Boolean=false):Closeable {
  override fun close(){if(retained)files.forEach {(_,file)->discard(file)} else scratch?.let {discard(it)}}
 }
 fun export(prepared:Prepared,format:CdAudioEncoder.Format?,unavailable:(String)->Unit={},liveDirectory:File?=null,onDataReady:((File,List<DiscFavoriteExport.PendingAudio>)->Unit)?=null):Export {
  fun original():Export {
   prepared.archiveName?.let {name ->
    val source=InfiniSelect.requireSource(context,prepared.source)
    val target=File(prepared.root,name)
    progress("Copying original archive $name…",null,null)
    MediaImport(context, progress = progress).copy(source,target,4L*1024*1024*1024)
    return Export(name,listOf(name to target),prepared.mime,null)
   }
   for(name in prepared.files) {
    val target=File(prepared.root,name)
    val ref=RemoteMedia.reference(target) ?: continue
    rangeInput(target,0,ref.length).use {input ->
     FileOutputStream(target).use {output ->
      val buffer=ByteArray(128*1024);var done=0L
      while(done<ref.length) {
       if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Favorite copy cancelled")
       val n=input.read(buffer,0,minOf(buffer.size.toLong(),ref.length-done).toInt())
       if(n<=0)throw EOFException("Truncated favorite source")
       output.write(buffer,0,n);done+=n;progress("Reading $name…",done,ref.length)
      }
     }
    }
   }
   return Export(prepared.entry,prepared.files.map {it to File(prepared.root,it)},prepared.mime,null)
  }
  if(format==null)return original()
  val sourceBytes=prepared.files.sumOf { File(prepared.root,it).length() }
  require(sourceBytes <= (prepared.root.usableSpace - 32L*1024*1024) / 3) {
   "Not enough space to convert and publish this disc"
  }
  val scratch=liveDirectory ?: File(context.cacheDir.canonicalFile,"favorite-export-${UUID.randomUUID()}")
  val readers=mutableMapOf<File,io.github.gretchycat.infiniselect.RandomAccessSource>()
  prepared.subchannel?.let { return exportChd(prepared,it,scratch,unavailable) }
  try {
   val extension=if(format==CdAudioEncoder.Format.FLAC)"flac" else "mp3"
   val zip=DiscFavoriteExport.convert(prepared.optimizationEntry?.let {File(prepared.root,it)}
    ?: conversionDescriptor(prepared),scratch,extension,
    {input,frames,output,report -> CdAudioEncoder.encode(input,output,frames,format) {done,total -> report.update("Encoding",done*4,total*4)}},
    {step,done,total -> progress(step,done,total)},
    {source,offset,length -> rangeInput(source,offset,length,readers)},
    {cue,audio ->onDataReady?.invoke(cue,audio)})
   // Only the completed archive is published; release generated split-track scratch.
   if(liveDirectory==null)scratch.listFiles().orEmpty().filter {it!=zip}.forEach {it.deleteRecursively()}
   val entry=prepared.name.substringBeforeLast('.').ifBlank {"disc"}+".zip"
   return Export(entry,listOf(entry to zip),"application/zip",scratch,liveDirectory!=null)
  }catch(disc:SubchannelDisc) {
   return exportChd(prepared,disc,scratch,unavailable)
  }catch(error:Exception) {
   discard(scratch)
   if(error is InterruptedIOException || Thread.currentThread().isInterrupted)throw error
   PlayDiagnostics.failure("favorite.conversion.unavailable",error)
   progress("Conversion unavailable; copying the original set…",null,null)
   unavailable(error.message ?: "Unsupported disc conversion")
   return original()
  } finally {readers.values.forEach {runCatching {it.close()}}}
 }
 class SubchannelDisc(val sub:File,val layout:org.infiniforge.vault.disc.CloneCd.Layout,val cue:String):
  IOException("Disc requires subchannel-preserving CHD")

 private fun exportChd(prepared:Prepared, disc:SubchannelDisc, scratch:File,
  unavailable:(String)->Unit):Export {
  discard(scratch)
  check(scratch.mkdirs()) { "Cannot create CHD workspace" }
  val raw=File(scratch,"disc.raw")
  val cue=File(scratch,"disc.cue")
  val image=File(File(prepared.root,prepared.entry).parentFile,disc.layout.imageName())
  val total=disc.layout.sectors()*2448
  require(total <= (scratch.usableSpace-32L*1024*1024)/2) { "Not enough space to preserve the full disc in CHD" }
  unavailable("Using lossless CHD with FLAC audio to preserve all CD subchannel bytes.")
  try {
   rangeInput(image,0,image.length()).use { payload ->
    DataInputStream(payload).use { data ->
     DataInputStream(disc.sub.inputStream().buffered()).use { sub ->
      raw.outputStream().buffered(128*1024).use { output ->
       val sector=ByteArray(2448)
       for(index in 0 until disc.layout.sectors()) {
        if(Thread.currentThread().isInterrupted)throw InterruptedIOException("CHD conversion cancelled")
        data.readFully(sector,0,2352);sub.readFully(sector,2352,96)
        output.write(sector)
        if(index%512==0L)progress("Preserving disc sectors and subchannels…",index*2448,total)
       }
      }
     }
    }
   }
   cue.writeText(disc.cue.lineSequence().joinToString("\n") { line ->
    when {
     line.trimStart().startsWith("FILE ",true) -> "FILE \"disc.raw\" BINARY"
     line.trimStart().startsWith("TRACK ",true) -> "$line RW"
     else -> line
    }
   })
   val output=File(scratch,"disc.chd")
   org.infiniforge.vault.disc.ChdEncoder.create(context,cue,output,
    progress={progress(it,null,null)},cancelled={Thread.currentThread().isInterrupted})
   raw.delete();cue.delete()
   return Export(prepared.name.substringBeforeLast('.')+".chd",
    listOf((prepared.name.substringBeforeLast('.')+".chd") to output),"application/x-chd",scratch)
  } catch(error:Throwable) {discard(scratch);throw error}
  finally {disc.sub.delete()}
 }

 private fun conversionDescriptor(prepared:Prepared):File {
  val descriptor=File(prepared.root,prepared.entry)
  if(!descriptor.extension.equals("ccd",true))return descriptor
  val layout=org.infiniforge.vault.disc.CloneCd.parse(descriptor.name,descriptor.readText())
  val image=File(descriptor.parentFile,layout.imageName())
  for(track in layout.tracks().filter { it.control() and 4!=0 }) {
   val offset=track.start()*2352
   val header=ByteArray(16)
   RemoteMedia.readFully(context,image,offset,header)
   RandomAccessFile(image,"rw").use { it.seek(offset);it.write(header) }
  }
  val sub=File(descriptor.parentFile,layout.subName())
  val temporary=File.createTempFile(".favorite-sub-",".tmp",prepared.root)
  var retained=false
  try {
   rangeInput(sub,0,sub.length()).use { input ->
    temporary.outputStream().use { output ->
     val buffer=ByteArray(128*1024);var done=0L
     while(true) {
      if(Thread.currentThread().isInterrupted)throw InterruptedIOException("CloneCD conversion cancelled")
      val count=input.read(buffer)
      if(count<0)break
      output.write(buffer,0,count);done+=count
      progress("Reading CloneCD track indexes…",done,sub.length())
     }
    }
   }
   val cue=try {org.infiniforge.vault.disc.CloneCd.prepare(layout,image,temporary,false).cueText()}
   catch(error:IOException) {
    val preserved=org.infiniforge.vault.disc.CloneCd.prepare(layout,image,temporary,true)
    retained=true
    throw SubchannelDisc(temporary,layout,preserved.cueText())
   }
   return File.createTempFile(".favorite-layout-",".cue",descriptor.parentFile).apply {writeText(cue)}
  } finally { if(!retained)temporary.delete() }
 }

 var published:PlayStore.OfflineFavorite?=null
  private set

 private fun contentHash(export:Export):String {
  val digest=java.security.MessageDigest.getInstance("SHA-256")
  // A single ROM/archive is identified by its bytes independently of its source filename.
  for ((name,file) in export.files.sortedBy { it.first }) {
   if(export.files.size>1)digest.update((name+"\u0000"+file.length()+"\u0000").toByteArray(Charsets.UTF_8))
   file.inputStream().use { input ->
    val buffer=ByteArray(128*1024)
    while(true) {
     if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Favorite fingerprint cancelled")
     val count=input.read(buffer)
     if(count<0)break
     digest.update(buffer,0,count)
    }
   }
  }
  return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
 }

 fun removePersistent(favorite:PlayStore.OfflineFavorite) {
  val storage=ShortcutCollections(context,"infiniplay")
  var session=favorite.mediaSession
  if(session.isEmpty()) {
   // Older records lacked ownership IDs. Locate the target only inside our collection namespace.
   val root=storage.directory("media","favorites")
   if(root.scheme=="file") {
    val base=File(checkNotNull(root.path)).canonicalFile
    val target=Uri.parse(favorite.source).takeIf { it.scheme=="file" }?.path?.let { File(it).canonicalFile }
    if(target!=null && target.toPath().startsWith(base.toPath())) {
     val relative=base.toPath().relativize(target.toPath())
     if(relative.nameCount>1)session=relative.getName(0).toString()
    }
   } else {
    val target=InfiniSelect.requireSource(context,favorite.source).authoritativeUri
    fun list(uri:Uri):List<FolderStorage.Entry> {
     val result=FolderStorage.list(context,uri)
     require(!result.loading && result.notice==null) { "Favorite media listing is incomplete. Try removing it again." }
     return result.entries
    }
    fun contains(uri:Uri,depth:Int):Boolean {
     require(depth<=4) { "Favorite media nesting exceeds its ownership scope" }
     return list(uri).any { entry ->
      val file=entry.fileUri ?: entry.uri
      file==target || (entry.directory && entry.fileUri==null && contains(entry.uri,depth+1))
     }
    }
    session=list(root).firstOrNull { entry ->
     entry.directory && entry.name.matches(Regex("[a-f0-9-]{36}")) && contains(entry.uri,0)
    }?.name ?: return
   }
  }
  if(session.isNotEmpty())storage.discardMedia(listOf("media","favorites",session))
 }

 fun publish(prepared:Prepared,system:Console,format:CdAudioEncoder.Format?,unavailable:(String)->Unit={},registerCleanup:((()->Unit)->Unit)?=null,liveDirectory:File?=null,onDataReady:((File,List<DiscFavoriteExport.PendingAudio>)->Unit)?=null):FileShortcut =
  export(prepared,format,unavailable,liveDirectory,onDataReady).use {export ->
   val storage=ShortcutCollections(context,"infiniplay")
   val store=PlayStore(context)
   val hash=contentHash(export)
   store.matchingOfflineFavorite(hash)?.let { existing ->
    val available=runCatching {
     val source=InfiniSelect.requireSource(context,existing.source)
     StorageAccess.openRead(context,source.contentUri).use { }
    }.isSuccess
    if(available) {
     published=existing.copy(system=system)
     return@use FileShortcut(existing.source,existing.name,existing.mime,system.name)
    }
   }
   val session=UUID.randomUUID().toString()
   val segments=listOf("media","favorites",session)
   val cleanup:()->Unit={
    val interrupted=Thread.interrupted()
    try {storage.discardMedia(segments)} catch(error:Exception){throw CleanupFailure(error)}
    finally {if(interrupted)Thread.currentThread().interrupt()}
   }
   registerCleanup?.invoke(cleanup)
   try {
    var target:Uri?=null
    for((name,file) in export.files) {
     if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Favorite publication cancelled")
     progress("Saving offline favorite $name…",null,null)
     val uri=storage.publishMedia(segments,name,file) {done,total -> progress("Saving offline favorite $name…",done,total)}
     if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Favorite publication cancelled")
     if(name==export.entry)target=uri
    }
    val link=FileShortcut(requireNotNull(target).toString(),export.entry.substringAfterLast('/'),export.mime,system.name)
    published=PlayStore.OfflineFavorite(link.targetUri,link.displayName,link.mimeType,system,hash,session,prepared.name,prepared.mime)
    link
   } catch(error:Throwable) {
    try {cleanup()}catch(cleanupError:Throwable){cleanupError.addSuppressed(error);throw cleanupError}
    throw error
   }
  }
}
