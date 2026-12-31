package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Finnhub as fallback behind Yahoo and the ECB reference rates for exchange rates. The quote responses and the
// error response are from 14.11.2026 (test key), the ECB rows are real rows of the series EXR from the same day
// (columns shortened to the fields present); profile, metrics, search and candles are built following the documentation
// with set values.
class Fassung080FinnhubKurseTest {
    // 13.11.2026, 22:00 UTC; t of the sample response is one hour before
    private val jetzt = 1_794_607_200_000L

    private val aapl = """{"c":356.27,"d":1.39,"dp":0.3917,"h":360.83,"l":355.75,"o":357.96,"pc":354.88,"t":1794603600}"""
    private val btc = """{"c":119000.5,"d":-500.25,"dp":-0.4186,"h":120100.0,"l":118000.0,"o":119500.0,"pc":119500.75,"t":1794607100}"""
    private val verboten = """{"error":"You don't have access to this resource."}"""
    private val unbekannt = """{"c":0,"d":null,"dp":null,"h":0,"l":0,"o":0,"pc":0,"t":0}"""
    private val profil = """{"country":"US","currency":"USD","exchange":"NASDAQ NMS - GLOBAL MARKET","finnhubIndustry":"Technology","marketCapitalization":3450000.5,"name":"Apple Inc","ticker":"AAPL"}"""
    private val metrik = """{"metric":{"10DayAverageTradingVolume":48.2,"52WeekHigh":372.5,"52WeekLow":201.3},"metricType":"all","symbol":"AAPL"}"""
    private val suche = """{"count":6,"result":[
        {"description":"APPLE INC","displaySymbol":"AAPL","symbol":"AAPL","type":"Common Stock"},
        {"description":"APPLE INC","displaySymbol":"AAPL.SW","symbol":"AAPL.SW","type":"Common Stock"},
        {"description":"SIEMENS AG","displaySymbol":"SIEMENS.BD","symbol":"SIEMENS.BD","type":"Common Stock"},
        {"description":"SPDR S&P 500 ETF TRUST","displaySymbol":"SPY","symbol":"SPY","type":"ETP"},
        {"description":"APPLE WARRANT","displaySymbol":"AAPLW","symbol":"AAPLW","type":"Right"},
        {"description":"APPLE INC","displaySymbol":"AAPL","symbol":"AAPL","type":"Common Stock"}]}"""
    private val kerzen = """{"c":[231.6,234.0],"h":[232.0,235.1],"l":[229.9,231.2],"o":[230.0,231.5],"s":"ok","t":[1794528000,1794614400],"v":[40000000,41000000]}"""

