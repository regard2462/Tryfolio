package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

// 0.86 review of valuation and metrics: model verdict tied to the range, calculator at the exact growth,
// Lynch type with a low starting year, sector P/E without verdict, repayment period with the cash flow of the metrics page.
class Fassung0112BewertungDurchsichtTest {

    @Test
    fun priceAboveAllModelsIsNotFairlyValued() {
        // Margin -18 % lies between the basic thresholds, but no model value is above the price
        val h = Bewertungsmodelle.ratingDerivation(-18.0, null, seite = 1)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, h.basis)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, h.ergebnis)
        assertEquals(1, h.spanne)
        // Without information on the page it stays with the basic threshold
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingDerivation(-18.0, null).ergebnis)
        // Just above the price of the models (margin -5 %) it stays fairly valued
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingDerivation(-5.0, null, seite = 1).ergebnis)
    }

    @Test
    fun priceBelowAllModelsStaysTiedToBalanceAndThreshold() {
        // A buy verdict only arises via basic threshold and scale, not from the position relative to the range
        val h = Bewertungsmodelle.ratingDerivation(14.0, null, seite = -1)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, h.ergebnis)
        assertEquals(0, h.spanne)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, Bewertungsmodelle.ratingDerivation(16.0, 100, seite = -1).ergebnis)
    }

    @Test
    fun sideFromModelCount() {
        assertEquals(1, Bewertungsmodelle.sideFor(0, 9))
        assertEquals(-1, Bewertungsmodelle.sideFor(9, 9))
        assertEquals(0, Bewertungsmodelle.sideFor(4, 9))
        assertEquals(0, Bewertungsmodelle.sideFor(null, 9))
    }

    @Test
    fun overallTakesSide() {
        val g = Bewertungsmodelle.Gesamt(
            anzahl = 9, ueberKurs = 0, median = 100.0, unten = 90.0, oben = 110.0, streuung = 20.0,
            lage = Bewertungsmodelle.Lage.UEBER_SPANNE, abstandMedian = 18.0, sicherheitsmarge = -18.0,
        )
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, g.einordnung)
    }

    @Test
    fun calculatorStartsAtPrice() {
        val kgv = 25.0
        val ziel = 20.0
        val w = ReverseDcf.exactImpliedGrowth(kgv, ziel)!!
        val fair = Bewertungsblick.fairPrice(100.0, kgv, w, ziel)!!
        assertTrue("fair=$fair", abs(fair - 100.0) < 0.01)
        // With dividend: the calculator (Analysis.fairValue) is also exactly at the price at the start
        val wd = ReverseDcf.exactImpliedGrowth(kgv, ziel, dividendenrendite = 2.0)!!
        val fd = Analysis.fairValue(4.0, 100.0, wd, 10, ziel, 8.0, 2.0)!!
        assertTrue("fair=${fd.fair}", abs(fd.fair - 100.0) < 0.01)
        // Rounded, it deviated
        val rund = ReverseDcf.impliedGrowth(kgv, ziel)!!.toDouble()
        val fairRund = Bewertungsblick.fairPrice(100.0, kgv, rund, ziel)!!
        assertTrue(abs(fairRund - 100.0) > abs(fair - 100.0))
    }

    @Test
    fun lynchWithLowStartYear() {
        val umsaetze = listOf(100.0, 104.0, 108.0, 112.0, 116.0)
        val basis = LynchTyp.computeFrom(LynchTyp.Eingabe(listOf(1.0, 4.0, 4.5, 5.0, 6.0), umsaetze, 0.0, 3.0, false))!!
        assertTrue(basis.basiseffekt)
        assertEquals(LynchTyp.Grund.UMSATZWACHSTUM, basis.grund)
        assertEquals(LynchTyp.Typ.LANGSAM, basis.typ)
        assertTrue((basis.wachstum ?: 0.0) > 50.0)
        // Without a low starting year the earnings growth counts as before
        val normal = LynchTyp.computeFrom(LynchTyp.Eingabe(listOf(4.0, 4.2, 4.5, 5.0, 6.0), umsaetze, 0.0, 3.0, false))!!
        assertFalse(normal.basiseffekt)
        assertEquals(LynchTyp.Grund.GEWINNWACHSTUM, normal.grund)
        // Steadily high growth (2, 3, 5, 8.2) is not a base effect
        val stetig = LynchTyp.computeFrom(LynchTyp.Eingabe(listOf(2.0, 3.0, 5.0, 8.2), listOf(30.0, 31.0, 33.0, 34.0), 1.0, 5.0, false))!!
        assertFalse(stetig.basiseffekt)
        assertEquals(LynchTyp.Typ.STETIG, stetig.typ)
        // A fast grower with strong revenue stays fast
        val stark = LynchTyp.computeFrom(LynchTyp.Eingabe(listOf(1.0, 4.0, 5.0, 6.0, 8.0), listOf(100.0, 130.0, 170.0, 220.0, 290.0), 0.0, 3.0, false))!!
        assertEquals(LynchTyp.Typ.SCHNELL, stark.typ)
    }

    @Test
    fun industryPeWithoutVerdict() {
        assertEquals(Damodaran.Ohne.AUSREISSER, Damodaran.noVerdictReason(119.6, "United States"))
        assertEquals(Damodaran.Ohne.LAND, Damodaran.noVerdictReason(26.6, "Germany"))
        assertNull(Damodaran.noVerdictReason(37.5, "United States"))
        assertNull(Damodaran.noVerdictReason(37.5, ""))
    }

    @Test
    fun repaymentPeriodWithMetricsPageCashFlow() {
        // Debt 130, cash 60, free cash flow 58 from the statements: a good 1.2 years
        val gut = Stabilitaet.computeFrom(130.0, 60.0, 200.0, 58.0, 100.0).first { it.kennzahl == Stabilitaet.Kennzahl.TILGUNG }
        assertTrue(abs(gut.wert - 70.0 / 58.0) < 1e-9)
        assertEquals(Bewertungsblick.Ampel.GRUEN, gut.ampel)
        // With a deviating cash flow of 3 it would say Kritisch (critical) there
        val schlecht = Stabilitaet.computeFrom(130.0, 60.0, 200.0, 3.0, 100.0).first { it.kennzahl == Stabilitaet.Kennzahl.TILGUNG }
        assertEquals(Bewertungsblick.Ampel.ROT, schlecht.ampel)
    }
}
