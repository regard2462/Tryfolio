package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.engine.Quellenbuendel
import app.tryfolio.i18n.KursRueckfallTexte
import app.tryfolio.market.KryptoFreiKurse.Anbieter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

// Fallback behind Yahoo without key: crypto (Kraken, Binance) and exchange rates (Frankfurter). The responses
// are short, self-written examples in the providers' format, without network fetch.
class Fassung081KryptoDevisenRueckfallTest {

    // Kraken needs the user's consent (terms: for own use only), the tests of this class assume that it has been given
    @Before fun beforeState() {
        app.tryfolio.engine.Quellenwahl.setConsents(app.tryfolio.engine.Quellenwahl.consentSources().map { it.schluessel }.toSet())
    }

    @After fun afterState() {
        app.tryfolio.engine.Quellenwahl.setConsents(emptySet())
    }

    @Test
    fun chainDoesNotAskKrakenWithoutConsent() = runBlocking {
        app.tryfolio.engine.Quellenwahl.setConsents(emptySet())
        val netz = Netz { 200 to krakenTicker }
        assertTrue(quelle(netz).pricesOf(listOf("BTC-USD")).isEmpty())
        assertEquals(0, netz.countOf("kraken"))
        // EUR pairs keep Binance
        val eur = Netz { if ("kraken" in it) 200 to krakenTicker else 200 to binanceTicker }
        assertEquals("Binance", quelle(eur).pricesOf(listOf("BTC-EUR")).getValue("BTC-EUR").exchange)
        assertEquals(0, eur.countOf("kraken"))
        // with consent the chain asks Kraken
        app.tryfolio.engine.Quellenwahl.recordConsent(app.tryfolio.engine.Quellenrang.Q.KRAKEN, true)
        val mit = Netz { 200 to krakenTicker }
        assertEquals("Kraken", quelle(mit).pricesOf(listOf("BTC-USD")).getValue("BTC-USD").exchange)
    }

    private val tag = 86_400_000L
    private val heute = MassiveKurse.dayFromIso("2026-11-14")!!
    private val jetzt = heute * tag + 12 * 3_600_000L

    // Clock that advances 1.5 seconds on every call, so that the minimum interval of the sources is always met
    private class Lauf(var t: Long) { fun nowValue(): Long { t += 1_500L; return t } }

    private val krakenTicker = """{"error":[],"result":{"XXBTZUSD":{"a":["64798.10000","1","1.000"],"b":["64798.00000","2","2.000"],"c":["64798.00000","0.00078864"],"v":["2792.9","3249.9"],"p":["64640.7","64697.7"],"t":[162615,195044],"l":["63840.00000","63840.00000"],"h":["65633.50000","65633.50000"],"o":"65314.60000"}}}"""
    private val krakenFehler = """{"error":["EQuery:Unknown asset pair"]}"""
    private val krakenLimit = """{"error":["EAPI:Rate limit exceeded"]}"""
    private val binanceTicker = """{"symbol":"BTCEUR","priceChange":"-56.99","lastPrice":"64860.01000000","prevClosePrice":"64917.0","openPrice":"64917.00000000","highPrice":"65696.16000000","lowPrice":"63905.01000000","volume":"20969.1"}"""
    private val krakenKerzen = """{"error":[],"result":{"XETHZEUR":[[1732579200,"3265.14","3306.03","3107.45","3168.01","3192.06","6605.67",44774],[1732665600,"3168.01","3487.18","3149.53","3460.57","3362.56","8987.73",34198]],"last":1732665600}}"""
    private val binanceKerzen = """[[1794700800000,"64150.01","66132.01","62006.00","65351.05","29231.16",1794787199999,"1884357980.75",7395485,"13224.04","853161645.97","0"],[1794787200000,"65351.05","65696.16","63905.01","64860.00","17645.97",1794873599999,"1141950468.27",3966700,"9062.31","586559363.25","0"]]"""

    // ---------------------------------------------------------------- Mapping and choice of the stage

