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

    private fun isStageLoaded(): MutableMap<String, List<Stand>> {
        daten?.let { return it }
        val gelesen = runCatching {
            val d = ordnerDatei ?: return@runCatching emptyMap()
            val bytes = SichereDatei(d).readFrom()
            if (bytes.isEmpty()) return@runCatching emptyMap()
            val text = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }.toString(Charsets.UTF_8)
            Versionsstaende.decodeText(text)
        }.getOrDefault(emptyMap())
        return LinkedHashMap(gelesen).also { daten = it }
    }

    // Record today's state; false if there was nothing to do
    fun capture(schluessel: String, tag: Long, wert: Double): Boolean = synchronized(sperre) {
        if (schluessel.isBlank()) return false
        val m = isStageLoaded()
        val alt = m[schluessel].orEmpty()
        if (!Versionsstaende.hasChanged(alt, tag, wert)) return false
        m[schluessel] = Versionsstaende.capture(alt, tag, wert)
        if (m.size > Versionsstaende.MAX_SCHLUESSEL) {
            val begrenzt = Versionsstaende.clampValue(m, tag)
            m.clear(); m.putAll(begrenzt)
        }
        schmutzig = true
        markForDownload()
        true
    }

    fun cumulativeLevels(schluessel: String): List<Stand> = synchronized(sperre) { isStageLoaded()[schluessel].orEmpty() }

    private fun markForDownload() {
        val s = scope
        if (s == null) { persist(); return }
        if (auftrag?.isActive == true) return
        auftrag = s.launch { delay(2_000); persist() }
    }

    // Writes if something has changed (for tests too)
    fun persist() {
        val d = ordnerDatei ?: return
        val text: String
        synchronized(sperre) {
            if (!schmutzig) return
            schmutzig = false
            text = Versionsstaende.encodeText(daten.orEmpty())
        }
        runCatching {
            val roh = ByteArrayOutputStream()
            GZIPOutputStream(roh).use { it.write(text.toByteArray(Charsets.UTF_8)) }
            SichereDatei(d).writeOut(roh.toByteArray())
        }
    }
}

// Access for places without AppState (world economy in the globe tab): the storage of the running MarketRepository
object VersionsHalter {
    @Volatile var aktuell: VersionsSpeicher? = null
}
