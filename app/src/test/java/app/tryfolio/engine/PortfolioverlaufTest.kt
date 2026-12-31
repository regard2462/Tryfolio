package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Portfolioverlauf.Handel
import app.tryfolio.market.Portfolioverlauf.Waehrung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Portfolio histories in copy trading: time-weighted history from trades, currency, period, metrics.
class PortfolioverlaufTest {

    private val d0 = 20_000L
    private fun ms(d: Long) = Portfolioverlauf.ms(d)
    private fun candlesFor(vararg p: Pair<Long, Double>) = p.map { (d, c) -> Candle(ms(d), c, c, c, c) }

    @Test
    fun congressTimeWeighted() {
        val kurse = mapOf(
            "A" to candlesFor(d0 to 10.0, d0 + 1 to 11.0, d0 + 2 to 12.0, d0 + 3 to 12.0),
            "B" to candlesFor(d0 to 20.0, d0 + 1 to 20.0, d0 + 2 to 10.0, d0 + 3 to 10.0),
            "C" to candlesFor(d0 to 5.0, d0 + 3 to 5.0),
        )
        val handel = listOf(
            Handel(ms(d0), "A", "A Inc", kauf = true, betrag = 100.0, ganz = false, option = false),
            Handel(ms(d0 + 1), "B", "B Inc", kauf = true, betrag = 200.0, ganz = false, option = false),
            Handel(ms(d0 + 2), "A", "A Inc", kauf = false, betrag = 15_000.0, ganz = true, option = false),
            Handel(ms(d0 + 2), "C", "C Inc", kauf = false, betrag = 50.0, ganz = true, option = false),
            Handel(ms(d0 + 1), "D", "ohne Kurs", kauf = true, betrag = 50.0, ganz = false, option = true),
        )
        val v = Portfolioverlauf.congressOf(handel, kurse, ms(d0 + 3))
        assertNotNull(v)
        v!!
        assertEquals(4, v.reihe.size)
        assertEquals(100.0, v.reihe[0].second, 1e-9)
        assertEquals(110.0, v.reihe[1].second, 1e-9)
        // Day 2: 10 A at 12 and 10 B at 10 = 220 versus 310 after the buy of B
        assertEquals(110.0 * 220.0 / 310.0, v.reihe[2].second, 1e-9)
        // after the sale of A only B remains, which does not move
        assertEquals(v.reihe[2].second, v.reihe[3].second, 1e-9)
        assertEquals(1, v.ohneKurs)
        assertEquals(1, v.ohneBestand)
        assertEquals(listOf("B"), v.bestand.map { it.first })
        assertEquals(4, v.handel.size)
    }

    @Test
    fun congressWithoutPurchases() {
        val kurse = mapOf("A" to candlesFor(d0 to 10.0, d0 + 1 to 11.0))
        val v = Portfolioverlauf.congressOf(listOf(Handel(ms(d0), "A", "A", false, 100.0, true, false)), kurse, ms(d0 + 1))
        assertTrue(v!!.reihe.isEmpty())
    }

    @Test
    fun currencyWithDailyRate() {
        val usd = listOf(ms(d0) to 100.0, ms(d0 + 1) to 110.0)
        val fx = candlesFor(d0 to 1.0, d0 + 1 to 1.1)
        val eur = Portfolioverlauf.convertAmount(usd, Waehrung.USD, Waehrung.EUR, fx)
        assertEquals(100.0, eur[0].second, 1e-9)
        assertEquals(100.0, eur[1].second, 1e-9)
        val zurueck = Portfolioverlauf.convertAmount(eur, Waehrung.EUR, Waehrung.USD, fx)
        assertEquals(110.0, zurueck[1].second, 1e-9)
        // unchanged without prices
        assertEquals(usd, Portfolioverlauf.convertAmount(usd, Waehrung.USD, Waehrung.EUR, emptyList()))
    }

    @Test
    fun dayPointsFromDailyPrices() {
        val k = candlesFor(*(0L until 30L).map { (d0 + it) to (100.0 + it) }.toTypedArray())
        val r = Portfolioverlauf.seriesFromPrices(k)
        // every trading day one point
        assertEquals((0L until 30L).map { ms(d0 + it) }, r.map { it.first })
        assertEquals(129.0, r.last().second, 1e-9)
    }

    @Test
    fun windowStartsAtHundred() {
        val r = listOf(ms(d0) to 50.0, ms(d0 + 10) to 100.0, ms(d0 + 20) to 150.0)
        val f = Portfolioverlauf.windowOf(r, ms(d0 + 5))
        assertEquals(listOf(ms(d0 + 5) to 100.0, ms(d0 + 10) to 200.0, ms(d0 + 20) to 300.0), f)
        // period before the series: from its start
        assertEquals(100.0, Portfolioverlauf.windowOf(r, ms(d0 - 100)).first().second, 1e-9)
    }

    @Test
    fun metricsFromSeries() {
        val r = listOf(ms(d0) to 100.0, ms(d0 + 200) to 120.0, ms(d0 + 400) to 90.0, ms(d0 + 730) to 135.0)
        val k = Portfolioverlauf.metricsFor(r)!!
        assertEquals(0.35, k.gesamt, 1e-9)
        assertEquals(-0.25, k.maxVerlust, 1e-9)
        assertEquals(1.35.pow(365.25 / 730) - 1, k.proJahr!!, 1e-9)
        assertNull(k.schwankung)
        // no annual return below one year
        assertNull(Portfolioverlauf.metricsFor(listOf(ms(d0) to 100.0, ms(d0 + 100) to 110.0))!!.proJahr)
    }

