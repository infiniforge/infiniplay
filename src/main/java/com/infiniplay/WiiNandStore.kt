package com.infiniplay

import android.content.Context
import io.github.gretchycat.infiniselect.InfiniSelect
import io.github.gretchycat.infiniselect.SelectionItem
import io.github.gretchycat.infiniselect.StorageAccess
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Own-console Wii NAND import and per-game Dolphin user-NAND preparation. */
internal object WiiNandStore {
    private const val NAND_BLOCK = 0x800L
    private const val ECC_BLOCK = 0x40L
    private const val PHYSICAL_BLOCK = NAND_BLOCK + ECC_BLOCK
    private const val NAND_BLOCKS = 0x40000L
    private const val NAND_IMAGE_SIZE = PHYSICAL_BLOCK * NAND_BLOCKS
    private const val NAND_KEYS_SIZE = 0x400
    private const val NAND_LOGICAL_SIZE = 0x20000000L
    private const val SUPERBLOCK_OFFSET = 0x1fc00000L
    private const val SUPERBLOCK_SIZE = 0x40000
    private const val FAT_OFFSET = 8
    private const val FAT_ENTRIES = 0x8000
    private const val FST_OFFSET = 8 + FAT_ENTRIES * 2
    private const val FST_ENTRIES = 0x17ff
    private const val FST_ENTRY_SIZE = 0x20
    private const val FAT_END = 0xfffb
    private const val MAX_IMPORT_BYTES = 600L * 1024 * 1024
    private const val MAX_FILES = 100_000

    private fun root(context: Context) = File(context.filesDir, "firmware/dolphin/wii-nand")
    private fun template(context: Context) = File(root(context), "Wii")
    private fun revision(context: Context) = File(root(context), ".revision")

    fun hasEnvironment(context: Context): Boolean = validWii(template(context))

    fun availableForGame(context: Context, gameId: String): Boolean =
        validWii(File(context.filesDir, "saves/$gameId/dolphin_wii/User/Wii")) || hasEnvironment(context)

    /** Copy the imported base NAND into the per-game Dolphin user directory once. */
    fun prepareForGame(context: Context, gameId: String) {
        val source = template(context)
        check(validWii(source)) { "Import a Wii NAND backup before launching WiiWare WAD packages." }
        val user = File(context.filesDir, "saves/$gameId/dolphin_wii/User").apply { mkdirs() }
        val target = File(user, "Wii")
        val marker = File(user, ".infini-wii-nand-revision")
        val stamp = revision(context).takeIf { it.isFile }?.readText()?.trim().orEmpty()
        if (stamp.isNotBlank() && marker.isFile && marker.readText().trim() == stamp && validWii(target)) return
        copyTree(source, target)
        marker.writeText(stamp.ifBlank { "imported" })
        check(validWii(target)) { "The imported Wii NAND is incomplete." }
    }

    /** Import a BootMii NAND image. A separate keys.bin is accepted when supplied. */
    fun importNand(context: Context, items: List<SelectionItem>, progress: (String, Long?, Long?) -> Unit) {
        require(items.isNotEmpty() && items.size <= 2) { "Select nand.bin, or nand.bin together with keys.bin." }
        val nand = items.firstOrNull { it.name.substringAfterLast('/').equals("nand.bin", true) }
            ?: items.firstOrNull { (it.sizeBytes ?: -1L) >= NAND_IMAGE_SIZE }
            ?: items.first()
        val keys = items.firstOrNull { it !== nand && it.name.substringAfterLast('/').equals("keys.bin", true) }
        val staged = File(context.cacheDir, "wii-nand-${UUID.randomUUID()}.bin")
        val stagedKeys = keys?.let { File(context.cacheDir, "wii-keys-${UUID.randomUUID()}.bin") }
        try {
            stage(context, nand, staged, progress)
            stagedKeys?.let { stage(context, keys!!, it, progress) }
            importStaged(context, staged, stagedKeys, progress)
        } finally {
            staged.delete()
            stagedKeys?.delete()
        }
    }

