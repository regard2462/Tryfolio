package app.tryfolio.engine

import app.tryfolio.engine.Einsichten.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

// Insights (engine/Einsichten.kt): cases, thresholds and inserted values, computed by hand.
class EinsichtenTest {

    // Simple formatter: dot as decimal separator, percent without space
    private val f = object : Einsichten.Format {
        override fun pct(v: Double, stellen: Int) = String.format(Locale.ROOT, "%.${stellen}f", v) + "%"
        override fun numberFrom(v: Double, stellen: Int) = String.format(Locale.ROOT, "%.${stellen}f", v)
        override fun priceFor(v: Double) = String.format(Locale.ROOT, "%.2f", v)
        override fun compacted(v: Double) = String.format(Locale.ROOT, "%.0f", v)
    }

    // ------------------------------------------------------------ Position in the 52-week range

    @Test
    fun positionInUpperThird() {
        // 90 against high 100 and low 60: distance to high 90/100-1 = -10 %, position (90-60)/(100-60) = 75 %
        val e = Einsichten.situationOf(Einsichten.Lage(90.0, 100.0, 60.0), f)!!
        assertEquals(Art.LAGE_52, e.art)
        assertEquals("mitteO", e.fall)
        // 90/100-1 is just below 10 %, therefore one decimal
        assertEquals(listOf("10.0%"), e.args)
        assertEquals(-0.10, e.werte[0], 1e-9)
        assertEquals(0.50, e.werte[1], 1e-9)
        assertEquals(0.75, e.werte[2], 1e-9)
        assertEquals("75%", e.rechnung[5])
    }

    @Test
    fun positionMiddleAndLowerThird() {
        // Position (80-60)/40 = 50 % and (70-60)/40 = 25 %
        assertEquals("mitteM", Einsichten.situationOf(Einsichten.Lage(80.0, 100.0, 60.0), f)!!.fall)
        assertEquals("mitteU", Einsichten.situationOf(Einsichten.Lage(70.0, 100.0, 60.0), f)!!.fall)
    }

    @Test
    fun positionNearHighAndNearLow() {
        // 99/100-1 = -1 %: near the high, one decimal below 10 %
        val h = Einsichten.situationOf(Einsichten.Lage(99.0, 100.0, 60.0), f)!!
        assertEquals("hoch", h.fall)
        assertEquals(listOf("1.0%"), h.args)
        // 62/60-1 = 3.33 %: near the low
        val t = Einsichten.situationOf(Einsichten.Lage(62.0, 100.0, 60.0), f)!!
        assertEquals("tief", t.fall)
        assertEquals(listOf("3.3%"), t.args)
    }

    @Test
    fun positionAtHighAndAtLow() {
        assertEquals("amHoch", Einsichten.situationOf(Einsichten.Lage(100.0, 100.0, 60.0), f)!!.fall)
        assertEquals("amHoch", Einsichten.situationOf(Einsichten.Lage(104.0, 100.0, 60.0), f)!!.fall)
        assertEquals("amTief", Einsichten.situationOf(Einsichten.Lage(60.0, 100.0, 60.0), f)!!.fall)
    }

    @Test
    fun positionMissingWithoutUsableData() {
        assertNull(Einsichten.situationOf(null, f))
        assertNull(Einsichten.situationOf(Einsichten.Lage(0.0, 100.0, 60.0), f))
        assertNull(Einsichten.situationOf(Einsichten.Lage(90.0, 0.0, 60.0), f))
        // High below low: data error
        assertNull(Einsichten.situationOf(Einsichten.Lage(90.0, 50.0, 60.0), f))
        // 151 is more than 1.5 times the high 100: does not fit the range (different currency)
        assertNull(Einsichten.situationOf(Einsichten.Lage(151.0, 100.0, 60.0), f))
        assertNotNull(Einsichten.situationOf(Einsichten.Lage(150.0, 100.0, 60.0), f))
    }

    // ------------------------------------------------------------ P/E against its own median

