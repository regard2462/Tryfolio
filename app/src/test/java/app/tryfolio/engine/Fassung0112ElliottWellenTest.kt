package app.tryfolio.engine

import app.tryfolio.i18n.ChartZusatzTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Wave counting in the extended chart (0.86): guide lines by Fibonacci ratios, rule check, snapping, saving.
// All figures invented.
class Fassung0112ElliottWellenTest {

    // Upward impulse: wave 1 from 100 to 120, pullback to 108, wave 3 to 150, pullback to 135, wave 5 to 160
    private val impuls = listOf(100.0, 120.0, 108.0, 150.0, 135.0, 160.0)

    private fun priceQuoteOf(l: List<ElliottWellen.Hilfslinie>, anteil: Double) = l.first { it.anteil == anteil }.kurs

    @Test fun wave2RetracementShows50And61Point8() {
        val l = ElliottWellen.guideLines(impuls.take(2))
        assertEquals(2, l.size)
        assertTrue(l.all { it.welle == 2 })
        assertEquals(110.0, priceQuoteOf(l, 0.5), 1e-9)
        assertEquals(120.0 - 20.0 * 0.618, priceQuoteOf(l, 0.618), 1e-9)
    }

    @Test fun wave3HasExtension161Point8OfWave1FromPoint2() {
        val l = ElliottWellen.guideLines(impuls.take(3))
        assertEquals(1, l.size)
        assertEquals(3, l[0].welle)
        assertEquals(108.0 + 20.0 * 1.618, l[0].kurs, 1e-9)
    }

    @Test fun wave4RetracementShows23Point6And38Point2OfWave3() {
        val l = ElliottWellen.guideLines(impuls.take(4))
        assertTrue(l.all { it.welle == 4 })
        // Wave 3 is 42 long
        assertEquals(150.0 - 42.0 * 0.236, priceQuoteOf(l, 0.236), 1e-9)
        assertEquals(150.0 - 42.0 * 0.382, priceQuoteOf(l, 0.382), 1e-9)
    }

    @Test fun wave5Has61Point8And100PercentOfWave1FromPoint4() {
        val l = ElliottWellen.guideLines(impuls.take(5))
        assertTrue(l.all { it.welle == 5 })
        assertEquals(135.0 + 20.0 * 0.618, priceQuoteOf(l, 0.618), 1e-9)
        assertEquals(155.0, priceQuoteOf(l, 1.0), 1e-9)
    }

    @Test fun onlyLinesForCurrentStateAndNoneAfterPoint5() {
        assertTrue(ElliottWellen.guideLines(emptyList()).isEmpty())
        assertTrue(ElliottWellen.guideLines(impuls.take(1)).isEmpty())
        assertEquals(listOf(2, 1, 2, 2), (2..5).map { ElliottWellen.guideLines(impuls.take(it)).size })
        assertTrue(ElliottWellen.guideLines(impuls).isEmpty())
        assertTrue(ElliottWellen.guideLines(impuls + 130.0).isEmpty())
    }

    @Test fun downwardImpulseComputesMirrored() {
        val ab = impuls.map { 300.0 - it }
        val l = ElliottWellen.guideLines(ab.take(2))
        // Wave 1 from 200 to 180, pullback upwards
        assertEquals(190.0, priceQuoteOf(l, 0.5), 1e-9)
        assertEquals(180.0 + 20.0 * 0.618, priceQuoteOf(l, 0.618), 1e-9)
        assertEquals(300.0 - 108.0 - 20.0 * 1.618, priceQuoteOf(ElliottWellen.guideLines(ab.take(3)), 1.618), 1e-9)
    }

    @Test fun validImpulseViolatesNoRule() {
        assertTrue(ElliottWellen.verify(impuls).isEmpty())
        assertTrue(ElliottWellen.verify(impuls.map { 300.0 - it }).isEmpty())
        // A tie is no violation: wave 2 ends exactly at the start of wave 1, wave 4 exactly at the end of wave 1
        assertTrue(ElliottWellen.verify(listOf(100.0, 120.0, 100.0, 150.0, 120.0, 160.0)).isEmpty())
    }

