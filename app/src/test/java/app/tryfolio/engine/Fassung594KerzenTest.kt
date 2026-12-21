package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.94: candlestick patterns from daily candles.
class Fassung594KerzenTest {

    private data class K(val o: Double, val h: Double, val l: Double, val c: Double)

    // Twelve calm days with body 1, then six days of decline (abwaerts = true) or rise.
    private fun leadDays(abwaerts: Boolean): MutableList<K> {
        val l = MutableList(12) { K(100.0, 101.5, 98.5, 101.0).let { k -> if (it % 2 == 0) k else K(101.0, 101.5, 98.5, 100.0) } }
        var p = 100.0
        repeat(6) {
            val q = if (abwaerts) p - 1 else p + 1
            l += K(p, maxOf(p, q) + 0.3, minOf(p, q) - 0.3, q)
            p = q
        }
        return l
    }

    private fun patternOf(l: List<K>): Kerzenmuster.Treffer? =
        Kerzenmuster.recognize(l.map { it.o }, l.map { it.h }, l.map { it.l }, l.map { it.c }).last()

    @Test fun hammerAfterDecline() {
        val l = leadDays(true)
        // Body 0.5 at the top, lower shadow 3, no upper one
        l += K(94.0, 94.5, 91.0, 94.5)
        assertEquals("hammer", patternOf(l)?.muster)
        assertEquals(1, patternOf(l)?.richtung)
    }

    @Test fun sameShapeAfterRiseIsHangingMan() {
        val l = leadDays(false)
        l += K(106.0, 106.5, 103.0, 106.5)
        assertEquals("haengender", patternOf(l)?.muster)
        assertEquals(-1, patternOf(l)?.richtung)
    }

    @Test fun shootingStarAfterRise() {
        val l = leadDays(false)
        l += K(106.5, 109.5, 106.0, 106.0)
        assertEquals("sternschnuppe", patternOf(l)?.muster)
    }

    @Test fun engulfing() {
        val l = leadDays(true)
        // Previous day falls 95 -> 94 (part of the run-up), today 93.8 -> 95.5
        l += K(93.8, 95.7, 93.6, 95.5)
        assertEquals("verschlingen_auf", patternOf(l)?.muster)
        val a = leadDays(false)
        a += K(106.2, 106.4, 104.3, 104.5)
        assertEquals("verschlingen_ab", patternOf(a)?.muster)
    }

    @Test fun morningStar() {
        val l = leadDays(true)
        l += K(94.0, 94.2, 91.8, 92.0)   // long down day
        l += K(91.5, 91.9, 91.0, 91.6)   // small body below the previous close
        l += K(91.8, 93.8, 91.7, 93.5)   // closes above the middle (93)
        assertEquals("morgenstern", patternOf(l)?.muster)
    }

    @Test fun threeWhiteSoldiers() {
        val l = leadDays(true)
        l += K(94.0, 95.1, 93.9, 95.0)
        l += K(94.5, 96.1, 94.4, 96.0)
        l += K(95.5, 97.1, 95.4, 97.0)
        assertEquals("soldaten", patternOf(l)?.muster)
    }

    @Test fun dojiWithoutDirection() {
        val l = leadDays(true)
        l += K(94.0, 96.0, 92.0, 94.05)
        assertEquals("doji", patternOf(l)?.muster)
        assertEquals(0, patternOf(l)?.richtung)
    }

    @Test fun noReversalPatternWithoutLeadIn() {
        // Hammer shape after a sideways phase: no hammer
        val l = MutableList(18) { K(100.0, 101.5, 98.5, 101.0) }
        l += K(100.5, 101.0, 97.5, 101.0)
        assertNull(patternOf(l))
    }

    @Test fun nothingWithoutOpen() {
        val l = leadDays(true)
        l += K(94.0, 94.5, 91.0, 94.5)
        val o = l.map { Double.NaN }
        assertNull(Kerzenmuster.recognize(o, l.map { it.h }, l.map { it.l }, l.map { it.c }).last())
    }

    @Test fun interpretationAndRecord() {
        val l = leadDays(true).also { it += K(94.0, 94.5, 91.0, 94.5) }
        val tage = l.indices.map { it.toLong() + 20000 }
        // Too short for an interpretation
        assertNull(Kerzenmuster.patternReading(tage, l.map { it.o }, l.map { it.h }, l.map { it.l }, l.map { it.c }))
        // With a longer history: hammer on the last day
        val lang = MutableList(20) { K(100.0, 101.5, 98.5, 101.0).let { k -> if (it % 2 == 0) k else K(101.0, 101.5, 98.5, 100.0) } } + l
        val t2 = lang.indices.map { it.toLong() + 20000 }
        val d = Kerzenmuster.patternReading(t2, lang.map { it.o }, lang.map { it.h }, lang.map { it.l }, lang.map { it.c })!!
        assertEquals("hammer", d.lage)
        assertEquals(0.0, d.wert, 0.0)
        assertEquals(t2.last(), d.kreuzTag)
        // Balance sheet calculates with opening prices from the candles
        val kerzen = (0 until 400).map { i ->
            val c = 100 + 10 * kotlin.math.sin(i / 7.0)
            Candle(i * 86_400_000L, c - 0.5 * kotlin.math.cos(i / 3.0), c + 1, c - 1, c)
        }
        assertTrue(IndikatorTreffer.allOf(kerzen, listOf("kerzen")).containsKey("kerzen"))
        val ohne = kerzen.map { it.copy(open = 0.0) }
        assertTrue(!IndikatorTreffer.allOf(ohne, listOf("kerzen")).containsKey("kerzen"))
    }
}
