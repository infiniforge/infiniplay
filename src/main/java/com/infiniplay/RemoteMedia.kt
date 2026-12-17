package com.infiniplay

import android.content.Context
import com.infinifolder.audio.AudioInput
import com.infinifolder.audio.AudioBytes
import io.github.gretchycat.infiniselect.*
import org.json.JSONObject
import java.io.*
import java.util.LinkedHashMap
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** Private emulator path metadata. All external byte access remains in InfiniSelect. */
internal object RemoteMedia {
    private const val MAP = ".remote-media-v1.json"
    data class Reference(val source: String, val sourceSize: Long, val offset: Long, val length: Long)
    private fun json(root: File) = File(root,MAP).takeIf {it.isFile}?.let {JSONObject(it.readText())} ?: JSONObject()
    private fun save(root: File, file: File, ref: Reference) {
        val key=root.canonicalFile.toPath().relativize(file.canonicalFile.toPath()).toString()
        require(!key.startsWith(".."))
        val map=json(root).put(key,JSONObject().put("source",ref.source).put("size",ref.sourceSize).put("offset",ref.offset).put("length",ref.length))
        val temp=File(root,"$MAP.part");temp.writeText(map.toString())
        java.nio.file.Files.move(temp.toPath(),File(root,MAP).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }
    fun reference(file: File): Reference? {
        val canonical=file.canonicalFile
        var root=canonical.parentFile
        repeat(12) {
            if(root==null)return null
            val current=root!!
            if(File(current,MAP).isFile) {
                val key=current.toPath().relativize(canonical.toPath()).toString()
                val value=json(current).optJSONObject(key) ?: return null
                return Reference(value.getString("source"),value.getLong("size"),value.getLong("offset"),value.getLong("length"))
            }
            root=current.parentFile
        }
        return null
    }
    /** Sparse private scaffolding lets existing metadata parsers keep their local path contract. */
    fun prepare(node: MediaSources.Node, target: File, root: File, trustSourceSize: Boolean = false): Boolean {
        val source=node.reference ?: return false
        val size = node.size?.takeIf { trustSourceSize } ?: node.device()?.size ?: return false
        require(size in 1..(4L*1024*1024*1024))
        target.parentFile!!.mkdirs()
        RandomAccessFile(target,"rw").use { it.setLength(size) }
        save(root,target,Reference(source,size,0,size))
        PlayDiagnostics.event("media.range.ready","file=${target.name} bytes=$size header=0; payload stays with InfiniSelect")
        return true
    }
    fun slice(context: Context, source: File, target: File, root: File, offset: Long, length: Long) {
        val original=reference(source) ?: throw IOException("TOC source has no random-access reference")
        require(offset>=0 && length>0 && offset<=original.length-length)
        val ref=original.copy(offset=Math.addExact(original.offset,offset),length=length)
        target.parentFile!!.mkdirs()
        RandomAccessFile(target,"rw").use {it.setLength(length)}
        save(root,target,ref)
    }
    fun readFully(context: Context, file: File, offset: Long, bytes: ByteArray) {
        val ref=reference(file)
        if(ref==null) {RandomAccessFile(file,"r").use {it.seek(offset);it.readFully(bytes)};return}
        require(offset>=0 && offset<=ref.length-bytes.size)
        openSource(context, ref).use { input ->
            var at = 0
            while (at < bytes.size) {
                val count = input.readAt(ref.offset + offset + at, bytes, at, bytes.size - at)
                if (count <= 0) throw EOFException("Short source header")
                at += count
            }
        }
    }

    fun openSource(context: Context, ref: Reference): RandomAccessSource {
        val source = InfiniSelect.requireSource(context, ref.source)
        require(source.sizeBytes == null || source.sizeBytes == ref.sourceSize) { "Source media changed size since preparation" }
        val input = StorageAccess.openRandomAccess(context, source.contentUri)
        try {
            val size = input.size
            require(size == null || size == ref.sourceSize) { "Random-access source changed size since preparation" }
            return input
        } catch (error: Throwable) {
            runCatching { input.close() }.onFailure(error::addSuppressed)
            throw error
        }
    }

    /** Keeps the provider's blocking I/O off the core's threads. Only requested windows are retained. */
    class RandomAccessReaders(
        private val context: Context,
        private val maxOpen: Int,
        private val maxWindows: Int,
        private val showWaiting: Boolean = false,
        private val windowSize: Int = 64 * 1024,
    ) : Closeable {
        private data class Window(val reference: Reference, val offset: Long)

        private val closed = AtomicBoolean()
        private val worker = Executors.newSingleThreadExecutor { task ->
            Thread(task, "InfiniSelect disc reader").apply { isDaemon = true }
        }
        // Only the provider worker uses these handles.
        private val sources = LinkedHashMap<String, RandomAccessSource>(maxOpen, 0.75f, true)
        // The native caller uses these under the read monitor. Neither pause nor close needs it.
        private val windows = LinkedHashMap<Window, ByteArray>(maxWindows, 0.75f, true)
        private val dispatch = Any()
        @Volatile private var pauseDeadline = Long.MAX_VALUE

        fun limitWaitForPause() { pauseDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(750) }
        fun resume() { pauseDeadline = Long.MAX_VALUE }

        @Synchronized fun read(path: String, ref: Reference, position: Long, data: ByteArray, length: Int, into: Int = 0): Int {
            require(position >= 0 && length >= 0 && into in 0..(data.size - length)) { "Invalid virtual media read" }
            checkOpen()
            if (position >= ref.length) return 0
            val count = minOf(length.toLong(), ref.length - position).toInt()
            var done = 0
            while (done < count) {
                val at = position + done
                val offset = at / windowSize * windowSize
                val window = Window(ref, offset)
                val content = windows[window] ?: load(path, window).also {
                    windows[window] = it
                    if (windows.size > maxWindows) windows.entries.iterator().apply { next(); remove() }
                }
                val from = (at - offset).toInt()
                val take = minOf(count - done, content.size - from)
                content.copyInto(data, into + done, from, from + take)
                done += take
            }
            return done
        }

        private fun checkOpen() {
            if (closed.get()) throw InterruptedIOException("Disc reader was closed")
        }

        private fun load(path: String, window: Window): ByteArray {
            val started = System.nanoTime()
            // Compressed archive entries may need to stream a large decoded prefix for a far sector.
            // Keep the emulator session alive long enough for the provider to satisfy that read.
            val deadline = started + TimeUnit.MINUTES.toNanos(10)
            val label = "file=${File(path).name} offset=${window.offset}"
            val pending = synchronized(dispatch) {
                checkOpen()
                worker.submit(Callable { readWindow(path, window) })
            }
            var reported = false
            try {
                while (true) {
                    checkOpen()
                    val now = System.nanoTime()
                    val remaining = minOf(deadline, pauseDeadline) - now
                    if (remaining <= 0) {
                        close()
                        throw InterruptedIOException("Timed out reading disc data")
                    }
                    try {
                        val bytes = pending.get(minOf(remaining, TimeUnit.MILLISECONDS.toNanos(100)), TimeUnit.NANOSECONDS)
                        if (reported) PlayDiagnostics.event("media.random-access.resumed",
                            "$label elapsed_ms=${TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)}")
                        return bytes
                    } catch (_: TimeoutException) {
                        if (!reported && now - started >= TimeUnit.SECONDS.toNanos(1)) {
                            reported = true
                            if (showWaiting) CdActivity.waitingForData = true
                            PlayDiagnostics.event("media.random-access.wait", label)
                        }
                    }
                }
            } catch (error: ExecutionException) {
                throw IOException("Unable to read disc data from ${File(path).name}", error.cause)
            } finally {
                if (reported && showWaiting) CdActivity.waitingForData = false
                if (!pending.isDone) pending.cancel(true)
            }
        }

        private fun readWindow(path: String, window: Window): ByteArray {
            checkOpen()
            val ref = window.reference
            val input = sources[ref.source] ?: open(path, ref)
            val bytes = ByteArray(minOf(windowSize.toLong(), ref.length - window.offset).toInt())
            var read = 0
            while (read < bytes.size) {
                checkOpen()
                val got = input.readAt(Math.addExact(ref.offset, window.offset + read), bytes, read, bytes.size - read)
                if (got <= 0) throw EOFException("Disc source ended inside ${File(path).name}")
                read += got
            }
            return bytes
        }

        private fun open(path: String, ref: Reference): RandomAccessSource {
            val input = openSource(context, ref)
            try {
                sources[ref.source] = input
                if (sources.size > maxOpen) {
                    val entries = sources.entries.iterator()
                    val eldest = entries.next().value
                    entries.remove()
                    eldest.close()
                }
                PlayDiagnostics.event("media.random-access.open",
                    "file=${File(path).name} offset=${ref.offset} length=${ref.length} source_size=${ref.sourceSize}")
                return input
            } catch (error: Throwable) {
                sources.remove(ref.source)
                input.close()
                throw error
            }
        }

        override fun close() = synchronized(dispatch) {
            if (!closed.compareAndSet(false, true)) return@synchronized
            // A provider may still be in a kernel read. Release its handles on that same worker.
            worker.execute {
                sources.values.forEach { runCatching { it.close() } }
                sources.clear()
                synchronized(this) { windows.clear() }
            }
            worker.shutdown()
        }

    }

    /** Decoder probes and playback borrow the same bounded positional reader. */
    fun audioInput(file: File, bigEndian: Boolean, readers: RandomAccessReaders): AudioInput? {
        val ref = reference(file) ?: return null
        return object : AudioInput {
            override val name = file.name + if (bigEndian) ".cdda-be" else ""
            override fun open(): AudioBytes = object : AudioBytes {
                override val size = ref.length
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    val read = readers.read(name, ref, position, buffer, length, into = offset)
                    return if (read == 0 && length > 0) -1 else read
                }
                override fun close() = Unit
            }
        }
    }
}
