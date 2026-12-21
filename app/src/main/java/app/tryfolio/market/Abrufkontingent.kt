package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

// Fetch quotas for interfaces with your own key. Counted in sliding windows (24 hours,
// one minute, 31 days) so that no limit is exceeded, no matter when the provider starts its day or month.
// The fetches are stored in a file so that a restart does not reset the quota.
class Abrufkontingent(private val datei: File?, private val uhr: () -> Long = System::currentTimeMillis) {

    // menge: fetches or characters. utcTag: the current UTC calendar day counts (providers whose day begins at midnight
    // UTC).
    data class Grenze(val menge: Long, val fensterMs: Long, val utcTag: Boolean = false)

    data class Regel(val grenzen: List<Grenze>, val abstandMs: Long = 0L)

    companion object {
        const val GUARDIAN = "guardian"
        const val FINNHUB = "finnhub"
        const val ALPHAVANTAGE = "alphavantage"
        const val DEEPL = "deepl"
        const val REDDIT = "reddit"
        // Arctic Shift (Reddit archive without a key): the operator names no limits, the app at most 20 per minute and 300 per hour
        const val ARCTIC = "arctic"
        const val FEC = "fec"
        const val FEC_DEMO = "fec-demo"
        const val USPTO = "uspto"
        // Department of Labor (OSHA penalties): limits of the portal unknown, the app at most 10 per minute and 400 per day
        const val DOL = "dol"
        // 5.92 More sources
        const val COURTLISTENER = "courtlistener"
        // 5.94 FINRA with your own access (short sales, dark pools)
        const val FINRA = "finra"
        const val BLUESKY = "bluesky"
        // 5.94 BLS without registration: 25 queries per day, the app at most 20
        const val BLS = "bls"
        const val BLUESKY_ANMELDUNG = "bluesky-anmeldung"
        // 5.95 EODHD: one query counts fivefold, daily limit on the UTC calendar day
        const val EODHD = "eodhd"
        const val EODHD_KOSTEN = 5L
        // Prices as a fallback (Massive): five fetches per minute in the free tier, the app at most four
        const val MASSIVE = "massive"
        // Tiingo Starter: 50 fetches per hour and 1,000 per day. Twelve Data Basic: 8 per minute and 800 per day.
        const val TIINGO = "tiingo"
        const val TWELVEDATA = "twelvedata"
        // ENTSO-E Transparency Platform: 400 fetches per minute per token; the app at most 20 per minute and 600 per day
        const val ENTSOE = "entsoe"
        // Prices without a key as a fallback: Kraken and Binance (market data), Frankfurter (ECB daily rates).
        // The providers state generous limits; the app asks each provider at most 30 to 60 times per minute.
        const val KRAKEN = "kraken"
        const val BINANCE = "binance"
        const val FRANKFURTER = "frankfurter"
        private const val TAG = 86_400_000L

        // Provider limits and what the app uses of them: Guardian 500 per day and 1 per second (app 450).
        // Finnhub 60 per minute (app 50, at most 2,000 per day). Alpha Vantage 25 per day and 5 per minute (app 22 and 4).
        // DeepL Free 500,000 characters per month (app 450,000 in 31 days). Reddit 100 per minute on average over 10 minutes
        // (app 30 per minute, 200 in 10 minutes, 2,000 per day).
        val REGELN: Map<String, Regel> = mapOf(
            GUARDIAN to Regel(listOf(Grenze(450, TAG)), abstandMs = 1_100L),
            FINNHUB to Regel(listOf(Grenze(50, 60_000L), Grenze(2_000, TAG)), abstandMs = 250L),
            ALPHAVANTAGE to Regel(listOf(Grenze(22, TAG), Grenze(4, 60_000L)), abstandMs = 15_000L),
            DEEPL to Regel(listOf(Grenze(450_000, 31 * TAG))),
            REDDIT to Regel(listOf(Grenze(30, 60_000L), Grenze(200, 600_000L), Grenze(2_000, TAG)), abstandMs = 700L),
            ARCTIC to Regel(listOf(Grenze(20, 60_000L), Grenze(300, 3_600_000L), Grenze(2_000, TAG)), abstandMs = 400L),
            // FEC via api.data.gov: own key 1,000 per hour (app 900), shared DEMO_KEY 30 per hour
            // and 50 per day (app 25 and 45). USPTO: one fetch at a time, the app at most 500 per day.
            FEC to Regel(listOf(Grenze(900, 3_600_000L), Grenze(20_000, TAG))),
            FEC_DEMO to Regel(listOf(Grenze(25, 3_600_000L), Grenze(45, TAG))),
            USPTO to Regel(listOf(Grenze(500, TAG)), abstandMs = 1_100L),
            DOL to Regel(listOf(Grenze(10, 60_000L), Grenze(400, TAG)), abstandMs = 1_000L),
            // CourtListener without membership: 5 per minute, 50 per hour, 125 per day (app 4, 40 and 100).
            // Bluesky: 3,000 fetches per 5 minutes, sign-ins 30 per 5 minutes and 300 per day (app 300 per hour, 4 and 20).
            COURTLISTENER to Regel(listOf(Grenze(4, 60_000L), Grenze(40, 3_600_000L), Grenze(100, TAG))),
            // FINRA: the app at most 20 fetches per minute and 500 per day
            FINRA to Regel(listOf(Grenze(20, 60_000L), Grenze(500, TAG)), abstandMs = 300L),
            BLUESKY to Regel(listOf(Grenze(300, 3_600_000L), Grenze(1_500, TAG)), abstandMs = 300L),
            BLUESKY_ANMELDUNG to Regel(listOf(Grenze(4, 300_000L), Grenze(20, TAG))),
            BLS to Regel(listOf(Grenze(20, TAG))),
            // EODHD Free: 20 calls per UTC day, one news query costs 5, so at most four queries
            EODHD to Regel(listOf(Grenze(20, TAG, utcTag = true)), abstandMs = 2_000),
            MASSIVE to Regel(listOf(Grenze(4, 60_000L))),
            TIINGO to Regel(listOf(Grenze(50, 3_600_000L), Grenze(1_000, TAG))),
            TWELVEDATA to Regel(listOf(Grenze(8, 60_000L), Grenze(800, TAG))),
            ENTSOE to Regel(listOf(Grenze(20, 60_000L), Grenze(600, TAG)), abstandMs = 500L),
            KRAKEN to Regel(listOf(Grenze(30, 60_000L), Grenze(1_000, TAG)), abstandMs = 1_000L),
            BINANCE to Regel(listOf(Grenze(60, 60_000L), Grenze(2_000, TAG)), abstandMs = 300L),
            FRANKFURTER to Regel(listOf(Grenze(20, 60_000L), Grenze(300, TAG)), abstandMs = 800L),
        )
    }

