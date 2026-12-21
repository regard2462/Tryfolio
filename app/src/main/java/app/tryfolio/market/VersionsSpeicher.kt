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

// [0912, item 31] Local storage of the version states: a small compressed file, held entirely in memory. Per key
// at most one state per day and 400 days (Versionsstaende), at most 600 keys. Writing happens only on a
// change, batched after a short pause. Without a file (tests, preview) everything stays in memory.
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

    // Record today's state; false if there was nothing to do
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

    // Writes if something has changed (for tests too)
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

// Access for places without AppState (world economy in the globe tab): the storage of the running MarketRepository
object VersionsHalter {
    @Volatile var aktuell: VersionsSpeicher? = null
}
