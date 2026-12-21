package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Exchange rates without Yahoo, second level behind the ECB reference rates (EzbQuelle): Frankfurter (api.frankfurter.dev, v1,
// open source, without a key) delivers the same daily ECB rates as a table and as a time series since 1999, units per
// euro. The table is used for prices and exchange rates, the time series for the candles (daily rates, week and month from them).
// As with the ECB the price appears as a daily rate: market closed, time of the fixing. Here are addresses and readers as
// pure functions, below them the source.
object FrankfurterKurse {
    const val NAME = "Frankfurter"
    const val SEITE = "https://frankfurter.dev"
    const val BASIS = "https://api.frankfurter.dev/v1"

    private const val TAG = 86_400_000L

    // As with EzbKurse: the fixing is made at 14:15 CET, 13:15 UTC counts as the time of the price
    private const val FIXING_MS = 13 * 3_600_000L + 15 * 60_000L

    // Days of the table (enough for holidays and weekends) and days per fetch of a time series; longer periods
    // are split into sections so that the answer reliably contains daily values
    const val TABELLE_TAGE = 12L
    const val ABSCHNITT_TAGE = 730L
    const val MAX_ABSCHNITTE = 6

    val ABSTAENDE = setOf("1d", "1wk", "1mo")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Day since 1970 as YYYY-MM-DD
    fun tagText(tag: Long): String {
        val d = java.time.LocalDate.ofEpochDay(tag)
        return "${d.year.toString().padStart(4, '0')}-${d.monthValue.toString().padStart(2, '0')}-${d.dayOfMonth.toString().padStart(2, '0')}"
    }

    // Table of all currencies from vonTag to the newest day
    fun tabelleAdresse(vonTag: Long): String = "$BASIS/${tagText(vonTag)}..?base=EUR"

    // Time series between two days for the currencies of the list (without the euro)
    fun reiheAdresse(vonTag: Long, bisTag: Long, waehrungen: List<String>): String =
        "$BASIS/${tagText(vonTag)}..${tagText(bisTag)}?base=EUR&symbols=${waehrungen.joinToString(",")}"

    // Currencies of a ticker EURUSD=X without the euro (for EURUSD only USD, for USDJPY both); empty for other tickers
    fun waehrungen(symbol: String): List<String> {
        val (b, g) = EzbKurse.paar(symbol) ?: return emptyList()
        if (b == g) return emptyList()
        return listOf(b, g).filter { it != "EUR" }
    }

    // Units per euro per day (days since 1970). Answer with a time series (rates per date) or a single day (date and
    // rates); null for another form, empty without days.
    fun lesen(text: String): Map<Long, Map<String, Double>>? {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val rates = o["rates"] as? JsonObject ?: return null
        fun satz(x: JsonObject): Map<String, Double> = x.mapNotNull { (k, v) ->
            val z = (v as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }
            if (k.length == 3 && z != null) k to z else null
        }.toMap()
        val aus = HashMap<Long, Map<String, Double>>()
        val einzeln = (o["date"] as? JsonPrimitive)?.content?.let(MassiveKurse::tagAus)
        if (einzeln != null && rates.values.all { it is JsonPrimitive }) {
            satz(rates).takeIf { it.isNotEmpty() }?.let { aus[einzeln] = it }
            return aus
        }
        for ((k, v) in rates) {
            val tag = MassiveKurse.tagAus(k) ?: continue
            val s = satz(v as? JsonObject ?: continue)
            if (s.isNotEmpty()) aus[tag] = s
        }
        return aus
    }

    // Price of one unit of the base in the counter currency on a day (cross rate via the euro, EUR is 1); null if one is missing
    fun kurs(basis: String, gegen: String, tag: Map<String, Double>): Double? {
        val b = if (basis == "EUR") 1.0 else tag[basis] ?: return null
        val g = if (gegen == "EUR") 1.0 else tag[gegen] ?: return null
        return (g / b).takeIf { it > 0 && it.isFinite() }
    }

    // Price for the ticker from the two latest days of the table on which both currencies appear; the previous day is the
    // day before. null for other tickers or missing currencies.
    fun quote(symbol: String, tabelle: Map<Long, Map<String, Double>>, jetzt: Long): Quote? {
        val (basis, gegen) = EzbKurse.paar(symbol) ?: return null
        if (basis == gegen) return null
        val tage = tabelle.keys.sortedDescending().mapNotNull { t -> kurs(basis, gegen, tabelle.getValue(t))?.let { t to it } }
        val (tag, preis) = tage.firstOrNull() ?: return null
        val vor = tage.getOrNull(1)?.second ?: preis
        return Quote(
            symbol = symbol, name = symbol.removeSuffix("=X"), price = preis, prevClose = vor, open = preis, dayHigh = preis,
            dayLow = preis, nativeCurrency = gegen, nativePrice = preis, exchange = NAME, marketState = "CLOSED", updatedAt = jetzt,
            regularPrice = preis, marketTime = tag * TAG + FIXING_MS,
        )
    }

    // Units per euro on the newest day of the table
    fun wechselkurse(tabelle: Map<Long, Map<String, Double>>): Map<String, Double> =
        tabelle.maxByOrNull { it.key }?.value.orEmpty()

    // Daily candles of a ticker, oldest first; high, low and open equal to the fixing
    fun kerzen(symbol: String, reihe: Map<Long, Map<String, Double>>): List<Candle> {
        val (basis, gegen) = EzbKurse.paar(symbol) ?: return emptyList()
        if (basis == gegen) return emptyList()
        return reihe.keys.sorted().mapNotNull { t ->
            kurs(basis, gegen, reihe.getValue(t))?.let { Candle(t * TAG, it, it, it, it) }
        }
    }

    // Sections (from, to in days since 1970) that cover a period, oldest first; empty for a reversed period
    fun abschnitte(vonTag: Long, bisTag: Long): List<Pair<Long, Long>> {
        if (bisTag < vonTag) return emptyList()
        val aus = ArrayList<Pair<Long, Long>>()
        var v = vonTag
        while (v <= bisTag) {
            val b = minOf(bisTag, v + ABSCHNITT_TAGE - 1)
            aus += v to b
            v = b + 1
        }
        return aus
    }
}

// The source: answers only for tickers like EURUSD=X (and cross rates), otherwise empty. Table and time series stay six
// hours in memory (RueckfallKern); minimum interval and quota via Abrufkontingent.FRANKFURTER. After 403, 418, 429
// or 451 the source does not ask again in this session. Candles only as daily candles and from them week and month; days
// further back than six sections of two years each do not exist. There are no dividends, splits or search.
class FrankfurterQuelle(
    abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    kontingent: () -> Abrufkontingent? = { null },
    uhr: () -> Long = System::currentTimeMillis,
) : RueckfallKern<Map<Long, Map<String, Double>>>(abruf, { "frei" }, kontingent, uhr, Abrufkontingent.FRANKFURTER), KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    @Volatile var gesperrt = false
        private set

    override fun kopf(schluessel: String): Map<String, String> = emptyMap()

    override fun status(a: MarketApi.Antwort): Int {
        if (KryptoFreiKurse.sperrend(a.code)) gesperrt = true
        return a.code
    }

    // Time of the fetch from which the table comes: a price from the cache carries it as its fetch time
    @Volatile private var tabelleAbruf = 0L

    private suspend fun tabelle(): Map<Long, Map<String, Double>>? {
        if (gesperrt) return null
        val heute = Math.floorDiv(uhr(), TAG)
        return daten("tabelle|$heute") { s ->
            if (gesperrt) return@daten null
            val e = holen(FrankfurterKurse.tabelleAdresse(heute - FrankfurterKurse.TABELLE_TAGE), s)
            (if (e.fest) emptyMap() else e.text?.let(FrankfurterKurse::lesen))?.also { if (it.isNotEmpty()) tabelleAbruf = uhr() }
        }?.takeIf { it.isNotEmpty() }
    }

    // Time series of the currencies of a ticker between two days, in sections; null on a failure
    private suspend fun reihe(symbol: String, vonTag: Long, bisTag: Long): Map<Long, Map<String, Double>>? {
        val w = FrankfurterKurse.waehrungen(symbol).takeIf { it.isNotEmpty() } ?: return null
        val teile = FrankfurterKurse.abschnitte(vonTag, bisTag)
        if (teile.isEmpty() || teile.size > FrankfurterKurse.MAX_ABSCHNITTE || gesperrt) return null
        val alle = HashMap<Long, Map<String, Double>>()
        for ((v, b) in teile) {
            val teil = daten("reihe|${w.joinToString(",")}|$v|$b") { s ->
                if (gesperrt) return@daten null
                val e = holen(FrankfurterKurse.reiheAdresse(v, b, w), s)
                if (e.fest) emptyMap() else e.text?.let(FrankfurterKurse::lesen)
            } ?: return null
            alle += teil
        }
        return alle
    }

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
        val gesucht = kennungen.filter { EzbKurse.paar(it) != null }
        if (gesucht.isEmpty()) return emptyMap()
        val t = tabelle() ?: return emptyMap()
        val zeit = tabelleAbruf.takeIf { it > 0 } ?: uhr()
        return gesucht.mapNotNull { k -> FrankfurterKurse.quote(k, t, zeit)?.let { k to it } }.toMap()
    }

    private suspend fun tageskerzen(kennung: String, vonTag: Long, bisTag: Long, interval: String): Series {
        if (interval !in FrankfurterKurse.ABSTAENDE || EzbKurse.paar(kennung) == null) return Series(emptyList())
        val r = reihe(kennung, vonTag, bisTag) ?: return Series(emptyList())
        return Series(MassiveKurse.verdichten(FrankfurterKurse.kerzen(kennung, r), interval))
    }

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series {
        val tage = KryptoFreiKurse.zeitraumTage(range) ?: return Series(emptyList())
        val heute = Math.floorDiv(uhr(), TAG)
        return tageskerzen(kennung, heute - tage, heute, interval)
    }

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        val heute = Math.floorDiv(uhr(), TAG)
        return tageskerzen(kennung, Math.floorDiv(vonMs, TAG), minOf(Math.floorDiv(bisMs, TAG), heute), interval)
    }

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun wechselkurse(): Map<String, Double> = tabelle()?.let(FrankfurterKurse::wechselkurse).orEmpty()
}
