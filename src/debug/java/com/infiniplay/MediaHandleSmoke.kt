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
import java.util.concurrent.CountDownLatch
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
   File(source,name).writeBytes(ByteArray(if(track==1)2048*64 else 2352) {((it+track)%251).toByte()})
   "FILE \"$name\" BINARY\n TRACK %02d ${if(track==1)"MODE1/2048" else "AUDIO"}\n INDEX 01 00:00:00".format(track)
  })
  val mixedFile = File(source, "mixed.bin")
  val mixedAudioOffset = 90L * 2352
  val mixedBytes = ByteArray(110 * 2352) { if (it < mixedAudioOffset) 37 else 83 }
  mixedFile.writeBytes(mixedBytes)
  val mixedCue = File(source, "mixed.cue").apply {
   writeText("FILE \"mixed.bin\" BINARY\n TRACK 01 MODE1/2352\n INDEX 01 00:00:00\n" +
    " TRACK 02 AUDIO\n INDEX 00 00:01:15\n INDEX 01 00:01:17\n")
  }
  val mixedGateEntered = CountDownLatch(1)
  val mixedGate = CountDownLatch(1)
  val gateMixed = java.util.concurrent.atomic.AtomicBoolean()
  val slots=Semaphore(32);val active=AtomicInteger();val peak=AtomicInteger();var failName:String?=null;var copyGate:java.util.concurrent.CountDownLatch?=null
  val stalledOpen = CountDownLatch(1)
  val releaseStall = CountDownLatch(1)
  val stallData = java.util.concurrent.atomic.AtomicBoolean()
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
    if (stallData.get() && uri.lastPathSegment == "track01.bin") {
     stalledOpen.countDown()
     // Model a provider call that does not respond to interrupt until its I/O is done.
     val end = SystemClock.elapsedRealtime() + 10_000
     while (releaseStall.count != 0L && SystemClock.elapsedRealtime() < end) {
      try { releaseStall.await(100, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
     }
    }
    if (gateMixed.get() && uri.lastPathSegment == mixedFile.name) {
     mixedGateEntered.countDown()
     check(mixedGate.await(10, TimeUnit.SECONDS))
    }
    if(uri.lastPathSegment !in setOf("disc.cue","track01.bin"))copyGate?.let {check(it.await(10,TimeUnit.SECONDS))}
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
   for(track in source.listFiles()!!.filter { it.extension == "bin" && it != mixedFile }) {
    val local=File(directory,track.name)
    check(local.isFile && RemoteMedia.reference(local)!=null && android.system.Os.stat(local.absolutePath).st_blocks==0L) {"Track payload was copied before launch"}
   }
   copyGate=java.util.concurrent.CountDownLatch(1)
   CdAudioSession.prepare(testContext,File(context.filesDir,"games/${game.file}"),rawPcm=true).use {session ->
    session.registerNativeFiles()
    released() // Registering 99 virtual paths must open no backing payload handles.
    val refs=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText())
    check(refs.size==99)
    val dataPath=File(session.entry.parentFile,refs[0]).absolutePath
    check(MediaImportSmoke.probeData(dataPath)!!.contentEquals(File(source,"track01.bin").readBytes().copyOf(32)))
    check(android.os.SystemClock.elapsedRealtime()-CdActivity.readAt<1000)
    val audioPath = File(session.entry.parentFile, refs[1]).absolutePath
    check(MediaImportSmoke.probeData(audioPath)!!.all { it == 0.toByte() })
    check(copyGate!!.count == 1L)
    copyGate!!.countDown();copyGate=null
    for ((index, ref) in refs.withIndex()) {
     val expected = File(source, "track%02d.bin".format(index+1)).readBytes().copyOf(32)
     val path = File(session.entry.parentFile, ref).absolutePath
     var got = MediaImportSmoke.probeData(path)!!
     val deadline = SystemClock.elapsedRealtime() + 2000
     while (!got.contentEquals(expected) && SystemClock.elapsedRealtime() < deadline) {
      Thread.sleep(5)
      got = MediaImportSmoke.probeData(path)!!
     }
     check(got.contentEquals(expected)) { "Track ${index + 1} never became readable" }
    }
    val releaseDeadline=android.os.SystemClock.elapsedRealtime()+1000
    while(active.get()>4 && android.os.SystemClock.elapsedRealtime()<releaseDeadline)Thread.sleep(5)
    check(active.get()<=4) {"Range library retained too many source handles: ${active.get()}"}
   }
   released()
   evidence.appendText("PASS 99-track CUE: no backing handles at registration, requested data/audio read through VFS, library handle pool bounded to four\n")
   for(track in source.listFiles()!!.filter { it.extension == "bin" && it != mixedFile })check(android.system.Os.stat(File(directory,track.name).absolutePath).st_blocks==0L)
   check(peak.get()<32) {"Track handles accumulate: peak=${peak.get()}"}
   evidence.appendText("PASS 32-slot Android provider: peak=${peak.get()}, retained=${active.get()}, source payloads preserved without private copies\n")
   for(system in CdLoading.systems.filter {it!=Console.SEGACD}) {
    val candidate=importer.game(selection,system)
    val entry=File(context.filesDir,"games/${candidate.file}")
    check(candidate.system==system && CdLoading.load(testContext,entry)==null)
    check(RemoteMedia.reference(File(context.filesDir,"games/${candidate.id}/track99.bin"))!=null)
    released()
   }
   evidence.appendText("PASS shared positional source plans for Sega CD, PCE CD, Saturn, PlayStation and 3DO\n")
   val resumable=importer.game(selection,Console.SEGACD)
   val resumableEntry=File(context.filesDir,"games/${resumable.file}")
   CdAudioSession.prepare(testContext,resumableEntry,rawPcm=true).close()
   CdAudioSession.prepare(testContext,resumableEntry,rawPcm=true).use {session ->
    session.registerNativeFiles()
    val refs=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText())
    val path = File(session.entry.parentFile, refs.last()).absolutePath
    val expected = File(source, "track99.bin").readBytes().copyOf(32)
    val deadline = SystemClock.elapsedRealtime() + 2000
    while (!MediaImportSmoke.probeData(path)!!.contentEquals(expected)) {
     check(SystemClock.elapsedRealtime() < deadline)
     Thread.sleep(5)
    }
   }
   released()
   evidence.appendText("PASS closed source windows reopen in a later session without retained handles or payload downloads\n")
   val dataFile = File(context.filesDir, "games/${resumable.id}/track01.bin")
   val reference = checkNotNull(RemoteMedia.reference(dataFile))
   RemoteMedia.RandomAccessReaders(testContext, maxOpen = 1, maxWindows = 2).use { readers ->
    val acrossWindows = ByteArray(2352)
    check(readers.read(dataFile.name, reference, 65_530, acrossWindows, acrossWindows.size) == acrossWindows.size)
    check(acrossWindows.contentEquals(File(source, dataFile.name).readBytes().copyOfRange(65_530, 65_530 + acrossWindows.size)))
   }
   released()
   CdAudioSession.prepare(testContext, resumableEntry, rawPcm = true).use { session ->
    session.registerNativeFiles()
    val path = File(session.entry.parentFile, "data1.bin").absolutePath
    val failures = AtomicInteger()
    session.onDataReadFailure = { failures.incrementAndGet() }
    stallData.set(true)
    val result = AtomicInteger(Int.MIN_VALUE)
    val read = Thread { result.set(session.readPrivate(path, 0, ByteArray(32), 32)) }.apply { start() }
    try {
     check(stalledOpen.await(3, TimeUnit.SECONDS))
     session.limitReadWaitForPause()
     read.join(2_000)
     check(!read.isAlive && result.get() == -1 && failures.get() == 1)
     check(session.readPrivate(path, 32, ByteArray(32), 32) == -1 && failures.get() == 1)
    } finally {
     stallData.set(false)
     releaseStall.countDown()
     read.join(3_000)
    }
   }
   released()
   evidence.appendText("PASS positional disc windows preserve sector bytes; a stalled provider releases the paused core before backend I/O finishes\n")
   val mixedUri = Uri.parse("content://$authority/${mixedCue.name}")
   val mixed = importer.game(SelectionItem(mixedUri, mixedCue.name, sourceReference = mixedUri.toString()), Console.SATURN)
   CdAudioSession.prepare(testContext, File(context.filesDir, "games/${mixed.file}"), rawPcm = true).use { session ->
    session.registerNativeFiles()
    check(session.entry.readText().contains("INDEX 00 00:01:15"))
    val ref = com.infiniplay.core.MediaManifest.references(session.entry.name, session.entry.readText()).single()
    val path = File(session.entry.parentFile, ref).absolutePath
    val sector = ByteArray(32)
    check(session.readPrivate(path, 0, sector, sector.size) == sector.size && sector.all { it == 37.toByte() })
    gateMixed.set(true)
    try {
     check(session.readPrivate(path, mixedAudioOffset - 16, sector, sector.size) == sector.size)
     check(sector.take(16).all { it == 37.toByte() } && sector.drop(16).all { it == 0.toByte() })
     check(mixedGateEntered.await(2, TimeUnit.SECONDS))
     check(session.readPrivate(path, 70_000, sector, sector.size) == sector.size && sector.all { it == 37.toByte() })
     // While retrieval is blocked, playback moves past two requested audio regions.
     for (offset in listOf(4096L, 8192L, 32768L))
      session.readPrivate(path, mixedAudioOffset + offset, sector, sector.size)
     gateMixed.set(false)
     mixedGate.countDown()
     // Inspect worker completion without issuing replacement reads that could mask dropped work.
     val queueField = CdAudioSession::class.java.getDeclaredField("queued").apply { isAccessible = true }
     val queue = queueField.get(session)!!
     val pendingField = QueuedCdAudio::class.java.getDeclaredField("pending").apply { isAccessible = true }
     val pending = pendingField.get(queue) as Set<*>
     val cachedUntil = SystemClock.elapsedRealtime() + 3000
     while (pending.isNotEmpty()) {
      check(SystemClock.elapsedRealtime() < cachedUntil) { "Skipped audio retrieval did not finish" }
      Thread.sleep(5)
     }
     for (offset in listOf(4096L, 8192L)) {
      session.readPrivate(path, mixedAudioOffset + offset, sector, sector.size)
      check(sector.all { it == 83.toByte() }) { "Skipped audio was not retained in memory" }
     }
     val until = SystemClock.elapsedRealtime() + 2000
     do {
      check(session.readPrivate(path, mixedAudioOffset, sector, sector.size) == sector.size)
      if (sector.all { it == 83.toByte() }) break
      check(SystemClock.elapsedRealtime() < until) { "Raw audio never reached the CD cache" }
      Thread.sleep(5)
     } while (true)
    } finally {
     gateMixed.set(false)
     mixedGate.countDown()
    }
   }
   released()
   evidence.appendText("PASS mixed Saturn BIN audio stays nonblocking; missed regions are retrieved after current reads and retained in memory\n")
   // A source that rejects playback supplies silent audio while the same session still reads data.
   val degraded=importer.game(selection,Console.SEGACD)
   failName="track80.bin"
   CdAudioSession.prepare(testContext,File(context.filesDir,"games/"+degraded.file),rawPcm=true).use {session ->
    session.registerNativeFiles()
    val refs=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText())
    fun read(track:Int)=MediaImportSmoke.probeData(File(session.entry.parentFile,refs[track-1]).absolutePath)!!
    check(read(80).all {it==0.toByte()})
    check(read(1).contentEquals(File(source,"track01.bin").readBytes().copyOf(32)))
    val expected = File(source, "track81.bin").readBytes().copyOf(32)
    val deadline = SystemClock.elapsedRealtime() + 2000
    while (!read(81).contentEquals(expected)) {
     check(SystemClock.elapsedRealtime() < deadline)
     Thread.sleep(5)
    }
   }
   released()
   failName="track01.bin"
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
   evidence.appendText("PASS provider audio failure stays silent; required data failure releases handles and removes the partial import\n")
  } finally {thread.quitSafely()}
 }
}
