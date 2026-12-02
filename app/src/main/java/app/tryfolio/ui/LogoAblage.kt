package app.tryfolio.ui

import java.io.File

// Dauerhafter Zwischenspeicher der heruntergeladenen Logo-Bytes (seit 0.84), damit Logos beim Scrollen, beim Seitenwechsel und
// nach einem Neustart ohne Netz erscheinen. Eine Datei je Bildadresse im Ordner der App-Daten:
// - Aufbau: 8 Byte Speicherzeit (ms), danach die Bytes des Bildes. Die Aenderungszeit der Datei ist der letzte Zugriff.
// - Obergrenze maxBytes: ist sie ueberschritten, fliegt das am laengsten ungenutzte Logo zuerst heraus.
// - Ablauf nach ablaufMs: aeltere Eintraege gelten als nicht vorhanden. Nach nachpruefungMs wird ein Eintrag noch gezeigt,
//   aber im Hintergrund neu geholt (selten).
// - Fehlschlaege (Adresse liefert dauerhaft nichts, zum Beispiel 404) werden fehlerSperreMs lang nicht erneut angefragt.
// Alles ohne Netz und mit einer Uhr zum Einsetzen, damit die Logik testbar bleibt.
class LogoPlatte(
    private val ordner: File,
    val maxBytes: Long = 100L * 1024 * 1024,
    val ablaufMs: Long = 42L * TAG,
    val nachpruefungMs: Long = 14L * TAG,
    val fehlerSperreMs: Long = 6L * 3_600_000L,
    private val uhr: () -> Long = { System.currentTimeMillis() },
) {
    class Treffer(val bytes: ByteArray, val nachpruefen: Boolean)

    private var summe = -1L
    private val lock = Any()

    private fun datei(url: String) = File(ordner, kennung(url) + ".l")
    private fun fehlerDatei(url: String) = File(ordner, kennung(url) + ".f")

    private fun zeit(b: ByteArray): Long {
        var t = 0L
        for (i in 0 until 8) t = (t shl 8) or (b[i].toLong() and 0xFF)
        return t
    }

    private fun zeitBytes(t: Long) = ByteArray(8) { i -> (t shr (56 - 8 * i)).toByte() }

    // Gesamtgroesse der Logo-Dateien, einmal gelesen und danach mitgefuehrt
    private fun groesse(): Long {
        if (summe < 0) summe = ordner.listFiles()?.filter { it.name.endsWith(".l") }?.sumOf { it.length() } ?: 0L
        return summe
    }

    fun holen(url: String): Treffer? = synchronized(lock) {
        val d = datei(url)
        if (!d.exists()) return null
        val b = runCatching { d.readBytes() }.getOrNull()
        if (b == null || b.size <= 8) { entfernen(d); return null }
        val alter = uhr() - zeit(b)
        if (alter > ablaufMs) { entfernen(d); return null }
        runCatching { d.setLastModified(uhr()) }
        Treffer(b.copyOfRange(8, b.size), alter > nachpruefungMs)
    }

    fun speichern(url: String, bytes: ByteArray) = synchronized(lock) {
        if (bytes.isEmpty() || bytes.size > MAX_EINZEL) return
        ordner.mkdirs()
        val d = datei(url)
        val alt = if (d.exists()) d.length() else 0L
        val vorher = groesse()
        val tmp = File(ordner, d.name + ".tmp")
        val ok = runCatching { tmp.writeBytes(zeitBytes(uhr()) + bytes); tmp.renameTo(d) }.getOrDefault(false)
        if (!ok) { runCatching { tmp.delete() }; return }
        runCatching { d.setLastModified(uhr()) }
        fehlerDatei(url).let { if (it.exists()) it.delete() }
        summe = vorher - alt + d.length()
        kuerzen()
    }

    // Die Adresse hat ein klares Nein geliefert: eine Weile nicht erneut fragen
    fun fehlschlag(url: String) = synchronized(lock) {
        ordner.mkdirs()
        runCatching { fehlerDatei(url).writeBytes(zeitBytes(uhr())) }
        Unit
    }

    fun gesperrt(url: String): Boolean = synchronized(lock) {
        val f = fehlerDatei(url)
        if (!f.exists()) return false
        val b = runCatching { f.readBytes() }.getOrNull()
        if (b == null || b.size < 8 || uhr() - zeit(b) >= fehlerSperreMs) { f.delete(); return false }
        true
    }

    // Beim Start: lange nicht benutzte Eintraege (laenger als der Ablauf) und abgelaufene Sperren entfernen, dann auf die
    // Obergrenze kuerzen. Der genaue Ablauf nach Speicherzeit wird beim Lesen geprueft.
    fun aufraeumen() = synchronized(lock) {
        val jetzt = uhr()
        ordner.listFiles()?.forEach { f ->
            when {
                f.name.endsWith(".tmp") -> f.delete()
                f.name.endsWith(".l") -> if (jetzt - f.lastModified() > ablaufMs) f.delete()
                f.name.endsWith(".f") -> {
                    val b = runCatching { f.readBytes() }.getOrNull()
                    if (b == null || b.size < 8 || jetzt - zeit(b) >= fehlerSperreMs) f.delete()
                }
            }
        }
        summe = -1L
        kuerzen()
    }

    fun groesseBytes(): Long = synchronized(lock) { groesse() }

    private fun entfernen(d: File) {
        val l = if (d.exists()) d.length() else 0L
        d.delete()
        if (summe >= 0) summe = (summe - l).coerceAtLeast(0L)
    }

    private fun kuerzen() {
        if (groesse() <= maxBytes) return
        val dateien = ordner.listFiles()?.filter { it.name.endsWith(".l") }?.sortedBy { it.lastModified() }.orEmpty()
        for (f in dateien) {
            if (summe <= maxBytes) break
            entfernen(f)
        }
    }

    companion object {
        const val TAG = 86_400_000L
        // Ein Logo ist klein; alles ueber 2 MB ist kein Logo und bleibt draussen
        const val MAX_EINZEL = 2 * 1024 * 1024

        // Dateiname aus der Adresse: zwei verschiedene 64-Bit-Pruefsummen (FNV-1a), damit zwei Adressen nie dieselbe Datei teilen
        fun kennung(url: String): String {
            var a = -0x340d631b7bdddcdbL
            var b = 0x2545F4914F6CDD1DL
            for (c in url.encodeToByteArray()) {
                a = (a xor (c.toLong() and 0xFF)) * 0x100000001b3L
                b = (b xor (c.toLong() and 0xFF)) * 0x100000001b3L + 0x9E3779B97F4A7C15uL.toLong()
            }
            return a.toULong().toString(16).padStart(16, '0') + b.toULong().toString(16).padStart(16, '0')
        }
    }
}

// Der Zwischenspeicher der App, gesetzt beim Start (AppState) mit dem Ordner der App-Daten (store.ordner).
object LogoAblage {
    @Volatile var platte: LogoPlatte? = null

    // Danach im Hintergrund platte?.aufraeumen() aufrufen (liest den Ordner)
    fun einrichten(appOrdner: File) {
        platte = LogoPlatte(File(appOrdner, "logos"))
    }
}