    @Test
    fun peAboveBelowAndNear() {
        // 2019-01-01 is day 17897 since 1970
        val ueber = Einsichten.priceEarningsOrNull(Einsichten.KgvSchnitt(30.0, 25.0, 17897L, 20800L, 400), f)!!
        assertEquals("ueber", ueber.fall)
        assertEquals(listOf("30.0", "20%", "25.0", "2019"), ueber.args)
        assertEquals(0.2, ueber.werte[0], 1e-9)
        assertEquals("unter", Einsichten.priceEarningsOrNull(Einsichten.KgvSchnitt(20.0, 25.0, 17897L, 20800L, 400), f)!!.fall)
        // 26/25-1 = 4 %, below the threshold of 10 %
        assertEquals("gleich", Einsichten.priceEarningsOrNull(Einsichten.KgvSchnitt(26.0, 25.0, 17897L, 20800L, 400), f)!!.fall)
        // Exactly 10 % counts as above: 27.5/25-1 = 10 %
        assertEquals("ueber", Einsichten.priceEarningsOrNull(Einsichten.KgvSchnitt(27.5, 25.0, 17897L, 20800L, 400), f)!!.fall)
    }

    @Test
    fun peMissingWithoutMedian() {
        assertNull(Einsichten.priceEarningsOrNull(null, f))
        assertNull(Einsichten.priceEarningsOrNull(Einsichten.KgvSchnitt(-5.0, 25.0, 17897L, 20800L, 400), f))
        assertNull(Einsichten.priceEarningsOrNull(Einsichten.KgvSchnitt(30.0, 0.0, 17897L, 20800L, 400), f))
    }

    @Test
    fun yearFromDayBoundaries() {
        assertEquals(1970, Einsichten.yearFromDay(0L))
        assertEquals(2019, Einsichten.yearFromDay(17897L))
        assertEquals(2018, Einsichten.yearFromDay(17896L))
    }

    // ------------------------------------------------------------ Operating leverage

    private fun yearsOf(umsatzNeu: Double, ergNeu: Double, umsatzAlt: Double = 100.0, ergAlt: Double = 100.0) =
        Einsichten.JahrePaar("2025", "2024", umsatzNeu, umsatzAlt, ergNeu, ergAlt)

    @Test
    fun leverageHigh() {
        // Revenue 108/100-1 = 8 %, profit 121/100-1 = 21 %, leverage 21/8 = 2.625 (rounded 2.6)
        val e = Einsichten.leverageOf(yearsOf(108.0, 121.0), f)!!
        assertEquals("hoch", e.fall)
        assertEquals(listOf("8.0%", "21%", "2.6"), e.args)
        assertEquals("2025", e.rechnung[0])
        assertEquals("2024", e.rechnung[1])
    }

    @Test
    fun leverageEqualAndWeak() {
        // Leverage 2/2 = 1
        assertEquals("gleich", Einsichten.leverageOf(yearsOf(102.0, 102.0), f)!!.fall)
        // Profit +0.5 % with revenue +2 %: leverage 0.25
        assertEquals("schwachPlus", Einsichten.leverageOf(yearsOf(102.0, 100.5), f)!!.fall)
        // Profit falls with rising revenue
        assertEquals("schwachMinus", Einsichten.leverageOf(yearsOf(105.0, 95.0), f)!!.fall)
    }

    @Test
    fun leverageWithFallingRevenue() {
        // Revenue -5 %, profit -15 %: leverage 3 amplifies the decline
        assertEquals("abwaerts", Einsichten.leverageOf(yearsOf(95.0, 85.0), f)!!.fall)
        // Profit -3 %: leverage 0.6
        assertEquals("abwaertsMild", Einsichten.leverageOf(yearsOf(95.0, 97.0), f)!!.fall)
        assertEquals("abwaertsPlus", Einsichten.leverageOf(yearsOf(95.0, 105.0), f)!!.fall)
    }

    @Test
    fun leverageMissingWithoutUsableBasis() {
        assertNull(Einsichten.leverageOf(null, f))
        // A revenue change of 1 % is below the threshold of 2 %
        assertNull(Einsichten.leverageOf(yearsOf(101.0, 150.0), f))
        // Loss in the new or old year
        assertNull(Einsichten.leverageOf(yearsOf(108.0, -5.0), f))
        assertNull(Einsichten.leverageOf(yearsOf(108.0, 120.0, ergAlt = -10.0), f))
        assertNull(Einsichten.leverageOf(yearsOf(108.0, 120.0, umsatzAlt = 0.0), f))
    }

