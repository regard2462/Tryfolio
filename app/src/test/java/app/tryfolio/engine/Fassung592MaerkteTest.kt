package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.market.Markterwartung
import app.tryfolio.market.Prognose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.92: markets (bubble detector, rate expectation, sector rotation, sector portfolio, worry barometer,
// what the market expects).
class Fassung592MaerkteTest {

    private val tag = 86_400_000L

    // Daily prices from a fixed day, one price every calendar day.
    private fun pricesOf(werte: List<Double>, start: Long = 1_700_000_000_000L): List<Candle> =
        werte.mapIndexed { i, v -> Candle(start + i * tag, v, v, v, v) }

    @Test fun bubbleThresholds() {
        assertEquals(Ampel.GRUEN, Blasen.priceEarningsOrNull(16.0)!!.ampel)
        assertEquals(Ampel.GELB, Blasen.priceEarningsOrNull(22.0)!!.ampel)
        assertEquals(Ampel.ROT, Blasen.priceEarningsOrNull(25.0)!!.ampel)
        assertNull(Blasen.priceEarningsOrNull(-3.0))
        assertNull(Blasen.priceEarningsOrNull(null))
        // Wilshire 60,000 points (about 60 trillion dollars) with 30 trillion GDP: 200 %
        val b = Blasen.buffett(60_000.0, 30e12)!!
        assertEquals(200.0, b.wert, 1e-9)
        assertEquals(Ampel.ROT, b.ampel)
        assertEquals(Ampel.GRUEN, Blasen.buffett(25_000.0, 30e12)!!.ampel)
        // P/E 25 means 4 % earnings yield; at 5 % bond interest minus one point
        val p = Blasen.premiumOf(25.0, 5.0)!!
        assertEquals(-1.0, p.wert, 1e-9)
        assertEquals(Ampel.ROT, p.ampel)
        assertEquals(Ampel.GRUEN, Blasen.premiumOf(12.5, 4.0)!!.ampel)
        // Earnings growth: much growth is green (speaks against a bubble)
        assertEquals(Ampel.GRUEN, Blasen.profitOf(12.0)!!.ampel)
        assertEquals(Ampel.ROT, Blasen.profitOf(1.0)!!.ampel)
        assertEquals(Ampel.ROT, Blasen.breadthOf(20.0, 5.0)!!.ampel)
        assertEquals(Ampel.GRUEN, Blasen.breadthOf(10.0, 12.0)!!.ampel)
    }

    @Test fun bubbleConcentrationAndEarnings() {
        // Ten giants with 100 each, 90 small ones with 10 each: 1000 of 1900
        val w = List(10) { 100.0 } + List(90) { 10.0 }
        val k = Blasen.concentrationIndicator(w)!!
        assertEquals(1000.0 / 1900.0 * 100, k.wert, 1e-9)
        assertEquals(Ampel.ROT, k.ampel)
        assertNull(Blasen.concentrationIndicator(List(20) { 1.0 }))
        // All expected with 10 % more earnings; loss makers do not count
        val g = List(60) { Blasen.Gewinne(1000.0 + it, 50.0, 2.0, 2.2) } + Blasen.Gewinne(5000.0, 10.0, -1.0, 3.0)
        assertEquals(10.0, Blasen.aggregateEarningsGrowth(g)!!, 1e-9)
        assertNull(Blasen.aggregateEarningsGrowth(g.take(10)))
        // An absurd expectation counts at most double
        val ausreisser = List(60) { Blasen.Gewinne(1000.0, 50.0, 2.0, 2.0) } + Blasen.Gewinne(1000.0, 50.0, 2.0, 200.0)
        assertEquals(1.0 / 61 * 100, Blasen.aggregateEarningsGrowth(ausreisser)!!, 1e-9)
    }

    @Test fun bubbleRankAndTotal() {
        // Rising series: the last week as high as never
        assertEquals(100.0, Blasen.rankOf(List(100) { it })!!, 1e-9)
        // Falling series: as little as never
        assertEquals(0.0, Blasen.rankOf(List(100) { 1000 - it })!!, 1e-9)
        assertNull(Blasen.rankOf(List(30) { it }))
        val rot = Blasen.Indikator("a", 1.0, Ampel.ROT)
        val gruen = Blasen.Indikator("b", 1.0, Ampel.GRUEN)
        val gelb = Blasen.Indikator("c", 1.0, Ampel.GELB)
        assertEquals(Blasen.Stufe.HOCH, Blasen.overallOf(listOf(rot, rot, gelb)))
        assertEquals(Blasen.Stufe.ERHOEHT, Blasen.overallOf(listOf(rot, gruen, gelb)))
        assertEquals(Blasen.Stufe.GERING, Blasen.overallOf(listOf(gruen, gruen, gelb)))
        assertNull(Blasen.overallOf(listOf(rot, rot)))
    }

    @Test fun bubbleSectorAndGdp() {
        // Steadily to 2.5 times over a year: 150 % a year and far above the 200-day line
        val heiss = pricesOf((0..400).map { 100.0 * Math.pow(2.5, it / 365.0) })
        val s = Blasen.sectorBubble("SMH", heiss)!!
        assertTrue(s.jahr > 140)
        assertTrue(s.zu200 > 20)
        assertEquals(Ampel.ROT, s.ampel)
        val ruhig = Blasen.sectorBubble("XLU", pricesOf(List(400) { 50.0 }))!!
        assertEquals(Ampel.GRUEN, ruhig.ampel)
        assertNull(Blasen.sectorBubble("X", pricesOf(List(100) { 1.0 })))
        val text = """[{"page":1},[{"date":"2025","value":30769700000000},{"date":"2024","value":29298013000000},{"date":"2026","value":null}]]"""
        assertEquals(2025 to 30769700000000.0, Blasen.parseGdp(text))
        assertNull(Blasen.parseGdp("kaputt"))
    }

    @Test fun rateExpectationContracts() {
        val k = Zinserwartung.futuresContracts(2026, 11, 3)
        assertEquals(listOf("ZQX26.CBT", "ZQZ26.CBT", "ZQF27.CBT"), k.map { it.symbol })
        assertEquals(2027 to 1, k[2].jahr to k[2].monat)
        val alle = Zinserwartung.futuresContracts(2026, 10)
        val kurse = alle.mapIndexed { i, c -> c.symbol to (96.10 - i * 0.05) }.toMap()
        val pfad = Zinserwartung.pathFor(alle, kurse + ("ZQV26.CBT" to 150.0))
        // Price 150 is an error and drops out
        assertEquals(alle.size - 1, pfad.size)
        val e = Zinserwartung.expectationOf(pfad)!!
        assertEquals(100 - 96.05, e.heute.zins, 1e-9)
        assertEquals(e.heute.zins + 0.15, e.in3!!.zins, 1e-9)
        // 0.6 points higher after twelve months: 2.4 steps of 0.25 each
        assertEquals(2.4, e.schritte!!, 1e-9)
        assertNull(Zinserwartung.expectationOf(pfad.take(1)))
    }

    @Test fun sectorRotationAndReason() {
        val start = 1_700_000_000_000L
        // Three months: semiconductors and software strong at first, weak in the last month; utilities and consumer staples the other way round
        fun seriesOf(vorher: Double, zuletzt: Double) = pricesOf((0..120).map { i -> if (i <= 90) 100 * (1 + vorher * i / 90) else 100 * (1 + vorher) * (1 + zuletzt * (i - 90) / 30) }, start)
        val k = Branchentrends.BRANCHEN.associate { b ->
            b.symbol to when (b.symbol) {
                "SMH", "IGV" -> seriesOf(0.20, -0.08)
                "XLU", "XLP" -> seriesOf(-0.05, 0.06)
                else -> seriesOf(0.02, 0.0)
            }
        }
        val r = Branchentrends.computeRotation(k, vix = 3.0, zins = 0.0)!!
        assertEquals(setOf("XLU", "XLP"), r.nach.map { it.symbol }.toSet())
        assertEquals(setOf("SMH", "IGV"), r.aus.map { it.symbol }.toSet())
        assertEquals(Branchentrends.Grund.SICHERHEIT, r.grund)
        // The other way round: risk appetite
        val b = Branchentrends.BRANCHEN.associateBy { it.symbol }
        assertEquals(Branchentrends.Grund.RISIKOFREUDE, Branchentrends.groundFor(listOf(b["SMH"]!!, b["XLY"]!!), listOf(b["XLU"]!!, b["XLP"]!!), null, null))
        // Out of commodities and semiconductors into defensives: safety, even without a rising VIX
        assertEquals(Branchentrends.Grund.SICHERHEIT, Branchentrends.groundFor(listOf(b["XLU"]!!, b["KIE"]!!, b["XLP"]!!), listOf(b["GDX"]!!, b["SMH"]!!, b["XME"]!!), 0.0, -0.3))
        assertEquals(Branchentrends.Grund.ABSICHERUNG, Branchentrends.groundFor(listOf(b["GDX"]!!), emptyList(), 4.0, null))
        assertEquals(Branchentrends.Grund.ZINSANSTIEG, Branchentrends.groundFor(listOf(b["KBE"]!!, b["XLI"]!!, b["SMH"]!!), emptyList(), 0.0, 0.4))
        // All equal: no rotation
        val gleich = Branchentrends.BRANCHEN.associate { it.symbol to seriesOf(0.02, 0.01) }
        val keine = Branchentrends.computeRotation(gleich)!!
        assertTrue(keine.nach.isEmpty() && keine.aus.isEmpty())
        assertNull(Branchentrends.computeRotation(emptyMap()))
    }

    @Test fun industryPortfolio() {
        val k = pricesOf((0..40).map { 100.0 + it })
        val d = Branchentrends.portfolioOf(k, 30)
        assertEquals(1000.0, d.first().second, 1e-9)
        assertEquals(1000.0 * 140 / 110, d.last().second, 1e-9)
        assertTrue(Branchentrends.portfolioOf(k, 365).isEmpty())
        assertEquals(2, Branchentrends.portfolioOf(k, 1).size)
    }

    @Test fun worryBarometer() {
        // Little read for a year, very much in the last week: extreme fear
        val a = List(358) { 300 } + List(7) { 3000 }
        val b = List(358) { 200 } + List(7) { 900 }
        val s = Stimmungsbarometer.worriesOf(listOf(a, b), 1_800_000_000_000L)!!
        assertTrue(s.wert < 5)
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_ANGST, s.stufe)
        assertTrue(s.verlauf.isNotEmpty())
        assertEquals(1_800_000_000_000L, s.verlauf.last().first)
        // Calm last week after much worry: greed side
        val ruhig = Stimmungsbarometer.worriesOf(listOf(List(200) { 1000 } + List(7) { 10 }), 0L)!!
        assertTrue(ruhig.wert > 95)
        assertNull(Stimmungsbarometer.worriesOf(listOf(List(30) { 1 }), 0L))
    }

    private fun marketOf(titel: String, p: Double) =
        Prognose.Markt(Prognose.Quelle.POLYMARKET, titel, titel, titel, listOf(Prognose.Seite("Yes", p, p, p), Prognose.Seite("No", 1 - p, 1 - p, 1 - p)), null, 1.0, 0L, true)

    private fun eventOf(titel: String, ende: Long, volumen: Double, maerkte: List<Prognose.Markt>) =
        Prognose.Ereignis(Prognose.Quelle.POLYMARKET, titel, titel, "", "", "", "", volumen, 0.0, ende, maerkte, "")

    @Test fun marketExpectationElection() {
        val fed = Markterwartung.THEMEN.first { it.schluessel == "fed" }
        val liste = listOf(
            eventOf("Fed Decision in December?", 300, 10.0, listOf(marketOf("No change", 0.7))),
            eventOf("Fed Decision in October?", 200, 5.0, listOf(marketOf("No change", 0.9))),
            eventOf("Fed Decision in September?", 50, 99.0, listOf(marketOf("No change", 1.0))),
            eventOf("How many dissent at the Fed meeting?", 100, 1000.0, listOf(marketOf("2", 0.5))),
        )
        // Expired ones drop out, then the next
        assertEquals("Fed Decision in October?", Markterwartung.pickFrom(fed, liste, 150)!!.titel)
        val iran = Markterwartung.THEMEN.first { it.schluessel == "iran" }
        val l2 = listOf(eventOf("US-Iran deal?", 500, 10.0, listOf(marketOf("Yes", 0.2))), eventOf("Will the U.S. invade Iran?", 600, 80.0, listOf(marketOf("Yes", 0.1))))
        assertEquals("Will the U.S. invade Iran?", Markterwartung.pickFrom(iran, l2, 0)!!.titel)
        assertNull(Markterwartung.pickFrom(iran, emptyList(), 0))
    }

    @Test fun marketExpectationOutcomes() {
        // Outcomes are mutually exclusive: the most likely ones, without those under 3 %
        val e = eventOf("Fed", 1, 1.0, listOf(marketOf("25 bps cut", 0.72), marketOf("No change", 0.25), marketOf("50 bps cut", 0.02), marketOf("Hike", 0.01)))
        assertEquals(listOf("25 bps cut", "No change"), Markterwartung.topOutcomes(e).map { it.first })
        // Thresholds (sum far above 1): those near 50 %, by title
        val oel = eventOf("WTI", 1, 1.0, listOf(marketOf("↑ 80", 0.95), marketOf("↑ 90", 0.55), marketOf("↑ 100", 0.2), marketOf("↓ 70", 0.4), marketOf("↓ 60", 0.97)))
        assertEquals(listOf("↑ 100", "↑ 90", "↓ 70"), Markterwartung.topOutcomes(oel).map { it.first })
        val ja = eventOf("US recession by end of 2026?", 1, 1.0, listOf(marketOf("", 0.12)))
        assertEquals(listOf("Yes" to 0.12), Markterwartung.topOutcomes(ja))
    }

    @Test fun heatmapPeriodsMatchIndustries() {
        // The heatmap uses the periods of the sectors in the same order as the timeline
        assertEquals(listOf(1, 7, 30, 91, 182, 365), Branchentrends.ZEITRAEUME)
        assertNotNull(Branchentrends.changeBetween(pricesOf(List(400) { 1.0 + it }), 365))
    }
}