    @Test
    fun symbolAssignment() {
        val btc = KryptoFreiKurse.pairOf("BTC-USD")!!
        assertEquals("BTC", btc.basis); assertEquals("USD", btc.gegen)
        assertEquals("XBTUSD", KryptoFreiKurse.productCode(Anbieter.KRAKEN, btc))
        assertEquals("BTCUSD", KryptoFreiKurse.productCode(Anbieter.BINANCE, btc))
        val doge = KryptoFreiKurse.pairOf("DOGE-EUR")!!
        assertEquals("XDGEUR", KryptoFreiKurse.productCode(Anbieter.KRAKEN, doge))
        assertEquals("DOGEEUR", KryptoFreiKurse.productCode(Anbieter.BINANCE, doge))
        assertEquals("ETHGBP", KryptoFreiKurse.productCode(Anbieter.KRAKEN, KryptoFreiKurse.pairOf("ETH-GBP")!!))
        for (s in listOf("AAPL", "BRK-B", "EURUSD=X", "^GSPC", "BTC-JPY", "BTC", "btc-usd", "SAP.DE")) assertNull(s, KryptoFreiKurse.pairOf(s))
    }

    @Test
    fun tierOrderWithoutBinanceInDollar() {
        assertEquals(listOf(Anbieter.KRAKEN), KryptoFreiKurse.sourceRank(KryptoFreiKurse.pairOf("BTC-USD")!!))
        assertEquals(listOf(Anbieter.KRAKEN, Anbieter.BINANCE), KryptoFreiKurse.sourceRank(KryptoFreiKurse.pairOf("ETH-EUR")!!))
        assertEquals(Anbieter.BINANCE, KryptoFreiKurse.providerFor("Binance"))
        assertNull(KryptoFreiKurse.providerFor("Coinbase"))
        assertNull(KryptoFreiKurse.providerFor("ECB"))
    }

    @Test
    fun intervalsPerProvider() {
        assertEquals("5", KryptoFreiKurse.gapOf(Anbieter.KRAKEN, "2m")!!.code)
        assertEquals("1440", KryptoFreiKurse.gapOf(Anbieter.KRAKEN, "1d")!!.code)
        assertEquals("10080", KryptoFreiKurse.gapOf(Anbieter.KRAKEN, "1wk")!!.code)
        assertEquals("1mo", KryptoFreiKurse.gapOf(Anbieter.KRAKEN, "1mo")!!.verdichten)
        assertNull(KryptoFreiKurse.gapOf(Anbieter.KRAKEN, "90m"))
        assertEquals("30m", KryptoFreiKurse.gapOf(Anbieter.BINANCE, "30m")!!.code)
        assertEquals("1w", KryptoFreiKurse.gapOf(Anbieter.BINANCE, "1wk")!!.code)
        assertEquals("1M", KryptoFreiKurse.gapOf(Anbieter.BINANCE, "1mo")!!.code)
        assertEquals(31L, KryptoFreiKurse.rangeInDays("1mo")); assertEquals(3_660L, KryptoFreiKurse.rangeInDays("10y")); assertNull(KryptoFreiKurse.rangeInDays("max"))
    }

    @Test
    fun urlsAndTimeFormat() {
        val btc = KryptoFreiKurse.pairOf("BTC-USD")!!
        assertEquals("https://api.kraken.com/0/public/Ticker?pair=XBTUSD", KryptoFreiKurse.quoteUrl(Anbieter.KRAKEN, btc))
        val eur = KryptoFreiKurse.pairOf("BTC-EUR")!!
        assertEquals("https://data-api.binance.vision/api/v3/ticker/24hr?symbol=BTCEUR", KryptoFreiKurse.quoteUrl(Anbieter.BINANCE, eur))
        val k = KryptoFreiKurse.candleUrl(Anbieter.KRAKEN, btc, KryptoFreiKurse.gapOf(Anbieter.KRAKEN, "1d")!!, 1_732_579_200_000L, jetzt)
        assertTrue(k, k.endsWith("interval=1440&since=1732579199"))
        val b = KryptoFreiKurse.candleUrl(Anbieter.BINANCE, eur, KryptoFreiKurse.gapOf(Anbieter.BINANCE, "1d")!!, 1_000L, 2_000L)
        assertTrue(b, b.endsWith("symbol=BTCEUR&interval=1d&startTime=1000&endTime=2000&limit=1000"))
    }

