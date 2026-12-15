package app.tryfolio.market

import app.tryfolio.engine.FaktenFilter
import app.tryfolio.engine.Kapitalverwendung
import app.tryfolio.engine.QuellenAbweichung
import app.tryfolio.engine.VerwaesserungText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// [0.90] Die companyfacts einer Firma (3 bis 8 MB) werden je Firma nur einmal abgerufen und nur als Auszug gehalten (FaktenFilter): Kapitalverwendung,
// genehmigte Aktien, Abweichungsmarke und SEC-Rueckfall lasen sie vorher je mit eigenem Abruf und eigenem Baum, der Baum der ganzen Datei braucht
// ein Vielfaches des Textes. Jetzt gibt es einen Abruf, einen Durchlauf ohne Baum und einen Auszug von wenigen hundert KB, den alle Leser wie die
// ganze Datei lesen. Der Auszug bleibt zwoelf Stunden im Speicher (hoechstens HOECHSTENS Firmen), auch "keine Daten" (404); Fehler und Sperren
// werden nicht gemerkt.
object FirmaFakten {
    private const val GUELTIG_MS = 12 * 3_600_000L
    private const val HOECHSTENS = 6

    // Auszug der Datei; text ist null bei 404 oder unlesbarer Datei (endgueltig), fehler bei Netzfehler oder Sperre (spaeter erneut)
    class Auszug(val text: String?, val fehler: Boolean = false)

    val BEGRIFFE: Set<String> by lazy { Kapitalverwendung.BEGRIFFE + VerwaesserungText.BEGRIFFE + QuellenAbweichung.BEGRIFFE + SecRueckfall.BEGRIFFE }

    private val speicher = ConcurrentHashMap<String, Pair<Long, String?>>()
    private val sperren = ConcurrentHashMap<String, Mutex>()

    private fun schluessel(cik: String) = cik.trim().trimStart('0')

    // Nur der Speicher (null: nichts oder Abgelaufenes gemerkt)
    fun gemerkt(cik: String, jetzt: Long = System.currentTimeMillis()): Auszug? =
        speicher[schluessel(cik)]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { Auszug(it.second) }

    // lade: ein Abruf der Datei (Antwort der SEC); null bei Netzfehler. Wirft die Sperre, wenn die SEC abgelehnt hat (dann Auszug mit fehler).
    suspend fun holen(cik: String, jetzt: Long = System.currentTimeMillis(), lade: suspend () -> MarketApi.Antwort?): Auszug {
        val k = schluessel(cik)
        return sperren.getOrPut(k) { Mutex() }.withLock {
            gemerkt(cik, jetzt)?.let { return@withLock it }
            val a = try {
                lade()
            } catch (e: FirmaSec.Gesperrt) {
                null
            } ?: return@withLock Auszug(null, fehler = true)
            when {
                a.ok -> {
                    val auszug = FaktenFilter.filtern(a.text.orEmpty(), BEGRIFFE)
                    merken(k, jetzt, auszug)
                    Auszug(auszug)
                }
                a.code == 404 -> { merken(k, jetzt, null); Auszug(null) }
                else -> Auszug(null, fehler = true)
            }
        }
    }

    private fun merken(k: String, jetzt: Long, auszug: String?) {
        speicher[k] = jetzt to auszug
        if (speicher.size > HOECHSTENS) speicher.entries.minByOrNull { it.value.first }?.let { speicher.remove(it.key) }
    }

    // Nur fuer Tests
    internal fun zuruecksetzen() { speicher.clear() }
}
