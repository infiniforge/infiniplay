package com.infiniplay

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.SelectionItem
import java.io.File

/** Debug-only, generated-media probe run with ART; no UI, commercial media or installed app required. */
object MediaImportSmoke {
 @JvmStatic external fun probeData(path:String):ByteArray?
 @JvmStatic external fun probeVfs(path:String,cue:String,corePath:String,raw:Boolean):String?
 @JvmStatic fun main(args:Array<String>) {
  val work=File(args[0])
  val evidence=File(work,"evidence.txt")
  try {
   if(android.os.Looper.myLooper()==null)android.os.Looper.prepareMainLooper()
   val thread=Class.forName("android.app.ActivityThread")
   val system=thread.getDeclaredMethod("systemMain").invoke(null)
   val systemContext=thread.getDeclaredMethod("getSystemContext").invoke(system) as Context
   val privateContext=object:ContextWrapper(systemContext) {
    override fun getApplicationContext():Context=this
    override fun getFilesDir()=File(work,"files").apply {mkdirs()}
    override fun getCacheDir()=File(work,"cache").apply {mkdirs()}
   }
   val context=FolderRelaySmoke(privateContext,work)
   PlayDiagnostics.nativeCapture(context)
   System.load(File(args[1]).absolutePath)
   val importer=MediaImport(context)
   fun item(file:File)=SelectionItem(Uri.fromFile(file),file.name,sizeBytes=file.length(),sourceReference=Uri.fromFile(file).toString())
   val rom=File(work,"fixture.nes").readBytes()
   val archives=File(work,"archives")
   org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(File(archives,"bundle.7z")).use {out ->
    out.putArchiveEntry(org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry().apply {name="game.nes";size=rom.size.toLong()})
    out.write(rom);out.closeArchiveEntry()
   }
   org.apache.commons.compress.archivers.cpio.CpioArchiveOutputStream(File(archives,"bundle.cpio").outputStream()).use {out ->
    out.putArchiveEntry(org.apache.commons.compress.archivers.cpio.CpioArchiveEntry("game.nes",rom.size.toLong()))
    out.write(rom);out.closeArchiveEntry()
   }
   org.apache.commons.compress.archivers.ar.ArArchiveOutputStream(File(archives,"bundle.ar").outputStream()).use {out ->
    out.putArchiveEntry(org.apache.commons.compress.archivers.ar.ArArchiveEntry("game.nes",rom.size.toLong()))
    out.write(rom);out.closeArchiveEntry()
   }
   org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream(File(archives,"fixture.nes.zst").outputStream()).use {it.write(rom)}
   for(file in archives.listFiles()!!.sortedBy {it.name}) {
    check(importer.identify(item(file))==Console.NES) {"Archive identification: $file"}
    val game=importer.game(item(file),Console.NES)
    check(File(context.filesDir,"games/${game.file}").readBytes().contentEquals(rom)) {"Archive payload: $file"}
    evidence.appendText("PASS archive ${file.name}\n")
   }
   check(context.listings>archives.listFiles()!!.size && context.opens>0 && context.loadingReplies==1)
   context.malformed=true
   check(runCatching {importer.game(item(archives.listFiles()!!.first()),Console.NES)}.isFailure) {"Unsafe provider entry accepted"}
   context.malformed=false
   evidence.appendText("PASS InfiniSelect container listings/opaque entry URIs, loading retry, unsafe-name rejection; no client archive parser\n")
   val nrg=File(work,"original.nrg")
   val original=nrg.readBytes()
   val nrgGame=importer.game(item(nrg),Console.THREEDO)
   check(nrgGame.file.endsWith(".cue") && nrgGame.file.contains("/.play-cd-"))
   check(!File(context.filesDir,"games/${nrgGame.id}/${nrg.name}").exists()) {"Seekable NRG was unnecessarily staged"}
   check(original.contentEquals(nrg.readBytes()))
   evidence.appendText("PASS direct positional NRG; source preserved and complete NRG staging avoided\n")
   val numberedArchive=File(work,"numbered.zip")
   check(runCatching {importer.game(item(numberedArchive),Console.SEGACD)}.exceptionOrNull() is MediaSources.EstimatedDisc)
   val numberedGame=importer.game(item(numberedArchive),Console.SEGACD,true)
   val numberedEntry=File(context.filesDir,"games/${numberedGame.file}")
   check(numberedEntry.readText().contains("TRACK 03 AUDIO") && numberedEntry.readText().contains("PREGAP 00:02:00"))
   val numberedLoading=CdLoading.load(context,numberedEntry)!!
   check(numberedLoading.tracks.size==2)
   check(File(numberedEntry.parentFile,"Track 01.iso").isFile)
   // The stream-only fixture stages audio during metadata probing. Remove only
   // these private copies to exercise actual background rematerialization too.
   numberedLoading.tracks.forEach { check(numberedLoading.file(it).delete()) }
   numberedLoading.attach(context).start()
   val until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(30)
   while(numberedLoading.tracks.any {!numberedLoading.file(it).isFile} && System.nanoTime()<until)Thread.sleep(20)
   check(numberedLoading.tracks.all {numberedLoading.file(it).isFile})
   numberedLoading.close()
   for(track in numberedLoading.tracks)check(numberedLoading.file(track).readBytes().contentEquals(File(work,"numbered/${track.path}").readBytes()))
   CdAudioSession.prepare(context,numberedEntry,allowVorbis=true,rawPcm=false).use {session ->
    check(session.entry.readText().contains("TRACK 03 AUDIO"))
   }
   evidence.appendText("PASS numbered ISO/MP3: explicit consent, estimated CUE, data-first launch, background audio and byte-exact MP3 originals\n")
   val cloneArchive=File(work,"clonecd.7z")
   val cloneGame=importer.game(item(cloneArchive),Console.SEGACD)
   val cloneEntry=File(context.filesDir,"games/"+cloneGame.file)
   check(cloneEntry.extension=="cue" && cloneEntry.readText().contains("TRACK 02 AUDIO"))
   check(cloneEntry.readText().contains("INDEX 00 00:04:00"))
   val region=com.infiniplay.core.MediaRegion.inspect(Console.SEGACD,File(context.filesDir,"games/${cloneGame.id}"),cloneEntry)
   check(region.region()==com.infiniplay.core.MediaRegion.Region.EUROPE)
   check(com.infiniplay.core.MediaRegion.core("segacd_us",region.region())=="segacd_eu")
   val regionalStore=PlayStore(context)
   regionalStore.mediaRegion(cloneGame.id,region.region()!!)
   check(PlayStore(context).mediaRegion(cloneGame.id)==region.region())
   evidence.appendText("PASS imported media region: European security header, CD Europe profile and per-game choice persistence\n")
   CdAudioSession.prepare(context,cloneEntry,allowVorbis=true,rawPcm=true).use {session ->
    val ref=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText()).single()
    val image=File(session.entry.parentFile,ref)
    session.registerNativeFiles()
    val failure=probeVfs(image.absolutePath,session.entry.absolutePath,args[2],true)
    check(failure==null) {"CloneCD through runtime VFS failed: $failure"}
   }
   evidence.appendText("PASS solid CloneCD archive: descriptor-first IMG/SUB import, stored pregap, boot header through actual CD reader/VFS\n")
   for(cue in File(work,"audio").listFiles()!!.filter {it.extension=="cue"}.sortedBy {it.name}) {
    // Archive-contained cues use the same app loading path while keeping relative reads through InfiniSelect.
    val archive=File(work,"audio-archives/${cue.name}.zip")
    val game=importer.game(item(archive),Console.PSX)
    val imported=File(context.filesDir,"games/${game.file}")
    check(!imported.readText().contains(".cdda/track.wav")) {"Import still performs a full PCM conversion"}
    for(raw in listOf(false,true))CdAudioSession.prepare(context,imported,allowVorbis=true,rawPcm=raw).use { session ->
     val runtime=session.entry.readText()
     val ref=com.infiniplay.core.MediaManifest.references(session.entry.name,runtime).single()
     val track=File(session.entry.parentFile,ref)
     val native=cue.name.startsWith("native-") && CdLoading.load(context,imported)==null
     val caches=session.entry.parentFile!!.listFiles()!!.filter {it.extension=="cache"}
     if(native) {
      check(caches.isEmpty()) {"Native audio allocated a PCM cache"}
      if(cue.name.contains("ogg"))check(runtime.contains(" OGG"))
     } else {
      check(caches.all {it.length()<100000}) {"Complete PCM prepared before reads: ${cue.name}"}
     }
     if(!native || (raw && cue.name.contains("native-wav"))) {
      check(!track.exists()) {"PCM file was eagerly materialized"}
      if(raw)check(runtime.contains(" BINARY"))
      session.registerNativeFiles()
      val failure=probeVfs(track.absolutePath,session.entry.absolutePath,args[2],raw)
      check(failure==null) {"Native VFS probe failed for ${cue.name}, raw=$raw: $failure"}
      if(!native)check(session.entry.parentFile!!.listFiles()!!.any {it.extension=="cache" && it.length()>=44}) {"No on-demand read reached the Sound cache"}
     }
     evidence.appendText("PASS CD audio ${cue.name} raw=$raw\n")
    }
   }
   // Cached pre-queue imports use the same nonblocking PCM reader after their aliases are prepared.
   val legacyItem=File(work,"audio-archives/mp3.cue.zip")
   val legacyGame=importer.game(item(legacyItem),Console.PSX)
   val legacyRoot=File(context.filesDir,"games/${legacyGame.id}")
   check(File(legacyRoot,CdLoading.NAME).delete())
   val legacyEntry=com.infiniplay.core.CdBootMedia.prepare(legacyRoot,File(context.filesDir,"games/${legacyGame.file}").relativeTo(legacyRoot).path,0)
   CdAudioSession.prepare(context,File(legacyRoot,legacyEntry.entry()),rawPcm=true).use {session ->
    session.registerNativeFiles()
    val ref=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText()).single()
    check(probeVfs(File(session.entry.parentFile,ref).absolutePath,session.entry.absolutePath,args[2],true)==null)
   }
   evidence.appendText("PASS cached encoded audio uses the shared nonblocking reader without reimport\n")
   for(label in listOf("native-wav","native-ogg")) {
    val nativeGame=importer.game(item(File(work,"audio-archives/$label.cue.zip")),Console.PSX)
    val root=File(context.filesDir,"games/${nativeGame.id}")
    check(File(root,CdLoading.NAME).delete())
    val entry=File(context.filesDir,"games/${nativeGame.file}")
    CdAudioSession.prepare(context,entry,allowVorbis=true).use {session ->
     session.registerNativeFiles()
     val ref=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText()).single()
     val original=com.infiniplay.core.MediaManifest.references(entry.name,entry.readText()).single()
     check(probeData(File(session.entry.parentFile,ref).absolutePath)!!.contentEquals(File(entry.parentFile,original).readBytes().copyOf(32)))
     check(CdTrackReads.session==null && session.entry.parentFile!!.listFiles()!!.none {it.extension=="cache"})
    }
   }
   evidence.appendText("PASS ready native WAVE/Vorbis remain byte-exact without PCM caches and use tracked disc reads\n")
   MediaHandleSmoke.verify(context,work,evidence)
   CdRelocationSmoke.verify(context,evidence)
   PlayDiagnostics.nativeCapture(context)
   PlayDiagnostics.snapshot("launch",mapOf("directory" to nrgGame.id,"entry" to nrgGame.file,"core" to "segacd_us","system" to "SEGACD"))
   PlayDiagnostics.event("privacy.probe","sftp://privateuser:VERY_PRIVATE_VALUE@example.com/game?access_token=VERY_PRIVATE_VALUE")
   val report=PlayDiagnostics.createReport(context).readText()
   check(report.contains("InfiniPlay debug report"))
   check(report.contains("Firmware segacd_us"))
   check(report.contains("Native core logging started"))
   check(!report.contains("VERY_PRIVATE_VALUE") && !report.contains("privateuser"))
   check(report.length<2000000)
   evidence.appendText("PASS bounded debug report, firmware metadata, persistent native log and credential redaction\n")
   context.close()
   evidence.appendText("COMPLETE\n")
   kotlin.system.exitProcess(0)
  } catch(error:Throwable) {
   evidence.appendText("FAIL ${android.util.Log.getStackTraceString(error)}\n")
   kotlin.system.exitProcess(1)
  }
 }
}