    @Test
    fun pagingAndTruncated() {
        val voll = List(1000) { Candle(it * 1000L, 1.0, 1.0, 1.0, 1.0) }
        assertEquals(999_001L, KryptoFreiKurse.nextPageStart(Anbieter.BINANCE, voll, 0L, 1000L))
        assertNull(KryptoFreiKurse.nextPageStart(Anbieter.BINANCE, voll.take(10), 0L, 1000L))
        assertNull(KryptoFreiKurse.nextPageStart(Anbieter.KRAKEN, List(720) { Candle(it * 1000L, 1.0, 1.0, 1.0, 1.0) }, 0L, 1000L))
        val spaet = listOf(Candle(100 * tag, 1.0, 1.0, 1.0, 1.0))
        assertTrue(KryptoFreiKurse.isTruncatedText(Anbieter.KRAKEN, spaet, true, 0L, tag))
        assertFalse(KryptoFreiKurse.isTruncatedText(Anbieter.KRAKEN, spaet, false, 0L, tag))
        assertFalse(KryptoFreiKurse.isTruncatedText(Anbieter.BINANCE, spaet, true, 0L, tag))
        assertFalse(KryptoFreiKurse.isTruncatedText(Anbieter.KRAKEN, listOf(Candle(tag, 1.0, 1.0, 1.0, 1.0)), true, 0L, tag))
    }

    @Test
    fun statusAndBlock() {
        assertEquals(429, KryptoFreiKurse.effectiveStatus(Anbieter.KRAKEN, 200, krakenLimit))
        assertEquals(200, KryptoFreiKurse.effectiveStatus(Anbieter.KRAKEN, 200, krakenTicker))
        assertEquals(200, KryptoFreiKurse.effectiveStatus(Anbieter.BINANCE, 200, krakenLimit))
        for (c in listOf(403, 418, 429, 451)) assertTrue(c.toString(), KryptoFreiKurse.isBlockingStatus(c))
        for (c in listOf(200, 400, 404, 500)) assertFalse(c.toString(), KryptoFreiKurse.isBlockingStatus(c))
    }

    // ---------------------------------------------------------------- Readers

    @Test
    fun pricesOfBothProviders() {
        val usd = KryptoFreiKurse.pairOf("BTC-USD")!!
        val k = KryptoFreiKurse.parseQuote(Anbieter.KRAKEN, usd, "BTC-USD", krakenTicker, jetzt)!!
        assertEquals(64798.0, k.price, 1e-9); assertEquals(65314.6, k.prevClose, 1e-9)
        assertEquals(65633.5, k.dayHigh, 1e-9); assertEquals(63840.0, k.dayLow, 1e-9)
        assertEquals("Kraken", k.exchange); assertEquals("USD", k.nativeCurrency); assertEquals("REGULAR", k.marketState)
        val b = KryptoFreiKurse.parseQuote(Anbieter.BINANCE, KryptoFreiKurse.pairOf("BTC-EUR")!!, "BTC-EUR", binanceTicker, jetzt)!!
        assertEquals(64860.01, b.price, 1e-9); assertEquals(64917.0, b.prevClose, 1e-9)
        assertEquals("EUR", b.nativeCurrency); assertEquals("Binance", b.exchange)
        assertNull(KryptoFreiKurse.parseQuote(Anbieter.KRAKEN, usd, "BTC-USD", krakenFehler, jetzt))
        assertNull(KryptoFreiKurse.parseQuote(Anbieter.BINANCE, usd, "BTC-USD", """{"code":-1121,"msg":"Invalid symbol."}""", jetzt))
        assertNull(KryptoFreiKurse.parseQuote(Anbieter.KRAKEN, usd, "BTC-USD", "<html>", jetzt))
    }

    @Test
    fun candlesOfBothProviders() {
        val k = KryptoFreiKurse.parseCandles(Anbieter.KRAKEN, krakenKerzen)!!
        assertEquals(2, k.size); assertEquals(1_732_579_200_000L, k[0].t)
        assertEquals(3265.14, k[0].open, 1e-9); assertEquals(3306.03, k[0].high, 1e-9); assertEquals(3107.45, k[0].low, 1e-9)
        assertEquals(3168.01, k[0].close, 1e-9); assertEquals(6605.67, k[0].volume, 1e-9)
        val b = KryptoFreiKurse.parseCandles(Anbieter.BINANCE, binanceKerzen)!!
        assertEquals(2, b.size); assertEquals(1_794_700_800_000L, b[0].t); assertEquals(65351.05, b[0].close, 1e-9); assertEquals(62006.0, b[0].low, 1e-9)
        assertNull(KryptoFreiKurse.parseCandles(Anbieter.KRAKEN, krakenFehler))
        assertNull(KryptoFreiKurse.parseCandles(Anbieter.BINANCE, "kein json"))
        assertTrue(KryptoFreiKurse.parseCandles(Anbieter.BINANCE, "[]")!!.isEmpty())
    }

