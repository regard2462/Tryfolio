package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.engine.Empfindlichkeit.Faktor
import app.tryfolio.engine.Szenarien.Messung
import app.tryfolio.engine.Szenarien.Posten
import app.tryfolio.engine.Szenarien.Steigung
import app.tryfolio.engine.Szenarien.Szenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.exp
import kotlin.math.ln

// Calculation examples "What if": fixed series and fixed slopes, no network.
class SzenarienTest {
    private val tagMs = 86_400_000L
    private val ersterFreitag = 16_808L

    private fun seriesOf(renditen: DoubleArray): List<Candle> {
        var kurs = 100.0
        val aus = ArrayList<Candle>()
        for (i in 0..renditen.size) {
            if (i > 0) kurs *= exp(renditen[i - 1])
            val freitag = (ersterFreitag + 7L * i) * tagMs + 12 * 3_600_000L
            aus += Candle(freitag, kurs, kurs, kurs, kurs)
        }
        return aus
    }

    private fun randomValue(n: Int, seed: Long, sigma: Double = 0.02): DoubleArray = Random(seed).let { r -> DoubleArray(n) { r.nextGaussian() * sigma } }

    private fun measurementOf(faktor: Faktor, gesamt: Double, h1: Double, h2: Double, se: Double = 0.0) = Messung(mapOf(faktor to Steigung(gesamt, se, h1 to h2)))

    private fun itemOf(symbol: String, wert: Double = 100.0, messbar: Boolean = true, waehrung: Map<String, Double> = mapOf("EUR" to 1.0)) =
        Posten(symbol, symbol, wert, messbar, waehrung)

    // Weekly returns with known dependency: y = 0.8 * market + b * size + noise
    private fun dependentSeries(n: Int, b: Double, seed: Long, bHalb2: Double = b): Triple<List<Candle>, List<Candle>, List<Candle>> {
        val m = randomValue(n, seed)
        val g = randomValue(n, seed + 1)
        val r = randomValue(n, seed + 2, 0.004)
        val y = DoubleArray(n) { 0.8 * m[it] + (if (it < n / 2) b else bHalb2) * g[it] + r[it] }
        return Triple(seriesOf(y), seriesOf(m), seriesOf(g))
    }

    @Test(timeout = 20_000)
    fun fourWeekBlocksHitTheKnownSlope() {
        val (w, m, g) = dependentSeries(480, -0.6, 51)
        val me = Szenarien.measureUp(w, m, mapOf(Faktor.OEL to g))
        val st = me.steigungen[Faktor.OEL]!!
        assertEquals(-0.6, st.gesamt, 0.1)
        assertEquals(-0.6, st.haelften.first, 0.2)
        assertEquals(-0.6, st.haelften.second, 0.2)
        assertTrue(st.se > 0.0)
    }

    @Test(timeout = 20_000)
    fun tooShortSeriesWithoutMeasurement() {
        val (w, m, g) = dependentSeries(120, -0.6, 52)
        assertTrue(Szenarien.measureUp(w, m, mapOf(Faktor.OEL to g)).steigungen.isEmpty())
        // missing candles of the size: no measurement of this size
        val (w2, m2, _) = dependentSeries(480, -0.6, 53)
        assertTrue(Szenarien.measureUp(w2, m2, mapOf(Faktor.OEL to emptyList())).steigungen.isEmpty())
    }

    @Test(timeout = 20_000)
    fun alternatingSignOfHalvesIsNotSupported() {
        val (w, m, g) = dependentSeries(480, 0.9, 54, bHalb2 = -0.9)
        assertNull(Szenarien.measureUp(w, m, mapOf(Faktor.OEL to g)).steigungen[Faktor.OEL])
    }

    @Test(timeout = 20_000)
    fun ratesInPointsActPerPoint() {
        val n = 480
        val m = randomValue(n, 61)
        val z = randomValue(n, 62, 0.1)
        val r = randomValue(n, 63, 0.004)
        val y = DoubleArray(n) { 0.8 * m[it] - 0.05 * z[it] + r[it] }
        // Rate series as a level in points: sum of the changes
        var stand = 4.0
        val zinsen = ArrayList<Candle>()
        for (i in 0..n) {
            if (i > 0) stand += z[i - 1]
            val t = (ersterFreitag + 7L * i) * tagMs + 12 * 3_600_000L
            zinsen += Candle(t, stand + 20.0, stand + 20.0, stand + 20.0, stand + 20.0)
        }
        val me = Szenarien.measureUp(seriesOf(y), seriesOf(m), mapOf(Faktor.ZINS10J to zinsen))
        val st = me.steigungen[Faktor.ZINS10J]!!
        assertEquals(-0.05, st.gesamt, 0.02)
        assertEquals(1.0, Szenarien.shockInput(Szenario.ZINS, 1.0), 0.0)
    }

