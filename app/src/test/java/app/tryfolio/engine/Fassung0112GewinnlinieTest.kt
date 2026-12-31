package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Punkt
import app.tryfolio.i18n.ChartZusatzTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Earnings line in the price chart (0.86): EPS times P/E, suspended on loss and gaps, median of the own P/E,
// choice in the indicator text. All figures invented.
class Fassung0112GewinnlinieTest {

    private val tag0 = 20_000L

    // EPS (twelve months) at four quarter ends: 2.00 / 2.20 / 2.40 / 2.60
    private val eps = listOf(Punkt(tag0, 2.0), Punkt(tag0 + 90, 2.2), Punkt(tag0 + 180, 2.4), Punkt(tag0 + 270, 2.6))
    private val daten = Gewinnlinie.Daten(eps, 18.0, null)

    private fun ms(tag: Long) = tag * 86_400_000L + 12 * 3_600_000L

    @Test fun lineIsStraightBetweenReferenceDates() {
        assertEquals(2.0, Gewinnlinie.epsOn(eps, tag0)!!, 1e-12)
        assertEquals(2.1, Gewinnlinie.epsOn(eps, tag0 + 45)!!, 1e-12)
        assertEquals(2.3, Gewinnlinie.epsOn(eps, tag0 + 135)!!, 1e-12)
        assertEquals(2.6, Gewinnlinie.epsOn(eps, tag0 + 270)!!, 1e-12)
    }

    @Test fun noValueBeforeFirstReferenceDateAndYearAfterLast() {
        assertNull(Gewinnlinie.epsOn(eps, tag0 - 1))
        // After the last reporting date the last value stays, as long as it is not too old
        assertEquals(2.6, Gewinnlinie.epsOn(eps, tag0 + 270 + 100)!!, 1e-12)
        assertNull(Gewinnlinie.epsOn(eps, tag0 + 270 + Gewinnlinie.MAX_LUECKE_TAGE + 1))
        assertNull(Gewinnlinie.epsOn(emptyList(), tag0))
    }

    @Test fun largeGapBetweenReferenceDatesBreaksLine() {
        val luecke = listOf(Punkt(tag0, 2.0), Punkt(tag0 + 500, 3.0))
        assertNull(Gewinnlinie.epsOn(luecke, tag0 + 250))
        // Annual values are about 365 days apart and connect
        val jahre = listOf(Punkt(tag0, 2.0), Punkt(tag0 + 365, 3.0))
        assertEquals(2.5, Gewinnlinie.epsOn(jahre, tag0 + 182)!!, 0.01)
    }

    @Test fun negativeEarningsBreakLineThere() {
        val verlust = listOf(Punkt(tag0, 1.0), Punkt(tag0 + 90, -0.5), Punkt(tag0 + 180, 1.0), Punkt(tag0 + 270, 1.2))
        assertEquals(1.0, Gewinnlinie.epsOn(verlust, tag0)!!, 1e-12)
        // No line between a positive and a negative reporting date and on the negative one itself
        assertNull(Gewinnlinie.epsOn(verlust, tag0 + 45))
        assertNull(Gewinnlinie.epsOn(verlust, tag0 + 90))
        assertNull(Gewinnlinie.epsOn(verlust, tag0 + 135))
        // After that it continues
        assertEquals(1.0, Gewinnlinie.epsOn(verlust, tag0 + 180)!!, 1e-12)
        assertEquals(1.1, Gewinnlinie.epsOn(verlust, tag0 + 225)!!, 1e-12)
        // Zero is no profit either
        assertNull(Gewinnlinie.epsOn(listOf(Punkt(tag0, 0.0), Punkt(tag0 + 90, 1.0)), tag0 + 10))
    }