    @Test fun wave2BeyondStartIsViolation() {
        assertEquals(listOf(ElliottWellen.Regel.WELLE2), ElliottWellen.verify(listOf(100.0, 120.0, 95.0)))
        // Downward: wave 2 above 200
        assertEquals(listOf(ElliottWellen.Regel.WELLE2), ElliottWellen.verify(listOf(200.0, 180.0, 205.0)))
    }

    @Test fun wave4IntoWave1RangeIsViolation() {
        assertEquals(listOf(ElliottWellen.Regel.WELLE4), ElliottWellen.verify(listOf(100.0, 120.0, 108.0, 150.0, 118.0)))
        assertEquals(listOf(ElliottWellen.Regel.WELLE4), ElliottWellen.verify(listOf(200.0, 180.0, 192.0, 150.0, 182.0)))
    }

    @Test fun wave3AsShortestAppliesOnlyWithPoint5() {
        // Wave 1 30 long, wave 3 20, wave 5 35
        val punkte = listOf(100.0, 130.0, 120.0, 140.0, 135.0, 170.0)
        assertTrue(ElliottWellen.verify(punkte.take(5)).isEmpty())
        assertEquals(listOf(ElliottWellen.Regel.WELLE3), ElliottWellen.verify(punkte))
        // As long as wave 1 is not the shortest
        assertTrue(ElliottWellen.verify(listOf(100.0, 130.0, 120.0, 150.0, 140.0, 170.0)).isEmpty())
    }

    @Test fun severalViolationsComeInWaveOrder() {
        assertEquals(
            listOf(ElliottWellen.Regel.WELLE2, ElliottWellen.Regel.WELLE3, ElliottWellen.Regel.WELLE4),
            ElliottWellen.verify(listOf(100.0, 130.0, 95.0, 110.0, 120.0, 160.0)),
        )
    }

    @Test fun noViolationWithoutDirectionOrWithFewPoints() {
        assertTrue(ElliottWellen.verify(listOf(100.0, 100.0, 90.0)).isEmpty())
        assertTrue(ElliottWellen.verify(listOf(100.0, 120.0)).isEmpty())
        assertTrue(ElliottWellen.verify(listOf(100.0, Double.NaN, 90.0)).isEmpty())
    }

    @Test fun pointSnapsToCandleHighOrLow() {
        assertEquals(110.0, ElliottWellen.snapPrice(110.0, 100.0, 104.0, 108.0, false), 0.0)
        assertEquals(100.0, ElliottWellen.snapPrice(110.0, 100.0, 104.0, 103.0, false), 0.0)
        // Exactly in the middle the high wins
        assertEquals(110.0, ElliottWellen.snapPrice(110.0, 100.0, 104.0, 105.0, false), 0.0)
        // Line and comparison show only closing prices
        assertEquals(104.0, ElliottWellen.snapPrice(110.0, 100.0, 104.0, 109.0, true), 0.0)
    }

    @Test fun pointsAreNamedZeroToCAndAtMostNine() {
        assertEquals(listOf("0", "1", "2", "3", "4", "5", "A", "B", "C"), (0 until ElliottWellen.PUNKTE_MAX).map { ElliottWellen.markOf(it) })
        assertEquals("", ElliottWellen.markOf(9))
    }

    private fun tallyOf(n: Int) = ElliottWellen.buildFrom(impuls.plus(listOf(140.0, 150.0, 130.0)).take(n).mapIndexed { i, p -> ZeichenPunkt(1_000L * (i + 1), p) })

    @Test fun waveCountIsSavedAndRead() {
        val z = tallyOf(6)
        assertEquals(ChartZeichnungen.ELLIOTT, z.art)
        assertEquals(6, ElliottWellen.pointsOf(z).size)
        val text = ChartZeichnungen.writeOut(ChartZeichnungen.setTo(emptyMap(), "XYZ", listOf(z)))
        val zurueck = ChartZeichnungen.readFrom(text)["XYZ"].orEmpty()
        assertEquals(listOf(z), zurueck)
        assertEquals(impuls, ElliottWellen.pointsOf(zurueck[0]).map { it.p })
    }