    @Test(timeout = 20_000)
    fun rangeWithTwoStandardErrorsCappedAtZero() {
        val st = Steigung(0.4, 0.1, 0.3 to 0.5)
        assertEquals(0.3 - 0.2, st.grenzen.first, 1e-12)
        assertEquals(0.5 + 0.2, st.grenzen.second, 1e-12)
        // positive slope: never below zero
        val nah = Steigung(0.2, 0.3, 0.1 to 0.3)
        assertEquals(0.0, nah.grenzen.first, 0.0)
        assertEquals(0.3 + 0.6, nah.grenzen.second, 1e-12)
        // negative slope: never above zero
        val neg = Steigung(-0.2, 0.3, -0.1 to -0.3)
        assertEquals(-0.3 - 0.6, neg.grenzen.first, 1e-12)
        assertEquals(0.0, neg.grenzen.second, 0.0)
        // Effect in the portfolio: gold +30 %, range 0 % to ...
        val z = Szenarien.calculateIt(Szenario.GOLD, 30.0, listOf(itemOf("A")), mapOf("A" to Messung(mapOf(Faktor.GOLD to nah))))
        assertEquals(0.0, z.von, 0.0)
        assertEquals(exp(0.9 * ln(1.3)) - 1.0, z.bis, 1e-12)
        // Gold falls: the same slope acts negatively, the bounds swap
        val f = Szenarien.calculateIt(Szenario.GOLD, -30.0, listOf(itemOf("A")), mapOf("A" to Messung(mapOf(Faktor.GOLD to nah))))
        assertEquals(exp(0.9 * ln(0.7)) - 1.0, f.von, 1e-12)
        assertEquals(0.0, f.bis, 0.0)
    }

    @Test(timeout = 20_000)
    fun positionWithoutEvidenceCountsZero() {
        val n = 400
        val me = Szenarien.measureUp(seriesOf(randomValue(n, 31)), seriesOf(randomValue(n, 32)), mapOf(Faktor.OEL to seriesOf(randomValue(n, 33))))
        assertNull(me.steigungen[Faktor.OEL])
        val z = Szenarien.calculateIt(Szenario.OEL, 30.0, listOf(itemOf("A"), itemOf("B")), mapOf("A" to me, "B" to measurementOf(Faktor.OEL, 0.5, 0.4, 0.6)))
        assertEquals(0.5, z.belegt, 1e-9)
        assertEquals(1, z.beitraege.size)
        assertEquals("B", z.beitraege[0].posten.symbol)
        val nurA = Szenarien.calculateIt(Szenario.OEL, 30.0, listOf(itemOf("A")), mapOf("A" to me))
        assertEquals(0.0, nurA.von, 0.0)
        assertEquals(0.0, nurA.bis, 0.0)
        assertEquals(0.0, nurA.belegt, 0.0)
        assertTrue(nurA.beitraege.isEmpty())
    }

    @Test(timeout = 20_000)
    fun positionWithoutCandlesHasNoMeasurement() {
        val z = Szenarien.calculateIt(Szenario.GOLD, 30.0, listOf(itemOf("X")), emptyMap())
        assertEquals(0.0, z.von, 0.0)
        assertEquals(0.0, z.bis, 0.0)
        assertEquals(0.0, z.belegt, 0.0)
    }

    @Test(timeout = 20_000)
    fun weightsAndSignsInPortfolio() {
        val ps = listOf(itemOf("A", 300.0), itemOf("B", 100.0))
        val me = mapOf("A" to measurementOf(Faktor.GOLD, 1.5, 1.4, 1.6), "B" to measurementOf(Faktor.GOLD, -0.2, -0.1, -0.3))
        val z = Szenarien.calculateIt(Szenario.GOLD, 30.0, ps, me)
        val x = ln(1.3)
        val aLo = exp(1.4 * x) - 1.0
        val aHi = exp(1.6 * x) - 1.0
        val bLo = exp(-0.3 * x) - 1.0
        val bHi = exp(-0.1 * x) - 1.0
        assertEquals(0.75 * aLo + 0.25 * bLo, z.von, 1e-12)
        assertEquals(0.75 * aHi + 0.25 * bHi, z.bis, 1e-12)
        assertEquals(1.0, z.belegt, 1e-12)
        // largest contribution first
        assertEquals("A", z.beitraege[0].posten.symbol)
        // Gold falls: the sign flips
        val faellt = Szenarien.calculateIt(Szenario.GOLD, -30.0, ps, me)
        assertTrue(faellt.bis < 0.0 || faellt.von < 0.0)
        assertTrue(faellt.von < z.von)
    }

