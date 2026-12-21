package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Further price source Moscow Exchange. The files in src/test/resources/moex are real, shortened responses from iss.moex.com
// (09.11.2026): prices of the trading board TQBR, price GAZP, candles of 10 and 60 minutes and daily, splits, search, central bank fixing.
// The interface does not carry dividends (the path .../dividends.json only delivers the master data), so there is no reader.
class MoexQuelleTest {
    private fun fileOf(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/moex/$name")) { "Testdatei fehlt: $name" }.readBytes().toString(Charsets.UTF_8)

    @Test
    fun venuePricesWithPreviousCloseAndStatus() {
        val m = Iss.pricesOf(fileOf("kurse_tqbr.json"), 1_000L)
        val g = m.getValue("GAZP")
        assertTrue(g.price > 0 && g.prevClose > 0)
        assertEquals("RUB", g.nativeCurrency)
        assertEquals(g.price, g.nativePrice, 1e-9)
        assertTrue(g.name.isNotBlank())
        // Trading time of the last price is 9 November 2026
        assertEquals(java.time.LocalDate.of(2026, 11, 9), java.time.LocalDate.ofEpochDay(Iss.moscowDay(g.marketTime)))
        // Securities without price (trading has not started yet) count with the previous day's close, otherwise they are missing
        for ((_, q) in m) assertTrue(q.price > 0)
        assertTrue("SBER" in m)
    }

    @Test
    fun singleQuoteHasColumnsOfRealResponse() {
        // kurs.json is the block marketdata of a single query; the columns are named as in the bulk fetch
        val z = Iss.tableOf(fileOf("kurs.json"), "marketdata").single()
        assertEquals("GAZP", z["SECID"].toString().trim('"'))
        for (spalte in listOf("LAST", "OPEN", "HIGH", "LOW", "VOLTODAY", "LASTCHANGEPRCNT", "ISSUECAPITALIZATION", "SYSTIME", "TRADINGSTATUS")) {
            assertTrue("Spalte fehlt: $spalte", spalte in z)
        }
        assertTrue(Iss.KURSE_ADRESSE.contains("LASTCHANGEPRCNT"))
    }

    @Test
    fun candlesForHourTenMinutesAndDay() {
        for ((datei, minDauer) in listOf("candles_60.json" to 3_600_000L, "candles_10.json" to 600_000L, "candles_24.json" to 86_400_000L)) {
            val k = Iss.candlesFor(fileOf(datei))
            assertTrue("$datei leer", k.size >= 10)
            assertTrue(k.zipWithNext().all { (a, b) -> b.t - a.t >= minDauer })
            assertTrue(k.all { it.close > 0 && it.high >= it.low && it.volume >= 0 })
        }
        // Hourly candles on 6.11.2026 begin at 6:00 Moscow time
        val erste = Iss.candlesFor(fileOf("candles_60.json")).first()
        assertEquals(java.time.LocalDate.of(2026, 11, 6).toEpochDay() * 86_400_000L + 3 * 3_600_000L, erste.t)
        assertTrue(Iss.candlesFor("kein json").isEmpty())
    }

    @Test
    fun splitsFromBulkFetch() {
        val sp = Iss.splits(fileOf("splits.json"), "VTBB")
        assertTrue(sp.isNotEmpty())
        // before 1, after 10: one share becomes ten
        assertEquals(10.0, sp[0].verhaeltnis, 1e-9)
        assertEquals(java.time.LocalDate.of(2021, 4, 12).toEpochDay() * 86_400_000L, sp[0].t)
        assertEquals(0.1, Iss.splits(fileOf("splits.json"), "FXRU").first().verhaeltnis, 1e-9)
        assertTrue(Iss.splits(fileOf("splits.json"), "GAZP").isEmpty())
    }

    @Test
    fun searchOnlyTradedStocksOnMainVenue() {
        val h = Iss.suche(fileOf("suche.json"))
        assertTrue(h.isNotEmpty())
        assertTrue(h.all { it.symbol.startsWith("MOEX:") && it.type == "EQUITY" })
        assertTrue("MOEX:SBER" in h.map { it.symbol })
        // Fixing indices (group stock_index) do not occur
        assertFalse(h.any { it.symbol.startsWith("MOEX:FIX") })
    }

    @Test
    fun rubleRateFromFixingAndCentralBank() {
        assertEquals(92.3944, Iss.eurFixingRate(fileOf("fix.json"))!!, 1e-9)
        assertNull(Iss.eurFixingRate("{}"))
        val xml = """<ValCurs Date="09.11.2026"><Valute ID="R01235"><CharCode>USD</CharCode><Nominal>1</Nominal><Value>80,5000</Value></Valute>
            <Valute ID="R01239"><CharCode>EUR</CharCode><Nominal>1</Nominal><Name>Евро</Name><Value>93,2500</Value></Valute></ValCurs>"""
        assertEquals(93.25, Iss.eurCentralBankRate(xml)!!, 1e-9)
        assertNull(Iss.eurCentralBankRate("<x/>"))
    }

    @Test
    fun tickersWithSourceAndUrls() {
        assertEquals("MOEX" to "GAZP", KursQuellen.partsOf("MOEX:GAZP"))
        assertTrue(KursQuellen.isExternalSymbol("MOEX:SBERP"))
        assertFalse(KursQuellen.isExternalSymbol("GAZP"))
        assertFalse(KursQuellen.isExternalSymbol("SAP.DE"))
        assertFalse(KursQuellen.isExternalSymbol("XXXX:GAZP"))
        assertFalse(KursQuellen.isExternalSymbol("MOEX:../x"))
        assertFalse(KursQuellen.isExternalSymbol("MOEX:"))
        assertEquals("MOEX:GAZP", KursQuellen.symbolForCountry("RU", "GAZP"))
        assertNull(KursQuellen.symbolForCountry("DE", "GAZP"))
        assertNull(KursQuellen.symbolForCountry("RU", ""))
        assertEquals(10, Iss.intervalOf("2m"))
        assertEquals(60, Iss.intervalOf("30m"))
        assertEquals(24, Iss.intervalOf("1d"))
        assertEquals(7, Iss.intervalOf("1wk"))
        assertTrue(Iss.candleUrl("GAZP", 24, "2025-11-09", "2026-11-10", 500).contains("securities/GAZP/candles.json"))
    }

    @Test
    fun apiHasNoDividends() {
        // The path securities/SBER/dividends.json only delivers master data and trading venues, no block dividends
        val t = fileOf("stammdaten_sber.json")
        assertTrue(Iss.tableOf(t, "dividends").isEmpty())
        assertTrue(Iss.tableOf(t, "description").isNotEmpty() && Iss.tableOf(t, "boards").isNotEmpty())
    }

    @Test
    fun everyRussianCompanyOfListTradesOnTqbr() {
        val tqbr = fileOf("tqbr_kennungen.txt").lines().toSet()
        val text = java.io.File(listOf(java.io.File("src/main/assets"), java.io.File("../app/src/main/assets")).first { it.exists() }, "globus/firmen.json").readText()
        val ru = app.tryfolio.engine.LaenderFirmen.companyBundle(text).getValue("RU")
        val mit = ru.filter { it.kennung.isNotBlank() }
        assertTrue(mit.size >= 20)
        val fehlt = mit.filter { it.kennung !in tqbr }.map { it.name + ":" + it.kennung }
        assertTrue("Nicht an TQBR: $fehlt", fehlt.isEmpty())
        // IDs without trading on TQBR stay empty, so that they open the info page
        assertTrue(ru.filter { it.kennung.isBlank() }.all { KursQuellen.symbolForCountry("RU", it.kennung) == null })
    }

    @Test
    fun sourceReportsOutageAfterSeveralFailuresAndRecovers() = runBlocking {
        var netz = false
        val q = MoexQuelle { if (netz) fileOf("kurse_tqbr.json") else null }
        assertFalse(q.antwortetNicht)
        q.pricesOf(listOf("GAZP"))
        q.pricesOf(listOf("GAZP"))
        assertFalse(q.antwortetNicht)
        q.pricesOf(listOf("GAZP"))
        assertTrue(q.antwortetNicht)
        netz = true
        assertTrue(q.pricesOf(listOf("GAZP")).isNotEmpty())
        assertFalse(q.antwortetNicht)
    }

    @Test
    fun sourceRoutesPricesCandlesAndKeepsLastState() = runBlocking {
        val aufrufe = ArrayList<String>()
        var netz = true
        val q = MoexQuelle { url ->
            aufrufe += url
            if (!netz) null else when {
                "candles.json" in url && "start=0" in url -> fileOf("candles_10.json")
                "boards/TQBR/securities.json" in url -> fileOf("kurse_tqbr.json")
                else -> null
            }
        }
        val k = q.pricesOf(listOf("GAZP", "FEHLT"))
        assertEquals(setOf("MOEX:GAZP"), k.keys)
        assertEquals("MOEX:GAZP", k.getValue("MOEX:GAZP").symbol)
        // Second fetch comes from storage
        q.pricesOf(listOf("SBER"))
        assertEquals(1, aufrufe.count { "boards/TQBR/securities.json" in it })
        val s = q.candlesFor("GAZP", "5d", "15m")
        assertTrue(s.candles.size >= 10)
        assertTrue(s.dayStart > 0 && s.dayEnd > s.dayStart)
        // Morning session from 6:50: window starts there
        assertEquals(java.time.LocalDate.of(2026, 11, 9).toEpochDay() * 86_400_000L - 3 * 3_600_000L + (6 * 60 + 50) * 60_000L, s.dayStart)
        // Without network: three attempts per fetch, then the last known state instead of an empty series
        netz = false
        aufrufe.clear()
        val spaeter = q.candlesFor("GAZP", "5d", "15m")
        assertEquals(s.candles.size, spaeter.candles.size)
        assertEquals(3, aufrufe.count { "candles.json" in it })
        // For a period without a known state it stays empty, nothing is cached
        assertTrue(q.candlesFor("GAZP", "1y", "1d").candles.isEmpty())
        netz = true
        assertTrue(q.candlesFor("GAZP", "1y", "1d").candles.isNotEmpty())
        // The interface does not carry dividends
        assertTrue(q.dividendsOf("GAZP").isEmpty())
    }

    @Test
    fun emptyInsteadOfErrorOffline() = runBlocking {
        val aus = MoexQuelle { null }
        assertTrue(aus.pricesOf(listOf("GAZP")).isEmpty())
        assertTrue(aus.candlesFor("GAZP", "1y", "1d").candles.isEmpty())
        assertTrue(aus.splits("GAZP").isEmpty())
        assertTrue(aus.suche("sber").isEmpty())
        assertTrue(aus.exchangeRates().isEmpty())
    }

    // Chain of further price sources: the next source answers if the previous one delivers nothing or aborts
    private class Fake(val name: String, var ok: Boolean, var wirft: Boolean = false) : KursQuelle {
        override val praefix = "MOEX"
        override val waehrung = "RUB"
        var aufrufe = 0
        private fun checkIt() { aufrufe++; if (wirft) error("Abbruch") }
        override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> { checkIt(); return if (ok) kennungen.associate { "MOEX:$it" to Quote("MOEX:$it", name, price = 1.0) } else emptyMap() }
        override suspend fun candlesFor(kennung: String, range: String, interval: String): Series { checkIt(); return if (ok) Series(listOf(Candle(1L, 1.0, 1.0, 1.0, 1.0))) else Series(emptyList()) }
        override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String) = candlesFor(kennung, "", interval)
        override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<MarketApi.SearchHit> = if (ok) listOf(MarketApi.SearchHit("MOEX:SBER", name, "EQUITY", "x")) else emptyList()
        override suspend fun exchangeRates(): Map<String, Double> = if (ok) mapOf("RUB" to 90.0) else emptyMap()
    }

