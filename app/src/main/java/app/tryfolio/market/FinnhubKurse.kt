package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Fallback behind Yahoo: Finnhub with the person's own key. The free plan delivers live prices of
// US stocks, US ETFs and crypto (BINANCE:...USDT), plus company profile (name, market capitalization) and metrics (52-week range),
// but no candles, dividends, splits and no securities outside the USA (status 403). The key goes only as
// header X-Finnhub-Token to the provider, never into an address. Here are addresses and readers as pure functions,
// below them the source with quota and cache.
object FinnhubKurse {
    const val NAME = "Finnhub"
    const val SEITE = "https://finnhub.io"
    const val BASIS = "https://finnhub.io/api/v1"
    const val WAEHRUNG = "USD"
    const val KOPF = "X-Finnhub-Token"

    // Candles exist only in paid plans; the history reaches far back there
    const val VERLAUF_TAGE = 3_650L

    val ABSTAENDE = MassiveKurse.ABSTAENDE

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val US = Regex("[A-Z]{1,5}(-[A-Z])?")
    private val KRYPTO = Regex("([A-Z0-9]{2,10})-(USD|EUR)")
    private val US_SUCHE = Regex("[A-Z]{1,5}")

    // Ticker at the provider. euro: the price comes in USDT and is converted with the euro rate.
    class Abbildung(val symbol: String, val krypto: Boolean, val euro: Boolean)

    // The app's ticker at the provider; null for everything the free plan does not deliver (exchange suffix such as .DE, indices
    // with ^, currencies with =X, futures with =F). US securities without suffix, BRK-B becomes BRK.B. Crypto "BTC-USD" and
    // "BTC-EUR" becomes BINANCE:BTCUSDT.
    fun mapHoldings(symbol: String): Abbildung? {
        if (US.matches(symbol)) return Abbildung(symbol.replace('-', '.'), krypto = false, euro = false)
        val m = KRYPTO.matchEntire(symbol) ?: return null
        return Abbildung("BINANCE:${m.groupValues[1]}USDT", krypto = true, euro = m.groupValues[2] == "EUR")
    }

    fun headerOf(schluessel: String): Map<String, String> = mapOf(KOPF to schluessel)

    fun quoteUrl(symbol: String): String = "$BASIS/quote?symbol=$symbol"
    fun profileUrl(symbol: String): String = "$BASIS/stock/profile2?symbol=$symbol"
    fun metricUrl(symbol: String): String = "$BASIS/stock/metric?symbol=$symbol&metric=all"
    fun searchAddress(text: String): String = "$BASIS/search?q=" + java.net.URLEncoder.encode(text.trim(), "UTF-8")

    // Daily candles between two points in time in seconds (paid plans only)
    fun candleUrl(symbol: String, vonSek: Long, bisSek: Long): String =
        "$BASIS/stock/candle?symbol=$symbol&resolution=D&from=$vonSek&to=$bisSek"