    @Test(timeout = 20_000)
    fun ratesAndDollarAreNotComputable() {
        assertTrue(!Szenario.ZINS.berechenbar)
        assertTrue(!Szenario.DOLLAR.berechenbar)
        val me = mapOf("A" to measurementOf(Faktor.ZINS10J, -0.05, -0.04, -0.06))
        val z = Szenarien.calculateIt(Szenario.ZINS, 1.0, listOf(itemOf("A")), me)
        assertEquals(0.0, z.von, 0.0)
        assertEquals(0.0, z.bis, 0.0)
        assertEquals(0.0, z.belegt, 0.0)
        assertTrue(z.beitraege.isEmpty())
        // affected: position with previous relationship and direction
        val b = Szenarien.affectedHoldings(Szenario.ZINS, listOf(itemOf("A", 300.0), itemOf("B", 100.0)), me, "EUR")!!
        assertEquals(listOf("A"), b.betroffen.map { it.symbol })
        assertEquals(-1, b.betroffen[0].richtung)
        assertEquals(0.75, b.anteil, 1e-12)
        // computable scenarios have no list without a number
        assertNull(Szenarien.affectedHoldings(Szenario.OEL, listOf(itemOf("A")), me, "EUR"))
    }

    @Test(timeout = 20_000)
    fun dollarShowsPositionsWithDollarShare() {
        val usd = itemOf("US", 100.0, waehrung = mapOf("USD" to 1.0))
        val halb = itemOf("MIX", 100.0, waehrung = mapOf("USD" to 0.5, "EUR" to 0.5))
        val eur = itemOf("DE", 200.0)
        val b = Szenarien.affectedHoldings(Szenario.DOLLAR, listOf(usd, halb, eur), emptyMap(), "EUR")!!
        assertEquals(listOf("US", "MIX"), b.betroffen.map { it.symbol })
        assertEquals(1.0, b.betroffen[0].dollar, 1e-12)
        assertEquals(0.5, b.betroffen[1].dollar, 1e-12)
        assertEquals(0.5, b.anteil, 1e-12)
        // Dollar as home currency: the share in other currencies counts
        assertEquals(0.0, Szenarien.dollarShare(usd.waehrung, "USD"), 0.0)
        assertEquals(1.0, Szenarien.dollarShare(eur.waehrung, "USD"), 1e-12)
        assertEquals(0.5, Szenarien.dollarShare(halb.waehrung, "EUR"), 1e-12)
        // Shares are normalized
        assertEquals(1.0, Szenarien.dollarShare(mapOf("USD" to 2.0), "EUR"), 1e-12)
    }

    @Test(timeout = 20_000)
    fun portfolioOnlyCashOrEmpty() {
        val leer = Szenarien.calculateIt(Szenario.OEL, 30.0, emptyList(), emptyMap())
        assertEquals(0.0, leer.von, 0.0)
        assertEquals(0.0, leer.belegt, 0.0)
        assertTrue(leer.beitraege.isEmpty())
        assertNull(Szenarien.affectedHoldings(Szenario.DOLLAR, emptyList(), emptyMap(), "EUR"))
        // Cash and derivatives are not measurable items
        val nurBar = Szenarien.calculateIt(Szenario.OEL, 30.0, listOf(itemOf("BAR", 500.0, messbar = false)), mapOf("BAR" to measurementOf(Faktor.OEL, 1.0, 1.0, 1.0)))
        assertEquals(0.0, nurBar.von, 0.0)
        assertEquals(0.0, nurBar.bis, 0.0)
        assertEquals(0.0, nurBar.belegt, 0.0)
        // Non-measurable items stay in the denominator: the evidenced share refers to all items
        val mit = Szenarien.calculateIt(Szenario.OEL, 30.0, listOf(itemOf("A", 100.0), itemOf("D", 100.0, messbar = false)), mapOf("A" to measurementOf(Faktor.OEL, 0.5, 0.5, 0.5)))
        assertEquals(0.5, mit.belegt, 1e-12)
        assertEquals(0.5 * (exp(0.5 * ln(1.3)) - 1.0), mit.von, 1e-12)
    }