    // ------------------------------------------------------------ Record of earnings surprises

    @Test
    fun recordMixed() {
        // +10 % and +5 % beaten, 0 % in line, -10 % missed (threshold 2 %)
        val e = Einsichten.balanceOf(Einsichten.Quartale(listOf(1.10 to 1.0, 1.05 to 1.0, 1.0 to 1.0, 0.90 to 1.0)), f)!!
        assertEquals("gemischt", e.fall)
        assertEquals(listOf("4", "2", "1"), e.args)
        assertEquals("2%", e.rechnung[0])
        assertEquals("1", e.rechnung[4])
    }

    @Test
    fun recordAllNoneAndFrame() {
        assertEquals("alle", Einsichten.balanceOf(Einsichten.Quartale(listOf(1.10 to 1.0, 1.20 to 1.0, 1.30 to 1.0)), f)!!.fall)
        assertEquals("keine", Einsichten.balanceOf(Einsichten.Quartale(listOf(0.5 to 1.0, 0.6 to 1.0, 0.7 to 1.0)), f)!!.fall)
        assertEquals("rahmen", Einsichten.balanceOf(Einsichten.Quartale(listOf(1.01 to 1.0, 0.99 to 1.0, 1.0 to 1.0)), f)!!.fall)
    }

    @Test
    fun recordUsesOnlyLastFourAndNeedsThree() {
        // The fifth quarter from the back (missed) does not count
        val e = Einsichten.balanceOf(Einsichten.Quartale(listOf(0.5 to 1.0, 1.1 to 1.0, 1.1 to 1.0, 1.1 to 1.0, 1.1 to 1.0)), f)!!
        assertEquals("alle", e.fall)
        assertEquals("4", e.args[0])
        assertNull(Einsichten.balanceOf(Einsichten.Quartale(listOf(1.1 to 1.0, 1.1 to 1.0)), f))
        // An expectation of 0 gives no deviation and does not count
        assertNull(Einsichten.balanceOf(Einsichten.Quartale(listOf(1.1 to 0.0, 1.1 to 0.0, 1.1 to 1.0)), f))
    }

    // ------------------------------------------------------------ Segment

    @Test
    fun segmentLeadingAndStrong() {
        val vorn = Einsichten.segmentInsight(Einsichten.Segmente(listOf("Cloud" to 0.45, "Ads" to 0.55, "Other" to 0.10), 2025), f)!!
        assertEquals("vorn", vorn.fall)
        assertEquals(listOf("Ads", "55%"), vorn.args)
        assertEquals("Cloud", vorn.rechnung[1])
        assertEquals("2025", vorn.rechnung[0])
        // 0.60 is exactly the threshold
        val stark = Einsichten.segmentInsight(Einsichten.Segmente(listOf("A" to 0.60, "B" to 0.40), 2025), f)!!
        assertEquals("stark", stark.fall)
        assertEquals("60%", stark.rechnung[3])
    }

    @Test
    fun segmentNeedsTwoNamedSegments() {
        assertNull(Einsichten.segmentInsight(null, f))
        assertNull(Einsichten.segmentInsight(Einsichten.Segmente(listOf("A" to 1.0), 2025), f))
        assertNull(Einsichten.segmentInsight(Einsichten.Segmente(listOf("A" to 0.7, " " to 0.3), 2025), f))
    }

    // ------------------------------------------------------------ Compilation

    @Test
    fun allInFixedOrder() {
        val l = Einsichten.allOf(
            Einsichten.Lage(90.0, 100.0, 60.0), Einsichten.KgvSchnitt(30.0, 25.0, 17897L, 20800L, 400), yearsOf(108.0, 121.0),
            Einsichten.Quartale(listOf(1.1 to 1.0, 1.1 to 1.0, 1.1 to 1.0)), Einsichten.Segmente(listOf("A" to 0.7, "B" to 0.3), 2025), f,
        )
        assertEquals(listOf(Art.LAGE_52, Art.KGV_EIGEN, Art.HEBEL, Art.BILANZ, Art.SEGMENT), l.map { it.art })
        assertTrue(l.size <= Einsichten.MAX_SAETZE)
        assertTrue(Einsichten.allOf(null, null, null, null, null, f).isEmpty())
    }
}