    @Test fun lineIsEarningsTimesFixedPe15() {
        val zeiten = listOf(tag0 - 5, tag0, tag0 + 45, tag0 + 180, tag0 + 270).map { ms(it) }
        val l = Gewinnlinie.lineFor(daten, Gewinnlinie.Modus.FEST, zeiten)!!
        assertEquals(15.0, l.kgv, 0.0)
        assertEquals(zeiten.size, l.werte.size)
        assertNull(l.werte[0])
        assertEquals(2.0 * 15, l.werte[1]!!, 1e-9)
        assertEquals(2.1 * 15, l.werte[2]!!, 1e-9)
        assertEquals(2.4 * 15, l.werte[3]!!, 1e-9)
        assertEquals(2.6 * 15, l.werte[4]!!, 1e-9)
    }

    @Test fun lineWithOwnMedianUsesItsPe() {
        val l = Gewinnlinie.lineFor(daten, Gewinnlinie.Modus.MEDIAN, listOf(ms(tag0 + 180)))!!
        assertEquals(18.0, l.kgv, 0.0)
        assertEquals(2.4 * 18.0, l.werte[0]!!, 1e-9)
    }

    @Test fun noMedianLineWithoutMedian() {
        val ohne = Gewinnlinie.Daten(eps, null, null)
        assertNull(Gewinnlinie.lineFor(ohne, Gewinnlinie.Modus.MEDIAN, listOf(ms(tag0))))
        assertNotNull(Gewinnlinie.lineFor(ohne, Gewinnlinie.Modus.FEST, listOf(ms(tag0))))
    }

    @Test fun noLineWithoutDataOrMatchingCandle() {
        assertNull(Gewinnlinie.lineFor(Gewinnlinie.emptyOne(Gewinnlinie.Grund.KEINE_DATEN), Gewinnlinie.Modus.FEST, listOf(ms(tag0))))
        // All candles before the first reporting date
        assertNull(Gewinnlinie.lineFor(daten, Gewinnlinie.Modus.FEST, listOf(ms(tag0 - 400), ms(tag0 - 300))))
    }

    @Test fun dataKnowsReasonsForNoLine() {
        fun basisOf(vararg e: Double?) = e.mapIndexed { i, v -> Historie078.Basis(tag0 + 90L * i, v, null, null, null, null, null, null) }
        assertEquals(Gewinnlinie.Grund.KEINE_DATEN, Gewinnlinie.daten(emptyList(), emptyList(), 1.0, 0.9).grund)
        assertEquals(Gewinnlinie.Grund.KEINE_DATEN, Gewinnlinie.daten(basisOf(null, null), emptyList(), 1.0, 0.9).grund)
        assertEquals(Gewinnlinie.Grund.VERLUST, Gewinnlinie.daten(basisOf(-1.0, -0.5, 0.0), emptyList(), 1.0, 0.9).grund)
        assertEquals(Gewinnlinie.Grund.WAEHRUNG, Gewinnlinie.daten(basisOf(1.0, 2.0), emptyList(), null, 0.9).grund)
        assertEquals(Gewinnlinie.Grund.KEINE_DATEN, Gewinnlinie.daten(basisOf(1.0, 2.0), emptyList(), 1.0, null).grund)
        val gut = Gewinnlinie.daten(basisOf(1.0, -1.0, 2.0), emptyList(), 1.0, 0.9)
        assertNull(gut.grund)
        assertTrue(gut.verfuegbar)
        assertFalse(Gewinnlinie.emptyOne(Gewinnlinie.Grund.VERLUST).verfuegbar)
        // Negative values stay in the series so that the line is suspended there
        assertEquals(3, gut.eps.size)
    }

