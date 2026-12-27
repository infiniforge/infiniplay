package com.infiniplay

import android.content.Context
import android.util.AtomicFile
import com.infiniplay.core.Console
import com.infiniplay.core.VmuMedia
import io.github.gretchycat.infiniselect.ShortcutCollections
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** A distinct checkpoint and standalone copy; manual state slots and Dreamcast cards are untouched. */
internal object VmuHandoff {
 private fun marker(context:Context)=File(context.filesDir,"vmu-handoff.json")
 private fun checkpoint(context:Context,id:String):File {
  require(id.matches(Regex("[a-f0-9-]{36}")))
  return File(context.filesDir,"saves/$id/flycast/vmu-suspend.state")
 }
 private fun record(context:Context)=runCatching {JSONObject(marker(context).readText())}.getOrNull()
 private fun atomic(file:File,data:ByteArray) {
  file.parentFile!!.mkdirs();val target=AtomicFile(file);val out=target.startWrite()
  try {out.write(data);target.finishWrite(out)} catch(error:Throwable){target.failWrite(out);throw error}
 }
 fun prepare(context:Context,parent:PlayStore.Game,state:ByteArray,card:ByteArray):PlayStore.Game {
  require(state.isNotEmpty() && state.size<=128*1024*1024) {"Dreamcast could not create a bounded checkpoint"}
  val program=VmuMedia.program("card.bin",card)
  val digest=MessageDigest.getInstance("SHA-256").digest(program.bytes())
      .joinToString("") {"%02x".format(it)}
  // Keep the same save identity when this mini-game is launched again from
  // Dreamcast. Different payloads or parent games receive independent saves.
  val id=UUID.nameUUIDFromBytes("${parent.id}:$digest".toByteArray()).toString()
  val store=PlayStore(context)
  val existing=store.games().firstOrNull {it.id==id && it.system==Console.VMU}
  val directory=File(context.filesDir,"games/$id")
  val scope=listOf("media","vmu",id)
  val collections=ShortcutCollections(context,"infiniplay")
  var committed:PlayStore.Game?=null
  var createdMedia=false
  try {
   atomic(checkpoint(context,parent.id),state)
   val child=if(existing!=null && File(context.filesDir,"games/${existing.file}").isFile) existing else {
    directory.mkdirs()
    val file=File(directory,"program.vms");file.writeBytes(program.bytes())
    val source=collections.publishMedia(scope,"$id.vms",file)
    PlayStore.Game(id,"${parent.name} · ${program.name()}",Console.VMU,"$id/program.vms",source.toString(),"${parent.name} VMU.vms")
        .also {store.addGame(it);committed=it;createdMedia=true}
   }
   atomic(marker(context),JSONObject().put("dreamcast",parent.id).put("vmu",id).toString().toByteArray())
   PlayDiagnostics.event("vmu.handoff.ready","dreamcast=${parent.id} vmu=$id state_bytes=${state.size}")
   return child
  } catch(error:Throwable){
   committed?.let {runCatching {store.restoreGame(it,null)}}
   if(createdMedia)runCatching {collections.discardMedia(scope)}
   if(createdMedia)directory.deleteRecursively()
   throw error
  }
 }
 fun resumeFor(context:Context,vmu:String?):String? {
  val data=record(context)?:return null
  return data.optString("dreamcast").takeIf {data.optString("vmu")==vmu}
 }
 fun pending(context:Context,parent:String)=record(context)?.optString("dreamcast")==parent
 fun state(context:Context,parent:String):ByteArray {
  require(pending(context,parent)) {"No Dreamcast VMU checkpoint is pending"}
  val file=checkpoint(context,parent)
  require(file.isFile && file.length() in 1..128L*1024*1024) {"Dreamcast VMU checkpoint is missing or incomplete"}
  return file.readBytes()
 }
 fun restored(context:Context,parent:String) {
  if(pending(context,parent))marker(context).delete()
  PlayDiagnostics.event("vmu.dreamcast.restored","game=$parent")
 }
}
