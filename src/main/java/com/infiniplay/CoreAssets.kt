package com.infiniplay

import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONObject

/** Installs shipped core data on the import worker before entering the emulator process. */
internal object CoreAssets {
    fun prepare(context: Context, coreId: String) {
        if(coreId=="xemu") {
            val root=File(context.filesDir,"saves/xemu/system/xemu").apply {mkdirs()}
            for(name in listOf("mcpx_1.0.bin","Complex_4627v1.03.bin")) {
                val source=File(context.filesDir,"firmware/xemu/xemu/$name").toPath()
                val target=File(root,name).toPath()
                if(java.nio.file.Files.isSymbolicLink(target) && java.nio.file.Files.readSymbolicLink(target)==source)continue
                java.nio.file.Files.deleteIfExists(target)
                java.nio.file.Files.createSymbolicLink(target,source)
            }
            return
        }
        if (coreId !in setOf("ppsspp", "dolphin", "dolphin_wii")) return
        val assetCoreId = if (coreId == "dolphin_wii") "dolphin" else coreId
        val base = "cores/$assetCoreId"
        val manifest =
            context.assets.open("$base/manifest.json").bufferedReader().use {
                JSONObject(it.readText())
            }
        // Both Dolphin frontends share one immutable Sys asset bundle.
        val root = File(context.filesDir, "firmware/$assetCoreId")
        val marker = File(root, ".bundled-revision")
        val revision = manifest.getString("revision")
        val files = manifest.getJSONArray("files")
        if (
            marker.isFile &&
                marker.readText() == revision
        )
            return
        for (i in 0 until files.length()) {
            if (Thread.currentThread().isInterrupted)
                throw java.io.InterruptedIOException("Core data preparation cancelled")
            val relative = files.getString(i)
            val target = File(root, relative)
            target.parentFile!!.mkdirs()
            writeAsset(target) { output ->
                context.assets.open("$base/$relative").use { it.copyTo(output) }
            }
        }
        write(marker) { it.write(revision.toByteArray(Charsets.UTF_8)) }
    }

    // The synced revision marker commits the complete immutable bundle. Individual
    // assets use atomic replacement without thousands of per-file fsync calls.
    private fun writeAsset(target:File,copy:(java.io.OutputStream)->Unit) {
        val pending=File(target.parentFile,target.name+".bundled-part")
        try {
            pending.outputStream().use(copy)
            java.nio.file.Files.move(pending.toPath(),target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } finally {pending.delete()}
    }

    private fun write(target: File, copy: (java.io.OutputStream) -> Unit) {
        val file = AtomicFile(target)
        val output = file.startWrite()
        try {
            copy(output)
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }
}
