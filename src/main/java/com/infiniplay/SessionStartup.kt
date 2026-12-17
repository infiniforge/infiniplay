package com.infiniplay

import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** An attachment acknowledgement separates Android process-start failures from core crashes. */
internal object SessionStartup {
 data class Request(val game:String,val core:String,val region:String?,val token:String,val elapsed:Long,val wall:Long,val trace:PlayDiagnostics.LaunchTrace?)
 private fun root(context:Context)=File(context.filesDir,"diagnostics/session-start").apply {mkdirs()}
 private fun marker(context:Context,token:String,suffix:String):File {
  require(token.matches(Regex("[a-f0-9-]{36}")))
  return File(root(context),"$token.$suffix")
 }
 fun request(context:Context,game:String,core:String,region:String?,trace:PlayDiagnostics.LaunchTrace?=null):Request {
  val request=Request(game,core,region,UUID.randomUUID().toString(),android.os.SystemClock.elapsedRealtime(),System.currentTimeMillis(),trace)
  val directory=root(context)
  directory.listFiles().orEmpty().filter {it.name!="pending.json"}.sortedByDescending {it.lastModified()}.drop(32).forEach {it.delete()}
  val pending=File(directory,"pending.next");pending.writeText(JSONObject().put("token",request.token).toString())
  java.nio.file.Files.move(pending.toPath(),File(directory,"pending.json").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
  return request
 }
 fun processAttached(context:Context) {
  runCatching {
   val token=JSONObject(File(root(context),"pending.json").readText()).getString("token")
   marker(context,token,"entered").writeText("process attached")
  }.onFailure {PlayDiagnostics.failure("launch.ack.unavailable",it)}
 }
 fun entered(context:Context,intent:Intent) {runCatching {intent.getStringExtra("launchToken")?.let {marker(context,it,"entered").writeText("activity entered")}}
  .onFailure {PlayDiagnostics.failure("launch.ack.unavailable",it)}}
 fun superseded(context:Context,intent:Intent)=intent.getStringExtra("launchToken")?.let {marker(context,it,"compatibility").exists()} ?: false
 fun shouldFallback(waitedMillis:Long,entered:Boolean,recordedCrash:Boolean)=waitedMillis>=8000 && !entered && !recordedCrash
 fun canFallback(context:Context,request:Request):Boolean {
  val crash=if(android.os.Build.VERSION.SDK_INT>=30)runCatching {
   context.getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName,0,16).any {
    it.processName.endsWith(":play_session") && it.timestamp>=request.wall && it.reason in setOf(
     android.app.ApplicationExitInfo.REASON_CRASH,android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,android.app.ApplicationExitInfo.REASON_ANR)
   }
  }.getOrDefault(true) else false
  return shouldFallback(android.os.SystemClock.elapsedRealtime()-request.elapsed,marker(context,request.token,"entered").exists(),crash)
 }
 private const val BOOT_UNAVAILABLE = -1
 @Volatile private var establishedCompatibility = false
 private fun bootCount(context: Context) = runCatching {
  android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, BOOT_UNAVAILABLE)
 }.getOrDefault(BOOT_UNAVAILABLE)

 fun preferCompatibility(context: Context): Boolean {
  if (establishedCompatibility) return true
  val boot = bootCount(context)
  return boot != BOOT_UNAVAILABLE && context.getSharedPreferences("session-startup", Context.MODE_PRIVATE)
      .getInt("compatibility-boot", BOOT_UNAVAILABLE) == boot
 }

 fun rememberCompatibility(context: Context) {
  establishedCompatibility = true
  val boot = bootCount(context)
  if (boot != BOOT_UNAVAILABLE) context.getSharedPreferences("session-startup", Context.MODE_PRIVATE)
      .edit().putInt("compatibility-boot", boot).apply()
 }

 fun intent(context:Context,request:Request,compatibility:Boolean=false):Intent {
  if(compatibility)marker(context,request.token,"compatibility").writeText("fallback claimed")
  request.trace?.event("debug.launch.dispatch",
   "game=${request.game} core=${request.core} mode=${if (compatibility) "compatibility" else "isolated"}")
  return Intent(context,if(compatibility)CompatibilitySessionActivity::class.java else SessionActivity::class.java)
   .putExtra("game",request.game).putExtra("core",request.core).putExtra("region",request.region).putExtra("launchToken",request.token)
   .apply { request.trace?.let { putExtras(android.os.Bundle().also(it::write)) } }
 }
}

/** Used only when Android cancels isolated process startup before attachment. */
class CompatibilitySessionActivity:SessionActivity()
