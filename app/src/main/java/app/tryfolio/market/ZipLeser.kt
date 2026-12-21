package app.tryfolio.market

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

// Read entries of a ZIP archive in memory; nothing is extracted to disk.
object ZipLeser {

    // The entries whose name `wahl` satisfies, as bytes. null if the archive cannot be read or a selected entry
    // is larger than `max` bytes.
    fun readFrom(zip: ByteArray, max: Int, wahl: (String) -> Boolean): Map<String, ByteArray>? = runCatching {
        val aus = LinkedHashMap<String, ByteArray>()
        var zuGross = false
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (!zuGross) {
                val e = z.nextEntry ?: break
                if (!wahl(e.name)) continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(65_536)
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) { zuGross = true; break }
                }
                if (!zuGross) aus[e.name] = out.toByteArray()
            }
        }
        if (zuGross) null else aus
    }.getOrNull()
}
