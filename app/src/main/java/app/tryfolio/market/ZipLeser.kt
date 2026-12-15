package app.tryfolio.market

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

// Eintraege eines ZIP-Archivs im Speicher lesen; nichts wird auf den Datentraeger entpackt.
object ZipLeser {

    // Die Eintraege, deren Name `wahl` erfuellt, als Bytes. null, wenn das Archiv nicht lesbar ist oder ein gewaehlter Eintrag
    // groesser als `max` Bytes ist.
    fun lesen(zip: ByteArray, max: Int, wahl: (String) -> Boolean): Map<String, ByteArray>? = runCatching {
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