    // Provider in the test: answers depending on the path of the address; remembers addresses and headers
    private class Netz {
        var quote: Pair<Int, String> = 200 to ""
        var profil: Pair<Int, String> = 200 to ""
        var metrik: Pair<Int, String> = 200 to ""
        var suche: Pair<Int, String> = 200 to ""
        var kerzen: Pair<Int, String> = 403 to """{"error":"You don't have access to this resource."}"""
        val adressen = ArrayList<String>()
        val koepfe = ArrayList<Map<String, String>>()
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, k ->
            adressen += a; koepfe += k
            val r = when {
                "/quote?" in a -> quote
                "/stock/profile2?" in a -> profil
                "/stock/metric?" in a -> metrik
                "/search?" in a -> suche
                "/stock/candle?" in a -> kerzen
                else -> 404 to ""
            }
            MarketApi.Antwort(r.first, r.second)
        }
        fun countOf(teil: String) = adressen.count { teil in it }
    }

    // Main source of the chain in the test: delivers or stays empty
    private class Haupt(var liefert: Boolean) : KursQuelle {
        override val praefix = ""
        override val waehrung = ""
        override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> =
            if (liefert) kennungen.associateWith { Quote(it, name = "haupt", price = 1.0) } else emptyMap()
        override suspend fun candlesFor(kennung: String, range: String, interval: String): Series = Series(emptyList())
        override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series = Series(emptyList())
        override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
        override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
    }

    // Clock in the test: every reading is 300 milliseconds later, so that the minimum interval of the Finnhub group never waits
    private fun clockText(): () -> Long { var t = jetzt; return { t += 300L; t } }

    private fun networkOf(): Netz = Netz().also { it.quote = 200 to aapl; it.profil = 200 to profil; it.metrik = 200 to metrik; it.suche = 200 to suche }

    @Test
    fun symbolMapping() {
        assertEquals("AAPL", FinnhubKurse.mapHoldings("AAPL")!!.symbol)
        assertEquals("BRK.B", FinnhubKurse.mapHoldings("BRK-B")!!.symbol)
        assertEquals("SPY", FinnhubKurse.mapHoldings("SPY")!!.symbol)
        val usd = FinnhubKurse.mapHoldings("BTC-USD")!!
        assertEquals("BINANCE:BTCUSDT", usd.symbol)
        assertTrue(usd.krypto)
        assertFalse(usd.euro)
        val eur = FinnhubKurse.mapHoldings("BTC-EUR")!!
        assertEquals("BINANCE:BTCUSDT", eur.symbol)
        assertTrue(eur.euro)
        for (s in listOf("SAP.DE", "^GSPC", "EURUSD=X", "GC=F", "MOEX:GAZP", "7203.T", "aapl", "", "ABCDEF", "BTC-GBP", "BT-A.L")) {
            assertNull(s, FinnhubKurse.mapHoldings(s))
        }
    }

    @Test
    fun urlsWithoutKey() {
        assertEquals("https://finnhub.io/api/v1/quote?symbol=AAPL", FinnhubKurse.quoteUrl("AAPL"))
        assertEquals("https://finnhub.io/api/v1/quote?symbol=BINANCE:BTCUSDT", FinnhubKurse.quoteUrl("BINANCE:BTCUSDT"))
        assertEquals("https://finnhub.io/api/v1/stock/profile2?symbol=AAPL", FinnhubKurse.profileUrl("AAPL"))
        assertEquals("https://finnhub.io/api/v1/stock/metric?symbol=AAPL&metric=all", FinnhubKurse.metricUrl("AAPL"))
        assertEquals("https://finnhub.io/api/v1/search?q=apple+inc", FinnhubKurse.searchAddress(" apple inc "))
        assertEquals(mapOf("X-Finnhub-Token" to "geheim"), FinnhubKurse.headerOf("geheim"))
        // All Finnhub fetches of the app: no key in the address
        val tag = java.time.LocalDate.of(2026, 11, 13)
        assertFalse(IpoKalender.finnhubIpoUrl(tag, tag).contains("token"))
        assertFalse(Quartalszahlen.finnhubIpoUrl(tag, tag).contains("token"))
        assertFalse(NachrichtenApis.finnhubNewsUrl("general").contains("token"))
        val q = Rss.keyedSources("", "geheim", "")
        assertEquals(4, q.size)
        for (x in q) {
            assertFalse(x.adresse.contains("geheim"))
            assertFalse(x.toString().contains("geheim"))
            assertEquals(mapOf("X-Finnhub-Token" to "geheim"), x.kopf)
        }
    }

    @Test
    fun quoteParser() {
        val q = FinnhubKurse.parseQuote("AAPL", aapl, jetzt)!!
        assertEquals(356.27, q.price, 1e-9)
        assertEquals(354.88, q.prevClose, 1e-9)
        assertEquals(357.96, q.open, 1e-9)
        assertEquals(360.83, q.dayHigh, 1e-9)
        assertEquals(355.75, q.dayLow, 1e-9)
        assertEquals(1.39, q.change, 1e-9)
        assertEquals(0.3917, q.changePct, 1e-3)
        assertEquals(1_794_603_600_000L, q.marketTime)
        assertEquals("USD", q.nativeCurrency)
        assertEquals(FinnhubKurse.NAME, q.exchange)
        // Crypto in euros: dollars per euro
        val e = FinnhubKurse.parseQuote("BTC-EUR", btc, jetzt, 1.25)!!
        assertEquals(119000.5 / 1.25, e.price, 1e-6)
        assertEquals(119500.75 / 1.25, e.prevClose, 1e-6)
        assertEquals("EUR", e.nativeCurrency)
        assertNull(FinnhubKurse.parseQuote("BTC-EUR", btc, jetzt, 0.0))
        // Error response (403), unknown security with zeros, other
        assertNull(FinnhubKurse.parseQuote("SAP.DE", verboten, jetzt))
        assertNull(FinnhubKurse.parseQuote("XYZ", unbekannt, jetzt))
        assertNull(FinnhubKurse.parseQuote("AAPL", "<html>", jetzt))
        assertNull(FinnhubKurse.parseQuote("AAPL", "[]", jetzt))
    }

    @Test
    fun errorParser() {
        assertEquals("You don't have access to this resource.", FinnhubKurse.parseApiError(verboten))
        assertNull(FinnhubKurse.parseApiError(aapl))
        assertNull(FinnhubKurse.parseApiError("<html>"))
        assertNull(FinnhubKurse.parseApiError(null))
    }

    @Test
    fun profileAndMetricsSupplementPrice() {
        val p = FinnhubKurse.parseEtfProfile(profil)!!
        assertEquals("Apple Inc", p.name)
        assertEquals(3_450_000.5e6, p.marktwert, 1.0)
        assertNull(FinnhubKurse.parseEtfProfile("{}"))
        assertNull(FinnhubKurse.parseEtfProfile(verboten))
        val s = FinnhubKurse.parseYearRange(metrik)!!
        assertEquals(372.5, s.hoch, 1e-9)
        assertEquals(201.3, s.tief, 1e-9)
        assertNull(FinnhubKurse.parseYearRange("""{"metric":{},"metricType":"all"}"""))
        assertNull(FinnhubKurse.parseYearRange(verboten))
        val q = FinnhubKurse.supplement(FinnhubKurse.parseQuote("AAPL", aapl, jetzt)!!, p, s)
        assertEquals("Apple Inc", q.name)
        assertEquals(3_450_000.5e6, q.marketCap, 1.0)
        assertEquals(372.5, q.weekHigh52, 1e-9)
        assertEquals(201.3, q.weekLow52, 1e-9)
        // Without data the price stays as it is
        val roh = FinnhubKurse.parseQuote("AAPL", aapl, jetzt)!!
        assertEquals(roh, FinnhubKurse.supplement(roh, null, null))
    }

    @Test
    fun searchFilter() {
        val t = FinnhubKurse.parseSearchHits(suche)
        assertEquals(listOf("AAPL", "SPY"), t.map { it.symbol })
        assertEquals(listOf("EQUITY", "ETF"), t.map { it.type })
        assertEquals("APPLE INC", t[0].name)
        assertTrue(FinnhubKurse.parseSearchHits(verboten).isEmpty())
        assertTrue(FinnhubKurse.parseSearchHits("<html>").isEmpty())
    }

    @Test
    fun candleParser() {
        val k = FinnhubKurse.parseCandles(kerzen)!!
        assertEquals(2, k.size)
        assertEquals(1_794_528_000_000L, k[0].t)
        assertEquals(231.6, k[0].close, 1e-9)
        assertEquals(41_000_000.0, k[1].volume, 1e-9)
        assertEquals(emptyList<Any>(), FinnhubKurse.parseCandles("""{"s":"no_data"}"""))
        assertNull(FinnhubKurse.parseCandles(verboten))
        assertNull(FinnhubKurse.parseCandles("<html>"))
    }

    @Test
    fun chainFinnhubWhenMainSourceEmpty() = runBlocking {
        val n = networkOf()
        val haupt = Haupt(true)
        val finnhub = FinnhubQuelle(n.abruf, { " geheim " }, uhr = clockText())
        val kette = KursQuellenKette(listOf(haupt, finnhub))
        // Yahoo delivers: no fetch at Finnhub
        assertEquals("haupt", kette.pricesOf(listOf("AAPL")).getValue("AAPL").name)
        assertEquals(0, n.adressen.size)
        // Yahoo stays empty: Finnhub answers with price, name, market capitalization and yearly range
        haupt.liefert = false
        val q = kette.pricesOf(listOf("AAPL")).getValue("AAPL")
        assertEquals(1, kette.zuletztAntwortete)
        assertEquals(356.27, q.price, 1e-9)
        assertEquals("Apple Inc", q.name)
        assertEquals(372.5, q.weekHigh52, 1e-9)
        assertEquals(3, n.adressen.size)
        // The key is only in the header
        assertTrue(n.adressen.none { it.contains("geheim") })
        assertTrue(n.koepfe.all { it == mapOf("X-Finnhub-Token" to "geheim") })
        // Cache: price 30 seconds, name and range stay longer
        kette.pricesOf(listOf("AAPL"))
        assertEquals(3, n.adressen.size)
        assertNull(finnhub.meldung)
    }

    @Test
    fun onlyWhatThePlanDelivers() = runBlocking {
        val n = networkOf()
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, uhr = clockText())
        for (s in listOf("SAP.DE", "^GSPC", "EURUSD=X", "GC=F", "MOEX:GAZP")) assertTrue(s, finnhub.pricesOf(listOf(s)).isEmpty())
        assertEquals(0, n.adressen.size)
        // Candles, dividends, splits: empty without fetch where they never exist
        assertTrue(finnhub.dividendsOf("AAPL").isEmpty())
        assertTrue(finnhub.splits("AAPL").isEmpty())
        assertTrue(finnhub.candlesFor("BTC-USD", "1y", "1d").candles.isEmpty())
        assertTrue(finnhub.candlesFor("AAPL", "1d", "2m").candles.isEmpty())
        assertEquals(0, n.adressen.size)
        // Without a key nothing asks
        val stumm = FinnhubQuelle(n.abruf, { "" }, uhr = clockText())
        assertTrue(stumm.pricesOf(listOf("AAPL")).isEmpty())
        assertTrue(stumm.suche("apple").isEmpty())
        assertEquals(0, n.adressen.size)
    }

    @Test
    fun cryptoInUsdAndEuro() = runBlocking {
        val n = networkOf()
        n.quote = 200 to btc
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, usdJeEuro = { 1.25 }, uhr = clockText())
        val aus = finnhub.pricesOf(listOf("BTC-USD", "BTC-EUR"))
        assertEquals(119000.5, aus.getValue("BTC-USD").price, 1e-6)
        assertEquals("USD", aus.getValue("BTC-USD").nativeCurrency)
        assertEquals(119000.5 / 1.25, aus.getValue("BTC-EUR").price, 1e-6)
        assertEquals("EUR", aus.getValue("BTC-EUR").nativeCurrency)
        // Crypto has neither profile nor metrics: only price fetches
        assertEquals(2, n.adressen.size)
        assertTrue(n.adressen.all { "symbol=BINANCE:BTCUSDT" in it })
        // Without euro rate BTC-EUR is dropped
        val ohne = FinnhubQuelle(n.abruf, { "geheim" }, usdJeEuro = { null }, uhr = clockText())
        assertEquals(listOf("BTC-USD"), ohne.pricesOf(listOf("BTC-USD", "BTC-EUR")).keys.toList())
    }

    @Test
    fun forbiddenUnknownAndQuota() = runBlocking {
        val n = networkOf()
        n.quote = 403 to verboten
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, uhr = clockText())
        assertTrue(finnhub.pricesOf(listOf("ABC")).isEmpty())
        assertTrue(finnhub.pricesOf(listOf("ABC")).isEmpty())
        // 403 means unknown to the plan: no second fetch, no message
        assertEquals(1, n.adressen.size)
        assertNull(finnhub.meldung)
        // Rejected key: message, no second attempt
        val n2 = networkOf()
        n2.quote = 401 to """{"error":"Invalid API key"}"""
        val f2 = FinnhubQuelle(n2.abruf, { "falsch" }, uhr = clockText())
        assertTrue(f2.pricesOf(listOf("AAPL")).isEmpty())
        assertEquals(NewsRepository.SCHLUESSEL, f2.meldung)
        f2.pricesOf(listOf("MSFT"))
        assertEquals(1, n2.adressen.size)
        // Provider's limit: pause
        val n3 = networkOf()
        n3.quote = 429 to """{"error":"API limit reached."}"""
        val f3 = FinnhubQuelle(n3.abruf, { "geheim" }, uhr = clockText())
        assertTrue(f3.pricesOf(listOf("AAPL")).isEmpty())
        assertEquals(NewsRepository.LIMIT, f3.meldung)
        // Unknown security (zeros): empty and not asked again for ten minutes
        val n4 = networkOf()
        n4.quote = 200 to unbekannt
        val f4 = FinnhubQuelle(n4.abruf, { "geheim" }, uhr = clockText())
        assertTrue(f4.pricesOf(listOf("XYZ")).isEmpty())
        assertTrue(f4.pricesOf(listOf("XYZ")).isEmpty())
        assertEquals(1, n4.adressen.size)
        // Quota almost used up: the price comes, profile and metrics are dropped (ten fetches stay free)
        val n5 = networkOf()
        val gemeinsam = clockText()
        val kontingent = Abrufkontingent(null, gemeinsam)
        repeat(45) { kontingent.bookEntry(Abrufkontingent.FINNHUB) }
        val f5 = FinnhubQuelle(n5.abruf, { "geheim" }, { kontingent }, uhr = gemeinsam)
        val q = f5.pricesOf(listOf("AAPL")).getValue("AAPL")
        assertEquals(356.27, q.price, 1e-9)
        assertEquals(1, n5.adressen.size)
        assertEquals(0.0, q.weekHigh52, 0.0)
        // If it is completely used up, the source does not answer
        repeat(4) { kontingent.bookEntry(Abrufkontingent.FINNHUB) }
        assertTrue(f5.pricesOf(listOf("MSFT")).isEmpty())
        assertEquals(1, n5.adressen.size)
    }

    @Test
    fun candlesOneAttemptPerSession() = runBlocking {
        val n = networkOf()
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, uhr = clockText())
        // Free plan: 403, afterwards no more fetch
        assertTrue(finnhub.candlesFor("AAPL", "1y", "1d").candles.isEmpty())
        assertTrue(finnhub.candlesFor("MSFT", "1y", "1d").candles.isEmpty())
        assertTrue(finnhub.candlesInRange("AAPL", 0L, jetzt, "1d").candles.isEmpty())
        assertEquals(1, n.countOf("/stock/candle?"))
        assertTrue(n.adressen.none { it.contains("geheim") })
        // Paid plan: candles come and are remembered
        val n2 = networkOf()
        n2.kerzen = 200 to kerzen
        val bezahlt = FinnhubQuelle(n2.abruf, { "geheim" }, uhr = clockText())
        assertEquals(2, bezahlt.candlesFor("AAPL", "1y", "1d").candles.size)
        // The second candle lies after now, so the period extends two days further
        assertEquals(2, bezahlt.candlesInRange("AAPL", 0L, jetzt + 2 * 86_400_000L, "1d").candles.size)
        assertEquals(1, n2.countOf("/stock/candle?"))
    }

    @Test
    fun searchOnlyUsHits() = runBlocking {
        val n = networkOf()
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, uhr = clockText())
        assertEquals(listOf("AAPL", "SPY"), finnhub.suche("apple").map { it.symbol })
        assertTrue(n.adressen.single().contains("/search?q=apple"))
    }

    // ------------------------------------------------------------------ ECB

    private val kopf = "KEY,FREQ,CURRENCY,CURRENCY_DENOM,EXR_TYPE,EXR_SUFFIX,TIME_PERIOD,OBS_VALUE,OBS_STATUS,OBS_CONF,OBS_PRE_BREAK,OBS_COM," +
        "TIME_FORMAT,BREAKS,COLLECTION,COMPILING_ORG,DISS_ORG,DOM_SER_IDS,PUBL_ECB,PUBL_MU,PUBL_PUBLIC,UNIT_INDEX_BASE,COMPILATION,COVERAGE," +
        "DECIMALS,NAT_TITLE,SOURCE_AGENCY,SOURCE_PUB,TITLE,TITLE_COMPL,UNIT,UNIT_MULT"

    private fun zeile(w: String, tag: String, wert: String, titel: String = "$w/Euro ECB reference exchange rate") =
        "EXR.D.$w.EUR.SP00.A,D,$w,EUR,SP00,A,$tag,$wert,A,F,,,P1D,,A,,,,,,,99Q1=100,,,4,,4F0,,$titel," +
            "\"ECB reference exchange rate, $w/Euro, 2.15 pm (C.E.T.)\",$w,0"

    private val csv = listOf(
        kopf,
        "EXR.D.ARS.EUR.SP00.A,D,ARS,EUR,SP00,A,2020-10-30,91.5953,A,F,,Indicative rate,P1D,,A,,,,,,,99Q1=100,,,5,,4F0,,Argentine peso/Euro,\"Indicative exchange rate, Euro/Argentine peso, 2:15 pm (C.E.T.)\",ARS,0",
        zeile("BGN", "2025-12-30", "1.9558"), zeile("BGN", "2025-12-31", "1.9558"),
        zeile("JPY", "2026-11-12", "176.96"), zeile("JPY", "2026-11-13", "176.83"),
        zeile("USD", "2026-11-12", "1.1081"), zeile("USD", "2026-11-13", "1.1052"),
        zeile("ZAR", "2026-11-13", "19.5"),
    ).joinToString("\n") + "\n"

    private val tag13 = java.time.LocalDate.of(2026, 11, 13).toEpochDay()

    @Test
    fun ecbCsvParser() {
        val s = EzbKurse.parseEcbCsv(csv)!!
        // Discontinued series (peso, lev) are dropped, the quotes with comma in the title do not interfere
        assertEquals(setOf("JPY", "USD", "ZAR"), s.saetze.keys)
        assertEquals(1.1052, s.saetze.getValue("USD").wert, 1e-9)
        assertEquals(1.1081, s.saetze.getValue("USD").davor!!, 1e-9)
        assertEquals(tag13, s.saetze.getValue("USD").tag)
        assertNull(s.saetze.getValue("ZAR").davor)
        assertEquals(tag13, s.neuesterTag)
        assertNull(EzbKurse.parseEcbCsv("<html>"))
        assertNull(EzbKurse.parseEcbCsv(""))
        assertNull(EzbKurse.parseEcbCsv(kopf + "\n"))
        assertNull(EzbKurse.parseEcbCsv("A,B\n1,2\n"))
        assertEquals(listOf("a", "b,c", "d\"e", ""), EzbKurse.fieldsOf("a,\"b,c\",\"d\"\"e\","))
    }

    @Test
    fun ecbRatesAsQuote() {
        val s = EzbKurse.parseEcbCsv(csv)!!
        val q = EzbKurse.quote("EURUSD=X", s, jetzt)!!
        assertEquals(1.1052, q.price, 1e-9)
        assertEquals(1.1081, q.prevClose, 1e-9)
        assertEquals("USD", q.nativeCurrency)
        assertEquals(EzbKurse.NAME, q.exchange)
        assertEquals(tag13 * 86_400_000L + 13 * 3_600_000L + 15 * 60_000L, q.marketTime)
        // Reversed and cross rate via the euro
        assertEquals(1.0 / 1.1052, EzbKurse.quote("USDEUR=X", s, jetzt)!!.price, 1e-9)
        assertEquals(176.83 / 1.1052, EzbKurse.quote("USDJPY=X", s, jetzt)!!.price, 1e-9)
        assertEquals(176.96 / 1.1081, EzbKurse.quote("USDJPY=X", s, jetzt)!!.prevClose, 1e-9)
        // Without previous day no daily change
        val z = EzbKurse.quote("EURZAR=X", s, jetzt)!!
        assertEquals(19.5, z.price, 1e-9)
        assertEquals(z.price, z.prevClose, 0.0)
        assertEquals(0.0, z.changePct, 0.0)
        // Unknown currency, same currency, other codes
        assertNull(EzbKurse.quote("EURXYZ=X", s, jetzt))
        assertNull(EzbKurse.quote("EUREUR=X", s, jetzt))
        assertNull(EzbKurse.quote("AAPL", s, jetzt))
        assertNull(EzbKurse.quote("^GSPC", s, jetzt))
        assertNull(EzbKurse.pairOf("EURUSD"))
        assertEquals("EUR" to "USD", EzbKurse.pairOf("EURUSD=X"))
    }

    @Test
    fun ecbStateSurvivesRestart() {
        val s = EzbKurse.parseEcbCsv(csv)!!
        val text = EzbKurse.encodeText(s)
        assertFalse(text.contains('\n'))
        val z = EzbKurse.decodeText(text)!!
        assertEquals(s.saetze.keys, z.saetze.keys)
        assertEquals(1.1081, z.saetze.getValue("USD").davor!!, 1e-9)
        assertNull(z.saetze.getValue("ZAR").davor)
        assertNull(EzbKurse.decodeText(""))
        assertNull(EzbKurse.decodeText("muell"))
    }

    @Test
    fun ecbSourceLoadsOnceAndReadsFromDevice() = runBlocking {
        var t = jetzt
        var gespeichert: StandSpeicher.Eintrag? = null
        var abrufe = 0
        var antwort = MarketApi.Antwort(200, csv)
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, _ ->
            abrufe++
            assertEquals(EzbKurse.ADRESSE, a)
            antwort
        }
        val quelle = EzbQuelle(abruf, { gespeichert }, { gespeichert = StandSpeicher.Eintrag(t, it) }, { t })
        // Many tickers, one fetch; securities without exchange rate ticker do not ask
        assertTrue(quelle.pricesOf(listOf("AAPL")).isEmpty())
        assertEquals(0, abrufe)
        val aus = quelle.pricesOf(listOf("EURUSD=X", "EURJPY=X", "EURXYZ=X", "AAPL"))
        assertEquals(setOf("EURUSD=X", "EURJPY=X"), aus.keys)
        assertEquals(1, abrufe)
        assertNotNull(gespeichert)
        assertEquals(1.1052, quelle.perEuro("USD")!!, 1e-9)
        assertEquals(1, abrufe)
        // After twelve hours again; if it fails, the old state stays and half an hour of rest
        t += 13 * 3_600_000L
        antwort = MarketApi.Antwort(0, null)
        assertEquals(1.1052, quelle.perEuro("USD")!!, 1e-9)
        assertEquals(2, abrufe)
        quelle.perEuro("USD")
        assertEquals(2, abrufe)
        // Restart without network: the state from the device is enough
        val neu = EzbQuelle(abruf, { gespeichert }, {}, { t })
        assertEquals(1.1052, neu.pricesOf(listOf("EURUSD=X")).getValue("EURUSD=X").price, 1e-9)
        // Without any state and without network: empty, and do not retry on every request
        val leer = EzbQuelle(abruf, { null }, {}, { t })
        assertTrue(leer.pricesOf(listOf("EURUSD=X")).isEmpty())
        val vorher = abrufe
        assertTrue(leer.pricesOf(listOf("EURJPY=X")).isEmpty())
        assertEquals(vorher, abrufe)
        // Candles, dividends, splits, search do not exist
        assertTrue(quelle.candlesFor("EURUSD=X", "1y", "1d").candles.isEmpty())
        assertTrue(quelle.suche("euro").isEmpty())
        assertEquals(1.1052, quelle.exchangeRates().getValue("USD"), 1e-9)
    }

    // A price from the remembered state without a fetch in this session is not tradable; with network it is confirmed
    @Test
    fun ecbRateFromCachedStateIsNotTradable() = runBlocking {
        val gemerkt = StandSpeicher.Eintrag(jetzt - 6 * 3_600_000L, EzbKurse.encodeText(EzbKurse.parseEcbCsv(csv)!!))
        var t = jetzt
        // Without network: price there, fetch time is the old time of the state
        val ohne = EzbQuelle({ _, _ -> MarketApi.Antwort(0, null) }, { gemerkt }, {}, { t })
        val alt = ohne.pricesOf(listOf("EURUSD=X")).getValue("EURUSD=X")
        assertEquals(gemerkt.t, alt.updatedAt)
        assertFalse(app.tryfolio.engine.Trading.isQuoteFresh(alt, t))
        // With network: confirmed, tradable; after four minutes without new fetch no longer
        var abrufe = 0
        val mit = EzbQuelle({ _, _ -> abrufe++; MarketApi.Antwort(200, csv) }, { gemerkt }, {}, { t })
        val neu = mit.pricesOf(listOf("EURUSD=X")).getValue("EURUSD=X")
        assertEquals(t, neu.updatedAt)
        assertTrue(app.tryfolio.engine.Trading.isQuoteFresh(neu, t))
        t += 60_000L
        mit.pricesOf(listOf("EURUSD=X"))
        assertEquals(1, abrufe)
        t += 3 * 60_000L
        assertEquals(t, mit.pricesOf(listOf("EURUSD=X")).getValue("EURUSD=X").updatedAt)
        assertEquals(2, abrufe)
    }

    @Test
    fun exchangeRateChainFallsBackToEcb() = runBlocking {
        val haupt = Haupt(false)
        val ezb = EzbQuelle({ _, _ -> MarketApi.Antwort(200, csv) }, uhr = { jetzt })
        val finnhub = FinnhubQuelle({ _, _ -> MarketApi.Antwort(200, aapl) }, { "geheim" }, uhr = clockText())
        val kette = KursQuellenKette(listOf(haupt, finnhub, ezb))
        val q = kette.pricesOf(listOf("EURUSD=X")).getValue("EURUSD=X")
        assertEquals(1.1052, q.price, 1e-9)
        assertEquals(2, kette.zuletztAntwortete)
    }

    // 403 means „not in plan“ at Finnhub and does not pause the group; other hosts keep the block
    @Test fun plan403OnlyForFinnhub() {
        assertTrue(Quellen.isPlanOnly403("finnhub.io"))
        assertTrue(Quellen.isPlanOnly403("api.finnhub.io"))
        assertFalse(Quellen.isPlanOnly403("content.guardianapis.com"))
        assertFalse(Quellen.isPlanOnly403("fakefinnhub.io"))
    }
}
