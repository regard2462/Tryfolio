package app.tryfolio.market

import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Rechnungslegung
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// [0.86] Rechnungslegung einer Firma bei der SEC: zwei kleine Abrufe (companyconcept der Bilanzsumme, erst us-gaap, dann ifrs-full)
// statt der ganzen companyfacts-Datei. Eine Antwort heisst, der Namensraum kommt bei der Firma vor; 404 heisst, er fehlt. Laeuft ueber
// FirmaSec (Kennung mit Kontakt, hoechstens fuenf Abrufe je Sekunde, keine Abrufe waehrend einer Sperre nach 403 oder 429). Ergebnisse
// bleiben einen Tag im Speicher, auch "unbekannt" (beide 404); Netzfehler und Sperren werden nicht gemerkt.
object RechnungslegungAbruf {
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Rechnungslegung.Standard>>()
    private const val GUELTIG_MS = 24 * 3_600_000L
    private const val MAX_BYTES = 2_000_000

    suspend fun standard(cik: String, kennung: String, jetzt: Long = System.currentTimeMillis()): Rechnungslegung.Standard? = sperre.withLock {
        speicher[cik]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
        // null: keine Antwort (Fehler, Sperre); false: 404; true: vorhanden
        suspend fun da(namensraum: String): Boolean? {
            val a = try {
                FirmaSec.anfrage(Historie078.conceptAdresse(cik, namensraum, "Assets"), kennung, max = MAX_BYTES)
            } catch (e: FirmaSec.Gesperrt) {
                return null
            }
            return when {
                a.ok -> true
                a.code == 404 -> false
                else -> null
            }
        }
        val us = da(Rechnungslegung.NAMENSRAUM_US) ?: return@withLock null
        val ifrs = if (us) false else da(Rechnungslegung.NAMENSRAUM_IFRS) ?: return@withLock null
        val st = Rechnungslegung.ausProben(us, ifrs)
        speicher[cik] = jetzt to st
        st
    }
}