    @Test(timeout = 20_000)
    fun strongFallStaysFinite() {
        val z = Szenarien.calculateIt(Szenario.OEL, -100.0, listOf(itemOf("A")), mapOf("A" to measurementOf(Faktor.OEL, 0.5, 0.4, 0.6)))
        assertTrue(z.von.isFinite() && z.bis.isFinite())
        assertTrue(z.von >= -1.0)
    }

    @Test(timeout = 20_000)
    fun displayOrder() {
        assertEquals(-0.02 to -0.05, Szenarien.displayOrder(-0.05, -0.02))
        assertEquals(0.02 to 0.05, Szenarien.displayOrder(0.02, 0.05))
        assertEquals(-0.01 to 0.03, Szenarien.displayOrder(-0.01, 0.03))
    }

    private val heute = 20_400L

    @Test(timeout = 20_000)
    fun eventsShowAffectedWithoutNumber() {
        val i = Einflussverzeichnis.buildIndex(null, null)
        val bestand = listOf(
            Bestand(Wertbild("NVDA", null, "US"), "Nvidia", 0.3),
            Bestand(Wertbild("XOM", null, "US"), "Exxon", 0.2),
            Bestand(Wertbild("JPM", null, "US"), "Bank", 0.5),
        )
        val tw = Szenarien.eventOf(Szenarien.Ereignis.TAIWAN, i, bestand, heute)
        assertEquals(listOf("NVDA"), tw.betroffen.map { it.symbol })
        assertEquals(0.3, tw.anteil, 1e-12)
        assertEquals(Einflussverzeichnis.Art.ABGELEITET, tw.betroffen[0].art)
        val ho = Szenarien.eventOf(Szenarien.Ereignis.HORMUS, i, bestand, heute)
        assertEquals(listOf("XOM"), ho.betroffen.map { it.symbol })
        val leer = Szenarien.eventOf(Szenarien.Ereignis.TAIWAN, i, emptyList(), heute)
        assertTrue(leer.betroffen.isEmpty())
        assertEquals(0.0, leer.anteil, 0.0)
    }

    @Test(timeout = 20_000)
    fun embargoHitsIndustriesWithConcentratedCommodities() {
        val roh = """{"v":1,"stand":"2026-11-10","jahr":2024,"quelle":"USGS","rohstoffe":[
            {"id":"GALLIUM","de":"Gallium","en":"Gallium","l":[{"c":"CN","p":99}],"k":1,"s":1},
            {"id":"KUPFER","de":"Kupfer","en":"Copper","l":[{"c":"CL","p":23},{"c":"CD","p":14},{"c":"PE","p":11}],"k":1,"s":1}],
            "branchen":{"ELEKTRO":["GALLIUM","KUPFER"],"BAU":["KUPFER"]}}"""
        val i = Einflussverzeichnis.buildIndex(null, roh)
        val bestand = listOf(
            Bestand(Wertbild("CHIP", "ELEKTRO", "US"), "Chip", 0.4),
            Bestand(Wertbild("BAU1", "BAU", "DE"), "Bau", 0.4),
            Bestand(Wertbild("OHNE", null, "US"), "Ohne", 0.2),
        )
        val z = Szenarien.eventOf(Szenarien.Ereignis.EMBARGO, i, bestand, heute)
        assertEquals(listOf("CHIP"), z.betroffen.map { it.symbol })
        assertEquals(listOf("GALLIUM"), z.betroffen[0].rohstoffe.map { it.id })
        assertEquals(0.4, z.anteil, 1e-12)
    }

    @Test(timeout = 20_000)
    fun scenarioLevelsContainTheDefault() {
        for (s in Szenario.entries) assertTrue(s.name, s.standard in s.stufen)
        assertEquals(listOf(-30.0, 30.0, 60.0), Szenario.OEL.stufen)
        assertEquals(listOf(-1.0, 1.0, 2.0), Szenario.ZINS.stufen)
        assertEquals(listOf(-20.0, -10.0, 10.0), Szenario.DOLLAR.stufen)
    }

