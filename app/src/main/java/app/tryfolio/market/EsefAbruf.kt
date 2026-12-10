package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// [0.88 Welle 3] Abruf der ESEF-Abschluesse (Rechenteil und Leser in EsefRueckfall.kt). Je Wert hoechstens drei Abrufe bei filings.xbrl.org
// (Liste, Datei) und einer bei GLEIF, zwischen zwei Abrufen bei filings.xbrl.org mindestens zwei Sekunden. Die Kennung ist die App-Kennung mit Projektlink
// (Browserkennung.esefKennung), wie die Doku des Dienstes sie erbittet; es geht nichts Persoenliches mit. Bei 403 oder 429 gilt die Sperre der AbrufAblage (q:esef): Bis zu ihrem Ende ruft die App nicht mehr.
class EsefAbruf(private val api: MarketApi, private val uhr: () -> Long = System::currentTimeMillis) {
    private val sperre = Mutex()
    private var letzter = 0L
    private class Gelesen(val stand: EsefRueckfall.Stand?)
    private val gescheitert = HashMap<String, Long>()

    private suspend fun pause() {
        val warte = letzter + EsefRueckfall.PAUSE_MS - uhr()
        if (warte > 0) delay(warte)
        letzter = uhr()
    }

    private suspend fun text(adresse: String, kopf: Map<String, String> = emptyMap()): String? {
        if (AbrufAblage.gesperrt(EsefRueckfall.SPERRE)) return null
        pause()
        val a = runCatching { api.anfrage(adresse, kopf, max = 300_000) }.getOrElse { if (it is CancellationException) throw it else return null }
        if (a.code == 403 || a.code == 429) { AbrufAblage.ablehnung(EsefRueckfall.SPERRE, a.code, a.kopf["retry-after"]); return null }
        return a.takeIf { it.ok }?.text
    }

    // Kennzahlen des juengsten Abschlusses zu einer ISIN; Stand.leer, wenn es bei GLEIF oder filings.xbrl.org nichts gibt; null bei Sperre oder
    // Netzfehler (dann wird nichts gemerkt, der naechste Aufruf versucht es wieder)
    suspend fun laden(isin: String): EsefRueckfall.Stand? = sperre.withLock {
        val jetzt = uhr()
        gescheitert[isin]?.let { if (jetzt - it < 6 * 3_600_000L) return@withLock null }
        val lei = runCatching { api.anfrage(Gleif.leiSuche(isin), mapOf("Accept" to "application/vnd.api+json"), max = 500_000) }
            .getOrElse { if (it is CancellationException) throw it else return@withLock null }
            .takeIf { it.ok }?.text?.let { Gleif.satzLesen(it)?.lei } ?: return@withLock null
        var liste = emptyList<EsefRueckfall.Filing>()
        var geantwortet = false
        for (v in 0..1) {
            val t = text(EsefRueckfall.filingsAdresse(lei, v)) ?: if (AbrufAblage.gesperrt(EsefRueckfall.SPERRE)) return@withLock null else continue
            geantwortet = true
            liste = EsefRueckfall.filings(t)
            if (liste.isNotEmpty()) break
        }
        // Keine Antwort (Netz, Fehlercode): nichts merken. Antwort ohne Abschluss: leer merken.
        if (!geantwortet) { gescheitert[isin] = jetzt; return@withLock null }
        if (liste.isEmpty()) return@withLock EsefRueckfall.leer(jetzt)
        if (AbrufAblage.gesperrt(EsefRueckfall.SPERRE)) return@withLock null
        pause()
        // Die Datei selbst: null heisst Fehler oder Ablehnung (nichts merken, fuer sechs Stunden nicht noch einmal versuchen), ein Gelesen ohne
        // Stand heisst: gelesen, aber ohne verwertbare Kennzahlen (leer merken)
        val gelesen = runCatching {
            api.strom(liste.first().jsonUrl) { ein -> Gelesen(EsefRueckfall.kennzahlen(java.io.InputStreamReader(ein, Charsets.UTF_8), jetzt)) }
        }.getOrElse { if (it is CancellationException) throw it else return@withLock null }
        if (gelesen == null) { gescheitert[isin] = jetzt; return@withLock null }
        gelesen.stand ?: EsefRueckfall.leer(jetzt)
    }
}
