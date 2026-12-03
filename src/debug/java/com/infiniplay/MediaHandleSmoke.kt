package com.infiniplay

import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.*
import io.github.gretchycat.infiniselect.SelectionItem
import com.infiniplay.core.Console
import java.io.*
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Actual app imports through Android provider descriptors with Folder's 32-slot budget. */
internal object MediaHandleSmoke {
 fun verify(context:Context,work:File,evidence:File) {
  val source=File(work,"many-tracks").apply {mkdirs()}
  val cue=File(source,"disc.cue")
  cue.writeText((1..99).joinToString("\n") {track ->
   val name="track%02d.bin".format(track)
   File(source,name).writeBytes(ByteArray(2352) {((it+track)%251).toByte()})
   "FILE \"$name\" BINARY\n TRACK %02d AUDIO\n INDEX 01 00:00:00".format(track)
  })
  val slots=Semaphore(32);val active=AtomicInteger();val peak=AtomicInteger();var failName:String?=null
  val thread=HandlerThread("Provider handle probe").apply {start()}
  val callback=Handler(thread.looper)
  val provider=object:ContentProvider() {
   override fun onCreate()=true
   override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=null
   override fun getType(uri:Uri)="application/octet-stream"
   override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
   override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?)=0
   override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?)=0
   override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor {
    check(mode=="r")
    if(!slots.tryAcquire(2,TimeUnit.SECONDS))throw FileNotFoundException("Too many open storage handles")
    val count=active.incrementAndGet();peak.accumulateAndGet(count,::maxOf)
    try {
     val file=File(source,uri.lastPathSegment!!)
     if(file.name==failName)throw IOException("Generated provider read failure")
     return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY,callback) {active.decrementAndGet();slots.release()}
    } catch(error:Throwable) {active.decrementAndGet();slots.release();throw error}
   }
  }
  val testContext=object:ContextWrapper(context) {
   lateinit var resolver:ContentResolver
   override fun getContentResolver()=resolver
   override fun getApplicationContext():Context=this
   override fun checkUriPermission(uri:Uri,pid:Int,uid:Int,flags:Int)=PackageManager.PERMISSION_GRANTED
  }
  val authority="com.infiniplay.handle-probe"
  provider.attachInfo(testContext,ProviderInfo().apply {this.authority=authority;applicationInfo=context.applicationInfo})
  testContext.resolver=ContentResolver.wrap(provider)
  val uri=Uri.parse("content://$authority/disc.cue")
  val selection=SelectionItem(uri,cue.name,sourceReference=uri.toString())
  fun released() {
   check(slots.tryAcquire(32,2,TimeUnit.SECONDS)) {"Source handles remain open: ${active.get()}"}
   slots.release(32);check(active.get()==0)
  }
  fun sourceHash()=source.listFiles()!!.sortedBy {it.name}.map {it.name to it.readBytes().contentHashCode()}
  val original=sourceHash()
  try {
   val importer=MediaImport(testContext)
   val game=importer.game(selection,Console.SEGACD)
   released()
   val directory=File(context.filesDir,"games/${game.id}")
   check(directory.listFiles()!!.count {it.extension=="bin"}==99)
   for(track in source.listFiles()!!.filter {it.extension=="bin"})check(File(directory,track.name).readBytes().contentEquals(track.readBytes()))
   check(peak.get()<32) {"Track handles accumulate: peak=${peak.get()}"}
   evidence.appendText("PASS 99-track direct CUE, 32-slot Android provider: peak=${peak.get()}, retained=${active.get()}, all payloads identical\n")
   // A failure after many successful tracks must also release everything and remove its partial import.
   failName="track80.bin"
   val before=File(context.filesDir,"games").list()!!.toSet()
   val failure=runCatching {importer.game(selection,Console.SEGACD)}.exceptionOrNull()
   check(generateSequence(failure) {it.cause}.any {it.message.orEmpty().contains("Generated provider read failure")})
   released()
   check(before==File(context.filesDir,"games").list()!!.toSet())
   failName=null
   val trackUri=Uri.parse("content://$authority/track99.bin")
   MediaSources(testContext,SelectionItem(trackUri,"track99.bin",sourceReference=trackUri.toString())).use { media ->
    check(runCatching {MediaSources.copyBounded(media.entry(),File(work,"limited-copy.bin"),1000)}.isFailure)
    released() // Assert close before the import owner itself is closed.
   }
   check(sourceHash()==original)
   evidence.appendText("PASS provider failure at track 80: handles released, partial import removed, original media preserved\n")
  } finally {thread.quitSafely()}
 }
}