    @Test(timeout = 20_000)
    fun exchangeRateRemovesSpuriousLink() {
        // The security depends only on the exchange rate, gold moves half with the exchange rate: without it gold appears evidenced
        val n = 2000
        val m = randomValue(n, 71)
        val fx = randomValue(n, 72)
        val eigen = randomValue(n, 73)
        val r = randomValue(n, 74, 0.004)
        val gold = DoubleArray(n) { 0.7 * fx[it] + 0.7 * eigen[it] }
        val y = DoubleArray(n) { 0.5 * m[it] + 0.9 * fx[it] + r[it] }
        val ohne = Szenarien.measureUp(seriesOf(y), seriesOf(m), mapOf(Faktor.GOLD to seriesOf(gold)))
        assertNotNull(ohne.steigungen[Faktor.GOLD])
        val mit = Szenarien.measureUp(seriesOf(y), seriesOf(m), mapOf(Faktor.GOLD to seriesOf(gold)), seriesOf(fx))
        assertNull(mit.steigungen[Faktor.GOLD])
    }

    @Test(timeout = 20_000)
    fun exchangeRateKeepsRealLink() {
        val n = 2000
        val m = randomValue(n, 81)
        val fx = randomValue(n, 82)
        val gold = randomValue(n, 83)
        val r = randomValue(n, 84, 0.004)
        val y = DoubleArray(n) { 0.5 * m[it] + 0.3 * fx[it] + 1.2 * gold[it] + r[it] }
        val mit = Szenarien.measureUp(seriesOf(y), seriesOf(m), mapOf(Faktor.GOLD to seriesOf(gold)), seriesOf(fx))
        assertEquals(1.2, mit.steigungen[Faktor.GOLD]!!.gesamt, 0.1)
    }

    // Own value (slider): the calculation holds for any value within the bounds, not only for the presets
    @Test(timeout = 20_000)
    fun arbitraryValuesWithinLimits() {
        val st = Steigung(0.4, 0.1, 0.3 to 0.5)
        val m = mapOf("A" to Messung(mapOf(Faktor.OEL to st)))
        for (v in listOf(-60.0, -45.0, -10.0, 0.0, 15.0, 45.0, 100.0)) {
            val z = Szenarien.calculateIt(Szenario.OEL, v, listOf(itemOf("A")), m)
            val x = ln(1.0 + v / 100.0)
            val (lo, hi) = st.grenzen
            assertEquals(minOf(exp(lo * x), exp(hi * x)) - 1.0, z.von, 1e-12)
            assertEquals(maxOf(exp(lo * x), exp(hi * x)) - 1.0, z.bis, 1e-12)
            assertEquals(v, z.schock, 0.0)
        }
        // the further the value goes up, the larger the effect with a positive slope
        val a = Szenarien.calculateIt(Szenario.OEL, 20.0, listOf(itemOf("A")), m).bis
        val b = Szenarien.calculateIt(Szenario.OEL, 80.0, listOf(itemOf("A")), m).bis
        assertTrue(b > a && a > 0.0)
    }

    @Test(timeout = 20_000)
    fun limitsOfCustomValues() {
        assertEquals(-60.0, Szenarien.clampValue(Szenario.OEL, -90.0), 0.0)
        assertEquals(100.0, Szenarien.clampValue(Szenario.KUPFER, 250.0), 0.0)
        assertEquals(-3.0, Szenarien.clampValue(Szenario.ZINS, -7.0), 0.0)
        assertEquals(3.0, Szenarien.clampValue(Szenario.ZINS, 3.0), 0.0)
        assertEquals(-30.0, Szenarien.clampValue(Szenario.DOLLAR, -50.0), 0.0)
        assertEquals(30.0, Szenarien.clampValue(Szenario.DOLLAR, 99.0), 0.0)
        assertEquals(30.0, Szenarien.clampValue(Szenario.GOLD, Double.NaN), 0.0)
        // all presets lie within the bounds
        Szenario.entries.forEach { s -> s.stufen.forEach { assertTrue(it >= s.min && it <= s.max) } }
    }

    @Test(timeout = 20_000)
    fun dollarConversionForAnyStock() {
        val p = listOf(itemOf("A", 100.0, waehrung = mapOf("USD" to 1.0)))
        val a = Szenarien.dollarConversionEffect(p, "EUR", -25.0)!!
        val b = Szenarien.dollarConversionEffect(p, "EUR", 25.0)!!
        assertEquals(-0.25, a, 1e-12)
        assertEquals(0.25, b, 1e-12)
    }
}