    @Test
    fun firstSourceSufficesAndSecondStepsIn() = runBlocking {
        val a = Fake("a", true)
        val b = Fake("b", true)
        val k = KursQuellenKette(listOf(a, b))
        assertEquals("a", k.pricesOf(listOf("GAZP")).getValue("MOEX:GAZP").name)
        assertEquals(0, b.aufrufe)
        a.ok = false
        assertEquals("b", k.pricesOf(listOf("GAZP")).getValue("MOEX:GAZP").name)
        assertEquals(1, k.zuletztAntwortete)
        a.wirft = true
        assertTrue(k.candlesFor("GAZP", "1y", "1d").candles.isNotEmpty())
        assertEquals(90.0, k.exchangeRates()["RUB"]!!, 1e-9)
        assertEquals(listOf("MOEX:SBER"), k.suche("sber").map { it.symbol })
    }

    @Test
    fun emptyInsteadOfErrorWhenAllFail() = runBlocking {
        val k = KursQuellenKette(listOf(Fake("a", false, wirft = true), Fake("b", false)))
        assertTrue(k.pricesOf(listOf("GAZP")).isEmpty())
        assertTrue(k.candlesFor("GAZP", "1y", "1d").candles.isEmpty())
        assertTrue(k.exchangeRates().isEmpty())
    }
}
