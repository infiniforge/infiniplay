package com.infiniplay

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.SelectionItem
import java.io.File

/** Debug-only, generated-media probe run with ART; no UI, commercial media or installed app required. */
object MediaImportSmoke {
 @JvmStatic external fun probeRange(path:String,offset:Long,length:Int):ByteArray?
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
    override fun getApplicationInfo()=android.content.pm.ApplicationInfo(super.getApplicationInfo()).apply {
     nativeLibraryDir=File(args[2]).parentFile!!.absolutePath
    }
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
   val tail=ByteArray(32)
   RemoteMedia.readFully(context, largePrivate, largeData.length()-32, tail)
   check(tail.contentEquals(ByteArray(32){(it*13).toByte()}))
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
    val shortcutFile = File(work, "offline-disc.iflink").apply { writeText(link.encode()) }
    val fromLink = io.github.gretchycat.infiniselect.FileShortcut.read(context, context.selectedContent(shortcutFile))
    check(fromLink.targetUri == link.targetUri)
    val store = PlayStore(context)
    val original = importer.game(gatewayItem(cue), Console.THREEDO).also(store::addGame)
    store.offlineFavorite(original.source, PlayStore.OfflineFavorite(link.targetUri, link.displayName, link.mimeType, Console.THREEDO))
    context.deniedPrefix=loose
    try {
     val source=io.github.gretchycat.infiniselect.InfiniSelect.requireSource(context,fromLink.targetUri)
     val local=SelectionItem(source.contentUri,source.displayName ?: link.displayName,sourceReference=source.authoritativeUri.toString())
     val reopened = importer.refresh(local, original, store)
     check(reopened.id == original.id && reopened.file != original.file)
     check(File(context.filesDir,"games/${reopened.file}").isFile)
     val opens = context.opens
     val switchedBack = importer.refresh(gatewayItem(cue), reopened, store)
     check(switchedBack.file == original.file)
     check(importer.refresh(local, switchedBack, store).file == reopened.file)
     check(context.opens == opens) { "Switching between already prepared sources read media again" }
    }finally {context.deniedPrefix=null}
   }
   evidence.appendText("PASS positional .iflink read, offline Favorite opens without the original, and switching sources reuses both plans and the game ID\n")
   FavoriteMedia(context) {_,_,_->}.prepare(gatewayItem(toc),Console.THREEDO).use {favorite ->
    check(favorite.files.toSet()==setOf(toc.name,track.name))
   }
   evidence.appendText("PASS offline favorite stages every CUE/TOC requisite through InfiniSelect\n")
   context.deniedName=track.name
   check(runCatching {importer.game(gatewayItem(cue),Console.THREEDO)}.isFailure) {"Companion gateway failure bypassed with direct filesystem read"}
   context.deniedName=null
   check(looseOriginals.all {(file,bytes) -> file.readBytes().contentEquals(bytes)}) {"External disc source was modified"}
   evidence.appendText("PASS loose CUE/TOC and literal companion filenames through InfiniSelect; denied companion fails visibly\n")
   val degraded=File(work,"degraded.zip").apply {
    java.util.zip.ZipOutputStream(outputStream()).use {zip ->
     val descriptor="FILE \"game.bin\" BINARY\n TRACK 01 MODE1/2352\n INDEX 01 00:00:00\n"+
         "FILE \"missing.mp3\" MP3\n TRACK 02 AUDIO\n INDEX 01 00:01:00\n"+
         "FILE \"corrupt.wav\" WAVE\n TRACK 03 AUDIO\n INDEX 01 00:00:00\n"
     val data=ByteArray(2352*32) { it.toByte() }
     for((name,bytes) in listOf("game.cue" to descriptor.toByteArray(),"game.bin" to data,"corrupt.wav" to ByteArray(128){42})) {
      zip.putNextEntry(java.util.zip.ZipEntry(name));zip.write(bytes);zip.closeEntry()
     }
    }
   }
   val degradedGame=importer.game(item(degraded),Console.SEGACD)
   CdAudioSession.prepare(context,File(context.filesDir,"games/"+degradedGame.file),rawPcm=true).use {session ->
    session.registerNativeFiles()
    val refs=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText())
    check(refs.size==3 && session.entry.readText().contains("INDEX 01 00:01:00"))
    val files=refs.map {File(session.entry.parentFile,it)}
    check(probeData(files[0].absolutePath)!!.contentEquals(ByteArray(32){it.toByte()}))
    check(files[1].length()==76L*2352)
    check(files.drop(1).all {probeData(it.absolutePath)!!.all {byte->byte==0.toByte()}})
   }
   evidence.appendText("PASS missing and corrupt archived audio become silent sectors; data and CUE indices remain readable\n")
   val silentToc=File(loose,"missing-audio.toc").apply {
    writeText("CD_ROM\nTRACK MODE1_RAW\nDATAFILE \""+track.name+"\"\nTRACK AUDIO\nFILE \"missing.raw\" 0 00:01:00\n")
   }
   val tocGame=importer.game(gatewayItem(silentToc),Console.THREEDO)
   CdAudioSession.prepare(context,File(context.filesDir,"games/"+tocGame.file),rawPcm=true).use {session ->
    session.registerNativeFiles()
    val refs=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText())
    check(refs.size==2)
    check(probeData(File(session.entry.parentFile,refs.last()).absolutePath)!!.all {it==0.toByte()})
   }
   evidence.appendText("PASS TOC audio keeps its declared window when the source is missing\n")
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
    File(favorite.root,favorite.entry).appendText("UNSUPPORTED\n")
    favorite.optimizationEntry=null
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
       check(File(liveRoot,"track01.bin").isFile && !File(liveRoot,audio.single().path()).exists())
       CdLoading.saveExternal(liveRoot,audio.map {CdLoading.Track(it.path(),it.number(),1,it.frames(),false,false)})
       val session=CdAudioSession.prepare(context,cue,rawPcm=true,cdSystem=true);playing=session;session.registerNativeFiles()
       val refs=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText())
       audioPath=File(session.entry.parentFile,refs.single {it.startsWith("audio")}).absolutePath
       val before=android.os.SystemClock.elapsedRealtime()
       check(probeData(audioPath)!!.all {it==0.toByte()}) {"Missing audio did not produce silence"}
       check(android.os.SystemClock.elapsedRealtime()-before<500) {"Pending audio blocked gameplay"}
      }).use {export ->
       check(export.mime=="application/zip")
       java.util.zip.ZipFile(export.files.single().second).use { zip ->
        for(entry in zip.entries())check(entry.method==java.util.zip.ZipEntry.STORED)
        check(zip.getInputStream(zip.getEntry("track01.bin")).use { it.readBytes() }
         .contentEquals(mixedBytes.copyOfRange(0,32*2352)))
       }
       val imported=importer.game(item(export.files.single().second),Console.THREEDO)
       val convertedEntry=File(context.filesDir,"games/${imported.file}")
       check(convertedEntry.isFile)
       CdAudioSession.prepare(context,convertedEntry,rawPcm=true,cdSystem=true).use { converted ->
        converted.registerNativeFiles()
        val dataPath=File(converted.entry.parentFile,"data1.bin").absolutePath
        check(probeVfs(dataPath,converted.entry.absolutePath,args[2],true)==null) {
         "Converted raw data failed native Sega CD/PCE CD/Saturn VFS checks"
        }
        val expected=mixedBytes.copyOfRange(2352*17,2352*17+32)
        val sector=ByteArray(32)
        check(converted.readPrivate(dataPath,2352L*17,sector,sector.size)==sector.size)
        check(sector.contentEquals(expected))
       }
       playing!!.registerNativeFiles()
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
    evidence.appendText("PASS $extension raw-sector/audio/CUE STORE ZIP export, early silent VFS playback, ready audio activation and source preservation\n")
   }
   val duplicateA=File(File(work,"duplicate-sources").apply {mkdirs()},"duplicate-a.nes").apply {writeBytes(File(work,"fixture.nes").readBytes())}
   val duplicateB=File(work,"duplicate-sources/duplicate-b.nes").apply {writeBytes(duplicateA.readBytes())}
   val offlineStore=PlayStore(context)
   var shared:PlayStore.OfflineFavorite?=null
   val beforeDuplicate=context.publications
   for ((index,source) in listOf(duplicateA,duplicateB).withIndex()) {
    val copier=FavoriteMedia(context) {_,_,_->}
    copier.prepare(gatewayItem(source),Console.NES).use { prepared ->
     val target=copier.publish(prepared,Console.NES,null)
     val record=checkNotNull(copier.published)
     offlineStore.offlineFavorite(prepared.source,record)
     if(index==0)shared=record else check(record.source==shared!!.source)
     check(target.targetUri==record.source)
    }
   }
   check(context.publications==beforeDuplicate+1) { "Identical ROMs published duplicate local copies" }
   check(offlineStore.matchingOfflineFavorite(checkNotNull(shared).contentHash)!=null)
   context.deniedPrefix=duplicateA.parentFile
   try {
    val local=io.github.gretchycat.infiniselect.InfiniSelect.requireSource(context,checkNotNull(shared).source)
    check(io.github.gretchycat.infiniselect.StorageAccess.openRead(context,local.contentUri).use {it.readBytes()}
      .contentEquals(duplicateA.readBytes()))
   } finally {context.deniedPrefix=null}
   // A second system's favorite keeps the shared persistent payload alive.
   val third=File(work,"duplicate-sources/duplicate-c.sms").apply {writeBytes(duplicateA.readBytes())}
   offlineStore.offlineFavorite(Uri.fromFile(third).toString(),checkNotNull(shared).copy(system=Console.MASTERSYSTEM))
   check(offlineStore.removeOfflineFavorite(Uri.fromFile(duplicateA).toString(),Console.NES)==null)
   val released=checkNotNull(offlineStore.removeOfflineFavorite(Uri.fromFile(third).toString(),Console.MASTERSYSTEM))
   favoriteCopier.removePersistent(released)
   check(!offlineStore.favoriteReferenced(released.source))
   evidence.appendText("PASS identical ROMs share one persistent copy; offline reads succeed and last-reference removal releases payload\n")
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
   val cachedItem = item(File(archives, "stored.zip"))
   val listingCache = io.github.gretchycat.infiniselect.FolderStorage.ListingCache(context)
   listingCache.use { cache ->
    context.nextListingLoading = true
    check(cache.list(cachedItem.authoritativeUri).loading)
    val afterIncomplete = context.listings
    val scoped = MediaImport(context, cache)
    check(scoped.identify(cachedItem) == Console.NES)
    val afterProbe = context.listings
    check(afterProbe > afterIncomplete) { "The incomplete listing was reused" }
    val game = scoped.game(cachedItem, Console.NES)
    check(context.listings == afterProbe) { "Import requested archive listings already read during identification" }
    check(File(context.filesDir, "games/" + game.file).readBytes().contentEquals(rom))
   }
   check(runCatching { listingCache.list(cachedItem.authoritativeUri) }.isFailure)
   val beforeNewLoad = context.listings
   io.github.gretchycat.infiniselect.FolderStorage.ListingCache(context).use {
    check(!it.list(cachedItem.authoritativeUri).loading && context.listings > beforeNewLoad)
   }
   evidence.appendText("PASS InfiniSelect per-item listings: partial response retries, identification and import share listings, new load fetches fresh data\n")
   val nrg=File(work,"original.nrg")
   val original=nrg.readBytes()
   val nrgGame=importer.game(item(nrg),Console.THREEDO)
   check(nrgGame.file.endsWith(".cue") && nrgGame.file.contains("/.play-cd-"))
   check(RemoteMedia.reference(File(context.filesDir,"games/${nrgGame.id}/${nrg.name}"))!=null) {"Seekable NRG lost its source reference"}
   check(android.system.Os.stat(File(context.filesDir,"games/${nrgGame.id}/${nrg.name}").absolutePath).st_blocks*512<nrg.length()) {"NRG payload was staged"}
   check(original.contentEquals(nrg.readBytes()))
   evidence.appendText("PASS direct positional NRG; source preserved and complete NRG staging avoided\n")
   val numberedArchive=File(work,"numbered.zip")
   val numberedGame = io.github.gretchycat.infiniselect.FolderStorage.ListingCache(context).use { cache ->
    val scoped = MediaImport(context, cache)
    check(runCatching {scoped.game(item(numberedArchive),Console.SEGACD)}.exceptionOrNull() is MediaSources.EstimatedDisc)
    val afterProposal = context.listings
    scoped.game(item(numberedArchive), Console.SEGACD, true).also {
     check(context.listings == afterProposal) { "Estimated-layout confirmation re-listed the selected archive" }
    }
   }
   val numberedEntry=File(context.filesDir,"games/${numberedGame.file}")
   check(numberedEntry.readText().contains("TRACK 03 AUDIO") && numberedEntry.readText().contains("PREGAP 00:02:00"))
   check(CdLoading.load(context,numberedEntry)==null) {"New media created a whole-file background download plan"}
   val numberedRoot=File(context.filesDir,"games/${numberedGame.id}")
   for(name in listOf("Track 01.iso","Track 02.mp3","Track 03.mp3")) {
    val file=File(numberedRoot,name)
    check(file.isFile && RemoteMedia.reference(file)!=null)
    check(android.system.Os.stat(file.absolutePath).st_blocks*512<65536)
   }
   CdAudioSession.prepare(context,numberedEntry,rawPcm=false).use {session ->
    check(session.entry.readText().contains("TRACK 03 AUDIO"))
   }
   evidence.appendText("PASS numbered ISO/MP3: explicit consent, estimated CUE, metadata-only import, direct source ranges and on-demand audio\n")
   val cloneArchive=File(work,"clonecd.7z")
   val cloneCopier=FavoriteMedia(context) {_,_,_->}
   cloneCopier.prepare(item(cloneArchive),Console.SEGACD).use { prepared ->
    check(prepared.convertible) { "CloneCD audio optimization was not offered" }
    var fallback=false
    cloneCopier.export(prepared,com.infinifolder.audio.encode.CdAudioEncoder.Format.FLAC,
     unavailable={fallback=true}).use { exported ->
     check(!fallback && exported.mime=="application/zip")
     java.util.zip.ZipFile(exported.files.single().second).use { zip ->
      val cue=zip.getInputStream(zip.getEntry("disc.cue")).bufferedReader().use {it.readText()}
      check(cue.contains("INDEX 00 00:00:00") && cue.contains("INDEX 01 00:02:00"))
      check(zip.getEntry("track01.bin").method==java.util.zip.ZipEntry.STORED)
     }
    }
   }
   evidence.appendText("PASS CloneCD FLAC optimization uses SUB timing and preserves stored pregap in a STORE ZIP\n")
   val extraDescriptor=File(work,"clonecd-extra").listFiles()!!.single {it.extension=="ccd"}
   val extraCopier=FavoriteMedia(context) {_,_,_->}
   extraCopier.prepare(gatewayItem(extraDescriptor),Console.SEGACD).use { prepared ->
    check(prepared.subchannel!=null && prepared.optimizationUnavailable==null)
    var notice=""
    extraCopier.export(prepared,com.infinifolder.audio.encode.CdAudioEncoder.Format.MP3,
     unavailable={notice=it}).use { exported ->
     check(exported.entry.endsWith(".chd") && notice.startsWith("Using lossless CHD"))
     check(exported.files.single().second.length()>124)
     val imported=importer.game(item(exported.files.single().second),Console.SEGACD)
     check(File(context.filesDir,"games/${imported.file}").extension=="chd")
    }
   }
   evidence.appendText("PASS extra CloneCD subchannel data automatically selects verified FLAC CHD after MP3 selection\n")
   val beforeChdCancel=context.cacheDir.listFiles().orEmpty().filter {it.name.startsWith("favorite-")}.map {it.name}.toSet()
   val chdCancelCopier=FavoriteMedia(context) { step,_,_ ->
    if(step.startsWith("chdman"))throw java.io.InterruptedIOException("Cancel native CHD fixture")
   }
   val canceledChd=runCatching {
    chdCancelCopier.prepare(gatewayItem(extraDescriptor),Console.SEGACD).use { prepared ->
     chdCancelCopier.export(prepared,com.infinifolder.audio.encode.CdAudioEncoder.Format.FLAC).use { error("CHD cancellation missed") }
    }
   }.exceptionOrNull()
   check(canceledChd is java.io.InterruptedIOException)
   check(beforeChdCancel==context.cacheDir.listFiles().orEmpty().filter {it.name.startsWith("favorite-")}.map {it.name}.toSet())
   evidence.appendText("PASS native CHD cancellation removes all incomplete scratch and output\n")

   val cloneGame = try {
    context.deniedMemberExtension = ".sub"
    importer.game(item(cloneArchive), Console.SEGACD)
   } finally { context.deniedMemberExtension = null }
   val fullClone = importer.game(item(cloneArchive), Console.THREEDO)
   check(File(context.filesDir, "games/${fullClone.file}").readText().contains("INDEX 00 00:04:00"))
   val cloneEntry=File(context.filesDir,"games/"+cloneGame.file)
   check(cloneEntry.extension=="cue" && cloneEntry.readText().contains("TRACK 02 AUDIO"))
   check(cloneEntry.readText().contains("INDEX 01 00:06:00"))
   check(!cloneEntry.readText().contains("INDEX 00 00:04:00"))
   check(File(context.filesDir, "games/${cloneGame.id}").walkTopDown().none { it.extension.equals("sub", true) })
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
   CdAudioSession.prepare(context,cloneEntry,rawPcm=true).use {session ->
    val ref=com.infiniplay.core.MediaManifest.references(session.entry.name,session.entry.readText()).single()
    val image=File(session.entry.parentFile,ref)
    session.registerNativeFiles()
    val failure=probeVfs(image.absolutePath,session.entry.absolutePath,args[2],true)
    check(failure==null) {"CloneCD through runtime VFS failed: $failure"}
   }
   evidence.appendText("PASS solid CloneCD archive: Sega CD launches from CCD and positional IMG with SUB unavailable; full conversion preserves SUB pregaps\n")
   val blocked = java.util.concurrent.CountDownLatch(1)
   val release = java.util.concurrent.CountDownLatch(1)
   val canceled = java.util.concurrent.atomic.AtomicBoolean()
   val read = Thread {
    try {
     MediaSources.readCloneMetadata("blocked.ccd") {
      blocked.countDown()
      val deadline = android.os.SystemClock.elapsedRealtime() + 5000
      while (release.count > 0 && android.os.SystemClock.elapsedRealtime() < deadline) {
       try { release.await(50, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
      }
     }
    } catch (_: java.io.InterruptedIOException) {
     canceled.set(true)
    }
   }
   read.start()
   try {
    check(blocked.await(2, java.util.concurrent.TimeUnit.SECONDS))
    read.interrupt()
    read.join(1000)
    check(!read.isAlive && canceled.get() && release.count == 1L)
   } finally {
    release.countDown()
    read.join(2000)
   }
   evidence.appendText("PASS CloneCD import cancellation returns while the provider read is still stalled\n")
   for(cue in File(work,"audio").listFiles()!!.filter {it.extension=="cue"}.sortedBy {it.name}) {
    // Archive-contained cues use the same app loading path while keeping relative reads through InfiniSelect.
    val archive=File(work,"audio-archives/${cue.name}.zip")
    val game=importer.game(item(archive),Console.PSX)
    val imported=File(context.filesDir,"games/${game.file}")
    check(!imported.readText().contains(".cdda/track.wav")) {"Import still performs a full PCM conversion"}
    for (raw in listOf(false, true)) {
     val opensBefore = context.opens
     CdAudioSession.prepare(context, imported, rawPcm = raw).use { session ->
     check(context.opens == opensBefore) { "CD startup opened an optional audio source: ${cue.name}" }
     val runtime=session.entry.readText()
     val ref=com.infiniplay.core.MediaManifest.references(session.entry.name,runtime).single()
     val track=File(session.entry.parentFile,ref)
     check(session.entry.parentFile!!.listFiles()!!.none {it.extension=="cache"}) {"Audio decoded before a game read"}
     session.registerNativeFiles()
     if(track.name.startsWith("silent")) {
      check(probeData(track.absolutePath)!!.all {it==0.toByte()})
      check(cue.name.substringBeforeLast('.') !in setOf("wav","native-wav","flac","long-flac","mp3")) {
       "A track with known timing was muted: "+cue.name
      }
     } else {
      check(!track.exists()) {"PCM file was eagerly materialized"}
      if(raw)check(runtime.contains(" BINARY"))
      val failure=probeVfs(track.absolutePath,session.entry.absolutePath,args[2],raw)
      check(failure==null) {"Native VFS probe failed for "+cue.name+", raw="+raw+": "+failure}
     }
     evidence.appendText("PASS CD audio ${cue.name} raw=$raw starts without opening its audio source\n")
     }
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
   ModernDiscSmoke.verify(context,work,evidence)
   MediaHandleSmoke.verify(context,work,evidence)
   CdRelocationSmoke.verify(context,evidence)
   PlayDiagnostics.nativeCapture(context)
   val history=PlayCollections(context)
   val historyLink=history.link("recents",nrgGame)
   val historySource=io.github.gretchycat.infiniselect.InfiniSelect.requireSource(context,historyLink.toString())
   val recent=io.github.gretchycat.infiniselect.FileShortcut.read(context,historySource.contentUri)
   history.removeRecent(recent,nrgGame.system)
   check(nrg.exists() && File(context.filesDir,"games/${nrgGame.file}").exists())
   evidence.appendText("PASS Remove from Recents uses the collection contract and preserves game data\n")
   val trace = PlayDiagnostics.LaunchTrace("debug-probe", "recents", android.os.SystemClock.elapsedRealtime())
   val request = SessionStartup.request(context, nrgGame.id, "segacd_us", null, trace)
   for (compatibility in listOf(false, true)) {
    val intent = SessionStartup.intent(context, request, compatibility)
    check(PlayDiagnostics.LaunchTrace.read(intent.extras) == trace)
   }
   check(PlayDiagnostics.sourceFingerprint(nrgGame.source) != PlayDiagnostics.sourceFingerprint(numberedGame.source))
   evidence.appendText("PASS launch diagnostic route and ID carry across the normal and compatibility session intents\n")
   PlayDiagnostics.snapshot("launch",mapOf("directory" to nrgGame.id,"entry" to nrgGame.file,"core" to "segacd_us","system" to "SEGACD"))
   PlayDiagnostics.event("privacy.probe","sftp://privateuser:VERY_PRIVATE_VALUE@example.com/game?access_token=VERY_PRIVATE_VALUE")
   val report=PlayDiagnostics.createReport(context).readText()
   check(report.contains("InfiniPlay debug report"))
   check(report.contains("Firmware segacd_us"))
   check(report.contains("Native core logging started"))
   check(report.contains("launch=debug-probe route=recents"))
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