    @Test fun earningsAreConvertedToCandleCurrency() {
        // Report in pounds, price in pence: factor 0.01 (price in reporting currency per price in trading currency), euros per penny 0.0117
        val basen = listOf(Historie078.Basis(tag0, 2.0, null, null, null, null, null, null))
        val d = Gewinnlinie.daten(basen, emptyList(), Historie078.currencyFactor("GBp", "GBP"), 0.0117)
        // 2 pounds = 200 pence = 2.34 euros
        assertEquals(2.34, d.eps[0].wert, 1e-9)
        val dollar = Gewinnlinie.daten(basen, emptyList(), Historie078.currencyFactor("USD", "USD"), 0.9)
        assertEquals(1.8, dollar.eps[0].wert, 1e-9)
    }

    @Test fun medianOfOwnPeFromReferenceDates() {
        // Earnings 2.00 per reporting date and prices that give P/E 10 to 20: the median is 15
        val kgvs = listOf(10.0, 12.0, 14.0, 16.0, 18.0, 20.0)
        val basen = kgvs.indices.map { Historie078.Basis(tag0 + 90L * it, 2.0, null, null, null, null, null, null) }
        val kurse = kgvs.mapIndexed { i, k -> (tag0 + 90L * i) * 86_400_000L to k * 2.0 }.map { (t, p) -> Candle(t, p, p, p, p) }
        assertEquals(15.0, Gewinnlinie.medianPriceEarnings(basen, kurse, 1.0)!!, 1e-9)
        // Too few reporting dates
        assertNull(Gewinnlinie.medianPriceEarnings(basen.take(3), kurse, 1.0))
        assertNull(Gewinnlinie.medianPriceEarnings(basen, emptyList(), 1.0))
        // A loss quarter does not count: five reporting dates remain, too few
        val mitVerlust = basen.mapIndexed { i, b -> if (i == 0) Historie078.Basis(b.tag, -1.0, null, null, null, null, null, null) else b }
        assertNull(Gewinnlinie.medianPriceEarnings(mitVerlust, kurse, 1.0))
    }

    @Test fun selectionLivesInIndicatorStringWithoutDisturbingIndicators() {
        assertNull(Gewinnlinie.earningsLineMode(listOf("sma50", "volumen")))
        assertEquals(Gewinnlinie.Modus.FEST, Gewinnlinie.earningsLineMode(listOf("sma50", "gewinn15")))
        assertEquals(Gewinnlinie.Modus.MEDIAN, Gewinnlinie.earningsLineMode(listOf("gewinnmedian", "gewinn15")))
        assertEquals("volumen,sma50,gewinn15", Gewinnlinie.withLineMode("volumen,sma50", Gewinnlinie.Modus.FEST))
        assertEquals("volumen,gewinnmedian", Gewinnlinie.withLineMode("volumen,gewinn15", Gewinnlinie.Modus.MEDIAN))
        assertEquals("volumen", Gewinnlinie.withLineMode("volumen,gewinnmedian", null))
        assertEquals("gewinn15", Gewinnlinie.withLineMode("", Gewinnlinie.Modus.FEST))
        assertEquals("", Gewinnlinie.withLineMode("", null))
        assertEquals(listOf("volumen", "rsi"), Gewinnlinie.withoutEarningsLine("volumen, gewinn15 ,rsi"))
        // The indicators do not read the choice as an indicator
        assertNull(ChartIndikatoren.Indikator.von("gewinn15"))
        assertNull(ChartIndikatoren.Indikator.von("gewinnmedian"))
    }

    @Test fun textsWithPeExistInBothLanguages() {
        assertEquals(ChartZusatzTexte.keyOf(true), ChartZusatzTexte.keyOf(false))
        assertEquals("Gewinnlinie (KGV 15)", ChartZusatzTexte.text(true, "gl.legende", "15"))
        assertEquals("Earnings line (P/E 15)", ChartZusatzTexte.text(false, "gl.legende", "15"))
        assertEquals("Gewinnlinie (KGV 18,3, Median)", ChartZusatzTexte.text(true, "gl.legendeMedian", "18,3"))
        assertEquals("Earnings line (P/E 18.3, median)", ChartZusatzTexte.text(false, "gl.legendeMedian", "18.3"))
    }
}