    private fun JsonObject.numberFrom(k: String): Double? = (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun asObject(text: String?): JsonObject? = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    // Text of the error answer ({"error":"..."}, for instance with 403 or 401); null if the answer is not an error.
    fun parseApiError(text: String?): String? = asObject(text)?.text("error")

    // Price from the answer of quote (c, d, dp, h, l, o, pc, t). jeEuro: dollars per euro, if the price is meant
    // in euros (crypto in USDT). null on error, without a price (an unknown security returns zeros) or with another form.
    fun parseQuote(symbol: String, text: String, jetzt: Long, jeEuro: Double? = null): Quote? {
        val o = asObject(text) ?: return null
        if (parseApiError(text) != null) return null
        val teiler = jeEuro?.takeIf { it > 0 && it.isFinite() } ?: if (jeEuro == null) 1.0 else return null
        val p = o.numberFrom("c")?.takeIf { it > 0 } ?: return null
        val vor = o.numberFrom("pc")?.takeIf { it > 0 } ?: o.numberFrom("d")?.let { p - it }?.takeIf { it > 0 } ?: p
        val t = o.numberFrom("t")?.toLong()?.takeIf { it > 0 }
        fun e(x: Double) = x / teiler
        return Quote(
            symbol = symbol, name = Symbols.name(symbol), price = e(p), prevClose = e(vor),
            open = e(o.numberFrom("o")?.takeIf { it > 0 } ?: p), dayHigh = e(o.numberFrom("h")?.takeIf { it > 0 } ?: p),
            dayLow = e(o.numberFrom("l")?.takeIf { it > 0 } ?: p),
            nativeCurrency = if (jeEuro != null) "EUR" else WAEHRUNG, nativePrice = e(p), exchange = NAME,
            marketState = "UNKNOWN", updatedAt = jetzt, regularPrice = e(p), marketTime = t?.let { it * 1000L } ?: 0L,
        )
    }

    // Name and market capitalization from profile2 (marketCapitalization in millions); null on error or empty answer
    class Profil(val name: String, val marktwert: Double)

    fun parseEtfProfile(text: String): Profil? {
        val o = asObject(text) ?: return null
        if (parseApiError(text) != null) return null
        val name = o.text("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return Profil(name, (o.numberFrom("marketCapitalization")?.takeIf { it > 0 } ?: 0.0) * 1_000_000.0)
    }

    // 52-week range from metric (metric.52WeekHigh and 52WeekLow); null if one is missing
    class Spanne(val hoch: Double, val tief: Double)

    fun parseYearRange(text: String): Spanne? {
        val m = asObject(text)?.get("metric") as? JsonObject ?: return null
        val hoch = m.numberFrom("52WeekHigh")?.takeIf { it > 0 } ?: return null
        val tief = m.numberFrom("52WeekLow")?.takeIf { it > 0 } ?: return null
        return Spanne(hoch, tief)
    }

    // Price supplemented with name, market capitalization and yearly range, as far as known; values in trading currency
    fun supplement(q: Quote, profil: Profil?, spanne: Spanne?): Quote = q.copy(
        name = profil?.name ?: q.name,
        marketCap = profil?.marktwert ?: q.marketCap,
        weekHigh52 = spanne?.hoch?.let { maxOf(it, q.dayHigh) } ?: q.weekHigh52,
        weekLow52 = spanne?.tief?.let { minOf(it, q.dayLow.takeIf { l -> l > 0 } ?: it) } ?: q.weekLow52,
    )

    // Daily candles from stock/candle (fields s, t, o, h, l, c, v as lists), oldest first; null on error or another
    // form, empty with s = no_data
    fun parseCandles(text: String): List<Candle>? {
        val o = asObject(text) ?: return null
        if (parseApiError(text) != null) return null
        when (o.text("s")) {
            "no_data" -> return emptyList()
            "ok" -> {}
            else -> return null
        }
        fun listOfItems(k: String): List<Double?>? = (o[k] as? JsonArray)?.map { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { d -> d.isFinite() } }
        val t = listOfItems("t") ?: return null
        val c = listOfItems("c") ?: return null
        val op = listOfItems("o"); val h = listOfItems("h"); val l = listOfItems("l"); val v = listOfItems("v")
        return t.indices.mapNotNull { i ->
            val zeit = t[i]?.toLong()?.takeIf { it > 0 } ?: return@mapNotNull null
            val schluss = c.getOrNull(i)?.takeIf { it > 0 } ?: return@mapNotNull null
            Candle(zeit * 1000L, op?.getOrNull(i) ?: schluss, h?.getOrNull(i) ?: schluss, l?.getOrNull(i) ?: schluss, schluss, v?.getOrNull(i) ?: 0.0)
        }.sortedBy { it.t }
    }

    // Hits of the search (result with symbol, description, type): only US stocks and US ETFs without an exchange suffix in the
    // ticker. Many hits carry tickers of other exchanges (SIEMENS.BD); the plan does not deliver those.
    fun parseSearchHits(text: String): List<MarketApi.SearchHit> {
        val o = asObject(text) ?: return emptyList()
        val r = o["result"] as? JsonArray ?: return emptyList()
        return r.mapNotNull { e ->
            val d = e as? JsonObject ?: return@mapNotNull null
            val s = d.text("symbol")?.trim()?.takeIf { US_SUCHE.matches(it) } ?: return@mapNotNull null
            val art = when (d.text("type")?.trim()?.lowercase()) {
                "common stock" -> "EQUITY"
                "etp", "etf" -> "ETF"
                else -> return@mapNotNull null
            }
            MarketApi.SearchHit(s, d.text("description")?.trim()?.takeIf { it.isNotEmpty() } ?: s, art, "")
        }.distinctBy { it.symbol }.take(15)
    }

    // Days that a period of the app reaches back if the candles cover it completely; null for daily and weekly chart
    fun rangeInDays(range: String): Long? = TiingoKurse.rangeInDays(range)
}

// The source itself: silent without a key and for every ticker the free plan does not deliver. Per security one fetch
// of quote (30 seconds in memory), plus profile2 (7 days) and metric (1 day) if the quota still has ten fetches
// free. The fetches run one after another with the minimum interval of the group (Abrufkontingent.FINNHUB), if the quota
// is used up, the source does not answer. Candles exist only in paid plans: one attempt per key, no more after 403.
// Crypto in euros is converted with usdJeEuro (dollars per euro). Dividends and splits do not belong to
// this source.
class FinnhubQuelle(
    abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    schluessel: () -> String,
    kontingent: () -> Abrufkontingent? = { null },
    private val usdJeEuro: suspend () -> Double? = { null },
    uhr: () -> Long = System::currentTimeMillis,
) : RueckfallKern<List<Candle>>(abruf, schluessel, kontingent, uhr, Abrufkontingent.FINNHUB), KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = FinnhubKurse.WAEHRUNG

    private companion object {
        const val QUOTE_HALTEN_MS = 30_000L
        const val FEHLT_HALTEN_MS = 10 * 60_000L
        const val PROFIL_HALTEN_MS = 7 * 86_400_000L
        const val METRIK_HALTEN_MS = 86_400_000L
        // This many fetches must still be free in the quota for profile2 and metric to be queried
        const val ZUSATZ_RESERVE = 10L
    }

    private val schluesselDavor = schluessel
    private val quotes = HashMap<String, Eintrag<Quote?>>()
    private val profile = HashMap<String, Eintrag<FinnhubKurse.Profil?>>()
    private val metriken = HashMap<String, Eintrag<FinnhubKurse.Spanne?>>()
    @Volatile private var kerzenFest = false

    override fun headerOf(schluessel: String): Map<String, String> = FinnhubKurse.headerOf(schluessel)

    override fun discardStore() { quotes.clear(); profile.clear(); metriken.clear(); kerzenFest = false }

    // Applies only under the lock. Without an answer or without quota the entry stays empty and is not remembered.
    private suspend fun profileOf(t: String, s: String, jetzt: Long): FinnhubKurse.Profil? {
        profile[t]?.takeIf { jetzt - it.zeit < PROFIL_HALTEN_MS }?.let { return it.wert }
        val e = fetchOrGet(FinnhubKurse.profileUrl(t), s, ZUSATZ_RESERVE)
        val p = if (e.fest) null else e.text?.let(FinnhubKurse::parseEtfProfile)
        if (e.fest || e.text != null) profile[t] = Eintrag(jetzt, p)
        return p
    }

    private suspend fun spreadOf(t: String, s: String, jetzt: Long): FinnhubKurse.Spanne? {
        metriken[t]?.takeIf { jetzt - it.zeit < METRIK_HALTEN_MS }?.let { return it.wert }
        val e = fetchOrGet(FinnhubKurse.metricUrl(t), s, ZUSATZ_RESERVE)
        val m = if (e.fest) null else e.text?.let(FinnhubKurse::parseYearRange)
        if (e.fest || e.text != null) metriken[t] = Eintrag(jetzt, m)
        return m
    }

    private suspend fun quote(symbol: String, f: FinnhubKurse.Abbildung, jeEuro: Double?): Quote? = keyedSources { s ->
        val jetzt = uhr()
        quotes[symbol]?.takeIf { jetzt - it.zeit < (if (it.wert == null) FEHLT_HALTEN_MS else QUOTE_HALTEN_MS) }
            ?.let { return@keyedSources it.wert }
        val e = fetchOrGet(FinnhubKurse.quoteUrl(f.symbol), s)
        if (e.fest) { quotes[symbol] = Eintrag(jetzt, null); return@keyedSources null }
        val text = e.text ?: return@keyedSources null
        val q = FinnhubKurse.parseQuote(symbol, text, jetzt, jeEuro)
        if (q == null) { quotes[symbol] = Eintrag(jetzt, null); return@keyedSources null }
        val fertig = if (f.krypto) q else FinnhubKurse.supplement(q, profileOf(f.symbol, s, jetzt), spreadOf(f.symbol, s, jetzt))
        quotes[symbol] = Eintrag(jetzt, fertig)
        fertig
    }

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        if (schluesselDavor().isBlank()) return aus
        for (k in kennungen) {
            val f = FinnhubKurse.mapHoldings(k) ?: continue
            val jeEuro: Double? = if (f.euro) (usdJeEuro()?.takeIf { it > 0 && it.isFinite() } ?: continue) else null
            quote(k, f, jeEuro)?.let { aus[k] = it }
        }
        return aus
    }

