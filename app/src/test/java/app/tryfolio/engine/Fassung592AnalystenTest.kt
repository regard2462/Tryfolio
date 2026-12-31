package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Analystenbilanz.Urteil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.92: track record of analyst houses and adjusted assessment.
class Fassung592AnalystenTest {

    private val tag = 86_400_000L
    // 14:00 UTC, about market open in New York
    private val start = 18_500L * tag + 14 * 3_600_000L

    private fun t(d: Int) = start + d * tag

    // Daily prices from a function of the day
    private fun pricesOf(tage: Int, kurs: (Int) -> Double) = (0 until tage).map { d -> Candle(t(d), kurs(d), kurs(d), kurs(d), kurs(d)) }

    @Test fun ratingList() {
        assertEquals(2, Analystenbilanz.levelOf("Strong Buy"))
        assertEquals(1, Analystenbilanz.levelOf("Buy"))
        assertEquals(1, Analystenbilanz.levelOf("Outperform"))
        assertEquals(1, Analystenbilanz.levelOf("Overweight"))
        assertEquals(1, Analystenbilanz.levelOf("Sector Outperform"))
        assertEquals(0, Analystenbilanz.levelOf("Market Perform"))
        assertEquals(0, Analystenbilanz.levelOf("Equal-Weight"))
        assertEquals(0, Analystenbilanz.levelOf("Neutral"))
        assertEquals(0, Analystenbilanz.levelOf("Hold"))
        assertEquals(0, Analystenbilanz.levelOf("Sector Weight"))
        assertEquals(-1, Analystenbilanz.levelOf("Underweight"))
        assertEquals(-1, Analystenbilanz.levelOf("Underperform"))
        assertEquals(-1, Analystenbilanz.levelOf("Market Underperform"))
        assertEquals(-1, Analystenbilanz.levelOf("Reduce"))
        assertEquals(-1, Analystenbilanz.levelOf("Sell"))
        assertEquals(-2, Analystenbilanz.levelOf("Strong Sell"))
        assertNull(Analystenbilanz.levelOf(""))
        assertNull(Analystenbilanz.levelOf("Speculative"))
        assertEquals(1, Analystenbilanz.levelFrom(0.6))
        assertEquals(0, Analystenbilanz.levelFrom(-0.4))
        assertEquals(-2, Analystenbilanz.levelFrom(-7.0))
    }

    @Test fun directionCounts() {
        assertEquals(1, Analystenbilanz.directionOf(Urteil("A", 0, "Buy", "Hold", "up")))
        assertEquals(-1, Analystenbilanz.directionOf(Urteil("A", 0, "Hold", "Buy", "down")))
        assertEquals(1, Analystenbilanz.directionOf(Urteil("A", 0, "Outperform", "", "init")))
        assertEquals(-1, Analystenbilanz.directionOf(Urteil("A", 0, "Underweight", "", "init")))
        // Neutral initial rating and reiterations are no judgment about direction
        assertNull(Analystenbilanz.directionOf(Urteil("A", 0, "Neutral", "", "init")))
        assertNull(Analystenbilanz.directionOf(Urteil("A", 0, "Buy", "Buy", "main")))
        assertNull(Analystenbilanz.directionOf(Urteil("A", 0, "Buy", "Buy", "reit")))
        // Contradictory data (upgrade downwards) does not count
        assertNull(Analystenbilanz.directionOf(Urteil("A", 0, "Hold", "Buy", "up")))
        // Unknown grades: the type decides
        assertEquals(1, Analystenbilanz.directionOf(Urteil("A", 0, "Speculative", "", "up")))
    }

    @Test fun returnVersusIndex() {
        val aktie = pricesOf(400) { 100.0 * Math.pow(1.001, it.toDouble()) }
        val flach = pricesOf(400) { 100.0 }
        val schnell = pricesOf(400) { 100.0 * Math.pow(1.002, it.toDouble()) }
        val gegenFlach = Analystenbilanz.excessReturnOver(aktie, flach, t(10), 63)!!
        assertEquals(Math.pow(1.001, 63.0) - 1.0, gegenFlach, 1e-9)
        // Against a more strongly rising index the stock did worse
        assertTrue(Analystenbilanz.excessReturnOver(aktie, schnell, t(10), 63)!! < 0)
        // Without index the simple return
        assertEquals(gegenFlach, Analystenbilanz.excessReturnOver(aktie, null, t(10), 63)!!, 1e-9)
        // Not yet elapsed
        assertNull(Analystenbilanz.excessReturnOver(aktie, flach, t(300), 252))
        // A judgment before market open counts from the closing price of the same day
        assertEquals(gegenFlach, Analystenbilanz.excessReturnOver(aktie, flach, t(10) - 10 * 3_600_000L, 63)!!, 1e-9)
    }