    // ---------------------------------------------------------------- Stages and chain

    private fun krakenDays(n: Int): String {
        val ende = Math.floorDiv(jetzt, tag)
        return (n - 1 downTo 0).joinToString(",", "{\"error\":[],\"result\":{\"XXBTZUSD\":[", "],\"last\":1}}") { i ->
            "[${(ende - i) * 86_400L},\"10\",\"12\",\"9\",\"11\",\"10\",\"5\",1]"
        }
    }

    private class Netz(val antworten: (String) -> Pair<Int, String>) {
        val adressen = ArrayList<String>()
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, _ ->
            adressen += a
            val r = antworten(a)
            MarketApi.Antwort(r.first, r.second)
        }
        fun countOf(teil: String) = adressen.count { teil in it }
    }

    private fun quelle(netz: Netz, lauf: Lauf = Lauf(jetzt)) =
        KryptoFreiQuelle(Anbieter.values().map { KryptoFreiStufe(it, netz.abruf, { null }, lauf::nowValue) }, lauf::nowValue)

    @Test
    fun krakenAnswersAndBinanceStaysUntouched() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenTicker else 200 to binanceTicker }
        val q = quelle(netz).pricesOf(listOf("BTC-USD", "AAPL", "EURUSD=X"))
        assertEquals(setOf("BTC-USD"), q.keys)
        assertEquals("Kraken", q.getValue("BTC-USD").exchange)
        assertEquals(1, netz.adressen.size)
    }

    @Test
    fun unknownPairOnKrakenThenBinance() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenFehler else 200 to binanceTicker }
        val q = quelle(netz).pricesOf(listOf("BTC-EUR"))
        assertEquals("Binance", q.getValue("BTC-EUR").exchange)
        assertEquals(1, netz.countOf("kraken")); assertEquals(1, netz.countOf("binance"))
        // A dollar pair has no stage left behind Kraken
        assertTrue(quelle(netz).pricesOf(listOf("BTC-USD")).isEmpty())
    }

    @Test
    fun tierBlockAppliesForSession() = runBlocking {
        val netz = Netz { if ("kraken" in it) 429 to "" else 200 to binanceTicker }
        val quelle = quelle(netz)
        assertEquals("Binance", quelle.pricesOf(listOf("BTC-EUR")).getValue("BTC-EUR").exchange)
        assertEquals("Binance", quelle.pricesOf(listOf("ETH-EUR")).getValue("ETH-EUR").exchange)
        assertEquals(1, netz.countOf("kraken"))
    }

    @Test
    fun krakenBodyRateLimitCountsAsBlock() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenLimit else 200 to binanceTicker }
        val quelle = quelle(netz)
        quelle.pricesOf(listOf("BTC-USD")); quelle.pricesOf(listOf("ETH-USD"))
        assertEquals(1, netz.countOf("kraken"))
    }

    @Test
    fun binanceOnlyWithoutDollarPair() = runBlocking {
        val netz = Netz { if ("binance" in it) 200 to binanceTicker else 403 to "" }
        val usd = quelle(netz).pricesOf(listOf("BTC-USD"))
        assertTrue(usd.isEmpty()); assertEquals(0, netz.countOf("binance"))
        val eur = quelle(netz).pricesOf(listOf("BTC-EUR"))
        assertEquals("Binance", eur.getValue("BTC-EUR").exchange)
        assertEquals(1, netz.countOf("binance.vision/api/v3/ticker/24hr?symbol=BTCEUR"))
    }

    @Test
    fun candlesFromKraken() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenDays(40) else 404 to "" }
        val s = quelle(netz).candlesFor("BTC-USD", "1mo", "1d")
        assertEquals(32, s.candles.size)
        assertEquals(1, netz.adressen.size)
        assertTrue(netz.adressen[0], netz.adressen[0].contains("pair=XBTUSD&interval=1440&since="))
    }

    @Test
    fun truncatedHistoryGoesToNextTier() = runBlocking {
        // Kraken delivers 720 daily candles, ten years are requested: the start is missing, Binance (euro pair) takes over
        val netz = Netz {
            when {
                "kraken" in it -> 200 to krakenDays(720)
                else -> 200 to "[[${heute * tag},\"1\",\"2\",\"0.5\",\"1.5\",\"3\"]]"
            }
        }
        val s = quelle(netz).candlesInRange("BTC-EUR", jetzt - 3_660 * tag, jetzt, "1d")
        assertEquals(1, s.candles.size)
        assertEquals(1, netz.countOf("kraken")); assertEquals(1, netz.countOf("binance.vision/api/v3/klines?symbol=BTCEUR"))
        val frei = Netz { if ("kraken" in it) 200 to krakenDays(720) else 404 to "" }
        assertTrue(quelle(frei).candlesInRange("BTC-USD", jetzt - 3_660 * tag, jetzt, "1d").candles.isEmpty())
        // a period within the 720 candles is enough
        val ok = Netz { if ("kraken" in it) 200 to krakenDays(720) else 404 to "" }
        assertEquals(365, quelle(ok).candlesInRange("BTC-USD", jetzt - 364 * tag, jetzt, "1d").candles.size)
    }

    @Test
    fun tooManyPagesGiveNoPartialHistory() = runBlocking {
        val voll = (0 until 1000).joinToString(",", "[", "]") { "[${it * 86_400_000L},\"1\",\"2\",\"0.5\",\"1.5\",\"3\"]" }
        val netz = Netz { if ("binance" in it) 200 to voll else 404 to "" }
        val s = quelle(netz).candlesFor("ETH-EUR", "10y", "1d")
        assertTrue(s.candles.isEmpty())
        assertEquals(Anbieter.BINANCE.maxSeiten, netz.countOf("klines"))
    }

    @Test
    fun twoMinuteCandlesComeAsFiveMinutes() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenDays(3) else 404 to "" }
        quelle(netz).candlesFor("BTC-USD", "1d", "2m")
        assertTrue(netz.adressen[0], netz.adressen[0].contains("interval=5&"))
    }

    @Test
    fun cacheSavesFetches() = runBlocking {
        val netz = Netz { 200 to krakenTicker }
        val q = quelle(netz)
        q.pricesOf(listOf("BTC-USD")); q.pricesOf(listOf("BTC-USD"))
        assertEquals(1, netz.adressen.size)
    }

    // ---------------------------------------------------------------- Frankfurter

    private val reihe = """{"amount":1.0,"base":"EUR","start_date":"2026-11-05","end_date":"2026-11-13","rates":{"2026-11-05":{"JPY":177.85,"USD":1.1224},"2026-11-06":{"JPY":176.77,"USD":1.1165},"2026-11-09":{"JPY":176.79,"USD":1.1193},"2026-11-10":{"JPY":177.38,"USD":1.1214},"2026-11-11":{"JPY":177.18,"USD":1.1127},"2026-11-12":{"JPY":176.96,"USD":1.1081},"2026-11-13":{"JPY":176.83,"USD":1.1052}}}"""
    private val einTag = """{"amount":1.0,"base":"EUR","date":"2026-11-13","rates":{"USD":1.1052,"JPY":176.83}}"""

    @Test
    fun frankfurterParser() {
        val r = FrankfurterKurse.readFrom(reihe)!!
        assertEquals(7, r.size)
        assertEquals(1.1052, r.getValue(MassiveKurse.dayFromIso("2026-11-13")!!).getValue("USD"), 1e-9)
        val e = FrankfurterKurse.readFrom(einTag)!!
        assertEquals(setOf(MassiveKurse.dayFromIso("2026-11-13")!!), e.keys)
        assertEquals(176.83, e.values.single().getValue("JPY"), 1e-9)
        assertNull(FrankfurterKurse.readFrom("""{"message":"not found"}"""))
        assertNull(FrankfurterKurse.readFrom("kein json"))
        assertTrue(FrankfurterKurse.readFrom("""{"rates":{}}""")!!.isEmpty())
    }

    @Test
    fun frankfurterRateAndPreviousDay() {
        val r = FrankfurterKurse.readFrom(reihe)!!
        val eurusd = FrankfurterKurse.quote("EURUSD=X", r, jetzt)!!
        assertEquals(1.1052, eurusd.price, 1e-9); assertEquals(1.1081, eurusd.prevClose, 1e-9)
        assertEquals("Frankfurter", eurusd.exchange); assertEquals("CLOSED", eurusd.marketState); assertEquals("USD", eurusd.nativeCurrency)
        assertEquals(MassiveKurse.dayFromIso("2026-11-13")!! * tag + 13 * 3_600_000L + 15 * 60_000L, eurusd.marketTime)
        val usdjpy = FrankfurterKurse.quote("USDJPY=X", r, jetzt)!!
        assertEquals(176.83 / 1.1052, usdjpy.price, 1e-9); assertEquals(176.96 / 1.1081, usdjpy.prevClose, 1e-9)
        val euro = FrankfurterKurse.quote("USDEUR=X", r, jetzt)!!
        assertEquals(1.0 / 1.1052, euro.price, 1e-9)
        assertNull(FrankfurterKurse.quote("EURXXX=X", r, jetzt))
        assertNull(FrankfurterKurse.quote("EUREUR=X", r, jetzt))
        assertNull(FrankfurterKurse.quote("AAPL", r, jetzt))
        assertEquals(setOf("USD", "JPY"), FrankfurterKurse.exchangeRates(r).keys)
    }

    @Test
    fun frankfurterCandleSectionsAndUrls() {
        val r = FrankfurterKurse.readFrom(reihe)!!
        val k = FrankfurterKurse.candlesFor("EURUSD=X", r)
        assertEquals(7, k.size); assertEquals(1.1224, k[0].close, 1e-9); assertEquals(k[0].close, k[0].high, 0.0)
        assertTrue(k.zipWithNext().all { (a, b) -> a.t < b.t })
        assertEquals(2, MassiveKurse.densify(k, "1wk").size)
        assertEquals(1, MassiveKurse.densify(k, "1mo").size)
        assertEquals(listOf("USD"), FrankfurterKurse.currencyShares("EURUSD=X"))
        assertEquals(listOf("USD", "JPY"), FrankfurterKurse.currencyShares("USDJPY=X"))
        assertEquals(listOf("USD"), FrankfurterKurse.currencyShares("USDEUR=X"))
        assertTrue(FrankfurterKurse.currencyShares("BTC-USD").isEmpty())
        assertEquals("https://api.frankfurter.dev/v1/2026-11-02..?base=EUR", FrankfurterKurse.rateTableUrl(MassiveKurse.dayFromIso("2026-11-02")!!))
        assertEquals("https://api.frankfurter.dev/v1/2026-11-02..2026-11-13?base=EUR&symbols=USD,JPY",
            FrankfurterKurse.rateSeriesUrl(MassiveKurse.dayFromIso("2026-11-02")!!, MassiveKurse.dayFromIso("2026-11-13")!!, listOf("USD", "JPY")))
        assertEquals(listOf(0L to 729L, 730L to 1459L, 1460L to 1500L), FrankfurterKurse.comexSections(0L, 1500L))
        assertTrue(FrankfurterKurse.comexSections(5L, 4L).isEmpty())
    }

    private fun frankfurter(netz: Netz) = FrankfurterQuelle(netz.abruf, { null }, Lauf(jetzt)::nowValue)

    @Test
    fun frankfurterSourceQuotesCandlesExchangeRates() = runBlocking {
        val netz = Netz { 200 to reihe }
        val q = frankfurter(netz)
        val k = q.pricesOf(listOf("EURUSD=X", "AAPL", "BTC-USD"))
        assertEquals(setOf("EURUSD=X"), k.keys)
        assertEquals(1.1052, k.getValue("EURUSD=X").price, 1e-9)
        assertEquals(1, netz.adressen.size)
        assertEquals(setOf("USD", "JPY"), q.exchangeRates().keys)
        assertEquals(1, netz.adressen.size)
        val s = q.candlesFor("EURUSD=X", "1mo", "1d")
        assertEquals(7, s.candles.size)
        assertEquals(2, netz.adressen.size)
        assertTrue(netz.adressen[1], netz.adressen[1].endsWith("?base=EUR&symbols=USD"))
        assertEquals(2, q.candlesFor("EURUSD=X", "1mo", "1wk").candles.size)
        assertTrue(q.candlesFor("EURUSD=X", "1d", "2m").candles.isEmpty())
        assertTrue(q.candlesFor("AAPL", "1mo", "1d").candles.isEmpty())
        assertTrue(q.candlesInRange("EURUSD=X", jetzt - 20 * tag, jetzt, "1d").candles.isNotEmpty())
    }

    @Test
    fun frankfurterTenYearsInSections() = runBlocking {
        val netz = Netz { 200 to reihe }
        val s = frankfurter(netz).candlesFor("EURUSD=X", "10y", "1d")
        assertEquals(6, netz.adressen.size)
        assertEquals(7, s.candles.size)
        val zuLang = Netz { 200 to reihe }
        assertTrue(frankfurter(zuLang).candlesInRange("EURUSD=X", 0L, jetzt, "1d").candles.isEmpty())
        assertEquals(0, zuLang.adressen.size)
    }

    @Test
    fun frankfurterBlockAndErrors() = runBlocking {
        val gesperrt = Netz { 429 to "" }
        val q = frankfurter(gesperrt)
        assertTrue(q.pricesOf(listOf("EURUSD=X")).isEmpty())
        assertTrue(q.candlesFor("EURUSD=X", "1y", "1d").candles.isEmpty())
        assertTrue(q.gesperrt)
        assertEquals(1, gesperrt.adressen.size)
        val unbekannt = Netz { 404 to """{"message":"not found"}""" }
        assertTrue(frankfurter(unbekannt).pricesOf(listOf("EURUSD=X")).isEmpty())
    }

    @Test
    fun frankfurterChainedWithEcb() = runBlocking {
        // ECB without response, Frankfurter steps in
        val ezb = EzbQuelle({ _, _ -> MarketApi.Antwort(500, null) }, uhr = Lauf(jetzt)::nowValue)
        val netz = Netz { 200 to reihe }
        val kette = KursQuellenKette(listOf(ezb, frankfurter(netz)))
        assertEquals("Frankfurter", kette.pricesOf(listOf("EURUSD=X")).getValue("EURUSD=X").exchange)
        assertEquals(7, kette.candlesFor("EURUSD=X", "1mo", "1d").candles.size)
    }

    // ---------------------------------------------------------------- Index and texts

    @Test
    fun sourceDirectoryListsHosts() {
        for (h in listOf("api.kraken.com", "data-api.binance.vision", "api.frankfurter.dev")) {
            assertEquals(h, "kursfrei", Quellenbuendel.sourceForHost(h))
        }
        val art = Quellenbuendel.ARTEN.single { it.id == "kursfrei" }
        assertTrue(art.bedingungen.all { it.startsWith("https://") })
        assertFalse(art.ersatzSchluessel)
    }

    @Test
    fun quotaRules() {
        for (g in listOf(Abrufkontingent.KRAKEN, Abrufkontingent.BINANCE, Abrufkontingent.FRANKFURTER)) {
            val r = Abrufkontingent.REGELN.getValue(g)
            assertTrue(g, r.abstandMs >= 300L && r.grenzen.size == 2)
        }
        assertEquals(Anbieter.values().map { it.gruppe }.toSet(), setOf(Abrufkontingent.KRAKEN, Abrufkontingent.BINANCE))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(KursRueckfallTexte.keyOf(true), KursRueckfallTexte.keyOf(false))
        for (deutsch in listOf(true, false)) {
            for (a in Anbieter.values()) assertEquals(a.anzeige, KursRueckfallTexte.text(deutsch, "name." + a.anzeige.lowercase()))
            assertTrue(KursRueckfallTexte.text(deutsch, "name.frankfurter").startsWith(FrankfurterKurse.NAME))
            val z = KursRueckfallTexte.text(deutsch, "zweck.frei")
            assertTrue(z.isNotBlank() && !z.contains('–') && !z.contains('—'))
        }
        assertNotNull(KursRueckfallTexte.text(true, "zweck.frei"))
    }
}