    // Daily candles of a US security; null without a key, without a counterpart or after the plan has refused them
    private suspend fun dailySeries(symbol: String): List<Candle>? {
        val f = FinnhubKurse.mapHoldings(symbol)?.takeIf { !it.krypto } ?: return null
        if (kerzenFest) return null
        return daten(f.symbol) { s ->
            val bis = Math.floorDiv(uhr(), 1000L)
            val e = fetchOrGet(FinnhubKurse.candleUrl(f.symbol, bis - FinnhubKurse.VERLAUF_TAGE * 86_400L, bis), s)
            if (e.fest) { kerzenFest = true; emptyList() } else e.text?.let(FinnhubKurse::parseCandles)
        }
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        val tage = FinnhubKurse.rangeInDays(range)?.takeIf { interval in FinnhubKurse.ABSTAENDE } ?: return Series(emptyList())
        val ab = uhr() - tage * TAG
        return Series(MassiveKurse.densify(dailySeries(kennung).orEmpty().filter { it.t >= ab }, interval))
    }

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in FinnhubKurse.ABSTAENDE || bisMs < vonMs) return Series(emptyList())
        return Series(MassiveKurse.densify(dailySeries(kennung).orEmpty().filter { it.t in vonMs..bisMs }, interval))
    }

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    // Always asks; MarketApi.search calls it only if the main source has failed
    override suspend fun suche(text: String): List<MarketApi.SearchHit> {
        if (text.isBlank()) return emptyList()
        val treffer = keyedSources { s ->
            val e = fetchOrGet(FinnhubKurse.searchAddress(text), s)
            if (e.fest) null else e.text?.let(FinnhubKurse::parseSearchHits)
        }.orEmpty()
        treffer.forEach { Symbols.rememberAssetType(it.symbol, Symbols.assetTypeFromYahoo(it.type)) }
        return treffer
    }

    override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
}
