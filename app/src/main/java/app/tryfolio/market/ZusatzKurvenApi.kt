package app.tryfolio.market

import app.tryfolio.engine.Marktkurven
import app.tryfolio.engine.ZusatzKurven
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneOffset

// Fetch of the yield curves of Sweden (Riksbank) and Brazil (Tesouro Nacional), 0.88. Only in memory, kept for
// six hours. Without a key the Riksbank allows 5 fetches per minute and IP; one loading process needs four. After a
// failure the next attempt follows after five minutes at the earliest, the old state stays visible.
object ZusatzKurvenApi {

    const val SCHWEDEN = "SE"
    const val BRASILIEN = "BR"

    private const val CACHE_MS = 6 * 3_600_000L
    private const val FEHLER_PAUSE_MS = 5 * 60_000L

    private class Stand { val sperre = Mutex(); @Volatile var vergleich: Pair<Long, Marktkurven.Vergleich>? = null; @Volatile var pauseBis = 0L }

    private val staende = mapOf(SCHWEDEN to Stand(), BRASILIEN to Stand())

    suspend fun laden(api: MarketApi, code: String, neu: Boolean = false, uhr: () -> Long = System::currentTimeMillis): Marktkurven.Vergleich? {
        val s = staende[code] ?: return null
        return s.sperre.withLock {
            val jetzt = uhr()
            s.vergleich?.takeIf { !neu && jetzt - it.first < CACHE_MS }?.let { return@withLock it.second }
            if (!neu && jetzt < s.pauseBis) return@withLock s.vergleich?.second
            val heute = LocalDate.now(ZoneOffset.UTC)
            val v = runCatching { if (code == SCHWEDEN) schweden(api, heute) else brasilien(api, heute) }.getOrNull()
                ?.takeUnless { Marktkurven.veraltet(it, heute.toEpochDay(), Marktkurven.ALTER_TAEGLICH) }
            if (v != null) { s.vergleich = jetzt to v; v } else { s.pauseBis = jetzt + FEHLER_PAUSE_MS; s.vergleich?.second }
        }
    }

    // Four series one after the other with a short pause (Riksbank limit), a good year of history for the year-on-year comparison
    private suspend fun schweden(api: MarketApi, heute: LocalDate): Marktkurven.Vergleich? {
        val reihen = HashMap<String, Map<Long, Double>>()
        for ((id, _) in ZusatzKurven.RIKSBANK_REIHEN) {
            val text = api.anfrage(ZusatzKurven.riksbankAdresse(id, heute.minusDays(400), heute), mapOf("Accept" to "application/json"), max = 400_000)
                .takeIf { it.ok }?.text ?: return null
            reihen[id] = ZusatzKurven.riksbankLesen(text)
            delay(300)
        }
        return Marktkurven.vergleich(ZusatzKurven.riksbankKurven(reihen))
    }

    // The CSV is in descending date order; only read back up to a good year (around two megabytes)
    private suspend fun brasilien(api: MarketApi, heute: LocalDate): Marktkurven.Vergleich? {
        val ab = heute.minusDays(400).toEpochDay()
        val kurven = api.strom(ZusatzKurven.TESOURO_ADRESSE, mapOf("Accept" to "text/csv")) { s ->
            ZusatzKurven.brasilienKurven(s.bufferedReader(Charsets.ISO_8859_1).lineSequence(), ab).toList()
        } ?: return null
        return Marktkurven.vergleich(kurven)
    }
}
