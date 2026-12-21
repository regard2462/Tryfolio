package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Exchange rates without Yahoo: the reference rates of the European Central Bank (data portal data-api.ecb.europa.eu, series
// EXR, units per euro, without a key). The ECB permits reuse of the statistics with attribution
// (https://www.ecb.europa.eu/services/disclaimer/html/index.en.html). The rates are loaded at most twice a day
// and are stored on the device, so that they are there at start even without network. Where the app needs a ticker like EURUSD=X and
// Yahoo delivers nothing, a price is created from it; the previous day is included in the answer, so the daily change comes from
// two fixings. Here are address, reader and writer as pure functions, below them the source.
object EzbKurse {
    const val NAME = "ECB"
    const val ADRESSE = "https://data-api.ecb.europa.eu/service/data/EXR/D..EUR.SP00.A?lastNObservations=2&format=csvdata"
    const val SEITE = "https://www.ecb.europa.eu/stats/policy_and_exchange_rates/euro_reference_exchange_rates/html/index.en.html"

    private const val TAG = 86_400_000L

    // The fixing is made at 14:15 CET; 13:15 UTC counts as the time of the price
    private const val FIXING_MS = 13 * 3_600_000L + 15 * 60_000L

    // A discontinued series (Argentine peso, Bulgarian lev) still appears with an old date in the answer; it
    // counts only if its last day is no more than these days before the newest one.
    private const val MAX_ALTER_TAGE = 7L

    private val PAAR = Regex("([A-Z]{3})([A-Z]{3})=X")

    // Rate of a currency: units per euro on the day (days since 1970), plus the value of the fixing before it, if known
    class Satz(val wert: Double, val tag: Long, val davor: Double?)

    // All currencies of a fetch; the euro is not among them (always 1)
    class Staende(val saetze: Map<String, Satz>) {
        val neuesterTag: Long get() = saetze.values.maxOfOrNull { it.tag } ?: 0L
        fun je(waehrung: String): Satz? = if (waehrung == "EUR") Satz(1.0, neuesterTag, 1.0) else saetze[waehrung]
    }

    // Fields of a CSV line; fields in quotation marks may contain commas ("" is a quotation mark)
    internal fun fieldsOf(zeile: String): List<String> {
        val aus = ArrayList<String>()
        val f = StringBuilder()
        var innen = false
        var i = 0
        while (i < zeile.length) {
            val c = zeile[i]
            when {
                innen && c == '"' && zeile.getOrNull(i + 1) == '"' -> { f.append('"'); i++ }
                c == '"' -> innen = !innen
                c == ',' && !innen -> { aus += f.toString(); f.setLength(0) }
                else -> f.append(c)
            }
            i++
        }
        aus += f.toString()
        return aus
    }

    // Days since 1970 from YYYY-MM-DD; null for another form (monthly or annual values)
    private fun dayFromIso(s: String): Long? = MassiveKurse.dayFromIso(s.trim())

    // CSV of the series EXR (header with CURRENCY, CURRENCY_DENOM, TIME_PERIOD, OBS_VALUE) into states: per currency the last
    // two fixings. null without a matching header or without a single rate.
    fun parseEcbCsv(text: String): Staende? {
        val zeilen = text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.iterator()
        if (!zeilen.hasNext()) return null
        val kopf = fieldsOf(zeilen.next()).map { it.trim() }
        val iWaehrung = kopf.indexOf("CURRENCY")
        val iNenner = kopf.indexOf("CURRENCY_DENOM")
        val iTag = kopf.indexOf("TIME_PERIOD")
        val iWert = kopf.indexOf("OBS_VALUE")
        if (iWaehrung < 0 || iTag < 0 || iWert < 0) return null
        val reihen = HashMap<String, MutableList<Pair<Long, Double>>>()
        for (z in zeilen) {
            val f = fieldsOf(z)
            val w = f.getOrNull(iWaehrung)?.trim()?.takeIf { it.length == 3 && it.all { c -> c in 'A'..'Z' } && it != "EUR" } ?: continue
            if (iNenner >= 0 && f.getOrNull(iNenner)?.trim() != "EUR") continue
            val tag = f.getOrNull(iTag)?.let(::dayFromIso) ?: continue
            val v = f.getOrNull(iWert)?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: continue
            reihen.getOrPut(w) { ArrayList() } += tag to v
        }
        val sortiert = reihen.mapValues { (_, l) -> l.sortedBy { it.first } }.filterValues { it.isNotEmpty() }
        val neuester = sortiert.values.maxOfOrNull { it.last().first } ?: return null
        val saetze = HashMap<String, Satz>()
        for ((w, l) in sortiert) {
            val (tag, wert) = l.last()
            if (neuester - tag > MAX_ALTER_TAGE) continue
            val davor = l.getOrNull(l.size - 2)?.takeIf { it.first < tag }?.second
            saetze[w] = Satz(wert, tag, davor)
        }
        return if (saetze.isEmpty()) null else Staende(saetze)
    }

    // Single-line form for the stored state: WAEHRUNG:WERT:TAG:DAVOR (DAVOR empty if unknown), separated by commas
    fun encodeText(s: Staende): String =
        s.saetze.entries.sortedBy { it.key }.joinToString(",") { (w, x) -> "$w:${x.wert}:${x.tag}:${x.davor ?: ""}" }

    fun decodeText(text: String): Staende? {
        val saetze = HashMap<String, Satz>()
        for (teil in text.split(',')) {
            val f = teil.split(':')
            if (f.size != 4) continue
            val w = f[0].takeIf { it.length == 3 && it.all { c -> c in 'A'..'Z' } } ?: continue
            val wert = f[1].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: continue
            val tag = f[2].toLongOrNull() ?: continue
            saetze[w] = Satz(wert, tag, f[3].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() })
        }
        return if (saetze.isEmpty()) null else Staende(saetze)
    }

    // Ticker of the form EURUSD=X; base and counter currency, otherwise null
    fun pairOf(symbol: String): Pair<String, String>? = PAAR.matchEntire(symbol)?.let { it.groupValues[1] to it.groupValues[2] }

    // Price of one unit of the base in the counter currency at a fixing (cross rate via the euro); null if a currency is missing
    private fun priceQuoteOf(basis: Satz?, gegen: Satz?, davor: Boolean): Double? {
        val b = (if (davor) basis?.davor else basis?.wert) ?: return null
        val g = (if (davor) gegen?.davor else gegen?.wert) ?: return null
        return (g / b).takeIf { it > 0 && it.isFinite() }
    }

    // Price for the ticker (EURUSD=X: dollars per euro); null for other tickers or missing currencies. If the previous day is
    // unknown, the price itself counts as the previous day (no daily change).
    fun quote(symbol: String, s: Staende, jetzt: Long): Quote? {
        val (basis, gegen) = pairOf(symbol) ?: return null
        if (basis == gegen) return null
        val b = s.je(basis)
        val g = s.je(gegen)
        val preis = priceQuoteOf(b, g, davor = false) ?: return null
        val vor = priceQuoteOf(b, g, davor = true)
        val tag = maxOf(b?.tag ?: 0L, g?.tag ?: 0L)
        return Quote(
            symbol = symbol, name = symbol.removeSuffix("=X"), price = preis, prevClose = vor ?: preis, open = preis, dayHigh = preis,
            dayLow = preis, nativeCurrency = gegen, nativePrice = preis, exchange = NAME, marketState = "CLOSED", updatedAt = jetzt,
            regularPrice = preis, marketTime = tag * TAG + FIXING_MS,
        )
    }
}

