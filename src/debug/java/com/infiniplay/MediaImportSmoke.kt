package com.infiniplay

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.SelectionItem
import java.io.File

/** Debug-only, generated-media probe run with ART; no UI, commercial media or installed app required. */
object MediaImportSmoke {
 @JvmStatic fun main(args:Array<String>) {
  val work=File(args[0])
  val evidence=File(work,"evidence.txt")
  try {
   if(android.os.Looper.myLooper()==null)android.os.Looper.prepareMainLooper()
   val thread=Class.forName("android.app.ActivityThread")
   val system=thread.getDeclaredMethod("systemMain").invoke(null)
   val systemContext=thread.getDeclaredMethod("getSystemContext").invoke(system) as Context
   val context=object:ContextWrapper(systemContext) {
    override fun getApplicationContext():Context=this
    override fun getFilesDir()=File(work,"files").apply {mkdirs()}
    override fun getCacheDir()=File(work,"cache").apply {mkdirs()}
   }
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
   val nrg=File(work,"original.nrg")
   val original=nrg.readBytes()
   val nrgGame=importer.game(item(nrg),Console.THREEDO)
   check(nrgGame.file.endsWith(".tracks/disc.cue"))
   check(!File(context.filesDir,"games/${nrgGame.id}/${nrg.name}").exists()) {"Seekable NRG was unnecessarily staged"}
   check(original.contentEquals(nrg.readBytes()))
   evidence.appendText("PASS direct positional NRG; source preserved and complete NRG staging avoided\n")
   for(cue in File(work,"audio").listFiles()!!.filter {it.extension=="cue"}.sortedBy {it.name}) {
    // Archive-contained cues use the same app conversion path while keeping relative resolution in Vault.
    val archive=File(work,"audio-archives/${cue.name}.zip")
    val game=importer.game(item(archive),Console.PSX)
    val imported=File(context.filesDir,"games/${game.file}")
    check(imported.readText().contains(".cdda/track.wav\" WAVE"))
    val wav=imported.parentFile!!.walkTopDown().first {it.name=="track.wav" && it.parentFile!!.name.endsWith(".cdda")}
    check((wav.length()-44)%2352==0L)
    check(wav.length()>44)
    check(wav.readBytes().drop(44).any {it!=0.toByte()}) {"Decoded tone is silent: ${cue.name}"}
    evidence.appendText("PASS CD audio ${cue.name}\n")
   }
   evidence.appendText("COMPLETE\n")
   kotlin.system.exitProcess(0)
  } catch(error:Throwable) {
   evidence.appendText("FAIL ${android.util.Log.getStackTraceString(error)}\n")
   kotlin.system.exitProcess(1)
  }
 }
}
