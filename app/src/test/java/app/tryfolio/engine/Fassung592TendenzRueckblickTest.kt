package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sin
import kotlin.math.sqrt

// Version 5.92: review of the tendency. Cut-off dates without looking into the future, returns with roll, hit rate
// against base rate, Newey-West, track record and practice proposal only with a proven tendency.
class Fassung592TendenzRueckblickTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    private fun isOpinionNoise(i: Int) = sin(i * 12.9898 + 78.233) * 43758.5453 % 1.0

    // Weekly series from 2000: x oscillates, y follows -x with noise.
    private val start = dayOf("2000-01-07")
    private val x = (0 until 900).map { i -> start + 7L * i to 10 * sin(i / 9.0) }
    private val y = (0 until 900).map { i -> start + 7L * i to -10 * sin(i / 9.0) + 3 * isOpinionNoise(i) }

    // ------------------------------------------------------------ cut-off dates

    @Test fun referenceDatesSeeNoFuture() {
        val a = TendenzRueckblick.counterMoveCases(x, y, -1, saison = false)
        assertTrue(a.size > 300)
        // Everything after the cut changed grossly: the cases up to the cut stay the same
        val schnitt = start + 7L * 600
        val y2 = y.map { (t, v) -> if (t > schnitt) t to v * 5 + 40 else t to v }
        val x2 = x.map { (t, v) -> if (t > schnitt) t to -v else t to v }
        val b = TendenzRueckblick.counterMoveCases(x2, y2, -1, saison = false)
        assertEquals(a.filter { it.tag <= schnitt }, b.filter { it.tag <= schnitt })
        assertTrue(a.filter { it.tag > schnitt } != b.filter { it.tag > schnitt })
    }

    @Test fun trainingTimeFiveYears() {
        val f = TendenzRueckblick.counterMoveCases(x, y, -1, saison = false)
        assertTrue(f.first().tag - start >= TendenzRueckblick.LERN_TAGE)
        assertTrue(f.first().tag - start < TendenzRueckblick.LERN_TAGE + 14)
    }

    @Test fun referenceDateLikeTheApp() {
        // On the cut-off date the same classification as Fruehindikatoren.classificationFromSeries with the series up to then
        val f = TendenzRueckblick.counterMoveCases(x, y, -1, saison = false)
        val k = f[200]
        val e = Fruehindikatoren.classificationFromSeries(x.filter { it.first <= k.tag }, y.filter { it.first <= k.tag }, -1, saison = false)!!
        assertEquals(Eingepreist.tendencyOf(e), k.tendenz)
        assertEquals(e.ampel, k.ampel)
        // The other way round for interest rates
        val z = TendenzRueckblick.counterMoveCases(x, y, -1, saison = false, umgekehrt = true)
        assertEquals(-k.tendenz, z[200].tendenz)
    }

    @Test fun datedSignalsSeeNoFuture() {
        val t0 = dayOf("2024-01-01") * 86_400_000L
        val kurse = (0 until 400).map { i -> Candle(t0 + i * 86_400_000L, 0.0, 0.0, 0.0, 100.0 + i * 0.1) }
        val index = (0 until 400).map { i -> Candle(t0 + i * 86_400_000L, 0.0, 0.0, 0.0, 100.0) }
        val zeit = t0 + 100 * 86_400_000L
        val a = TendenzRueckblick.datedSignals(kurse, index, zeit, 1, emptyList(), 21)!!
        // Prices after the cut-off date change nothing
        val spaeter = kurse.mapIndexed { i, c -> if (i > 121) c.copy(close = 500.0) else c }
        val b = TendenzRueckblick.datedSignals(spaeter, index, zeit, 1, emptyList(), 21)!!
        assertEquals(a, b)
        assertEquals(kurse[121].t, a.first)
        // Too few prices after the signal: no case
        assertNull(TendenzRueckblick.datedSignals(kurse, index, t0 + 390 * 86_400_000L, 1, emptyList(), 21))
    }

    // ------------------------------------------------------------ Returns

    @Test fun returnAndRate() {
        val k = listOf(0L to 100.0, 7L to 110.0, 14L to 121.0, 21L to 99.0)
        assertEquals(0.1, TendenzRueckblick.yieldOf(k, 0, 1)!!, 1e-9)
        assertEquals(0.21, TendenzRueckblick.yieldOf(k, 0, 2)!!, 1e-9)
        // Entry only at the next price
        assertEquals(0.1, TendenzRueckblick.yieldOf(k, 5, 1)!!, 1e-9)
        // Does not reach that far
        assertNull(TendenzRueckblick.yieldOf(k, 0, 5))
        // Yield falls by 0.5 points: bonds gain +0.5
        val z = listOf(0L to 4.0, 7L to 3.5)
        assertEquals(0.5, TendenzRueckblick.yieldOf(z, 0, 1, TendenzRueckblick.Art.ZINS)!!, 1e-9)
    }

    @Test fun rollWithoutJump() {
        // Contango: contract 2 costs 2 more. At expiry the old second becomes the first, the price stays the same
        val tab = listOf(
            1L to doubleArrayOf(50.0, 52.0, 54.0, 56.0),
            2L to doubleArrayOf(50.0, 52.0, 54.0, 56.0),
            3L to doubleArrayOf(52.0, 54.0, 56.0, 58.0),
            4L to doubleArrayOf(52.52, 54.54, 56.56, 58.58),
        )
        val mit = TendenzRueckblick.rollAdjustedSeries(tab)
        assertEquals(100.0, mit[2].second, 1e-9)
        assertEquals(101.0, mit[3].second, 1e-9)
        assertEquals(1, TendenzRueckblick.rollOption(tab))
        // Without roll there would be a jump of 4 % that was never traded
        val ohne = TendenzRueckblick.rollAdjustedSeries(tab, bereinigt = false)
        assertEquals(104.0, ohne[2].second, 1e-9)
    }

    // ------------------------------------------------------------ Evaluation

    @Test fun hitRateAgainstBaseRate() {
        // 10 cut-off dates, 4 weeks apart: 6 with long (5 rise), 2 with short (1 falls), 2 without direction (fall)
        val m = listOf(
            1 to 0.02, 1 to 0.01, 1 to 0.03, 1 to 0.01, 1 to 0.02, 1 to -0.01,
            -1 to -0.02, -1 to 0.01, 0 to -0.01, 0 to -0.03,
        ).mapIndexed { i, (r, v) -> TendenzRueckblick.Messung(28L * i, r, v) }
        val z = TendenzRueckblick.evaluate(m, 1)!!
        assertEquals(8, z.n)
        assertEquals(6.0 / 8, z.treffer, 1e-9)
        // Base rate: 6 of 10 rose, 4 fell; 6 long and 2 short
        assertEquals((6 * 0.6 + 2 * 0.4) / 8, z.grund, 1e-9)
        assertEquals((0.02 + 0.01 + 0.03 + 0.01 + 0.02 - 0.01 + 0.02 - 0.01) / 8, z.mittel, 1e-9)
        assertEquals(8, z.unabhaengig)
        assertFalse(z.belegt)
    }

    @Test fun neweyWestWithAndWithoutOverlap() {
        val z = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0)
        // Gap larger than the length: simple error (with divisor n)
        val weit = TendenzRueckblick.neweyWest(longArrayOf(0, 10, 20, 30, 40), z, 7)
        val m = z.average()
        assertEquals(sqrt(z.sumOf { (it - m) * (it - m) }) / 5, weit, 1e-12)
        // Equal values close together count jointly: the error grows
        val d = doubleArrayOf(1.0, 1.0, 3.0, 3.0)
        val getrennt = TendenzRueckblick.neweyWest(longArrayOf(0, 100, 200, 300), d, 7)
        val zusammen = TendenzRueckblick.neweyWest(longArrayOf(0, 0, 200, 200), d, 7)
        assertEquals(getrennt * sqrt(2.0), zusammen, 1e-12)
    }

    @Test fun overlappingCasesNotCountedTwice() {
        val m = (0 until 52).map { TendenzRueckblick.Messung(7L * it, 1, 0.01) }
        assertEquals(4, TendenzRueckblick.independentCases(m, 7 * 13).size)
        // Counted separately per security
        val zwei = m + m.map { it.copy(gruppe = "B") }
        assertEquals(8, TendenzRueckblick.independentCases(zwei, 7 * 13).size)
    }

    @Test fun supportedOnlyWithEnoughCasesAndHighT() {
        // 60 weeks, every second rises clearly in the tendency direction, cut-off dates without direction fluctuate around zero
        val m = (0 until 120).map { i ->
            if (i % 2 == 0) TendenzRueckblick.Messung(7L * i, 1, 0.02 + 0.01 * isOpinionNoise(i))
            else TendenzRueckblick.Messung(7L * i, 0, 0.01 * isOpinionNoise(i))
        }
        val z = TendenzRueckblick.evaluate(m, 1)!!
        assertTrue(z.t > TendenzRueckblick.T_SCHWELLE)
        assertTrue(z.treffer - z.grund >= TendenzRueckblick.VORSPRUNG)
        assertTrue(z.belegt)
        // Only 15 cases: too few
        assertFalse(TendenzRueckblick.evaluate(m.take(30), 1)!!.belegt)
    }

    // ------------------------------------------------------------ track record and proposal

    private fun zr(w: Int, t: Double, belegt: Boolean) = TendenzRueckblick.Zeitraum(w, 50, 30, 0.6, 0.5, 0.02, t, t, listOf(0.01, 0.02), belegt)

    @Test fun recordPicksBestSupported() {
        val s = TendenzRueckblick.Signal(
            TendenzRueckblick.GEPRUEFT,
            gruppen = mapOf("alle" to listOf(zr(4, 2.9, true), zr(13, 3.4, true), zr(26, 3.8, false)), "rot" to listOf(zr(26, 4.0, true))),
        )
        assertEquals(13, TendenzRueckblick.balanceOf(s, Fruehwarnung.Ampel.GELB)!!.zeitraum!!.wochen)
        // Today red and the red cases are proven on their own
        val rot = TendenzRueckblick.balanceOf(s, Fruehwarnung.Ampel.ROT)!!
        assertEquals("rot", rot.gruppe)
        assertEquals(26, rot.zeitraum!!.wochen)
        // Nothing proven: no track record with period, so no proposal
        val leer = TendenzRueckblick.balanceOf(TendenzRueckblick.Signal(TendenzRueckblick.GEPRUEFT, gruppen = mapOf("alle" to listOf(zr(4, 1.5, false)))))!!
        assertFalse(leer.belegt)
        assertNull(TendenzRueckblick.balanceOf(null))
        assertFalse(TendenzRueckblick.balanceOf(TendenzRueckblick.Signal(TendenzRueckblick.ZU_KURZ))!!.geprueft)
    }

    @Test fun fileRoundTrip() {
        val d = TendenzRueckblick.Datei("2026-10-28", 2.71, mapOf("rohoel" to TendenzRueckblick.Signal(TendenzRueckblick.GEPRUEFT, gruppen = mapOf("alle" to listOf(zr(13, 3.0, true))))))
        assertEquals(d, TendenzRueckblick.readFrom(TendenzRueckblick.writeOut(d)))
    }

    @Test fun suggestionDirectionAndTerm() {
        val jetzt = LocalDate.of(2026, 10, 28).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val call = TendenzRueckblick.betOf("CL=F", 1, 13, 71.3, 0.35, jetzt)!!
        assertTrue(call.call)
        // Term at least 1.5 times 13 weeks, but not much longer
        val tage = (call.verfall - jetzt) / 86_400_000.0
        assertTrue(tage >= TendenzRueckblick.horizonDays(13))
        assertTrue(tage < TendenzRueckblick.horizonDays(13) + 35)
        // Strike at the money
        assertEquals(72.5, call.strike, 1e-9)
        assertTrue(call.hebel > 1)
        assertTrue(call.zeitwertWoche > 0)
        val put = TendenzRueckblick.betOf("SHY", -1, 4, 82.4, 0.02, jetzt)!!
        assertFalse(put.call)
        assertNull(TendenzRueckblick.betOf("CL=F", 0, 13, 71.3, 0.35, jetzt))
        // Underlyings: oil as future, bonds as SHY, cyclical against defensive in two legs
        assertEquals(listOf("CL=F" to 1), TendenzRueckblick.signalUnderlyings(Fruehindikatoren.CUSHING))
        assertEquals(listOf("ZW=F" to 1), TendenzRueckblick.signalUnderlyings(TendenzRueckblick.keyOf(Fruehindikatoren.DUERRE, "ZW=F")))
        assertEquals(listOf("SHY" to 1), TendenzRueckblick.signalUnderlyings(Fruehindikatoren.ERSTANTRAEGE))
        assertEquals(listOf("XLY" to 1, "XLP" to -1), TendenzRueckblick.signalUnderlyings(TendenzRueckblick.ZYKLISCH))
    }
}