// The source itself: answers only for tickers like EURUSD=X (and cross rates like USDJPY=X), otherwise empty. The rates come from
// one fetch of the whole table, which is repeated at most every twelve hours; a failure is not repeated for half an hour
// and the last state (memory or device) stays valid. lesen and schreiben store the state on the
// device (time of the fetch and single-line text). There are no candles, dividends, splits or search.
class EzbQuelle(
    private val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    private val lesen: () -> StandSpeicher.Eintrag? = { null },
    private val schreiben: (String) -> Unit = {},
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    private companion object {
        const val ERNEUERN_MS = 12 * 3_600_000L
        const val FEHLER_PAUSE_MS = 30 * 60_000L
        // The daily rate is confirmed anew for trading every three minutes (small file) as long as there is network
        const val BESTAETIGEN_MS = 3 * 60_000L
    }

    private val sperre = Mutex()
    private var staende: EzbKurse.Staende? = null
    private var geladenAm = 0L
    // Time of the last successful fetch in this session; 0 = only the remembered state from the device. A rate applies to
    // trading only as long as this fetch lies back (Runde12.HANDEL_MAX_ALTER_MS), never according to the time of access.
    @Volatile private var bestaetigtAm = 0L
    private var gelesen = false
    @Volatile private var pauseBis = 0L

    // Network back: the pause after a failed fetch (30 minutes) was due to the outage, not the source
    fun clearNetworkPause() { pauseBis = 0L }

    // The table: from memory, otherwise from the device, reloaded if needed; null if there is no state
    private suspend fun tableOf(bestaetigen: Boolean = false): EzbKurse.Staende? = sperre.withLock {
        if (!gelesen) {
            gelesen = true
            runCatching { lesen() }.getOrNull()?.let { e -> EzbKurse.decodeText(e.wert)?.let { staende = it; geladenAm = e.t } }
        }
        val jetzt = uhr()
        val faellig = staende == null || jetzt - geladenAm >= ERNEUERN_MS || (bestaetigen && jetzt - bestaetigtAm >= BESTAETIGEN_MS)
        if (jetzt >= pauseBis && faellig) {
            val a = try { abruf(EzbKurse.ADRESSE, mapOf("Accept" to "text/csv")) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            val neu = if (a != null && a.ok) a.text?.let(EzbKurse::parseEcbCsv) else null
            if (neu != null) {
                staende = neu; geladenAm = jetzt; bestaetigtAm = jetzt
                runCatching { schreiben(EzbKurse.encodeText(neu)) }
            } else pauseBis = jetzt + FEHLER_PAUSE_MS
        }
        staende
    }

    // Units of the currency per euro from the table, e.g. USD (null without a state or currency)
    suspend fun perEuro(waehrung: String): Double? = tableOf()?.je(waehrung)?.wert

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val gesucht = kennungen.filter { EzbKurse.pairOf(it) != null }
        if (gesucht.isEmpty()) return emptyMap()
        val t = tableOf(bestaetigen = true) ?: return emptyMap()
        // Fetch time instead of access time: a rate from the remembered state without a fetch in this session is old and not tradable
        val zeit = if (bestaetigtAm > 0) bestaetigtAm else geladenAm
        return gesucht.mapNotNull { k -> EzbKurse.quote(k, t, zeit)?.let { k to it } }.toMap()
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series = Series(emptyList())

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series = Series(emptyList())

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    // Units per euro of all currencies of the table
    override suspend fun exchangeRates(): Map<String, Double> = tableOf()?.saetze?.mapValues { it.value.wert }.orEmpty()
}