    @Test fun oldDrawingsWithoutPointsStayReadable() {
        val alt = """{"XYZ":[{"art":"linie","t1":1000,"p1":10.0,"t2":2000,"p2":12.0}]}"""
        val z = ChartZeichnungen.readFrom(alt)["XYZ"]!![0]
        assertTrue(z.punkte.isEmpty())
        assertEquals(12.0, z.p2, 0.0)
    }

    @Test fun invalidCountsAreDroppedOnSave() {
        // A single point is not yet a drawing, there are no ten points
        val einer = Zeichnung(ChartZeichnungen.ELLIOTT, 1_000L, 100.0)
        val zehn = Zeichnung(ChartZeichnungen.ELLIOTT, 1_000L, 100.0, punkte = (1..9).map { ZeichenPunkt(1_000L + it, 100.0 + it) })
        val schlecht = tallyOf(3).copy(punkte = listOf(ZeichenPunkt(2_000L, Double.NaN)))
        assertTrue(ChartZeichnungen.setTo(emptyMap(), "X", listOf(einer, zehn, schlecht)).isEmpty())
        assertEquals(1, ChartZeichnungen.setTo(emptyMap(), "X", listOf(einer, tallyOf(2)))["X"]!!.size)
    }

    @Test fun lastPointCanBeUndone() {
        val drei = tallyOf(3)
        val zwei = ElliottWellen.withoutLastPoint(drei)!!
        assertEquals(2, ElliottWellen.pointsOf(zwei).size)
        assertEquals(ElliottWellen.pointsOf(drei).take(2), ElliottWellen.pointsOf(zwei))
        assertNull(ElliottWellen.withoutLastPoint(zwei))
    }

    @Test fun inComparisonAllPointsUsePercentAxis() {
        val z = tallyOf(3)
        val p = ChartVergleich.drawingsToPercent(listOf(z), 100.0)[0]
        listOf(0.0, 20.0, 8.0).zip(ElliottWellen.pointsOf(p).map { it.p }).forEach { (soll, ist) -> assertEquals(soll, ist, 1e-9) }
        assertEquals(ElliottWellen.pointsOf(z).map { it.t }, ElliottWellen.pointsOf(p).map { it.t })
    }

    @Test fun distanceIsDistanceToPolyline() {
        val z = ElliottWellen.buildFrom(listOf(ZeichenPunkt(0L, 0.0), ZeichenPunkt(100L, 100.0), ZeichenPunkt(200L, 0.0)))
        val x = { t: Long -> t.toFloat() }
        val y = { p: Double -> p.toFloat() }
        // On the peak and 10 above
        assertEquals(0f, ZeichenGeometrie.gapOf(z, x, y, 100f, 100f), 1e-4f)
        assertEquals(10f, ZeichenGeometrie.gapOf(z, x, y, 100f, 110f), 1e-4f)
        // Beside the first segment: distance to the straight line y = x
        assertEquals(10f / Math.sqrt(2.0).toFloat(), ZeichenGeometrie.gapOf(z, x, y, 50f, 60f), 1e-3f)
        assertEquals(0, ZeichenGeometrie.matchFor(listOf(z), x, y, 150f, 52f, 5f))
        assertEquals(-1, ZeichenGeometrie.matchFor(listOf(z), x, y, 150f, 80f, 5f))
    }

    @Test fun textsExistInBothLanguagesWithNote() {
        assertEquals(ChartZusatzTexte.keyOf(true), ChartZusatzTexte.keyOf(false))
        assertEquals("Eigene Deutung, kein Signal. Studien finden keine belastbare Vorhersagekraft.", ChartZusatzTexte.text(true, "ew.hinweis"))
        assertEquals("Your own reading, not a signal. Studies find no reliable predictive power.", ChartZusatzTexte.text(false, "ew.hinweis"))
        assertEquals("Tippe Punkt 3 an", ChartZusatzTexte.text(true, "ew.punkt", "3"))
        for (de in listOf(true, false)) for (k in ChartZusatzTexte.keyOf(de)) {
            val t = ChartZusatzTexte.text(de, k, "x")
            assertTrue(k, t.isNotBlank() && !t.contains('—') && !t.contains(';'))
        }
    }
}
