package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// Fetch of compensation per company [0.77]: at most four small queries at data.sec.gov with the SEC identifier, the
// first (average of the other executives) decides whether the company reports the table at all. Results
// stay in memory for twelve hours, „keine Daten“ too; network errors are not remembered.
object VerguetungAbruf {
    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Verguetung.Ergebnis?>>()
    private const val GUELTIG_MS = 12 * 3_600_000L

    private class Fehler : Exception()

    // Series of one concept; empty on 404 (concept not reported), error otherwise.
    private suspend fun seriesOf(cik: String, begriff: String, kopf: Map<String, String>): List<Verguetung.Punkt> {
        delay(200)
        val a = api.buildRequest(Verguetung.addressFrom(cik, begriff), kopf, max = 1_000_000)
        return when {
            a.ok -> Verguetung.seriesOf(a.text.orEmpty())
            a.code == 404 -> emptyList()
            else -> throw Fehler()
        }
    }

    // null: no data or fetch failed.
    suspend fun loadFrom(cik: String, kennung: String, jetzt: Long = System.currentTimeMillis()): Verguetung.Ergebnis? = sperre.withLock {
        val bekannt = speicher[cik]
        if (bekannt != null && jetzt - bekannt.first < GUELTIG_MS) return@withLock bekannt.second
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "application/json")
        val ergebnis = try {
            val uebrige = seriesOf(cik, Verguetung.UEBRIGE, kopf)
            if (uebrige.isEmpty()) null
            else {
                val ceo = seriesOf(cik, Verguetung.CEO, kopf)
                if (ceo.isEmpty()) null
                else Verguetung.evaluate(ceo, seriesOf(cik, Verguetung.ZUGEFLOSSEN, kopf), uebrige, seriesOf(cik, Verguetung.RENDITE, kopf))
            }
        } catch (e: Fehler) {
            return@withLock null
        }
        speicher[cik] = jetzt to ergebnis
        ergebnis
    }
}