    private fun stage(context: Context, item: SelectionItem, target: File, progress: (String, Long?, Long?) -> Unit) {
        val source = InfiniSelect.requireSelectedSource(
            context, item.contentUri, item.authoritativeUri.toString(), item.name, item.mimeType, item.sizeBytes,
        )
        var total = 0L
        target.outputStream().use { output ->
            StorageAccess.openRead(context, source.contentUri).use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    total += count
                    require(total <= MAX_IMPORT_BYTES) { "The Wii NAND image exceeds the 600 MiB import limit." }
                    output.write(buffer, 0, count)
                    if (total % (8L * 1024 * 1024) < buffer.size)
                        progress("Reading ${item.name}…", total, source.sizeBytes)
                }
            }
        }
        require(total > 0) { "The selected NAND image is empty." }
    }

    private fun importStaged(context: Context, nand: File, keys: File?, progress: (String, Long?, Long?) -> Unit) {
        val size = nand.length()
        require(size == NAND_IMAGE_SIZE + NAND_KEYS_SIZE.toLong() || size == NAND_IMAGE_SIZE) {
            "This is not a BootMii NAND image (expected 0x21000000 bytes plus optional 0x400-byte keys)."
        }
        val keyBytes = ByteArray(NAND_KEYS_SIZE)
        RandomAccessFile(nand, "r").use { file ->
            if (size == NAND_IMAGE_SIZE + NAND_KEYS_SIZE.toLong()) {
                file.seek(NAND_IMAGE_SIZE)
                file.readFully(keyBytes)
            } else {
                require(keys != null && keys.length() == NAND_KEYS_SIZE.toLong()) {
                    "This NAND image has no appended keys.bin. Select the matching 0x400-byte keys.bin too."
                }
                RandomAccessFile(keys, "r").use { it.readFully(keyBytes) }
            }
        }
        val pending = File(root(context).parentFile, "wii-nand-${UUID.randomUUID()}.pending")
        pending.deleteRecursively()
        try {
            val destination = File(pending, "Wii").apply { mkdirs() }
            RandomAccessFile(nand, "r").use { file -> extract(file, keyBytes, destination, progress) }
            File(pending, "keys.bin").writeBytes(keyBytes)
            require(validWii(destination)) {
                "The NAND was readable but does not contain the Wii system/title directories needed for WiiWare."
            }
            replaceRoot(context, pending)
        } finally {
            pending.deleteRecursively()
        }
    }

    private fun extract(file: RandomAccessFile, keys: ByteArray, destination: File, progress: (String, Long?, Long?) -> Unit) {
        val superblock = ByteArray(SUPERBLOCK_SIZE)
        readLogical(file, SUPERBLOCK_OFFSET, superblock)
        require(String(superblock, 0, 4, Charsets.US_ASCII) == "SFFS") {
            "The NAND image does not contain a valid Wii filesystem superblock."
        }
        val fat = IntArray(FAT_ENTRIES) { readU16(superblock, FAT_OFFSET + it * 2) }
        val visited = BooleanArray(FST_ENTRIES)
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        val key = SecretKeySpec(keys.copyOfRange(0x158, 0x168), "AES")
        var fileCount = 0
        var bytesWritten = 0L
        fun process(start: Int, parent: File) {
            var index = start
            while (index != 0xffff) {
                require(index in 0 until FST_ENTRIES) { "Wii NAND filesystem entry is out of range." }
                require(!visited[index]) { "Wii NAND filesystem contains a directory loop." }
                visited[index] = true
                val offset = FST_OFFSET + index * FST_ENTRY_SIZE
                val name = if (index == 0) "" else safeName(String(superblock, offset, 12, Charsets.US_ASCII).trimEnd('\u0000'))
                val mode = superblock[offset + 12].toInt() and 3
                val sub = readU16(superblock, offset + 14)
                val sibling = readU16(superblock, offset + 16)
                val length = readU32(superblock, offset + 18)
                val target = if (name.isEmpty()) parent else File(parent, name)
                when (mode) {
                    1 -> {
                        fileCount++
                        require(fileCount <= MAX_FILES) { "The Wii NAND contains too many files." }
                        target.parentFile!!.mkdirs()
                        target.outputStream().use { output ->
                            var remaining = length
                            var cluster = sub
                            val plain = ByteArray(0x4000)
                            while (remaining > 0) {
                                require(cluster in 0 until FAT_ENTRIES) { "Wii NAND FAT chain is invalid." }
                                val physical = cluster.toLong() * 0x4000
                                readLogical(file, physical, plain)
                                cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(ByteArray(16)))
                                val decoded = cipher.doFinal(plain)
                                val count = minOf(remaining, decoded.size.toLong()).toInt()
                                output.write(decoded, 0, count)
                                remaining -= count
                                bytesWritten += count
                                if (bytesWritten % (8L * 1024 * 1024) < count)
                                    progress("Extracting Wii NAND…", bytesWritten, NAND_LOGICAL_SIZE)
                                if (remaining > 0) {
                                    val next = fat[cluster]
                                    require(next != FAT_END && next != 0xffff) { "Wii NAND file has a truncated FAT chain." }
                                    cluster = next
                                }
                            }
                        }
                    }
                    2 -> {
                        target.mkdirs()
                        process(sub, target)
                    }
                    else -> error("Wii NAND contains an unsupported filesystem entry type.")
                }
                index = sibling
            }
        }
        process(0, destination)
    }

    private fun readLogical(file: RandomAccessFile, offset: Long, output: ByteArray) {
        require(offset >= 0 && offset + output.size <= NAND_LOGICAL_SIZE) { "Wii NAND read exceeds the image." }
        var done = 0
        while (done < output.size) {
            val logical = offset + done
            val block = logical / NAND_BLOCK
            val within = (logical % NAND_BLOCK).toInt()
            val count = minOf(output.size - done, NAND_BLOCK.toInt() - within)
            file.seek(block * PHYSICAL_BLOCK + within)
            file.readFully(output, done, count)
            done += count
        }
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 255) shl 8) or (bytes[offset + 1].toInt() and 255)

    private fun readU32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 255) shl 24) or ((bytes[offset + 1].toLong() and 255) shl 16) or
            ((bytes[offset + 2].toLong() and 255) shl 8) or (bytes[offset + 3].toLong() and 255)

    private fun safeName(name: String): String {
        require(name.isNotBlank() && name != "." && name != ".." && !name.contains('/') && !name.contains('\\') && !name.contains('\u0000')) {
            "Wii NAND contains an unsafe filesystem name."
        }
        return name
    }

    private fun validWii(directory: File): Boolean =
        directory.isDirectory && File(directory, "shared2").isDirectory && File(directory, "title").isDirectory

    private fun replaceRoot(context: Context, pending: File) {
        val target = root(context)
        target.parentFile!!.mkdirs()
        val old = File(target.parentFile, target.name + ".old")
        old.deleteRecursively()
        if (target.exists()) require(target.renameTo(old)) { "Unable to stage the existing Wii NAND environment." }
        try {
            require(pending.renameTo(target)) { "Unable to install the imported Wii NAND environment." }
            revision(context).writeText(UUID.randomUUID().toString())
            old.deleteRecursively()
        } catch (error: Throwable) {
            target.deleteRecursively()
            old.renameTo(target)
            throw error
        }
    }

    private fun copyTree(source: File, target: File) {
        target.mkdirs()
        source.walkTopDown().forEach { file ->
            val relative = file.relativeTo(source)
            val destination = File(target, relative.path)
            if (file.isDirectory) destination.mkdirs()
            else {
                destination.parentFile!!.mkdirs()
                file.inputStream().use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
            }
        }
    }
}
