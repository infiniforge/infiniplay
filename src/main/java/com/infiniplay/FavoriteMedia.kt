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
  val convertible get()=rangeConversion && entry.substringAfterLast('.').lowercase() in setOf("cue","toc") && DiscFavoriteExport.canConvert(File(root,entry))
  override fun close(){discard(root)}
 }
 fun prepare(item:SelectionItem,system:Console):Prepared {
  val root=File(context.cacheDir.canonicalFile,"favorite-${UUID.randomUUID()}").apply {check(mkdirs())}
  try {
   val selected=InfiniSelect.requireSelectedSource(context,item.contentUri,item.authoritativeUri.toString(),item.name,item.mimeType,item.sizeBytes)
   require(!(selected.displayName ?: item.name).endsWith(".iflink",true) && selected.mimeType!=FileShortcut.MIME) {
    "Open the linked game first, then add its Recent item to offline Favorites"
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
    Prepared(root,entry,files.toList(),media.source.authoritativeUri.toString(),archiveName ?: entry.substringAfterLast('/'),media.source.mimeType ?: item.mimeType,archiveName,rangeConversion)
   }} catch(error:Exception) {
    if(archiveName==null || error is InterruptedIOException || Thread.currentThread().isInterrupted)throw error
    PlayDiagnostics.failure("favorite.conversion.inspect",error)
    root.listFiles().orEmpty().forEach {it.deleteRecursively()}
    Prepared(root,archiveName,emptyList(),selected.authoritativeUri.toString(),archiveName,selected.mimeType ?: item.mimeType,archiveName)
   }
  }catch(error:Throwable){discard(root);throw error}
 }
 /** Every external read is positional and bounded to this track through InfiniSelect. */
 private fun rangeInput(file:File,offset:Long,length:Long,held:MutableMap<File,android.os.ParcelFileDescriptor>?=null):InputStream {
  require(offset>=0 && length>=0 && offset<=file.length()-length)
  val remote=if(held!=null && RemoteMedia.reference(file)!=null)
   held.getOrPut(file) {checkNotNull(RemoteMedia.open(context,file))}
   else RemoteMedia.open(context,file)
  val local=if(remote==null)RandomAccessFile(file,"r") else null
  return object:InputStream() {
   var position=0L
   override fun read():Int {val one=ByteArray(1);return if(read(one,0,1)<0)-1 else one[0].toInt() and 255}
   override fun read(bytes:ByteArray,start:Int,count:Int):Int {
    if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Favorite read cancelled")
    if(count==0)return 0
    if(position>=length)return -1
    val wanted=minOf(count.toLong(),length-position).toInt()
    val n=if(remote!=null)android.system.Os.pread(remote.fileDescriptor,bytes,start,wanted,offset+position)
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
    MediaImport(context,progress).copy(source,target,4L*1024*1024*1024)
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
  val scratch=liveDirectory ?: File(context.cacheDir.canonicalFile,"favorite-export-${UUID.randomUUID()}")
  val readers=mutableMapOf<File,android.os.ParcelFileDescriptor>()
  try {
   val extension=if(format==CdAudioEncoder.Format.FLAC)"flac" else "mp3"
   val zip=DiscFavoriteExport.convert(File(prepared.root,prepared.entry),scratch,extension,
    {input,frames,output,report -> CdAudioEncoder.encode(input,output,frames,format) {done,total -> report.update("Encoding",done*4,total*4)}},
    {step,done,total -> progress(step,done,total)},
    {source,offset,length -> rangeInput(source,offset,length,readers)},
    {cue,audio ->onDataReady?.invoke(cue,audio)})
   // Only the completed archive is published; release generated split-track scratch.
   if(liveDirectory==null)scratch.listFiles().orEmpty().filter {it!=zip}.forEach {it.deleteRecursively()}
   val entry=prepared.name.substringBeforeLast('.').ifBlank {"disc"}+".zip"
   return Export(entry,listOf(entry to zip),"application/zip",scratch,liveDirectory!=null)
  }catch(error:Exception) {
   discard(scratch)
   if(error is InterruptedIOException || Thread.currentThread().isInterrupted)throw error
   PlayDiagnostics.failure("favorite.conversion.unavailable",error)
   progress("Conversion unavailable; copying the original set…",null,null)
   unavailable(error.message ?: "Unsupported disc conversion")
   return original()
  } finally {readers.values.forEach {runCatching {it.close()}}}
 }
 fun publish(prepared:Prepared,system:Console,format:CdAudioEncoder.Format?,unavailable:(String)->Unit={},registerCleanup:((()->Unit)->Unit)?=null,liveDirectory:File?=null,onDataReady:((File,List<DiscFavoriteExport.PendingAudio>)->Unit)?=null):FileShortcut =
  export(prepared,format,unavailable,liveDirectory,onDataReady).use {export ->
   val storage=ShortcutCollections(context,"infiniplay")
   val segments=listOf("media","favorites",UUID.randomUUID().toString())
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
    FileShortcut(requireNotNull(target).toString(),export.entry.substringAfterLast('/'),export.mime,system.name)
   } catch(error:Throwable) {
    try {cleanup()}catch(cleanupError:Throwable){cleanupError.addSuppressed(error);throw cleanupError}
    throw error
   }
  }
}