    @Test
    fun rollForwardWithLargestPositions() {
        val reihe = listOf(ms(d0) to 100.0, ms(d0 + 30) to 110.0)
        val kurse = mapOf(
            "A" to candlesFor(d0 to 10.0, d0 + 30 to 10.0, d0 + 37 to 20.0),
            "B" to candlesFor(d0 to 10.0, d0 + 30 to 10.0, d0 + 37 to 10.0),
        )
        val f = Portfolioverlauf.rollForward(reihe, ms(d0), listOf("A" to 0.5, "B" to 0.5), kurse)
        assertEquals(3, f.size)
        assertEquals(165.0, f.last().second, 1e-9)
        // without prices the series stays
        assertEquals(reihe, Portfolioverlauf.rollForward(reihe, ms(d0), listOf("X" to 1.0), emptyMap()))
    }

    // Bundled history file: all investors, gapless quarters, series matching the reporting dates.
    @Test
    fun bundledHistories() {
        fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { java.io.File(it) }.first { it.exists() }.readText()
        val d = Portfolioverlauf.readFrom(asset("copytrading/verlauf.json"))
        val investoren = app.tryfolio.market.Investoren.readFrom(asset("copytrading/investoren.json"))
        // Without history: investors whose filings cover less than half with prices in some quarter (watsa, soros,
        // renaissance, citadel, tudor, gamco), plus those without a gapless sequence of quarters (norges reports only half-yearly,
        // thiel and scion have empty or missing quarters). Built with tools/sec/verlauf_bauen.py.
        assertEquals(
            investoren.map { it.id }.toSet() - setOf("watsa", "soros", "renaissance", "citadel", "tudor", "gamco", "thiel", "norges", "scion"),
            d.investoren.keys,
        )
        for (inv in investoren.filter { it.id in d.investoren }) {
            val v = d.investoren.getValue(inv.id)
            // nvidia has only reported since quarter 2023-12-31
            assertTrue(inv.id, v.quartale.size >= if (inv.id == "nvidia") 12 else 16)
            // Quarters three months apart, the last one as in investoren.json
            v.quartale.zipWithNext().forEach { (a, b) -> assertTrue(inv.id, (b.stichtag - a.stichtag) / 86_400_000L in 89L..93L) }
            assertEquals(inv.id, Portfolioverlauf.iso(inv.aktuell!!.stichtag), v.quartale.last().stichtag)
            assertTrue(inv.id, v.quartale.all { it.abgedeckt in 0.5..1.0 })
            assertTrue(inv.id, v.quartale.drop(1).all { q -> q.bewegungen.all { it.art in setOf("neu", "mehr", "weniger", "raus") } })
            // Weekly series from the first reporting date at 100, ascending, same length in both currencies
            assertEquals(v.usd.size, v.eur.size)
            assertTrue(inv.id, v.usd.size >= if (inv.id == "nvidia") 150 else 200)
            assertEquals(v.quartale.first().stichtag, v.usd.first().first)
            assertEquals(100.0, v.usd.first().second, 1e-6)
            assertTrue(inv.id, v.usd.zipWithNext().all { (a, b) -> b.first > a.first } && v.usd.all { it.second > 0 })
            // no jumps over 40 % from week to week (sign of wrong prices or splits). Exceptions with a main position,
            // verified against the prices: nvidia (Arm plus 62 % in the week to 09.02.2024, CoreWeave plus 56 % to 16.05.2025)
            // and pif (Lucid plus 53 % and plus 65 % in one week). There the limit is 1.7, an unadjusted split would be more.
            val grenze = if (inv.id == "nvidia" || inv.id == "pif") 1.7 else 1.4
            assertTrue(inv.id, v.usd.zipWithNext().all { (a, b) -> b.second / a.second in 0.6..grenze })
        }
    }

    @Test
    fun readFileAndMarks() {
        val text = """{"stand":"2026-10-14","quelle":"x","investoren":{"buffett":{"quartale":[
            {"stichtag":"2026-03-31","eingereicht":"2026-05-15","wertUsd":1.0e11,"positionen":40,"abgedeckt":0.99,"bewegungen":[]},
            {"stichtag":"2026-06-30","eingereicht":"2026-08-14","wertUsd":1.1e11,"positionen":41,"abgedeckt":0.98,
             "bewegungen":[["AAPL","Apple Inc.","mehr",3.2,1.5e9],["HPQ","HP Inc.","raus",-100.0,-8.0e8],["OXY","Occidental","neu",100.0,2.0e8]]}],
            "woche":{"t":["2026-03-31","2026-04-03","2026-10-09"],"usd":[100.0,101.5,108.2],"eur":[100.0,100.9,104.0]}}}}"""
        val d = Portfolioverlauf.readFrom(text)
        assertEquals(Portfolioverlauf.iso("2026-10-14"), d.stand)
        val inv = d.investoren.getValue("buffett")
        assertEquals(2, inv.quartale.size)
        assertEquals(3, inv.usd.size)
        assertEquals(104.0, inv.seriesOf(Waehrung.EUR).last().second, 1e-9)
        val marken = Portfolioverlauf.quarterMarks(inv) { _, b, kauf -> (if (kauf) "K:" else "V:") + b.joinToString(",") { it.kuerzel } }
        assertEquals(listOf("K:AAPL,OXY", "V:HPQ"), marken.map { it.second })
        assertTrue(marken.all { it.first == Portfolioverlauf.iso("2026-06-30") })
        // broken file
        assertTrue(Portfolioverlauf.readFrom("{").investoren.isEmpty())
    }
}
