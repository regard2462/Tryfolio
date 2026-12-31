package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.FredRegeln
import app.tryfolio.engine.GdpNow
import app.tryfolio.engine.GdpNowAtlanta
import app.tryfolio.engine.Splits
import app.tryfolio.i18n.KursRueckfallTexte
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// 0.78: Tiingo and Twelve Data as fallbacks with the person's key (mock responses following the layout of the
// documentation, nothing ran against the real services), order of the chain, FRED without cache with citation
// and GDPNow from the Atlanta Fed table.
class Fassung078RueckfallQuellenTest {
    private val tag = 86_400_000L
    private fun epoch(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t).toEpochDay()

    // 12.11.2026, 12:00 UTC
    private val mittag = epoch(2026, 11, 12) * tag + 12 * 3_600_000L

    // Provider in the test: answers per address, remembers addresses and headers
    private class Netz(var antwort: (String) -> MarketApi.Antwort) {
        val adressen = ArrayList<String>()
        val koepfe = ArrayList<Map<String, String>>()
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, k -> adressen += a; koepfe += k; antwort(a) }
    }

    private fun ok(text: String) = MarketApi.Antwort(200, text)

    // ---------------------------------------------------------------- Tiingo

    // Unadjusted prices; on 09.11. a split 4:1 and on 05.11. and 10.11. dividends
    private val tiingoKerzen = """[
        {"date":"2026-11-05T00:00:00.000Z","close":400.0,"high":405.0,"low":395.0,"open":398.0,"volume":1000,"adjClose":99.0,"divCash":0.8,"splitFactor":1.0},
        {"date":"2026-11-06T00:00:00.000Z","close":404.0,"high":406.0,"low":399.0,"open":400.0,"volume":1200,"adjClose":100.0,"divCash":0.0,"splitFactor":1.0},
        {"date":"2026-11-09T00:00:00.000Z","close":101.0,"high":102.0,"low":99.0,"open":100.0,"volume":4400,"adjClose":101.0,"divCash":0.0,"splitFactor":4.0},
        {"date":"2026-11-10T00:00:00.000Z","close":103.0,"high":104.0,"low":100.5,"open":101.0,"volume":4000,"adjClose":103.0,"divCash":0.25,"splitFactor":1.0},
        {"date":"2026-11-11T00:00:00.000Z","close":105.0,"high":106.0,"low":102.0,"open":103.5,"volume":3900,"adjClose":105.0,"divCash":0.0,"splitFactor":1.0}
    ]"""

    @Test
    fun tiingoUrlHeaderAndTicker() {
        val heute = mittag / tag
        assertEquals(
            "https://api.tiingo.com/tiingo/daily/AAPL/prices?startDate=2006-11-17&endDate=2026-11-12",
            TiingoKurse.candleUrl("AAPL", heute - TiingoKurse.VERLAUF_TAGE, heute),
        )
        // Key only in the header, never in the address
        assertEquals(mapOf("Authorization" to "Token geheim"), TiingoKurse.headerOf("geheim"))
        assertFalse(TiingoKurse.candleUrl("AAPL", 0, 1).contains("geheim"))
        // Share classes with hyphen as in the app, nothing but US securities
        assertEquals("BRK-B", TiingoKurse.ticker("BRK-B"))
        for (s in listOf("SAP.DE", "^GSPC", "EURUSD=X", "BTC-USD", "MOEX:GAZP", "aapl", "", "ABCDEF")) assertNull(s, TiingoKurse.ticker(s))
    }

    @Test
    fun tiingoCandlesWithSplitAndDividend() {
        val r = TiingoKurse.readFrom(tiingoKerzen)!!
        assertEquals(5, r.kerzen.size)
        // Prices before the split divided by four, share count times four
        assertEquals(Candle(epoch(2026, 11, 5) * tag + 5 * 3_600_000L, 99.5, 101.25, 98.75, 100.0, 4000.0), r.kerzen[0])
        assertEquals(101.0, r.kerzen[1].close, 1e-9)
        assertEquals(101.0, r.kerzen[2].close, 1e-9)
        assertEquals(4400.0, r.kerzen[2].volume, 1e-9)
        assertEquals(105.0, r.kerzen[4].close, 1e-9)
        assertTrue(r.kerzen.zipWithNext().all { (a, b) -> a.t < b.t })
        // Dividends calculated to today's share count
        assertEquals(listOf(MarketApi.DividendEvent(epoch(2026, 11, 5) * tag, 0.2), MarketApi.DividendEvent(epoch(2026, 11, 10) * tag, 0.25)), r.dividenden)
        assertEquals(listOf(Splits.Split(epoch(2026, 11, 9) * tag, 4.0, 1.0)), r.splits)
        // Reverse split 1:10
        val rueck = TiingoKurse.readFrom("""[{"date":"2026-11-09","close":50.0,"splitFactor":0.1},{"date":"2026-11-10","close":51.0}]""")!!
        assertEquals(Splits.Split(epoch(2026, 11, 9) * tag, 1.0, 10.0), rueck.splits.single())
        assertEquals(1.0, rueck.splits.single().verhaeltnis * 10.0, 1e-9)
        // No error object as series, no page; known security without candles: empty
        assertNull(TiingoKurse.readFrom("""{"detail":"Invalid token."}"""))
        assertNull(TiingoKurse.readFrom("<html>"))
        assertTrue(TiingoKurse.readFrom("[]")!!.kerzen.isEmpty())
    }

    @Test
    fun tiingoSourcePriceCandlesSplitsDividends() = runBlocking {
        val netz = Netz { ok(tiingoKerzen) }
        val quelle = TiingoQuelle(netz.abruf, { " geheim " }, uhr = { mittag })
        val q = quelle.pricesOf(listOf("AAPL")).getValue("AAPL")
        assertEquals(105.0, q.price, 1e-9)
        assertEquals(103.0, q.prevClose, 1e-9)
        assertEquals(TiingoKurse.NAME, q.exchange)
        assertEquals("CLOSED", q.marketState)
        assertEquals("USD", q.nativeCurrency)
        assertEquals("Token geheim", netz.koepfe[0]["Authorization"])
        assertTrue(netz.adressen[0].startsWith("https://api.tiingo.com/tiingo/daily/AAPL/prices?startDate="))
        // All from the same remembered response: a single fetch
        assertEquals(2, quelle.dividendsOf("AAPL").size)
        assertEquals(1, quelle.splits("AAPL").size)
        assertEquals(5, quelle.candlesFor("AAPL", "1y", "1d").candles.size)
        assertEquals(1, quelle.candlesFor("AAPL", "1y", "1mo").candles.size)
        assertEquals(5, quelle.candlesInRange("AAPL", mittag - 30 * tag, mittag, "1d").candles.size)
        assertEquals(1, quelle.splitsOrNull("AAPL")!!.size)
        assertEquals(1, netz.adressen.size)
        // No intraday, nothing outside the history, no securities of other exchanges
        assertTrue(quelle.candlesFor("AAPL", "1d", "2m").candles.isEmpty())
        assertTrue(quelle.candlesFor("AAPL", "max", "1wk").candles.isEmpty())
        assertTrue(quelle.pricesOf(listOf("SAP.DE")).isEmpty())
        assertEquals(1, netz.adressen.size)
    }

    @Test
    fun tiingoSilentWithoutKeyAndMessages() = runBlocking {
        val netz = Netz { ok(tiingoKerzen) }
        var schluessel = ""
        var jetzt = mittag
        val quelle = TiingoQuelle(netz.abruf, { schluessel }, uhr = { jetzt })
        assertTrue(quelle.pricesOf(listOf("AAPL")).isEmpty())
        assertNull(quelle.splitsOrNull("AAPL"))
        assertEquals(0, netz.adressen.size)
        // 401: key rejected, no second attempt
        schluessel = "falsch"
        netz.antwort = { MarketApi.Antwort(401, """{"detail":"Invalid token."}""") }
        assertTrue(quelle.pricesOf(listOf("AAPL")).isEmpty())
        assertEquals(NewsRepository.SCHLUESSEL, quelle.meldung)
        quelle.pricesOf(listOf("MSFT"))
        assertEquals(1, netz.adressen.size)
        // 429: one minute pause
        schluessel = "richtig"
        netz.antwort = { MarketApi.Antwort(429, null) }
        assertTrue(quelle.pricesOf(listOf("AAPL")).isEmpty())
        assertEquals(NewsRepository.LIMIT, quelle.meldung)
        quelle.pricesOf(listOf("MSFT"))
        assertEquals(2, netz.adressen.size)
        jetzt += 61_000L
        // 404: security unknown, remembered, no further fetch for this security
        netz.antwort = { MarketApi.Antwort(404, """{"detail":"Not found."}""") }
        assertTrue(quelle.pricesOf(listOf("ZZZZ")).isEmpty())
        assertTrue(quelle.pricesOf(listOf("ZZZZ")).isEmpty())
        assertEquals(3, netz.adressen.size)
        assertNull(quelle.meldung)
        assertEquals(emptyList<Splits.Split>(), quelle.splitsOrNull("ZZZZ"))
        // Without connection: five minutes of rest
        netz.antwort = { MarketApi.Antwort(0, null) }
        assertTrue(quelle.pricesOf(listOf("NVDA")).isEmpty())
        quelle.pricesOf(listOf("AMZN"))
        assertEquals(4, netz.adressen.size)
    }

    @Test
    fun tiingoQuotaFiftyPerHourAndThousandPerDay() = runBlocking {
        assertEquals(
            listOf(Abrufkontingent.Grenze(50, 3_600_000L), Abrufkontingent.Grenze(1_000, 86_400_000L)),
            Abrufkontingent.REGELN.getValue(Abrufkontingent.TIINGO).grenzen,
        )
        val netz = Netz { ok(tiingoKerzen) }
        var jetzt = mittag
        val kontingent = Abrufkontingent(null) { jetzt }
        val quelle = TiingoQuelle(netz.abruf, { "geheim" }, { kontingent }, { jetzt })
        val werte = ('A'..'Z').flatMap { a -> listOf("${a}A", "${a}B", "${a}C") }.take(60)
        assertEquals(50, quelle.pricesOf(werte).size)
        assertEquals(50, netz.adressen.size)
        assertEquals(50L to 1_000L, kontingent.stateOf(Abrufkontingent.TIINGO))
        // After one hour free again for the rest
        jetzt += 3_700_000L
        assertEquals(60, quelle.pricesOf(werte).size)
        assertEquals(60, netz.adressen.size)
    }

    // ---------------------------------------------------------------- Twelve Data

    private val zwoelfReihe = """{"meta":{"symbol":"AAPL","interval":"1day","currency":"USD","exchange":"NASDAQ","type":"Common Stock"},
        "values":[
        {"datetime":"2026-11-10","open":"100.0","high":"102.0","low":"99.0","close":"101.5","volume":"1000"},
        {"datetime":"2026-11-11","open":"101.5","high":"104.0","low":"101.0","close":"103.2","volume":"1100"},
        {"datetime":"2026-11-09","open":"98.0","high":"100.5","low":"97.5","close":"100.0","volume":"900"}],
        "status":"ok"}"""

    private val zwoelfQuote = """{"symbol":"AAPL","name":"Apple Inc","exchange":"NASDAQ","currency":"USD","datetime":"2026-11-12",
        "timestamp":1794506400,"open":"104.5","high":"106.0","low":"103.9","close":"105.20","volume":"5000","previous_close":"104.00",
        "change":"1.2","percent_change":"1.15","is_market_open":false,"fifty_two_week":{"low":"80.0","high":"120.0"}}"""

    private fun twelveError(code: Int) = """{"code":$code,"message":"fehler","status":"error"}"""

    @Test
    fun twelveUrlsHeaderAndErrorInStatus200() {
        assertEquals(
            "https://api.twelvedata.com/time_series?symbol=BRK.B&interval=1day&outputsize=5000&order=ASC&adjust=splits",
            TwelveDataKurse.rateSeriesUrl(TwelveDataKurse.ticker("BRK-B")!!),
        )
        assertEquals("https://api.twelvedata.com/quote?symbol=AAPL", TwelveDataKurse.quoteUrl("AAPL"))
        assertEquals(mapOf("Authorization" to "apikey geheim"), TwelveDataKurse.headerOf("geheim"))
        assertNull(TwelveDataKurse.ticker("SAP.DE"))
        assertNull(TwelveDataKurse.ticker("^GSPC"))
        // Error as response with status 200
        assertEquals(401, TwelveDataKurse.parseErrorCode(twelveError(401)))
        assertEquals(500, TwelveDataKurse.parseErrorCode("""{"status":"error"}"""))
        assertNull(TwelveDataKurse.parseErrorCode(zwoelfReihe))
        assertNull(TwelveDataKurse.parseErrorCode("<html>"))
        assertNull(TwelveDataKurse.parseCandles(twelveError(404)))
        assertNull(TwelveDataKurse.parseQuote("AAPL", twelveError(429), mittag))
        assertNull(TwelveDataKurse.parseCandles("<html>"))
    }

    @Test
    fun twelveCandlesAndPrice() {
        val k = TwelveDataKurse.parseCandles(zwoelfReihe)!!
        assertEquals(3, k.size)
        // Newest first in the response, oldest first in the result
        assertEquals(Candle(epoch(2026, 11, 9) * tag + 5 * 3_600_000L, 98.0, 100.5, 97.5, 100.0, 900.0), k.first())
        assertEquals(103.2, k.last().close, 1e-9)
        val q = TwelveDataKurse.parseQuote("AAPL", zwoelfQuote, mittag)!!
        assertEquals(105.2, q.price, 1e-9)
        assertEquals(104.0, q.prevClose, 1e-9)
        assertEquals(80.0, q.weekLow52, 1e-9)
        assertEquals(120.0, q.weekHigh52, 1e-9)
        assertEquals(TwelveDataKurse.NAME, q.exchange)
        assertEquals(1_794_506_400_000L, q.marketTime)
        val aus = TwelveDataKurse.quoteFromCandles("AAPL", k, mittag)!!
        assertEquals(103.2, aus.price, 1e-9)
        assertEquals(TwelveDataKurse.NAME, aus.exchange)
    }

    @Test
    fun twelveSourceErrorMessagesQuota() = runBlocking {
        val netz = Netz { ok(zwoelfReihe) }
        var jetzt = mittag
        var schluessel = "falsch"
        val quelle = TwelveDataQuelle(netz.abruf, { schluessel }, uhr = { jetzt })
        // 401 in the text of a response with status 200: key rejected, no second attempt
        netz.antwort = { ok(twelveError(401)) }
        assertTrue(quelle.candlesFor("AAPL", "1y", "1d").candles.isEmpty())
        assertEquals(NewsRepository.SCHLUESSEL, quelle.meldung)
        quelle.candlesFor("MSFT", "1y", "1d")
        assertEquals(1, netz.adressen.size)
        // 429 in the text: pause
        schluessel = "richtig"
        netz.antwort = { ok(twelveError(429)) }
        assertTrue(quelle.candlesFor("AAPL", "1y", "1d").candles.isEmpty())
        assertEquals(NewsRepository.LIMIT, quelle.meldung)
        quelle.candlesFor("MSFT", "1y", "1d")
        assertEquals(2, netz.adressen.size)
        jetzt += 61_000L
        // 404 in the text: security unknown, remembered
        netz.antwort = { ok(twelveError(404)) }
        assertTrue(quelle.candlesFor("ZZZZ", "1y", "1d").candles.isEmpty())
        assertTrue(quelle.candlesFor("ZZZZ", "1y", "1d").candles.isEmpty())
        assertEquals(3, netz.adressen.size)
        assertNull(quelle.meldung)
        // Quota eight per minute and 800 per day
        assertEquals(
            listOf(Abrufkontingent.Grenze(8, 60_000L), Abrufkontingent.Grenze(800, 86_400_000L)),
            Abrufkontingent.REGELN.getValue(Abrufkontingent.TWELVEDATA).grenzen,
        )
        netz.antwort = { ok(zwoelfReihe) }
        val kontingent = Abrufkontingent(null) { jetzt }
        val q2 = TwelveDataQuelle(netz.abruf, { "geheim" }, { kontingent }, { jetzt })
        val vorher = netz.adressen.size
        for (w in listOf("AA", "AB", "AC", "AD", "AE", "AF", "AG", "AH", "AI", "AJ")) q2.candlesFor(w, "1y", "1d")
        assertEquals(8, netz.adressen.size - vorher)
        assertEquals(8L to 800L, kontingent.stateOf(Abrufkontingent.TWELVEDATA))
        // No dividends and splits
        assertTrue(q2.dividendsOf("AA").isEmpty())
        assertTrue(q2.splits("AA").isEmpty())
    }

    @Test
    fun twelvePriceViaQuoteElseFromCandles() = runBlocking {
        val netz = Netz { a -> if ("/quote?" in a) ok(zwoelfQuote) else ok(zwoelfReihe) }
        val quelle = TwelveDataQuelle(netz.abruf, { "geheim" }, uhr = { mittag })
        assertEquals(105.2, quelle.pricesOf(listOf("AAPL")).getValue("AAPL").price, 1e-9)
        assertEquals(1, netz.adressen.size)
        // Five minutes from storage
        quelle.pricesOf(listOf("AAPL"))
        assertEquals(1, netz.adressen.size)
        // Quote broken: close from the daily candles
        val netz2 = Netz { a -> if ("/quote?" in a) ok(twelveError(400)) else ok(zwoelfReihe) }
        val q2 = TwelveDataQuelle(netz2.abruf, { "geheim" }, uhr = { mittag })
        assertEquals(103.2, q2.pricesOf(listOf("AAPL")).getValue("AAPL").price, 1e-9)
        assertEquals(2, netz2.adressen.size)
        assertEquals("apikey geheim", netz2.koepfe[0]["Authorization"])
        assertFalse(netz2.adressen.any { it.contains("geheim") })
    }

    // ---------------------------------------------------------------- Chain

    private class Stumm(val name: String, val ereignisse: MutableList<String>, val liefert: Boolean = false) : KursQuelle {
        override val praefix = ""
        override val waehrung = ""
        override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
            ereignisse += name
            return if (liefert) kennungen.associateWith { Quote(it, name = name, price = 1.0) } else emptyMap()
        }
        override suspend fun candlesFor(kennung: String, range: String, interval: String): Series = Series(emptyList())
        override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series = Series(emptyList())
        override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
        override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
    }

    @Test
    fun chainMassiveTiingoTwelveDataOwnFile() = runBlocking {
        val ereignisse = ArrayList<String>()
        // No provider knows the security (404): the request goes through them in order down to the own file
        fun networkOf(host: String, antwort: MarketApi.Antwort): suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, _ ->
            ereignisse += host; assertTrue(a.startsWith("https://$host/")); antwort
        }
        val kette = KursQuellenKette(listOf(
            Stumm("haupt", ereignisse),
            MassiveQuelle(networkOf("api.massive.com", MarketApi.Antwort(404, null)), { "m" }, uhr = { mittag }),
            TiingoQuelle(networkOf("api.tiingo.com", MarketApi.Antwort(404, null)), { "t" }, uhr = { mittag }),
            TwelveDataQuelle(networkOf("api.twelvedata.com", ok(twelveError(404))), { "z" }, uhr = { mittag }),
            Stumm("eigene", ereignisse, liefert = true),
        ))
        // Twelve Data first asks for the price (quote), for an unknown security then for the daily candles
        val q = kette.pricesOf(listOf("ZZZZ")).getValue("ZZZZ")
        assertEquals("eigene", q.name)
        assertEquals(4, kette.zuletztAntwortete)
        assertEquals(
            listOf("haupt", "api.massive.com", "api.tiingo.com", "api.twelvedata.com", "api.twelvedata.com", "eigene"),
            ereignisse,
        )
        // If Tiingo delivers, Twelve Data and the own file do not get their turn any more
        ereignisse.clear()
        val kette2 = KursQuellenKette(listOf(
            Stumm("haupt", ereignisse),
            MassiveQuelle(networkOf("api.massive.com", MarketApi.Antwort(404, null)), { "m" }, uhr = { mittag }),
            TiingoQuelle(networkOf("api.tiingo.com", ok(tiingoKerzen)), { "t" }, uhr = { mittag }),
            TwelveDataQuelle(networkOf("api.twelvedata.com", ok(zwoelfReihe)), { "z" }, uhr = { mittag }),
            Stumm("eigene", ereignisse, liefert = true),
        ))
        val q2 = kette2.pricesOf(listOf("AAPL")).getValue("AAPL")
        assertEquals(TiingoKurse.NAME, q2.exchange)
        assertEquals(listOf("haupt", "api.massive.com", "api.tiingo.com"), ereignisse)
    }

    @Test
    fun textsOfBothLanguagesAndOrigin() {
        assertEquals(KursRueckfallTexte.keyOf(true), KursRueckfallTexte.keyOf(false))
        for (deutsch in listOf(true, false)) for (k in listOf("name.tiingo", "zweck.tiingo", "name.twelve", "zweck.twelve", "stand.tag")) {
            val t = KursRueckfallTexte.text(deutsch, k, listOf("1", "2"))
            assertTrue(k, t.isNotBlank() && !t.contains('–') && !t.contains('—') && !t.contains('{'))
        }
        assertEquals("Abrufe in den letzten 24 Stunden: 3 von 50", KursRueckfallTexte.text(true, "stand.tag", listOf("3", "50")))
        val host = app.tryfolio.engine.Quellenbuendel.ARTEN
        assertEquals("kursrueckfall", host.single { "tiingo.com" in it.hosts }.id)
        assertEquals("kursrueckfall", host.single { "twelvedata.com" in it.hosts }.id)
    }

    // ---------------------------------------------------------------- FRED without cache

    @Test
    fun fredUrlsAndCitation() {
        assertTrue(FredRegeln.isFred("https://fred.stlouisfed.org/graph/fredgraph.csv?id=DFF&cosd=2015-01-01"))
        assertTrue(FredRegeln.isFred("https://alfred.stlouisfed.org/graph/alfredgraph.csv?id=GDPNOW"))
        assertFalse(FredRegeln.isFred("https://www.federalreserve.gov/releases/h15/"))
        assertFalse(FredRegeln.isFred("https://example.com/?u=https://fred.stlouisfed.org/"))
        assertEquals("DFF", FredRegeln.seriesIdFromUrl("https://fred.stlouisfed.org/graph/fredgraph.csv?id=DFF&cosd=2015-01-01"))
        assertEquals("GDPNOW", FredRegeln.seriesIdFromUrl("https://fred.stlouisfed.org/series/GDPNOW"))
        assertNull(FredRegeln.seriesIdFromUrl("https://fred.stlouisfed.org/"))
        assertEquals(
            "Federal Reserve Bank of Atlanta, GDPNOW, retrieved from FRED, Federal Reserve Bank of St. Louis",
            FredRegeln.seriesCitation("GDPNOW", deutsch = false),
        )
        assertEquals(
            "ICE Data Indices, LLC, BAMLH0A0HYM2, abgerufen über FRED, Federal Reserve Bank of St. Louis",
            FredRegeln.seriesCitation("BAMLH0A0HYM2", deutsch = true),
        )
        // Country yields belong to the OECD; unknown series only name the ID
        assertTrue(FredRegeln.seriesCitation("IRLTLT01CHM156N", false).startsWith("Organisation for Economic Co-operation and Development, IRLTLT01CHM156N, retrieved from FRED"))
        assertEquals("EONIARATE, retrieved from FRED, Federal Reserve Bank of St. Louis", FredRegeln.seriesCitation("EONIARATE", false))
        assertEquals("https://fred.stlouisfed.org/series/STLFSI4", FredRegeln.seriesPage("STLFSI4"))
    }

    @Test
    fun fredFetchDoesNotHang() = runBlocking {
        val tor = CompletableDeferred<Unit>()
        var aufrufe = 0
        // Simultaneous requests share one fetch
        val a = async { FredAbruf.geteilt("reihe") { aufrufe++; tor.await(); "A" } }
        val b = async { FredAbruf.geteilt("reihe") { aufrufe++; "B" } }
        yield()
        assertEquals(1, FredAbruf.runningCount())
        tor.complete(Unit)
        assertEquals("A", a.await())
        assertEquals("A", b.await())
        assertEquals(1, aufrufe)
        // Afterwards nothing remains: the next call fetches anew
        assertEquals(0, FredAbruf.runningCount())
        assertEquals("C", FredAbruf.geteilt("reihe") { aufrufe++; "C" })
        assertEquals(2, aufrufe)
        // An error does not get stuck either
        runCatching { FredAbruf.geteilt<String>("reihe") { throw IllegalStateException("x") } }
        assertEquals(0, FredAbruf.runningCount())
        assertEquals("D", FredAbruf.geteilt("reihe") { "D" })
        // Different series run separately
        assertEquals("E" to "F", FredAbruf.geteilt("x") { "E" } to FredAbruf.geteilt("y") { "F" })
    }

    // ---------------------------------------------------------------- GDPNow from the Atlanta Fed

    private fun excelFixture(t: LocalDate) = (t.toEpochDay() + 25_569L).toString()

    private fun xlsx(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun fileOf(name: String, inhalt: String) { z.putNextEntry(ZipEntry(name)); z.write(inhalt.toByteArray()); z.closeEntry() }
            fileOf("xl/workbook.xml", """<workbook xmlns:r="http://x"><sheets><sheet name="Other" sheetId="1" r:id="rId9"/><sheet name="TrackRecord" sheetId="70" r:id="rId2"/><sheet name="CurrentQtrEvolution" sheetId="87" r:id="rId1"/></sheets></workbook>""")
            fileOf("xl/_rels/workbook.xml.rels", """<Relationships><Relationship Id="rId1" Type="t" Target="worksheets/sheet44.xml"/><Relationship Id="rId2" Type="t" Target="worksheets/sheet34.xml"/><Relationship Id="rId9" Type="t" Target="worksheets/sheet1.xml"/></Relationships>""")
            fileOf("xl/sharedStrings.xml", """<sst><si><t>Date</t></si><si><t>Major Releases</t></si><si><t>GDP*</t></si><si><t>Initial GDPNow 30:Q4 forecast</t></si><si><t>Employment situation</t></si><si><t>Quarter being forecasted</t></si><si><t>Model Forecast &amp; more</t></si></sst>""")
            fileOf("xl/worksheets/sheet1.xml", """<worksheet><sheetData><row r="1"><c r="A1"><v>999</v></c></row></sheetData></worksheet>""")
            fileOf(
                "xl/worksheets/sheet44.xml",
                """<worksheet><sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c></row>
                <row r="2"><c r="A2"><v>${excelFixture(LocalDate.of(2030, 10, 29))}</v></c><c r="B2" t="s"><v>3</v></c><c r="C2"><v>1.5</v></c></row>
                <row r="3"><c r="A3"><v>${excelFixture(LocalDate.of(2030, 11, 1))}</v></c><c r="B3" t="s"><v>4</v></c><c r="C3"><v>1.2</v></c></row>
                <row r="4"><c r="A4"><v>${excelFixture(LocalDate.of(2030, 11, 5))}</v></c><c r="B4" t="s"><v>4</v></c><c r="C4"><v>0.8</v></c></row>
                <row r="5"><c r="A5"><v>${excelFixture(LocalDate.of(2030, 11, 8))}</v></c><c r="B5" t="s"><v>4</v></c><c r="C5"><v>0.8</v></c></row>
                <row r="6"/>
                </sheetData></worksheet>""",
            )
            fileOf(
                "xl/worksheets/sheet34.xml",
                """<worksheet><sheetData>
                <row r="1"><c r="A1" t="s"><v>5</v></c><c r="B1" t="s"><v>6</v></c></row>
                <row r="2"><c r="A2"><v>${excelFixture(LocalDate.of(2030, 12, 31))}</v></c><c r="B2"><v>9.0</v></c></row>
                <row r="3"><c r="A3"><v>${excelFixture(LocalDate.of(2030, 9, 30))}</v></c><c r="B3"><v>2.2</v></c></row>
                <row r="4"><c r="A4"><v>${excelFixture(LocalDate.of(2030, 6, 30))}</v></c><c r="B4"><v>1.9</v></c></row>
                </sheetData></worksheet>""",
            )
        }
        return out.toByteArray()
    }

    @Test
    fun gdpNowFromAtlantaFedTable() {
        val s = GdpNowAtlanta.readFrom(xlsx())!!
        assertEquals(GdpNow.Quelle.ATLANTA, s.quelle)
        // The quarter is in the reason of the first row
        assertEquals(epoch(2030, 10, 1), s.quartal)
        assertEquals(4, s.nummer)
        assertEquals(2030, s.jahr)
        assertEquals(0.8, s.wert, 1e-9)
        // The value applies since the first day of the last equal states
        assertEquals(epoch(2030, 11, 5), s.stand)
        assertEquals(listOf(epoch(2030, 10, 29), epoch(2030, 11, 1), epoch(2030, 11, 5), epoch(2030, 11, 8)), s.verlauf.map { it.first })
        assertEquals(1.5, s.verlauf.first().second, 1e-9)
        // Previous quarter: latest estimate before the start of the quarter, not the one after
        assertEquals(2.2, s.vorquartal!!, 1e-9)
        // FRED states carry the origin FRED
        assertEquals(GdpNow.Quelle.FRED, GdpNow.Stand(1L, 1.0, 1L, emptyList(), null).quelle)
    }

    @Test
    fun gdpNowUnreadableGivesNothing() {
        assertNull(GdpNowAtlanta.readFrom(ByteArray(0)))
        assertNull(GdpNowAtlanta.readFrom("<html>".toByteArray()))
        val ohneBlatt = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z ->
                z.putNextEntry(ZipEntry("xl/workbook.xml")); z.write("""<workbook xmlns:r="http://x"><sheets><sheet name="Other" sheetId="1" r:id="rId9"/></sheets></workbook>""".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels")); z.write("""<Relationships><Relationship Id="rId9" Target="worksheets/sheet1.xml"/></Relationships>""".toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertNull(GdpNowAtlanta.readFrom(ohneBlatt))
        assertNotNull(GdpNowAtlanta.readFrom(xlsx()))
        assertTrue(GdpNowAtlanta.DATEI.startsWith("https://www.atlantafed.org/"))
        assertFalse(GdpNowAtlanta.DATEI.contains("token", ignoreCase = true))
    }
}
