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
   val preparation=mutableListOf<Triple<String,Long?,Long?>>()
   val importer=MediaImport(context) {label,done,total -> preparation.add(Triple(label,done,total))}
   fun item(file:File)=SelectionItem(Uri.fromFile(file),file.name,sizeBytes=file.length(),sourceReference=Uri.fromFile(file).toString())
   fun gatewayItem(file:File)=SelectionItem(context.selectedContent(file),file.name,sizeBytes=file.length(),sourceReference=Uri.fromFile(file).toString())
   val positional=File(work,"positional.bin").apply {writeBytes(byteArrayOf(0,1,2,3,4,5,6,7))}
   val positionalUri=context.selectedContent(positional)
   check(runCatching {io.github.gretchycat.infiniselect.StorageAccess.openRandomAccess(context,positionalUri,true)}.isFailure) {"Read-only selection upgraded itself to writable"}
   context.allowWrites=true
   io.github.gretchycat.infiniselect.StorageAccess.openRandomAccess(context,positionalUri,true).use {access ->
    check(access.size==8L)
    access.writeAt(2,byteArrayOf(9,8));access.sync()
    val buffer=ByteArray(8);check(access.readAt(0,buffer)==8)
    check(buffer.contentEquals(byteArrayOf(0,1,9,8,4,5,6,7)))
    val slice=ByteArray(4) {77};check(access.readAt(2,slice,1,2)==2)
    check(slice.contentEquals(byteArrayOf(77,9,8,77)))
    val descriptor=access.javaClass.getDeclaredField("descriptor").apply {isAccessible=true}.get(access) as android.os.ParcelFileDescriptor
    check(android.system.Os.lseek(descriptor.fileDescriptor,0,android.system.OsConstants.SEEK_CUR)==0L) {"Positional operations changed the shared cursor"}
    check(access.readAt(100,ByteArray(1))== -1 && access.readAt(0,ByteArray(0))==0)
    check(runCatching {access.readAt(-1,ByteArray(1))}.isFailure)
   }
   context.allowWrites=false
   val readOnly=io.github.gretchycat.infiniselect.StorageAccess.openRandomAccess(context,positionalUri)
   check(runCatching {readOnly.writeAt(0,byteArrayOf(7))}.isFailure)
   readOnly.close();readOnly.close()
   check(runCatching {readOnly.readAt(0,ByteArray(1))}.isFailure)
   evidence.appendText("PASS InfiniSelect random read/write, sync, EOF, bounds, denied write and close semantics on Android ART\n")
   val resolved=io.github.gretchycat.infiniselect.InfiniSelect.requireSource(context,context.selectedContent(File(work,"fixture.nes")).toString())
   check(resolved.displayName=="fixture.nes" && resolved.sizeBytes==File(work,"fixture.nes").length()) {"InfiniSelect did not obtain fresh content metadata"}
   evidence.appendText("PASS InfiniSelect source metadata queried through content provider without stale link hints\n")
   val rom=File(work,"fixture.nes").readBytes()
   val loose=File(work,"loose-disc").apply {mkdirs()}
   val track=File(loose,"track [1] % # ?.bin").apply {writeBytes(ByteArray(2352*32))}
   val cue=File(loose,"disc.cue").apply {writeText("FILE \"${track.name}\" BINARY\n TRACK 01 MODE1/2352\n INDEX 01 00:00:00\n")}
   val toc=File(loose,"disc.toc").apply {writeText("CD_ROM\nTRACK MODE1_RAW\nDATAFILE \"${track.name}\"\n")}
   val largeData=File(work,"large-disc.iso").apply {java.io.RandomAccessFile(this,"rw").use {out ->out.setLength(8L*1024*1024);out.seek(0);out.write(ByteArray(32){(it*17).toByte()});out.seek(length()-32);out.write(ByteArray(32){(it*13).toByte()})}}
   val largeCue=File(work,"large-disc.cue").apply {writeText("FILE \"large-disc.iso\" BINARY\n TRACK 01 MODE1/2048\n INDEX 01 00:00:00\n")}
   val largeGame=importer.game(gatewayItem(largeCue),Console.THREEDO)
   val largePrivate=File(context.filesDir,"games/${largeGame.id}/large-disc.iso")
   check(largePrivate.length()==largeData.length() && android.system.Os.stat(largePrivate.absolutePath).st_blocks*512<65536) {"Disc was downloaded before launch"}
   RemoteMedia.open(context,largePrivate)!!.use {descriptor ->
    val tail=ByteArray(32);check(android.system.Os.pread(descriptor.fileDescriptor,tail,0,32,largeData.length()-32)==32)
    check(tail.contentEquals(ByteArray(32){(it*13).toByte()}))
   }
   check(android.system.Os.stat(largePrivate.absolutePath).st_blocks*512<65536) {"Random read materialized a private disc"}
   io.github.gretchycat.infiniselect.StorageAccess.openReadWindow(context,context.selectedContent(largeData),largeData.length()-32,16).use {window ->
    check(window.statSize==16L)
    val bytes=ByteArray(32);check(android.system.Os.pread(window.fileDescriptor,bytes,0,32,0)==16)
    check(bytes.copyOf(16).contentEquals(ByteArray(16){(it*13).toByte()}))
    check(android.system.Os.pread(window.fileDescriptor,bytes,0,1,16)==0)
   }
   evidence.appendText("PASS InfiniSelect bounded positional window, translated offset, size and EOF on Android ART\n")
   evidence.appendText("PASS 8 MiB disc remains a sparse path scaffold; tail reads come directly through InfiniSelect\n")
   val oldSession=CdAudioSession.prepare(context,File(context.filesDir,"games/${largeGame.file}"),cdSystem=true)
   val newSession=CdAudioSession.prepare(context,File(context.filesDir,"games/${largeGame.file}"),cdSystem=true)
   try {
    oldSession.registerNativeFiles();newSession.registerNativeFiles()
    oldSession.close()
    val ref=com.infiniplay.core.MediaManifest.references(newSession.entry.name,newSession.entry.readText()).single()
    check(probeData(File(newSession.entry.parentFile,ref).absolutePath)!!.contentEquals(ByteArray(32){(it*17).toByte()})) {"Previous session teardown cleared the new session's VFS"}
   } finally {oldSession.close();newSession.close()}
   evidence.appendText("PASS late previous-session teardown preserves new session data mappings for the same prepared game\n")
   val looseOriginals=listOf(cue,toc,track).associateWith {it.readBytes()}
   for(descriptor in listOf(cue,toc)) {
    val before=context.opens
    val game=importer.game(gatewayItem(descriptor),Console.THREEDO)
    check(File(context.filesDir,"games/${game.file}").isFile)
    check(context.opens>=before+2) {"Descriptor or companion bypassed InfiniSelect"}
   }
   check(preparation.any {it.first.startsWith("Resolving companion")})
   check(preparation.any {it.first.startsWith("Reading disc descriptor")})
   check(preparation.any {it.first.startsWith("Preparing TOC tracks")})
   check(preparation.any {it.first.startsWith("Opening random-access media")})
   check(preparation.none {it.first=="Copying ${track.name}…"})
   check(preparation.any {it.first.startsWith("Finalizing disc layout")})
   evidence.appendText("PASS per-step CD preparation reports and measured companion-copy completion\n")
   val offlineCopier=FavoriteMedia(context) {_,_,_->}
   offlineCopier.prepare(gatewayItem(cue),Console.THREEDO).use {favorite ->
    check(favorite.files.toSet()==setOf(cue.name,track.name))
    check(RemoteMedia.reference(File(favorite.root,track.name))!=null) {"Favorite copied payload before format selection"}
    val link=offlineCopier.publish(favorite,Console.THREEDO,null)
    check(link.targetUri.contains("/infini/play/media/favorites/"))
    PlayCollections(context).favorite(link,Console.THREEDO,true)
    context.deniedPrefix=loose
    try {
     val source=io.github.gretchycat.infiniselect.InfiniSelect.requireSource(context,link.targetUri)
     val local=SelectionItem(source.contentUri,source.displayName ?: link.displayName,sourceReference=source.authoritativeUri.toString())
     val reopened=importer.game(local,Console.THREEDO)
     check(File(context.filesDir,"games/${reopened.file}").isFile)
    }finally {context.deniedPrefix=null}
   }
   evidence.appendText("PASS scoped offline publication and Favorite reimport while the original source is unavailable\n")
   FavoriteMedia(context) {_,_,_->}.prepare(gatewayItem(toc),Console.THREEDO).use {favorite ->
    check(favorite.files.toSet()==setOf(toc.name,track.name))
   }
   evidence.appendText("PASS offline favorite stages every CUE/TOC requisite through InfiniSelect\n")
   context.deniedName=track.name
   check(runCatching {importer.game(gatewayItem(cue),Console.THREEDO)}.isFailure) {"Companion gateway failure bypassed with direct filesystem read"}
   context.deniedName=null
   check(looseOriginals.all {(file,bytes) -> file.readBytes().contentEquals(bytes)}) {"External disc source was modified"}
   evidence.appendText("PASS loose CUE/TOC and literal companion filenames through InfiniSelect; denied companion fails visibly\n")
   val mixed=File(work,"mixed").apply {mkdirs()}
   val mixedBytes=ByteArray((32+75)*2352)
   for(sector in 0 until 32) {
    java.util.Arrays.fill(mixedBytes,sector*2352+1,sector*2352+11,255.toByte())
    mixedBytes[sector*2352+15]=1
    java.util.Arrays.fill(mixedBytes,sector*2352+16,sector*2352+2064,sector.toByte())
   }
   for(i in 32*2352 until mixedBytes.size)mixedBytes[i]=(i*37).toByte()
   val mixedBin=File(mixed,"mixed.bin").apply {writeBytes(mixedBytes)}
   val mixedCue=File(mixed,"mixed.cue").apply {writeText("FILE \"mixed.bin\" BINARY\n TRACK 01 MODE1/2352\n INDEX 01 00:00:00\n TRACK 02 AUDIO\n INDEX 01 00:00:32\n")}
   val favoriteSteps=mutableListOf<String>()
   val favoriteCopier=FavoriteMedia(context) {step,_,_->favoriteSteps.add(step)}
   favoriteCopier.prepare(gatewayItem(mixedCue),Console.THREEDO).use {favorite ->
    check(favorite.convertible)
    check(RemoteMedia.reference(File(favorite.root,"mixed.bin"))!=null)
    java.io.RandomAccessFile(mixedBin,"rw").use {it.seek(15);it.write(2)}
    var notified=false
    favoriteCopier.export(favorite,com.infinifolder.audio.encode.CdAudioEncoder.Format.FLAC,unavailable={notified=true}).use {fallback ->
     check(notified && fallback.entry=="mixed.cue" && fallback.files.size==2) {"Conversion failure did not retain the complete original set"}
    }
    mixedBin.writeBytes(mixedBytes)
   }
   evidence.appendText("PASS late conversion failure notifies and falls back to complete original media\n")
   for(format in com.infinifolder.audio.encode.CdAudioEncoder.Format.values()) {
    val extension=format.name.lowercase()
    val source=if(extension=="flac") {
     File(mixed,"mixed.zip").apply {java.util.zip.ZipOutputStream(outputStream()).use {zip ->
      zip.putNextEntry(java.util.zip.ZipEntry(mixedCue.name));zip.write(mixedCue.readText().replace("mixed.bin","mixed.ISO").toByteArray());zip.closeEntry()
      zip.putNextEntry(java.util.zip.ZipEntry("mixed.ISO"));zip.write(mixedBin.readBytes());zip.closeEntry()
     }}
    } else mixedCue
    favoriteCopier.prepare(gatewayItem(source),Console.THREEDO).use {favorite ->
     check(favorite.convertible) {"No conversion offered for ${source.name}"}
     check(RemoteMedia.reference(File(favorite.root,if(extension=="flac")"mixed.ISO" else "mixed.bin"))!=null)
     val liveRoot=File(context.filesDir,"games/${java.util.UUID.randomUUID()}/.favorite-live-test")
     var playing:CdAudioSession?=null;var audioPath=""
     try {
      favoriteCopier.export(favorite,format,liveDirectory=liveRoot,onDataReady={cue,audio ->
       check(audio.size==1 && audio.single().number()==2)
       check(File(liveRoot,"track01.iso").isFile && !File(liveRoot,audio.single().path()).exists())
       CdLoading.saveExternal(liveRoot,audio.map {CdLoading.Track(it.path(),it.number(),1,it.frames(),false,false)})
       val session=CdAudioSession.prepare(context,cue,rawPcm=true,cdSystem=true);playing=session;session.registerNativeFiles()
       val refs=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText())
       audioPath=File(session.entry.parentFile,refs.single {it.startsWith("audio")}).absolutePath
       val before=android.os.SystemClock.elapsedRealtime()
       check(probeData(audioPath)!!.all {it==0.toByte()}) {"Missing audio did not produce silence"}
       check(android.os.SystemClock.elapsedRealtime()-before<500) {"Pending audio blocked gameplay"}
      }).use {export ->
       check(export.mime=="application/zip")
       val imported=importer.game(item(export.files.single().second),Console.THREEDO)
       check(File(context.filesDir,"games/${imported.file}").isFile)
       val deadline=android.os.SystemClock.elapsedRealtime()+10000
       var pcm=probeData(audioPath)!!
       while(pcm.all {it==0.toByte()} && android.os.SystemClock.elapsedRealtime()<deadline) {Thread.sleep(20);pcm=probeData(audioPath)!!}
       check(pcm.any {it!=0.toByte()}) {"Ready $extension track remained silent"}
       if(extension=="flac")check(pcm.contentEquals(mixedBytes.copyOfRange(32*2352,32*2352+32)))
       check(mixedBin.readBytes().contentEquals(mixedBytes))
      }
      check(File(liveRoot,"disc.cue").isFile && File(liveRoot,"track02.$extension").isFile) {"Completion deleted playing media"}
     } finally {playing?.close();liveRoot.parentFile!!.deleteRecursively()}
    }
    check(favoriteSteps.any {it=="Reading track 2 of 2"} && favoriteSteps.any {it=="Encoding track 2 of 2"})
    evidence.appendText("PASS $extension ISO/audio/CUE ZIP export, early silent VFS playback, ready audio activation and source preservation\n")
   }
   val backgroundPrepared=favoriteCopier.prepare(gatewayItem(mixedCue),Console.THREEDO)
   val aliasedFiles=File(work,"android-private-files-alias")
   java.nio.file.Files.createSymbolicLink(aliasedFiles.toPath(),context.filesDir.canonicalFile.toPath())
   val aliasedContext=object:ContextWrapper(context) {
    override fun getApplicationContext():Context=this
    override fun getFilesDir()=aliasedFiles
   }
   FavoriteTransfers.start(aliasedContext,backgroundPrepared,null,Console.THREEDO,
    io.github.gretchycat.infiniselect.FileShortcut(backgroundPrepared.source,backgroundPrepared.name,backgroundPrepared.mime,"THREEDO"),
    com.infinifolder.audio.encode.CdAudioEncoder.Format.MP3)
   check(context.favoriteServiceStarts==1)
   checkNotNull(FavoriteTransfers.job).run()
   val finished=checkNotNull(FavoriteTransfers.state)
   check(!finished.running && finished.error==null && finished.target!=null && finished.game!=null) {"Background Favorite failed: $finished"}
   val backgroundGame=checkNotNull(finished.game)
   check(File(context.filesDir,"games/${backgroundGame.file}").isFile && !importer.needsPreparation(backgroundGame))
   check(File(context.filesDir,"games/${backgroundGame.file}").parentFile!!.listFiles().orEmpty().any {it.extension=="mp3"}) {"MP3 selection fell back or used another encoding"}
   check(!backgroundPrepared.root.exists())
   FavoriteTransfers.dismiss()
   evidence.appendText("PASS background Favorite through Android-style private directory alias: conversion, scoped publication and retained playback; preparation scratch removed\n")
   val cancelBin=File(mixed,"background-cancel.bin")
   java.io.RandomAccessFile(cancelBin,"rw").use {file->file.setLength((32L+75*600)*2352);file.write(mixedBytes,0,32*2352)}
   val cancelCue=File(mixed,"background-cancel.cue").apply {writeText("FILE \"background-cancel.bin\" BINARY\nTRACK 01 MODE1/2352\nINDEX 01 00:00:00\nTRACK 02 AUDIO\nINDEX 01 00:00:32\n")}
   val cancelPrepared=favoriteCopier.prepare(gatewayItem(cancelCue),Console.THREEDO)
   val previousId=java.util.UUID.randomUUID().toString()
   val previousRoot=File(context.filesDir,"games/$previousId").apply {mkdirs()}
   File(previousRoot,"old.iso").writeBytes(ByteArray(2048))
   File(previousRoot,"old.cue").writeText("FILE \"old.iso\" BINARY\nTRACK 01 MODE1/2048\nINDEX 01 00:00:00\n")
   val previousGame=PlayStore.Game(previousId,"Existing game",Console.THREEDO,"$previousId/old.cue",cancelPrepared.source,cancelPrepared.name)
   PlayStore(context).addGame(previousGame)
   val beforePublished=File(work,"published-internal/infini/play/media/favorites").listFiles().orEmpty().map {it.name}.toSet()
   FavoriteTransfers.start(context,cancelPrepared,null,Console.THREEDO,
    io.github.gretchycat.infiniselect.FileShortcut(cancelPrepared.source,cancelPrepared.name,cancelPrepared.mime,"THREEDO"),
    com.infinifolder.audio.encode.CdAudioEncoder.Format.FLAC)
   val backgroundJob=checkNotNull(FavoriteTransfers.job)
   val backgroundThread=Thread({backgroundJob.run()},"Favorite cancellation smoke").apply {start()}
   try {
    val deadline=android.os.SystemClock.elapsedRealtime()+10000
    while(FavoriteTransfers.state?.game==null && backgroundThread.isAlive && android.os.SystemClock.elapsedRealtime()<deadline)Thread.sleep(1)
    check(FavoriteTransfers.state?.running==true && FavoriteTransfers.state?.game!=null) {"Data-ready cancellation point was not exposed"}
    FavoriteTransfers.cancel();backgroundThread.join(10000)
    check(!backgroundThread.isAlive && FavoriteTransfers.state?.running==false && FavoriteTransfers.state?.error==null)
    check(PlayStore(context).games().first {it.id==previousId}.file==previousGame.file) {"Cancellation did not restore previous game record"}
    check(previousRoot.listFiles().orEmpty().none {it.name.startsWith(".favorite-live-")})
    check(!cancelPrepared.root.exists())
    check(beforePublished==File(work,"published-internal/infini/play/media/favorites").listFiles().orEmpty().map {it.name}.toSet())
    check(File(previousRoot,"old.cue").isFile && cancelBin.length()==(32L+75*600)*2352)
   } finally {FavoriteTransfers.cancel();backgroundThread.join(10000);FavoriteTransfers.dismiss()}
   evidence.appendText("PASS cancel background Favorite after data-ready: previous game restored, all new playback/transfer files removed, published favorites preserved\n")
   for(cancelStep in listOf("Reading track 2","Encoding track 2","Packaging","Copying mixed.zip","Saving offline favorite")) {
    val cancellation=WorkCancellation()
    val destination=File(work,"published-internal/infini/play/media/favorites")
    val before=destination.listFiles().orEmpty().map {it.name}.toSet()
    val scratchBefore=context.cacheDir.listFiles().orEmpty().filter {it.name.startsWith("favorite-")}.map {it.name}.toSet()
    val cancelCopier=FavoriteMedia(context) {step,done,_ ->
     if(step.startsWith(cancelStep) && done!=null && done>0)cancellation.request()
    }
    var fallback=false
    val copyingArchive=cancelStep.startsWith("Copying")
    if(copyingArchive)context.allowArchiveCopy=true
    val failure=try {runCatching {cancellation.run {
     cancelCopier.prepare(gatewayItem(if(copyingArchive)File(mixed,"mixed.zip") else mixedCue),Console.THREEDO).use {favorite ->
      if(copyingArchive || cancelStep.startsWith("Saving"))cancelCopier.publish(favorite,Console.THREEDO,null)
      else cancelCopier.export(favorite,com.infinifolder.audio.encode.CdAudioEncoder.Format.FLAC,unavailable={fallback=true}).use {error("Cancellation failed")}
     }
    }}.exceptionOrNull()}finally {if(copyingArchive)context.allowArchiveCopy=false}
    check(failure is java.io.InterruptedIOException) {"Cancellation did not propagate at $cancelStep: $failure"}
    check(!fallback) {"Cancellation started an original-media fallback"}
    check(!Thread.currentThread().isInterrupted) {"Cancellation leaked into the next worker job"}
    check(before==destination.listFiles().orEmpty().map {it.name}.toSet()) {"Canceled publication left session files"}
    check(scratchBefore==context.cacheDir.listFiles().orEmpty().filter {it.name.startsWith("favorite-")}.map {it.name}.toSet()) {"Canceled conversion left tracks, descriptors or archives"}
    check(mixedBin.readBytes().contentEquals(mixedBytes))
    evidence.appendText("PASS cancel $cancelStep: all session files removed, previous favorites and source media preserved\n")
   }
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
    check(game.source==item(file).authoritativeUri.toString() && game.sourceName==file.name) {"Archive source identity/name replaced by extracted member"}
    val store=PlayStore(context)
    store.addGame(game)
    check(PlayStore(context).games().any {it.id==game.id && it.sourceName==file.name}) {"Source name did not persist"}
    val defaultEngine=store.preferredCore(Console.NES)
    store.itemCore(game.source,Console.NES,"quicknes")
    check(PlayStore(context).itemCore(game.source,Console.NES)=="quicknes")
    store.itemCore(game.source,Console.NES,"fceumm")
    check(PlayStore(context).itemCore(game.source,Console.NES)=="fceumm") {"Per-item engine change did not persist"}
    check(PlayStore(context).preferredCore(Console.NES)==defaultEngine) {"Per-item choice changed the system default"}
    val alias="file:///offline-fixture/${game.id}/${file.name}"
    store.offlineFavorite(game.source,PlayStore.OfflineFavorite(alias,file.name,"application/octet-stream",Console.NES))
    check(PlayStore(context).itemCore(alias,Console.NES)=="fceumm") {"Offline alias lost the selected engine"}
    store.itemCore(alias,Console.NES,"quicknes")
    check(PlayStore(context).itemCore(game.source,Console.NES)=="quicknes") {"Engine change through Favorite did not update original item"}
    store.coreSucceeded(game.source,Console.NES,"fceumm")
    store.coreAttempt(alias,"quicknes")
    check(store.itemCore(alias,Console.NES)=="fceumm") {"Failed attempt replaced last successful core"}
    check(store.successfulSystem(alias)==Console.NES)
    store.itemCore(alias,Console.NES,"quicknes")
    store.coreAttempt(alias,"quicknes")
    store.coreSucceeded(alias,Console.NES,"quicknes")
    check(PlayStore(context).itemCore(game.source,Console.NES)=="quicknes")
    evidence.appendText("PASS last successful core/system survives a failed attempt and shares offline identity\n")
    if(file.name=="stored.zip") {
     val profileRoot=java.io.File(context.cacheDir,"profile-migration")
     val old=io.github.gretchycat.infiniselect.CollectionScope.directory(profileRoot,"com.infiniplay","infiniplay",listOf("recents","threedo"))
     val newer=io.github.gretchycat.infiniselect.CollectionScope.directory(profileRoot,"com.infiniplay","infiniplay",listOf("recents","3DO"))
     old.mkdirs();newer.mkdirs()
     java.io.File(old,"same.iflink").writeText("old");java.io.File(newer,"same.iflink").writeText("new")
     io.github.gretchycat.infiniselect.CollectionScope.migrate(profileRoot,"com.infiniplay","infiniplay",listOf("recents","threedo"),listOf("recents","3DO"))
     check(!old.exists() && newer.listFiles()!!.map {it.readText()}.toSet()==setOf("old","new"))
     val links=java.io.File(profileRoot,"links");links.mkdirs()
     val shortcut=io.github.gretchycat.infiniselect.FileShortcut(game.source,"label",system="NES")
     val linkFile=shortcut.writeTo(links)
     val custom=org.json.JSONObject(linkFile.readText()).put("iconBase64","preserved")
     linkFile.writeText(custom.toString())
     shortcut.copy(system="THREEDO").updateExisting(links)
     check(org.json.JSONObject(linkFile.readText()).getString("iconBase64")=="preserved")
     check(io.github.gretchycat.infiniselect.FileShortcut.decode(linkFile.readText()).system=="THREEDO")
     linkFile.delete();shortcut.updateExisting(links);check(links.listFiles()!!.isEmpty())
     evidence.appendText("PASS 3DO profile migration preserves conflicts; system updates preserve custom artwork and removed favorites\n")

     context.allowRandomEntries=false
     try {check(runCatching {io.github.gretchycat.infiniselect.StorageAccess.openRandomAccess(context,context.selectedMember(file,"a/game.nes"))}.isFailure) {"Pipe was silently staged for random access"}}
     finally {context.allowRandomEntries=true}
     evidence.appendText("PASS random access rejects sequential archive pipes without staging\n")
    }
    context.allowArchiveCopy=true
    try {FavoriteMedia(context) {_,_,_->}.prepare(gatewayItem(file),Console.NES).use {favorite ->
      check(favorite.files.isEmpty() && favorite.entry==file.name)
      check(!File(favorite.root,favorite.entry).exists()) {"Archive copied before format choice"}
      if(file.name=="stored.zip") {
       val target=FavoriteMedia(context) {_,_,_->}.publish(favorite,Console.NES,null)
       val saved=io.github.gretchycat.infiniselect.InfiniSelect.requireSource(context,target.targetUri)
       check(io.github.gretchycat.infiniselect.StorageAccess.openRead(context,saved.contentUri).use {it.readBytes()}.contentEquals(file.readBytes()))
       check(target.displayName==file.name)
      }
    }}finally {context.allowArchiveCopy=false}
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
   check(RemoteMedia.reference(File(context.filesDir,"games/${nrgGame.id}/${nrg.name}"))!=null) {"Seekable NRG lost its source reference"}
   check(android.system.Os.stat(File(context.filesDir,"games/${nrgGame.id}/${nrg.name}").absolutePath).st_blocks*512<nrg.length()) {"NRG payload was staged"}
   check(original.contentEquals(nrg.readBytes()))
   evidence.appendText("PASS direct positional NRG; source preserved and complete NRG staging avoided\n")
   val numberedArchive=File(work,"numbered.zip")
   check(runCatching {importer.game(item(numberedArchive),Console.SEGACD)}.exceptionOrNull() is MediaSources.EstimatedDisc)
   val numberedGame=importer.game(item(numberedArchive),Console.SEGACD,true)
   val numberedEntry=File(context.filesDir,"games/${numberedGame.file}")
   check(numberedEntry.readText().contains("TRACK 03 AUDIO") && numberedEntry.readText().contains("PREGAP 00:02:00"))
   check(CdLoading.load(context,numberedEntry)==null) {"New media created a whole-file background download plan"}
   val numberedRoot=File(context.filesDir,"games/${numberedGame.id}")
   for(name in listOf("Track 01.iso","Track 02.mp3","Track 03.mp3")) {
    val file=File(numberedRoot,name)
    check(file.isFile && RemoteMedia.reference(file)!=null)
    check(android.system.Os.stat(file.absolutePath).st_blocks*512<65536)
   }
   CdAudioSession.prepare(context,numberedEntry,allowVorbis=true,rawPcm=false).use {session ->
    check(session.entry.readText().contains("TRACK 03 AUDIO"))
   }
   evidence.appendText("PASS numbered ISO/MP3: explicit consent, estimated CUE, metadata-only import, direct source ranges and on-demand audio\n")
   val cloneArchive=File(work,"clonecd.7z")
   val cloneGame=importer.game(item(cloneArchive),Console.SEGACD)
   val cloneEntry=File(context.filesDir,"games/"+cloneGame.file)
   check(cloneEntry.extension=="cue" && cloneEntry.readText().contains("TRACK 02 AUDIO"))
   check(cloneEntry.readText().contains("INDEX 00 00:04:00"))
   val region=com.infiniplay.core.MediaRegion.inspect(Console.SEGACD,File(context.filesDir,"games/${cloneGame.id}"),cloneEntry) {file,offset,bytes -> RemoteMedia.readFully(context,file,offset,bytes)}
   check(region.region()==com.infiniplay.core.MediaRegion.Region.EUROPE)
   check(com.infiniplay.core.MediaRegion.core("segacd_us",region.region())=="segacd_eu")
   val regionalStore=PlayStore(context)
   regionalStore.mediaRegion(cloneGame.id,region.region()!!)
   check(PlayStore(context).mediaRegion(cloneGame.id)==region.region())
   regionalStore.regionOverride(cloneGame.id,com.infiniplay.core.MediaRegion.Region.JAPAN)
   check(PlayStore(context).regionOverride(cloneGame.id)==com.infiniplay.core.MediaRegion.Region.JAPAN)
   check(PlayStore(context).mediaRegion(cloneGame.id)==region.region())
   regionalStore.regionOverride(cloneGame.id,null)
   check(PlayStore(context).regionOverride(cloneGame.id)==null && PlayStore(context).mediaRegion(cloneGame.id)==null)
   evidence.appendText("PASS imported media region: European security header, CD Europe profile and per-game choices and explicit-override/Auto persistence\n")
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
   File(legacyRoot,CdLoading.NAME).delete()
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
    File(root,CdLoading.NAME).delete()
    val entry=File(context.filesDir,"games/${nativeGame.file}")
    CdAudioSession.prepare(context,entry,allowVorbis=true).use {session ->
     session.registerNativeFiles()
     val ref=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText()).single()
     val original=com.infiniplay.core.MediaManifest.references(entry.name,entry.readText()).single()
     val expected=ByteArray(32);RemoteMedia.readFully(context,File(entry.parentFile,original),0,expected)
     check(probeData(File(session.entry.parentFile,ref).absolutePath)!!.contentEquals(expected))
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
