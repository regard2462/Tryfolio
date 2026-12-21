package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

// Version 5.92: track record of the chart indicators with artificial price series.
class Fassung592IndikatorTrefferTest {

    private val tag = 86_400_000L
    private val beginn = 1_500_000_000_000L

    // Candles from closing prices; open = close of the previous day.
    private fun candlesFor(schluss: List<Double>, umsatz: Double = 0.0): List<Candle> = schluss.mapIndexed { i, c ->
        val o = if (i == 0) c else schluss[i - 1]
        Candle(beginn + i * tag, o, maxOf(o, c) * 1.002, minOf(o, c) * 0.998, c, umsatz)
    }

    // Calm wave with a length of 200 days: when the price crosses the average, it continues in this direction for a long time.
    private val welle = (0 until 2520).map { 100.0 * exp(0.3 * sin(2 * PI * it / 200.0)) }

    @Test fun crossingTheAverage() {
        // 60 days flat, then a jump up and later one down
        val s = List(60) { 100.0 } + List(40) { 110.0 } + List(40) { 90.0 }
        val h = s.map { it * 1.001 }
        val t = s.map { it * 0.999 }
        val sig = IndikatorTreffer.signalsOf("sma50", s, h, t, List(s.size) { 0.0 })
        assertEquals(1, sig[60])
        assertEquals(-1, sig[100])
        assertEquals(2, sig.count { it != 0 })
    }

    @Test fun waveHitsAndIsRecognizable() {
        val b = IndikatorTreffer.allOf(candlesFor(welle), listOf("sma50", "macd"))
        assertNotNull(b["sma50"])
        val s50 = b["sma50"]!!
        assertTrue("Signale ${s50.signale}", s50.signale in 20..30)
        assertEquals(1.0, s50.treffer!!, 1e-9)
        // Up and down about equally often: without signal about half
        assertTrue("Vergleich ${s50.vergleich}", s50.vergleich!! in 0.4..0.6)
        assertEquals(IndikatorTreffer.Stufe.ERKENNBAR, s50.stufe)
        // ab is the first day with a signal, not the start of the series: the average needs 50 days of run-up
        val start = Math.floorDiv(beginn, tag)
        assertTrue("ab ${s50.ab - start}", s50.ab - start in 50..150)
        assertTrue(b["macd"]!!.signale > 0)
    }

    @Test fun levelsOf() {
        assertEquals(IndikatorTreffer.Stufe.GERING, IndikatorTreffer.levelOf(0.56, 0.54, 100))
        assertEquals(IndikatorTreffer.Stufe.ERKENNBAR, IndikatorTreffer.levelOf(0.70, 0.54, 100))
        assertEquals(IndikatorTreffer.Stufe.UMGEKEHRT, IndikatorTreffer.levelOf(0.35, 0.54, 100))
        // Few signals: 10 percentage points are not enough
        assertEquals(IndikatorTreffer.Stufe.GERING, IndikatorTreffer.levelOf(0.64, 0.54, 12))
        assertEquals(IndikatorTreffer.Stufe.ZU_WENIG, IndikatorTreffer.levelOf(1.0, 0.5, 4))
    }

    @Test fun tooFewSignals() {
        // Steadily rising: the price never crosses the 200-day average
        val s = (0 until 600).map { 100.0 + it * 0.1 }
        val b = IndikatorTreffer.allOf(candlesFor(s), listOf("sma200"))["sma200"]!!
        assertEquals(0, b.signale)
        assertNull(b.treffer)
        assertEquals(IndikatorTreffer.Stufe.ZU_WENIG, b.stufe)
    }

    @Test fun rsiLeavesTheZone() {
        // A long fall pushes the RSI below 30, the recovery lifts it above again: a signal for rising prices
        val s = (0 until 40).map { 100.0 - it * 1.0 } + (1..40).map { 61.0 + it * 1.0 }
        val sig = IndikatorTreffer.signalsOf("rsi", s, s, s, List(s.size) { 0.0 })
        val i = sig.indexOfFirst { it != 0 }
        assertTrue("Signal bei $i", i in 40..50)
        assertEquals(1, sig[i])
    }

    @Test fun obvNeedsVolume() {
        val ohne = IndikatorTreffer.allOf(candlesFor(welle), listOf("obv"))
        assertTrue(ohne.isEmpty())
        val mit = IndikatorTreffer.allOf(candlesFor(welle, umsatz = 1_000.0), listOf("obv"))
        assertTrue(mit["obv"]!!.signale > 0)
    }

    @Test fun atrWarnsOnTurbulence() {
        // Two calm years, then strong swings: a warning at the start of the turmoil, none after that
        val r = java.util.Random(7)
        val ruhig = (0 until 500).map { 100.0 * (1 + 0.003 * r.nextGaussian()) }
        val wild = (0 until 60).map { 100.0 * (1 + 0.05 * r.nextGaussian()) }
        val s = ruhig + wild
        val k = candlesFor(s)
        val sig = IndikatorTreffer.signalsOf("atr", k.map { it.close }, k.map { it.high }, k.map { it.low }, List(s.size) { 0.0 })
        val warnungen = sig.withIndex().filter { it.value != 0 }.map { it.index }
        assertTrue("Warnungen $warnungen", warnungen.any { it in 500..520 } && warnungen.none { it > 520 })
    }

    @Test fun shortSeriesWithoutRecord() {
        assertTrue(IndikatorTreffer.allOf(candlesFor(List(40) { 100.0 }), listOf("sma50")).isEmpty())
    }
}
