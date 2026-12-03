package com.infiniplay

import android.content.Context
import com.infiniplay.core.CdBootMedia
import com.infiniplay.core.MediaManifest
import java.io.File
import java.nio.file.*
import java.util.UUID

internal object CdRelocationSmoke {
 fun verify(context:Context,evidence:File) {
  val games=File(context.filesDir,"games").apply {mkdirs()}
  val stage=File(games,UUID.randomUUID().toString()).apply {mkdirs()}
  val cue=File(stage,"original.cue").apply {writeText("FILE track.bin BINARY\n TRACK 01 MODE1/2048\n INDEX 01 00:00:00\n")}
  val payload=File(stage,"track.bin").apply {writeBytes(ByteArray(2048))}
  val prepared=CdBootMedia.prepare(stage,cue.name,0)
  val oldCue=File(stage,prepared.entry())
  val ref=MediaManifest.references(oldCue.name,oldCue.readText()).single()
  // Reproduce the exact 0.5.4 cache relocation: a generated absolute alias survives the directory move.
  val alias=File(oldCue.parentFile,ref)
  Files.delete(alias.toPath());Files.createSymbolicLink(alias.toPath(),payload.canonicalFile.toPath())
  val existing=File(games,UUID.randomUUID().toString()).apply {mkdirs()}
  val sourceIdentity="sftp://unavailable.example/disc.cue"
  val store=PlayStore(context)
  val moved=File(existing,"media-import-${stage.name}")
  Files.move(stage.toPath(),moved.toPath())
  val entry=File(moved,prepared.entry())
  val game=PlayStore.Game(existing.name,"Cache fixture",com.infiniplay.core.Console.SEGACD,
   "${existing.name}/${moved.name}/${prepared.entry()}",sourceIdentity)
  store.addGame(game)
  val save=File(context.filesDir,"saves/${game.id}/segacd_us/save.srm").apply {parentFile!!.mkdirs();writeText("preserve")}
  check(!File(entry.parentFile,ref).exists())
  CdAudioSession.prepare(context,entry,cdSystem=true).use {session ->
   check(session.entry.readText().contains("MODE1/2048"))
   check(File(entry.parentFile,ref).readBytes().contentEquals(payload.let {File(moved,it.name)}.readBytes()))
   check(!Files.readSymbolicLink(File(entry.parentFile,ref).toPath()).isAbsolute)
  }
  check(store.games().single {it.id==game.id}==game && save.readText()=="preserve")
  check(!stage.exists() && CdBootMedia.repairRelocatedLinks(existing)==0)
  evidence.appendText("PASS relocated cached aliases repair automatically without a source read; game identity and saves preserved\n")
 }
}