    @Serializable
    private data class Eintrag(val t: Long, val n: Long)

    private val json = Json { ignoreUnknownKeys = true }
    private val buchungen = HashMap<String, MutableList<Eintrag>>()
    private val sperre = Any()

    init {
        runCatching {
            if (datei != null && datei.exists()) {
                val m = json.decodeFromString<Map<String, List<Eintrag>>>(datei.readText())
                m.forEach { (g, l) -> buchungen[g] = l.toMutableList() }
            }
        }
    }

    // Whether a booking counts towards a limit: in the sliding window or on the same UTC calendar day.
    private fun countsMetric(t: Long, jetzt: Long, g: Grenze): Boolean =
        if (g.utcTag) Math.floorDiv(t, TAG) == Math.floorDiv(jetzt, TAG) else jetzt - t < g.fensterMs

    // Checks all limits and the minimum interval.
    fun allowed(gruppe: String, menge: Long = 1): Boolean = synchronized(sperre) {
        val regel = REGELN[gruppe] ?: return true
        val jetzt = uhr()
        val l = buchungen[gruppe].orEmpty()
        if (regel.abstandMs > 0 && l.isNotEmpty() && jetzt - l.last().t < regel.abstandMs) return false
        regel.grenzen.all { g -> l.filter { countsMetric(it.t, jetzt, g) }.sumOf { it.n } + menge <= g.menge }
    }

    // Waiting time due to the minimum interval in milliseconds.
    fun waitTimeFor(gruppe: String): Long = synchronized(sperre) {
        val regel = REGELN[gruppe] ?: return 0L
        val letzte = buchungen[gruppe]?.lastOrNull()?.t ?: return 0L
        (regel.abstandMs - (uhr() - letzte)).coerceAtLeast(0L)
    }

    // menge: fetches or characters.
    fun bookEntry(gruppe: String, menge: Long = 1) {
        synchronized(sperre) {
            val jetzt = uhr()
            val l = buchungen.getOrPut(gruppe) { mutableListOf() }
            l += Eintrag(jetzt, menge)
            // Keep only what can still count in a window or on the current UTC day.
            val laengstes = REGELN[gruppe]?.grenzen?.maxOfOrNull { if (it.utcTag) TAG else it.fensterMs } ?: TAG
            l.removeAll { jetzt - it.t >= laengstes }
        }
        persist()
    }

    // Used and allowed in the longest window of the rule, for the display.
    fun stateOf(gruppe: String): Pair<Long, Long> = synchronized(sperre) {
        val regel = REGELN[gruppe] ?: return 0L to 0L
        val g = regel.grenzen.maxBy { if (it.utcTag) TAG else it.fensterMs }
        val jetzt = uhr()
        buchungen[gruppe].orEmpty().filter { countsMetric(it.t, jetzt, g) }.sumOf { it.n } to g.menge
    }

    // The provider reports its limit: fills up the longest window.
    fun markExhausted(gruppe: String) {
        val (verbraucht, erlaubt) = stateOf(gruppe)
        if (erlaubt > verbraucht) bookEntry(gruppe, erlaubt - verbraucht)
    }

    private fun persist() {
        val d = datei ?: return
        val kopie = synchronized(sperre) { buchungen.mapValues { it.value.toList() } }
        runCatching {
            d.parentFile?.mkdirs()
            val tmp = File(d.parentFile, d.name + ".tmp")
            tmp.writeText(json.encodeToString(kopie))
            if (!tmp.renameTo(d)) { d.delete(); tmp.renameTo(d) }
        }
    }
}
