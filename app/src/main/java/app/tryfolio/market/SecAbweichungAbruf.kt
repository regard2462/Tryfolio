package app.tryfolio.market

import app.tryfolio.engine.QuellenAbweichung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// [0.88] Die SEC-Zahlen aus den companyfacts einer US-Firma fuer die Abweichungsmarke (engine/QuellenAbweichung.kt). Laeuft wie die anderen
// Firmenbausteine ueber FirmaSec (Kennung der App mit der eingetragenen Kontaktadresse, hoechstens fuenf Abrufe je Sekunde, keine
// Abrufe waehrend einer Sperre nach 403 oder 429). Das Ergebnis bleibt zwoelf Stunden im Speicher; Netzfehler und Sperren werden nicht gemerkt.
internal object SecAbweichungAbruf {
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, List<QuellenAbweichung.SecWert>>>()
    private const val GUELTIG_MS = 12 * 3_600_000L
    private const val MAX_BYTES = 16_000_000

    suspend fun laden(cik: String, kennung: String, jetzt: Long = System.currentTimeMillis()): List<QuellenAbweichung.SecWert>? = sperre.withLock {
        speicher[cik]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
        val a = try {
            FirmaSec.anfrage(KapitalAbruf.adresse(cik), kennung, max = MAX_BYTES)
        } catch (e: FirmaSec.Gesperrt) {
            return@withLock null
        }
        val liste = when {
            a.ok -> withContext(Dispatchers.Default) { QuellenAbweichung.secLesen(a.text.orEmpty()) }
            a.code == 404 -> emptyList()
            else -> return@withLock null
        }
        speicher[cik] = jetzt to liste
        liste
    }
}
