package com.infiniplay

import android.content.Context
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.ShortcutCollections
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Per-ROM/core Libretro raw state snapshots in InfiniFolder's play/snapshot collection. */
internal class AutoSnapshotStore(private val context: Context) {
    private val collections = ShortcutCollections(context, "infiniplay")

    private fun system(system: Console): String =
        if (system == Console.THREEDO) "3DO" else system.name.lowercase(java.util.Locale.ROOT)

    private fun relative(game: PlayStore.Game, core: String): String {
        val identity = MessageDigest.getInstance("SHA-256").digest(game.id.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val engine = core.replace(Regex("[^A-Za-z0-9_-]"), "-").take(48)
        return "$identity-$engine.state"
    }

    private fun invalidationKey(path: String) = "cleared:$path"

    /** Reset deliberately discards the previous automatic resume point. */
    fun clear(game: PlayStore.Game, core: String) {
        val path = relative(game, core)
        File(context.filesDir, "snapshots/$path").delete()
        context.getSharedPreferences("automatic_snapshots", Context.MODE_PRIVATE)
            .edit().putBoolean(invalidationKey(path), true).commit()
    }

    fun load(game: PlayStore.Game, core: String): ByteArray? {
        val path = relative(game, core)
        if (context.getSharedPreferences("automatic_snapshots", Context.MODE_PRIVATE)
                .getBoolean(invalidationKey(path), false)) return null
        val cache = File(context.filesDir, "snapshots/$path")
        runCatching {
            if (cache.isFile && cache.length() in 1..MAX_BYTES) cache.readBytes() else null
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val uri = collections.openFile(listOf("snapshot", system(game.system)), path) ?: return null
        val input = context.contentResolver.openInputStream(uri) ?: error("Snapshot is no longer readable")
        return input.use {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                require(count > 0) { "Snapshot read made no progress" }
                require(out.size().toLong() + count <= MAX_BYTES) { "Snapshot exceeds the Libretro size limit" }
                out.write(buffer, 0, count)
            }
            out.toByteArray().also { bytes -> require(bytes.isNotEmpty()) { "Snapshot is empty" } }
        }
    }

    /** Returns whether InfiniFolder also published the durable copy. */
    fun save(game: PlayStore.Game, core: String, bytes: ByteArray): Boolean {
        require(bytes.isNotEmpty() && bytes.size.toLong() <= MAX_BYTES) { "Core returned an invalid snapshot" }
        val relative = relative(game, core)
        val cache = File(context.filesDir, "snapshots/$relative")
        check(cache.parentFile!!.isDirectory || cache.parentFile!!.mkdirs()) { "Cannot create snapshot cache" }
        val temporary = File.createTempFile(".snapshot-", ".part", cache.parentFile)
        try {
            FileOutputStream(temporary).use { it.write(bytes); it.fd.sync() }
            check(temporary.renameTo(cache) || run {
                java.nio.file.Files.move(temporary.toPath(), cache.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); true
            }) { "Cannot save private snapshot copy" }
        } finally { temporary.delete() }
        context.getSharedPreferences("automatic_snapshots", Context.MODE_PRIVATE)
            .edit().remove(invalidationKey(relative)).apply()
        return runCatching {
            collections.publishFile(listOf("snapshot", system(game.system)), relative, cache, MAX_BYTES)
            true
        }.getOrDefault(false)
    }

    companion object { const val MAX_BYTES = 128L * 1024 * 1024 }
}
