package app.tryfolio.plattform

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

// File that is never left half written: first write into a neighbor file, flush to
// disk and then rename in one step. [0.71] As on the desktop with the Java means instead of AtomicFile,
// so that the same code also runs in the unit tests.
class SichereDatei(private val datei: File) {
    private val neu = File(datei.parentFile, datei.name + ".neu")

    // Lock per file path (not per instance): callers keep creating new instances for the same file and
    // still must not share the neighbor file.
    private val sperre: Any = sperren.computeIfAbsent(pathFor(datei)) { Any() }

    fun readFrom(): ByteArray = synchronized(sperre) { datei.readBytes() }

    fun writeOut(bytes: ByteArray) {
        synchronized(sperre) { writeWithoutLock(bytes) }
    }

    private fun writeWithoutLock(bytes: ByteArray) {
        datei.parentFile?.mkdirs()
        FileOutputStream(neu).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        try {
            Files.move(neu.toPath(), datei.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(neu.toPath(), datei.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private companion object {
        val sperren = ConcurrentHashMap<String, Any>()

        fun pathFor(f: File): String = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
    }
}
