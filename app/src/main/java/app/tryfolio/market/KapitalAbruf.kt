package app.tryfolio.market

import app.tryfolio.engine.Kapitalverwendung
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// [0.83] Abruf der companyfacts einer US-Firma (eine Datei, rund 4 bis 5 MB) fuer die Kapitalverwendung und die Schuldenfaelligkeiten.
// Laeuft wie die anderen Firmenbausteine ueber FirmaSec (Kennung mit Kontakt, hoechstens fuenf Abrufe je Sekunde, keine Abrufe waehrend
// einer Sperre nach 403 oder 429). Ergebnisse bleiben zwoelf Stunden im Speicher, auch "keine Daten" (404 oder nichts Auswertbares);
// Netzfehler und Sperren werden nicht gemerkt.
object KapitalAbruf {
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Kapitalverwendung.Ergebnis?>>()
    private const val GUELTIG_MS = 12 * 3_600_000L
    private const val MAX_BYTES = 16_000_000

    // [0.88] Nur der Speicher, ohne Abruf (null, wenn nichts oder Abgelaufenes gemerkt ist)
    fun gemerkt(cik: String, jetzt: Long = System.currentTimeMillis()): Kapitalverwendung.Ergebnis? =
        speicher[cik]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second

    fun adresse(cik: String): String = SecRueckfall.factsAdresse(cik.trim().toLongOrNull() ?: 0L)

    suspend fun laden(cik: String, kennung: String, jetzt: Long = System.currentTimeMillis()): Kapitalverwendung.Ergebnis? = sperre.withLock {
        speicher[cik]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
        val a = try {
            FirmaSec.anfrage(adresse(cik), kennung, max = MAX_BYTES)
        } catch (e: FirmaSec.Gesperrt) {
            return@withLock null
        }
        // [0912] Genehmigte gegen ausgegebene Aktien aus denselben companyfacts (kein zweiter Abruf)
        if (a.ok) runCatching { VerwaesserungAbruf.ausFacts(cik, a.text.orEmpty(), jetzt) }
        val erg = when {
            a.ok -> Kapitalverwendung.lesenMitStandard(a.text.orEmpty())?.let { Kapitalverwendung.rechnen(it, cik) }
            a.code == 404 -> null
            else -> return@withLock null
        }
        speicher[cik] = jetzt to erg
        erg
    }
}
