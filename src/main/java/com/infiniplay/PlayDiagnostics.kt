package com.infiniplay

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.*
import android.os.*
import android.os.Process
import org.infiniforge.bug.InfiniBug
import com.infiniplay.core.*
import org.json.JSONObject
import java.io.*
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Bounded app-owned diagnostics, shared across the library and isolated emulator processes. */
internal object PlayDiagnostics {
    private var app: Context?=null
    private var process="app"
    private val lock=Any()
    private val executor=Executors.newSingleThreadExecutor()
    private val memoryPending=AtomicBoolean()
    private const val LOG_LIMIT=256*1024L
    private val directory:File get()=File(app!!.filesDir,"diagnostics").apply {mkdirs()}

    fun initialize(context:Context) {
        synchronized(lock) {
            if(app!=null)return
            app=context.applicationContext ?: context
            InfiniBug.register("InfiniPlay media and core state") { ctx -> createReport(ctx).readText() }
            val name=if(Build.VERSION.SDK_INT>=28)Application.getProcessName().orEmpty() else runCatching {
                File("/proc/self/cmdline").readText().substringBefore('\u0000')
            }.getOrDefault("")
            process=if(name.startsWith(context.packageName+":"))"emulator" else "app"
            event("process.start","pid=${Process.myPid()} process=$name")
            val previous=Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler {thread,error ->
                try {failure("uncaught thread=${thread.name}",error)} finally {
                    previous?.uncaughtException(thread,error) ?: error.printStackTrace()
                }
            }
        }
    }
    fun event(name:String,details:String="") {
        synchronized(lock) {
            if(app==null)return
            runCatching {
                val file=File(directory,"$process.log")
                if(file.length()>LOG_LIMIT) Files.move(file.toPath(),File(directory,"$process.previous.log").toPath(),StandardCopyOption.REPLACE_EXISTING)
                val line=JSONObject().put("utc",java.time.Instant.now().toString()).put("elapsed_ms",SystemClock.elapsedRealtime())
                    .put("pid",Process.myPid()).put("event",name).put("details",DiagnosticText.clean(details,6000)).toString()
                file.appendText(line+"\n")
            }.onFailure {android.util.Log.w("InfiniPlay","Diagnostic write failed",it)}
        }
    }
    fun failure(where:String,error:Throwable) = event(where,android.util.Log.getStackTraceString(error))
    fun snapshot(name:String,values:Map<String,Any?>) {
        synchronized(lock) {
            if(app==null)return
            runCatching {
                val text=JSONObject().apply {values.forEach {(key,value)->put(key,value?:JSONObject.NULL)}
                    put("utc",java.time.Instant.now().toString());put("pid",Process.myPid())}.toString(2)
                val target=File(directory,"$name.json");val temp=File(directory,"$name-${java.util.UUID.randomUUID()}.tmp")
                try {
                    temp.writeText(DiagnosticText.clean(text,60000))
                    Files.move(temp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
                } finally {temp.delete()}
            }.onFailure {android.util.Log.w("InfiniPlay","Diagnostic snapshot failed",it)}
        }
    }
    fun sampleMemory(stage:String) {
        if(!memoryPending.compareAndSet(false,true))return
        executor.execute {
            try {
                val runtime=Runtime.getRuntime()
                event("memory.$stage","java_used=${runtime.totalMemory()-runtime.freeMemory()} java_max=${runtime.maxMemory()} native_allocated=${Debug.getNativeHeapAllocatedSize()} pss_kib=${Debug.getPss()} free_disk=${app?.filesDir?.usableSpace}")
            } finally {memoryPending.set(false)}
        }
    }
    fun source(uri:android.net.Uri):String=DiagnosticText.clean(uri.toString(),2000)
    /** Correlates a single user selection across loading, emulator startup and any fallback. */
    data class LaunchTrace(val id: String, val route: String, val started: Long) {
        fun event(stage: String, details: String = "") {
            PlayDiagnostics.event(stage,
                "launch=$id route=$route since_open_ms=${(SystemClock.elapsedRealtime() - started).coerceAtLeast(0)} $details")
        }

        fun write(bundle: android.os.Bundle) {
            bundle.putString("debugLaunchId", id)
            bundle.putString("debugLaunchRoute", route)
            bundle.putLong("debugLaunchStarted", started)
        }

        companion object {
            fun start(context: Context, route: String): LaunchTrace? {
                if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return null
                return LaunchTrace(java.util.UUID.randomUUID().toString(), route, SystemClock.elapsedRealtime()).apply {
                    event("debug.launch.selected")
                }
            }

            fun read(bundle: android.os.Bundle?): LaunchTrace? {
                val id = bundle?.getString("debugLaunchId") ?: return null
                val route = bundle.getString("debugLaunchRoute") ?: return null
                val started = bundle.getLong("debugLaunchStarted", -1)
                return if (started >= 0) LaunchTrace(id, route, started) else null
            }
        }
    }

    fun sourceFingerprint(authoritativeUri: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(authoritativeUri.toByteArray(Charsets.UTF_8))
            .take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun nativeCapture(context:Context) {
        initialize(context)
        runCatching {
            System.loadLibrary("libretrodroid")
            NativeScreens.debugLog(File(directory,"core.log").absolutePath)
        }.onFailure {failure("native.capture.unavailable",it)}
    }
    fun keepShareButton(dialog:android.app.AlertDialog,activity:Activity) {
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.apply {
            visibility=if(InfiniBug.enabled(activity))android.view.View.VISIBLE else android.view.View.GONE
            setOnClickListener {share(activity,dialog.window ?: activity.window)}
        }
    }
    /** Independent of the import worker and GL thread, including while either is blocked. */
    fun share(activity:Activity, window:android.view.Window=activity.window) {
        initialize(activity)
        InfiniBug.report(activity,window)
    }
    private fun tail(file:File,limit:Int):String {
        if(!file.isFile)return "[not available]\n"
        return runCatching {
            RandomAccessFile(file,"r").use {input ->
                val n=minOf(input.length(),limit.toLong()).toInt();input.seek(input.length()-n)
                val bytes=ByteArray(n);input.readFully(bytes)
                DiagnosticText.clean(String(bytes,StandardCharsets.UTF_8),limit)
            }
        }.getOrElse {"[unavailable: ${it.message}]\n"}
    }
    private fun hash(file:File,algorithm:String):String {
        val digest=MessageDigest.getInstance(algorithm)
        file.inputStream().use {input ->val buffer=ByteArray(65536);while(true) {val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)}}
        return digest.digest().joinToString("") {"%02x".format(it.toInt() and 255)}
    }
    private fun crc32(file:File):String {
        val crc=java.util.zip.CRC32()
        file.inputStream().use { input -> val buffer=ByteArray(65536)
            while(true) { val n=input.read(buffer);if(n<0)break;crc.update(buffer,0,n) }
        }
        return "%08x".format(crc.value)
    }
    internal fun createReport(context:Context):File {
        initialize(context)
        val text=StringBuilder("InfiniPlay debug report\n")
        fun line(value:String="") {if(text.length<1500000)text.append(DiagnosticText.clean(value,128*1024)).append('\n')}
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        line("Version=${info.versionName} code=${if(Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()}")
        line("UTC=${java.time.Instant.now()} Android=${Build.VERSION.RELEASE} SDK=${Build.VERSION.SDK_INT} device=${Build.MANUFACTURER} ${Build.MODEL} ABIs=${Build.SUPPORTED_ABIS.joinToString()}")
        line("PID=${Process.myPid()} UID=${Process.myUid()} disk free=${context.filesDir.usableSpace} total=${context.filesDir.totalSpace}")
        val runtime=Runtime.getRuntime()
        line("Java heap used=${runtime.totalMemory()-runtime.freeMemory()} max=${runtime.maxMemory()} native allocated=${Debug.getNativeHeapAllocatedSize()} pss_kib=${Debug.getPss()}")
        runCatching {
            val manager=context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memory=ActivityManager.MemoryInfo();manager.getMemoryInfo(memory)
            line("RAM available=${memory.availMem} total=${memory.totalMem} low=${memory.lowMemory} threshold=${memory.threshold}")
            for(p in manager.runningAppProcesses.orEmpty().filter {it.uid==Process.myUid()}) {
                val stats=manager.getProcessMemoryInfo(intArrayOf(p.pid)).firstOrNull()
                line("Process ${p.processName} pid=${p.pid} pss_kib=${stats?.totalPss}")
            }
        }.onFailure {line("Memory details unavailable: ${it.message}")}
        line("\n=== Current process threads ===")
        Thread.getAllStackTraces().entries.sortedWith(compareBy({it.key.name!="main"},{!(it.key.name.startsWith("Play") || it.key.name.startsWith("GLThread") || it.key.name.startsWith("InfiniSelect"))},{it.key.name})).take(32).forEach {(thread,stack) ->
            line("Thread ${thread.name} state=${thread.state}")
            stack.take(24).forEach {line("  at $it")}
        }
        line("Report contains metadata, filenames, firmware hashes and bounded logs. No game data or BIOS files are attached.")
        for(name in listOf("app.previous.log","app.log","emulator.previous.log","emulator.log","core.log.previous","core.log")) {
            line("\n=== $name ===");line(tail(File(directory,name),128*1024))
        }
        val snapshots=directory.listFiles().orEmpty().filter {it.extension=="json"}.sortedByDescending {it.lastModified()}
        val roots=linkedSetOf<String>();val coreIds=linkedSetOf<String>();val regions=mutableMapOf<String,MediaRegion.Region>()
        for(file in snapshots) {
            val body=tail(file,65536);line("\n=== ${file.name} ===");line(body)
            runCatching {val value=JSONObject(body);value.optString("directory").takeIf {it.isNotEmpty()}?.let {roots.add(it)}
                value.optString("core").takeIf {it.isNotEmpty()}?.let {id ->
                    coreIds.add(id)
                    runCatching {MediaRegion.Region.valueOf(value.optString("region"))}.getOrNull()?.let {regions.putIfAbsent(id,it)}
                }}
        }
        for(relative in roots.take(3))runCatching {
            val base=File(context.filesDir,"games").canonicalFile
            val root=File(base,MediaManifest.path(relative)).canonicalFile
            require(root.toPath().startsWith(base.toPath()))
            line("\n=== Working media: $relative ===")
            var files=0;var layouts=0
            if(!root.isDirectory)line("Working directory not present (it may have moved, been canceled, or been cleaned up)")
            root.walkTopDown().onEnter {it.toPath().startsWith(root.toPath())}.forEach {file ->
                if(file.isFile && files++<1024) {
                    line("${file.relativeTo(root)} bytes=${file.length()} readable=${file.canRead()}")
                    if(file.extension.lowercase() in setOf("cue","m3u","iso","chd") && layouts++<24)
                        runCatching {line(DiscDiagnostics.describe(file))}.onFailure {line("Disc inspection failed: ${it.message}")}
                }
            }
            if(files>1024)line("[file inventory truncated]")
        }.onFailure {line("Media inspection failed: ${it.message}")}
        for(coreId in coreIds.take(3))runCatching {
            val core=CoreCatalog.get(coreId);line("\n=== Firmware ${core.id()} ===")
            val root=File(context.filesDir,"firmware/$coreId")
            val requiredFiles=Firmware.available(coreId).associateBy {it.name()}.toMutableMap()
            Firmware.requirements(coreId,regions[coreId]).forEach {requiredFiles[it.name()]=it}
            for(required in requiredFiles.values) {
                val file=File(root,required.name())
                line("${required.name()} present=${file.isFile} bytes=${file.length()} expected=${required.sizes()}")
                runCatching {Firmware.validateFile(required,file);line("Validation=pass (size/archive layout; BIOS identity and region-free capability unverified)")}.onFailure {line("Validation=${it.message}")}
                if(file.isFile && file.length() in 1..32L*1024*1024)
                    line("MD5=${hash(file,"MD5")} SHA1=${hash(file,"SHA-1")} SHA256=${hash(file,"SHA-256")} CRC32=${crc32(file)}")
            }
        }.onFailure {line("Firmware inspection failed: ${it.message}")}
        line("\n=== Recent Android messages (own UID only) ===")
        runCatching {
            val output=File.createTempFile("logcat-",".tmp",directory)
            try {
                val child=ProcessBuilder("logcat","-d","-v","threadtime","-t","1200","--uid=${Process.myUid()}")
                    .redirectErrorStream(true).redirectOutput(output).start()
                if(!child.waitFor(3,TimeUnit.SECONDS)) {child.destroyForcibly();line("[logcat timed out]")}
                line(tail(output,128*1024))
            } finally {output.delete()}
        }.onFailure {line("Android messages unavailable: ${it.message}")}
        val output=File(context.cacheDir,"debug-reports").apply {mkdirs()}
        output.listFiles().orEmpty().sortedByDescending {it.lastModified()}.drop(4).forEach {it.delete()}
        val bytes=text.toString().toByteArray(StandardCharsets.UTF_8)
        val limit=2*1024*1024
        return File(output,"InfiniPlay-debug-${System.currentTimeMillis()}.txt").apply {
            outputStream().use {stream ->
                if(bytes.size<=limit)stream.write(bytes) else {
                    var n=limit-64
                    while(n>0 && (bytes[n].toInt() and 0xc0)==0x80)n--
                    stream.write(bytes,0,n);stream.write("\n[report truncated]\n".toByteArray())
                }
            }
        }
    }
}
