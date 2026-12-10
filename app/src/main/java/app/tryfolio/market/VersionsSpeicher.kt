package app.tryfolio.market

import app.tryfolio.engine.Versionsstaende
import app.tryfolio.engine.Versionsstaende.Stand
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

// [0912, Punkt 31] Lokale Ablage der Versionsstaende: eine kleine gepackte Datei, ganz im Speicher gehalten. Je Schluessel
// hoechstens ein Stand je Tag und 400 Tage (Versionsstaende), hoechstens 600 Schluessel. Geschrieben wird nur bei einer
// Aenderung, gebuendelt nach einer kurzen Pause. Ohne Datei (Tests, Vorschau) bleibt alles im Speicher.
class VersionsSpeicher(private val ordnerDatei: File?, private val scope: CoroutineScope? = null) {

    private val sperre = Any()
    private var daten: MutableMap<String, List<Stand>>? = null
    private var schmutzig = false
    private var auftrag: Job? = null

    private fun geladen(): MutableMap<String, List<Stand>> {
        daten?.let { return it }
        val gelesen = runCatching {
            val d = ordnerDatei ?: return@runCatching emptyMap()
            val bytes = SichereDatei(d).lesen()
            if (bytes.isEmpty()) return@runCatching emptyMap()
            val text = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }.toString(Charsets.UTF_8)
            Versionsstaende.dekodieren(text)
        }.getOrDefault(emptyMap())
        return LinkedHashMap(gelesen).also { daten = it }
    }

    // Stand von heute aufnehmen; false, wenn nichts zu tun war
    fun aufnehmen(schluessel: String, tag: Long, wert: Double): Boolean = synchronized(sperre) {
        if (schluessel.isBlank()) return false
        val m = geladen()
        val alt = m[schluessel].orEmpty()
        if (!Versionsstaende.geaendert(alt, tag, wert)) return false
        m[schluessel] = Versionsstaende.aufnehmen(alt, tag, wert)
        if (m.size > Versionsstaende.MAX_SCHLUESSEL) {
            val begrenzt = Versionsstaende.begrenzen(m, tag)
            m.clear(); m.putAll(begrenzt)
        }
        schmutzig = true
        vormerken()
        true
    }

    fun staende(schluessel: String): List<Stand> = synchronized(sperre) { geladen()[schluessel].orEmpty() }

    private fun vormerken() {
        val s = scope
        if (s == null) { speichern(); return }
        if (auftrag?.isActive == true) return
        auftrag = s.launch { delay(2_000); speichern() }
    }

    // Schreibt, wenn sich etwas geaendert hat (auch fuer Tests)
    fun speichern() {
        val d = ordnerDatei ?: return
        val text: String
        synchronized(sperre) {
            if (!schmutzig) return
            schmutzig = false
            text = Versionsstaende.kodieren(daten.orEmpty())
        }
        runCatching {
            val roh = ByteArrayOutputStream()
            GZIPOutputStream(roh).use { it.write(text.toByteArray(Charsets.UTF_8)) }
            SichereDatei(d).schreiben(roh.toByteArray())
        }
    }
}

// Zugriff fuer Stellen ohne AppState (Weltwirtschaft im Globus-Reiter): der Speicher der laufenden MarketRepository
object VersionsHalter {
    @Volatile var aktuell: VersionsSpeicher? = null
}
