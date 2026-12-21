package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import app.tryfolio.i18n.KursRueckfallTexte
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Second price source with own key. The files in src/test/resources/massive are built following the provider's
// documentation (field names and form), the values are set; nothing ran against the real service.
class MassiveKurseTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource("massive/$name.json")!!.readText()

    private val tag = 86_400_000L
    // 12.11.2026, 12:00 UTC
    private val mittag = 1_794_484_800_000L

    @Test
    fun kuerzelNurFuerUsWerte() {
        assertEquals("AAPL", MassiveKurse.ticker("AAPL"))
        assertEquals("BRK.B", MassiveKurse.ticker("BRK-B"))
        assertEquals("F", MassiveKurse.ticker("F"))
        for (s in listOf("SAP.DE", "BT-A.L", "^GSPC", "EURUSD=X", "BTC-USD", "GC=F", "MOEX:GAZP", "7203.T", "aapl", "", "ABCDEF")) {
            assertNull(s, MassiveKurse.ticker(s))
        }
    }

    @Test
    fun adressenOhneSchluessel() {
        val heute = mittag / tag
        assertEquals(
            "https://api.massive.com/v2/aggs/ticker/AAPL/range/1/day/2024-11-13/2026-11-12?adjusted=true&sort=asc&limit=5000",
            MassiveKurse.kerzenAdresse("AAPL", heute - MassiveKurse.VERLAUF_TAGE, heute),
        )
        assertEquals(
            "https://api.massive.com/stocks/v1/dividends?ticker=BRK.B&ex_dividend_date.gte=2024-11-13&limit=1000&sort=ex_dividend_date.asc",
            MassiveKurse.dividendenAdresse("BRK.B", heute - MassiveKurse.VERLAUF_TAGE),
        )
        assertEquals(mapOf("Authorization" to "Bearer geheim"), MassiveKurse.kopf("geheim"))
    }

    @Test
    fun kerzenLeser() {
        val k = MassiveKurse.kerzenLesen(res("kerzen"))!!
        assertEquals(5, k.size)
        assertEquals(Candle(1_793_854_800_000L, 224.0, 226.5, 223.1, 225.9, 41_000_000.0), k.first())
        assertEquals(231.6, k.last().close, 1e-9)
        assertTrue(k.zipWithNext().all { (a, b) -> a.t < b.t })
        // Known security without candles: empty. Error response and everything else: no response.
        assertEquals(emptyList<Candle>(), MassiveKurse.kerzenLesen(res("kerzen_leer")))
        assertNull(MassiveKurse.kerzenLesen(res("fehler")))
        assertNull(MassiveKurse.kerzenLesen("<html>"))
        assertNull(MassiveKurse.kerzenLesen("""{"status":"OK","results":{}}"""))
    }

    @Test
    fun kursAusDenKerzen() {
        val q = MassiveKurse.kursAus("AAPL", MassiveKurse.kerzenLesen(res("kerzen"))!!, mittag)!!
        assertEquals(231.6, q.price, 1e-9)
        assertEquals(233.1, q.prevClose, 1e-9)
        assertEquals(234.2, q.dayHigh, 1e-9)
        assertEquals(230.4, q.dayLow, 1e-9)
        assertEquals(234.2, q.weekHigh52, 1e-9)
        assertEquals(223.1, q.weekLow52, 1e-9)
        assertEquals("USD", q.nativeCurrency)
        // Marked as closing price: market closed, price time on the trading day, source in the field exchange
        assertEquals("CLOSED", q.marketState)
        assertEquals(MassiveKurse.NAME, q.exchange)
        assertEquals(1_794_373_200_000L + 16 * 3_600_000L, q.marketTime)
        assertEquals(mittag, q.updatedAt)
        assertNull(MassiveKurse.kursAus("AAPL", emptyList(), mittag))
    }

    @Test
    fun dividendenLeser() {
        val d = MassiveKurse.dividendenLesen(res("dividenden"))!!
        // Foreign currency and unreadable date drop out; the amount is calculated to today's share count
        assertEquals(2, d.size)
        assertEquals(MarketApi.DividendEvent(20_311L * tag, 0.26), d[0])
        assertEquals(0.27, d[1].amount, 1e-9)
        assertNull(MassiveKurse.dividendenLesen(res("fehler")))
        assertEquals(20_311L, MassiveKurse.tagAus("2025-08-11"))
        assertNull(MassiveKurse.tagAus("2025-13-40"))
        assertNull(MassiveKurse.tagAus("11.08.2025"))
    }

    @Test
    fun wochenUndMonate() {
        val k = MassiveKurse.kerzenLesen(res("kerzen"))!!
        val w = MassiveKurse.verdichten(k, "1wk")
        // Thursday and Friday, then Monday to Wednesday
        assertEquals(2, w.size)
        assertEquals(Candle(1_793_854_800_000L, 224.0, 229.4, 223.1, 228.8, 80_500_000.0), w[0])
        assertEquals(229.0, w[1].open, 1e-9)
        assertEquals(234.2, w[1].high, 1e-9)
        assertEquals(227.5, w[1].low, 1e-9)
        assertEquals(231.6, w[1].close, 1e-9)
        assertEquals(1, MassiveKurse.verdichten(k, "1mo").size)
        assertEquals(k, MassiveKurse.verdichten(k, "1d"))
    }

    // Main source of the chain in the test: delivers or stays empty
    private class Haupt(var liefert: Boolean) : KursQuelle {
        var aufrufe = 0
        override val praefix = ""
        override val waehrung = ""
        override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
            aufrufe++
            return if (liefert) kennungen.associateWith { Quote(it, name = "haupt", price = 1.0) } else emptyMap()
        }
        override suspend fun kerzen(kennung: String, range: String, interval: String): Series {
            aufrufe++
            return if (liefert) Series(listOf(Candle(1L, 1.0, 1.0, 1.0, 1.0))) else Series(emptyList())
        }
        override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series = kerzen(kennung, "", interval)
        override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
        override suspend fun wechselkurse(): Map<String, Double> = emptyMap()
    }

    // Provider in the test: remembers addresses and headers, answers with a fixed status
    private inner class Netz(var code: Int = 200, var text: String? = res("kerzen")) {
        val adressen = ArrayList<String>()
        val koepfe = ArrayList<Map<String, String>>()
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, k -> adressen += a; koepfe += k; MarketApi.Antwort(code, text) }
    }

    @Test
    fun ketteHauptquelleZuerstDannRueckfall() = runBlocking {
        val netz = Netz()
        val haupt = Haupt(true)
        val kette = KursQuellenKette(listOf(haupt, MassiveQuelle(netz.abruf, { "geheim" }, uhr = { mittag })))
        // The main source delivers: no fetch at the fallback
        assertEquals("haupt", kette.kurse(listOf("AAPL")).getValue("AAPL").name)
        assertTrue(kette.kerzen("AAPL", "1y", "1d").candles.isNotEmpty())
        assertEquals(0, netz.adressen.size)
        // The main source stays empty: the fallback delivers the closing price
        haupt.liefert = false
        val q = kette.kurse(listOf("AAPL")).getValue("AAPL")
        assertEquals(231.6, q.price, 1e-9)
        assertEquals(MassiveKurse.NAME, q.exchange)
        assertEquals(1, kette.zuletztAntwortete)
        // The key is only in the header
        assertEquals(1, netz.adressen.size)
        assertTrue(netz.adressen[0].startsWith("https://api.massive.com/v2/aggs/ticker/AAPL/range/1/day/"))
        assertFalse(netz.adressen[0].contains("geheim"))
        assertEquals("Bearer geheim", netz.koepfe[0]["Authorization"])
        // Candles come from the same remembered response
        assertEquals(5, kette.kerzen("AAPL", "1y", "1d").candles.size)
        assertEquals(2, kette.kerzen("AAPL", "6mo", "1wk").candles.size)
        assertEquals(5, kette.kerzenZwischen("AAPL", mittag - 30 * tag, mittag, "1d").candles.size)
        assertEquals(1, netz.adressen.size)
        // No intraday, nothing beyond two years, no window before the plan's history
        assertTrue(kette.kerzen("AAPL", "1d", "2m").candles.isEmpty())
        assertTrue(kette.kerzen("AAPL", "1mo", "30m").candles.isEmpty())
        assertTrue(kette.kerzen("AAPL", "10y", "1wk").candles.isEmpty())
        assertTrue(kette.kerzenZwischen("AAPL", 0L, mittag, "1d").candles.isEmpty())
        // Securities of other exchanges: the source does not apply and does not ask
        assertTrue(kette.kurse(listOf("SAP.DE")).isEmpty())
        assertTrue(kette.kerzen("^GSPC", "1y", "1d").candles.isEmpty())
        assertEquals(1, netz.adressen.size)
    }

    @Test
    fun ohneSchluesselStumm() = runBlocking {
        val netz = Netz()
        var schluessel = ""
        val quelle = MassiveQuelle(netz.abruf, { schluessel }, uhr = { mittag })
        val kette = KursQuellenKette(listOf(Haupt(false), quelle))
        assertTrue(kette.kurse(listOf("AAPL")).isEmpty())
        assertTrue(kette.kerzen("AAPL", "1y", "1d").candles.isEmpty())
        assertTrue(quelle.dividenden("AAPL").isEmpty())
        assertEquals(0, netz.adressen.size)
        // With key it delivers, after removal the remembered data is gone too
        schluessel = " geheim "
        assertEquals(1, kette.kurse(listOf("AAPL")).size)
        assertEquals("Bearer geheim", netz.koepfe[0]["Authorization"])
        schluessel = ""
        assertTrue(kette.kurse(listOf("AAPL")).isEmpty())
        assertEquals(1, netz.adressen.size)
    }

    @Test
    fun kontingentVierJeMinuteUndZwischenspeicher() = runBlocking {
        val netz = Netz()
        var jetzt = mittag
        val kontingent = Abrufkontingent(null) { jetzt }
        val quelle = MassiveQuelle(netz.abruf, { "geheim" }, { kontingent }, { jetzt })
        val werte = listOf("AAPL", "MSFT", "NVDA", "AMZN", "META", "TSLA")
        // Six securities, four fetches; the rest waits for the next minute
        assertEquals(listOf("AAPL", "MSFT", "NVDA", "AMZN"), quelle.kurse(werte).keys.sortedBy { werte.indexOf(it) })
        assertEquals(4, netz.adressen.size)
        assertEquals(4L to 4L, kontingent.stand(Abrufkontingent.MASSIVE))
        jetzt += 61_000L
        assertEquals(6, quelle.kurse(werte).size)
        assertEquals(6, netz.adressen.size)
        // No new fetch for six hours, afterwards again
        jetzt += 5 * 3_600_000L
        assertEquals(6, quelle.kurse(werte).size)
        assertEquals(6, netz.adressen.size)
        jetzt += 3_600_000L
        quelle.kurse(listOf("AAPL"))
        assertEquals(7, netz.adressen.size)
    }

    @Test
    fun meldungenUndPausen() = runBlocking {
        val netz = Netz(code = 401, text = """{"status":"ERROR","error":"API Key was not provided"}""")
        var jetzt = mittag
        var schluessel = "falsch"
        val quelle = MassiveQuelle(netz.abruf, { schluessel }, uhr = { jetzt })
        // Rejected key: message, no second attempt with the same key
        assertTrue(quelle.kurse(listOf("AAPL")).isEmpty())
        assertEquals(NewsRepository.SCHLUESSEL, quelle.meldung)
        quelle.kurse(listOf("AAPL", "MSFT"))
        assertEquals(1, netz.adressen.size)
        // Provider's limit: one minute pause
        schluessel = "richtig"
        netz.code = 429
        assertTrue(quelle.kurse(listOf("AAPL")).isEmpty())
        assertEquals(NewsRepository.LIMIT, quelle.meldung)
        quelle.kurse(listOf("MSFT"))
        assertEquals(2, netz.adressen.size)
        jetzt += 61_000L
        netz.code = 200
        netz.text = res("kerzen")
        assertEquals(1, quelle.kurse(listOf("AAPL")).size)
        assertNull(quelle.meldung)
        // Not in the plan or unknown: remembered like an empty result, no further fetch for this security
        netz.code = 403
        netz.text = res("fehler")
        assertTrue(quelle.kurse(listOf("ZZZZ")).isEmpty())
        assertTrue(quelle.kurse(listOf("ZZZZ")).isEmpty())
        assertEquals(4, netz.adressen.size)
        assertNull(quelle.meldung)
        // Without connection: five minutes of rest
        netz.code = 0
        netz.text = null
        assertTrue(quelle.kurse(listOf("NVDA")).isEmpty())
        quelle.kurse(listOf("AMZN"))
        assertEquals(5, netz.adressen.size)
    }

    @Test
    fun dividendenUeberDieQuelle() = runBlocking {
        val netz = Netz(text = res("dividenden"))
        val quelle = MassiveQuelle(netz.abruf, { "geheim" }, uhr = { mittag })
        assertEquals(2, quelle.dividenden("AAPL").size)
        assertEquals(2, quelle.dividenden("AAPL").size)
        assertEquals(1, netz.adressen.size)
        assertTrue(netz.adressen[0].startsWith("https://api.massive.com/stocks/v1/dividends?ticker=AAPL&ex_dividend_date.gte=2024-11-13"))
        assertTrue(quelle.dividenden("SAP.DE").isEmpty())
        assertTrue(quelle.splits("AAPL").isEmpty())
        assertEquals(1, netz.adressen.size)
    }

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(KursRueckfallTexte.schluessel(true), KursRueckfallTexte.schluessel(false))
        for (deutsch in listOf(true, false)) for (k in KursRueckfallTexte.schluessel(deutsch)) {
            val t = KursRueckfallTexte.text(deutsch, k, listOf("1", "2"))
            assertTrue(k, t.isNotBlank() && !t.contains('–') && !t.contains('—') && !t.contains('{'))
        }
        assertEquals("Schlusskurs vom 11.11.2026", KursRueckfallTexte.text(true, "schluss", listOf("11.11.2026")))
    }

    @Test
    fun kontingentUndQuellenliste() {
        assertEquals(listOf(Abrufkontingent.Grenze(4, 60_000L)), Abrufkontingent.REGELN.getValue(Abrufkontingent.MASSIVE).grenzen)
        assertEquals("kursrueckfall", app.tryfolio.engine.Quellenbuendel.ARTEN.single { "massive.com" in it.hosts }.id)
    }
}