    @Test fun isHerding() {
        val u = listOf(Urteil("A", t(5), "Buy", "Hold", "up"), Urteil("B", t(6), "Buy", "Hold", "up"), Urteil("C", t(7), "Buy", "Hold", "up"),
            Urteil("D", t(40), "Buy", "Hold", "up"))
        val b = Analystenbilanz.assess(u, pricesOf(400) { 100.0 + it }, null)
        assertTrue(b.first { it.urteil.haus == "A" }.herde)
        assertTrue(b.first { it.urteil.haus == "C" }.herde)
        assertFalse(b.first { it.urteil.haus == "D" }.herde)
    }

    // Price rises and falls in sections of 300 days; house A is always right, house B always wrong.
    private fun exchangeRates(): List<Candle> {
        var k = 100.0
        return (0 until 1520).map { d ->
            if (d > 0) k *= if ((d / 300) % 2 == 0) 1.002 else 0.998
            Candle(t(d), k, k, k, k)
        }
    }

    private fun switchVerdicts(): List<Urteil> = buildList {
        listOf(0, 600, 1200).forEach { d ->
            add(Urteil("A", t(d), "Buy", "Hold", "up", ziel = 1000.0))
            add(Urteil("B", t(d), "Underperform", "Hold", "down"))
        }
        listOf(300, 900).forEach { d ->
            add(Urteil("A", t(d), "Hold", "Buy", "down"))
            add(Urteil("B", t(d), "Buy", "Hold", "up"))
        }
    }

    @Test fun hitRecordAndCleanup() {
        val kurse = exchangeRates()
        val index = pricesOf(1520) { 100.0 }
        val e = Analystenbilanz.evaluate(switchVerdicts(), kurse, index, kurs = 120.0, jetzt = t(1519))
        val a = e.haeuser.first { it.name == "A" }
        val b = e.haeuser.first { it.name == "B" }
        // Five judgments per house, all three horizons elapsed (except for the latest: 1200 + 252 < 1519)
        assertEquals(5, a.bewertet)
        assertEquals(1.0, a.quote!!, 1e-9)
        assertEquals(0.0, b.quote!!, 1e-9)
        assertEquals(listOf(5 to 5, 5 to 5, 5 to 5), a.treffer)
        // Shrinkage toward the middle: even five hits do not give 100 %
        assertTrue(a.geschrumpft < 1.0 && a.geschrumpft > 0.6)
        assertTrue(b.geschrumpft > 0.0 && b.geschrumpft < 0.4)
        assertTrue(a.gewicht > b.gewicht)
        assertTrue(a.gewicht <= 1.5 && b.gewicht >= 0.5)
        // Raw, Buy (+1) and Underweight (-1) cancel out, adjusted A counts more
        assertEquals(0.0, e.roh!!, 1e-9)
        assertTrue(e.bereinigt!! > 0.3)
        assertEquals(2, e.aktive)
        assertTrue(e.mitIndex)
        // Total: half right, that is chance
        assertEquals(10, e.gesamt[1].second)
        assertTrue(e.wenigAussagekraft)
        // Price target only from A
        assertEquals(1000.0, e.zielRoh!!, 1e-9)
    }

    @Test fun fewAndOldVerdicts() {
        val kurse = pricesOf(800) { 100.0 + it * 0.1 }
        val u = listOf(
            Urteil("Neu", t(700), "Buy", "Hold", "up", ziel = 90.0),
            Urteil("Alt", t(100), "Sell", "Hold", "down"),
        )
        val e = Analystenbilanz.evaluate(u, kurse, null, kurs = 180.0, jetzt = t(799))
        val neu = e.haeuser.first { it.name == "Neu" }
        val alt = e.haeuser.first { it.name == "Alt" }
        // Below the minimum number no own rate; one hit pulls the shrunk one only slightly above 50 %
        assertNull(neu.quote)
        assertEquals(1, neu.bewertet)
        assertTrue(neu.geschrumpft > 0.5 && neu.geschrumpft < 0.7)
        assertNull(alt.quote)
        assertTrue(alt.geschrumpft < 0.5)
        // Older than a year: no current stance
        assertNull(alt.stufe)
        assertEquals(1, neu.stufe)
        assertEquals(1, e.aktive)
        // Buy with a price target below the price does not fit together
        assertTrue(neu.widerspruch)
        assertFalse(e.mitIndex)
        // Current houses first
        assertEquals("Neu", e.haeuser.first().name)
    }

    @Test fun distributionOf() {
        val v = Analystenbilanz.Verteilung("0m", 6, 18, 14, 3, 3)
        assertEquals(44, v.summe)
        assertEquals((12.0 + 18 - 3 - 6) / 44, v.mittel!!, 1e-9)
        assertNull(Analystenbilanz.Verteilung("0m", 0, 0, 0, 0, 0).mittel)
        assertNotNull(Analystenbilanz.Verteilung("-1m", 0, 1, 0, 0, 0).mittel)
    }
}
