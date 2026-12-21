package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Fakt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90, fifth round: EV/FCF from the SEC series with SBC switch and the same definition as in the Yahoo path,
// EBIT substitute for companies without OperatingIncomeLoss (Exxon),
// finder and page count by the same rules. All numbers and companies are made up.
class Fassung090Befunde5Test {
    private fun dayOf(iso: String) = Historie078.dateOf(iso)!!

    private fun yearsOf(sbc: Double?) = (2022..2025).map {
        Qualitaet.Jahr("$it-12-31", nettogewinn = 100.0, aktien = 10.0, ebit = 50.0, abschreibungen = 100.0, freierCashflow = 100.0, cashflow = 200.0, aktienVerguetung = sbc,
            gesamtschulden = 0.0, kasse = 0.0, umsatz = 1000.0)
    }

    private fun inputFor(modus: Int, sbc: Double?, zins: Double? = null, sbcAmStichtag: Double? = sbc) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = yearsOf(sbc), aktien = 10.0, kasse = 0.0, schulden = 0.0, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 4.0, anleihezins = null, lynch = null,
        kursHistorie = (2017..2026).map { Candle(Historie078.dayToMillis(dayOf("$it-12-31")), 100.0, 100.0, 100.0, 100.0) },
        ebitdaBasen = (2018..2025).map { y ->
            Historie078.Basis(dayOf("$y-12-31"), 5.0, 1000.0, 200.0, 150.0, 10.0, 0.0, 0.0, null, 500.0, ebit = 50.0, fcf = 100.0, ffo = 200.0, sbc = sbcAmStichtag, zins = zins)
        },
        ebitdaBasenSec = true, sbcModus = modus,
    )

    private fun evFcfFixture(r: Bewertungsmodelle085.Ergebnis) = r.annahmen.first { it.art == Bewertungsmodelle085.Art.EV_FCF }.wert

    @Test fun secFcfSubtractsSbcOnlyWithToggle() {
        // free cash flow 100, SBC 20 (10 percent of the operating cash flow 200)
        assertEquals(10.0, evFcfFixture(Bewertungsmodelle085.historicalEvFcf(inputFor(Aktienverguetung.NIE, 20.0))), 1e-9)
        assertEquals(12.5, evFcfFixture(Bewertungsmodelle085.historicalEvFcf(inputFor(Aktienverguetung.IMMER, 20.0))), 1e-9)
        // Automatic: 10 percent is above the threshold of 5 percent
        assertEquals(12.5, evFcfFixture(Bewertungsmodelle085.historicalEvFcf(inputFor(Aktienverguetung.AUTO, 20.0))), 1e-9)
        // Automatic at 2 percent: no deduction
        assertEquals(10.0, evFcfFixture(Bewertungsmodelle085.historicalEvFcf(inputFor(Aktienverguetung.AUTO, 4.0))), 1e-9)
        // without SBC data no deduction, even with IMMER
        assertEquals(10.0, evFcfFixture(Bewertungsmodelle085.historicalEvFcf(inputFor(Aktienverguetung.IMMER, null))), 1e-9)
    }

    @Test fun secFcfUsesPageValueWithSameDefinition() {
        // Page and series measure the same: the current value (Yahoo year with SBC deduction) and the multiple (reference dates with SBC deduction) cancel out
        val nie = Bewertungsmodelle085.historicalEvFcf(inputFor(Aktienverguetung.NIE, 20.0)).wertJeAktie!!
        val immer = Bewertungsmodelle085.historicalEvFcf(inputFor(Aktienverguetung.IMMER, 20.0)).wertJeAktie!!
        assertEquals(100.0, nie, 1e-9)
        assertEquals(100.0, immer, 1e-9)
    }

    @Test fun secFcfAddsBackInterestLikeYahooPath() {
        // Interest expense 20 times (1 minus 0.25) equals 15: reference-date FCF 115, multiple 1000 divided by 115
        val b = Historie078.Basis(dayOf("2025-12-31"), 5.0, 1000.0, 200.0, 150.0, 10.0, 0.0, 0.0, null, 500.0, fcf = 100.0, zins = 20.0, sbc = 10.0)
        assertEquals(115.0, Bewertungsmodelle085.secFcf(b, false)!!, 1e-9)
        assertEquals(105.0, Bewertungsmodelle085.secFcf(b, true)!!, 1e-9)
        assertNull(Bewertungsmodelle085.secFcf(Historie078.Basis(dayOf("2025-12-31"), 5.0, null, null, null, 10.0, 0.0, 0.0), true))
    }

    // ---------------------------------------------------------------- EBIT substitute (Exxon reports no OperatingIncomeLoss)

    private fun fy(j: Int, v: Double) = Fakt(dayOf("$j-01-01"), dayOf("$j-12-31"), v, dayOf("${j + 1}-02-20"), "10-K", "FY", "A$j")
    private fun stateOf(j: Int, v: Double) = Fakt(null, dayOf("$j-12-31"), v, dayOf("${j + 1}-02-20"), "10-K", "FY", "E$j")

    private fun readFrom(vararg ohne: String): suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
        if (ns != "us-gaap" || begriff in ohne) emptyList() else when (begriff) {
            "EarningsPerShareDiluted" -> (2020..2025).map { fy(it, 6.0) }
            "Revenues" -> (2020..2025).map { fy(it, 330.0 + it - 2020) }
            "CostsAndExpenses" -> (2020..2025).map { fy(it, 290.0 + it - 2020) }
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest" -> (2020..2025).map { fy(it, 40.0 + it - 2020) }
            "InterestExpense" -> (2020..2025).map { fy(it, 1.0) }
            "DepreciationDepletionAndAmortization" -> (2020..2025).map { fy(it, 25.0) }
            "NetCashProvidedByUsedInOperatingActivities" -> (2020..2025).map { fy(it, 50.0) }
            "PaymentsToAcquirePropertyPlantAndEquipment" -> (2020..2025).map { fy(it, 20.0) }
            "ShareBasedCompensation" -> (2020..2025).map { fy(it, 2.0) }
            else -> emptyList()
        }
    }

    @Test fun missingEbitComesFromPretaxPlusInterest() {
        val e = runBlocking { Historie078.buildSecHistory(readFrom(), emptyList()) }!!
        val l = e.basen.last()
        // 45 pretax income plus 1 interest expense
        assertEquals(46.0, l.ebit!!, 1e-9)
        // EBITDA: EBIT plus depreciation 25
        assertEquals(71.0, l.ebitda!!, 1e-9)
        assertEquals(2.0, l.sbc!!, 1e-9)
        assertEquals(1.0, l.zins!!, 1e-9)
        assertEquals(30.0, l.fcf!!, 1e-9)
    }

    @Test fun withoutPretaxRevenueMinusCostsPlusInterestCounts() {
        val e = runBlocking {
            Historie078.buildSecHistory(readFrom("IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest"), emptyList())
        }!!
        // 335 minus 295 plus 1
        assertEquals(41.0, e.basen.last().ebit!!, 1e-9)
    }

    @Test fun staysWithYahooWithoutInterestExpense() {
        val e = runBlocking { Historie078.buildSecHistory(readFrom("InterestExpense", "InterestExpenseNonoperating", "InterestExpenseDebt"), emptyList()) }!!
        assertNull(e.basen.last().ebit)
        assertNull(e.basen.last().ebitda)
    }

    @Test fun existingOperatingIncomeLossTakesPrecedence() {
        val mit: suspend (String, String, String?) -> List<Fakt> = { ns, b, einheit ->
            if (ns == "us-gaap" && b == "OperatingIncomeLoss") (2020..2025).map { fy(it, 77.0) } else readFrom()(ns, b, einheit)
        }
        val e = runBlocking { Historie078.buildSecHistory(mit, emptyList()) }!!
        assertEquals(77.0, e.basen.last().ebit!!, 1e-9)
    }

    // ---------------------------------------------------------------- finder and page

    @Test fun finderChecklistCountsBySameRulesAsPage() {
        assertEquals(4, Bewertungsmodelle.SPANNE_MIN_MODELLE)
        // Median, margin and count do not depend on the scale: the finder calculates without the scale and names the same percentage as the page with it
        val modelle = listOf(
            Bewertungsmodelle.Modell.DCF, Bewertungsmodelle.Modell.GRAHAM_ZAHL, Bewertungsmodelle.Modell.GRAHAM_FORMEL, Bewertungsmodelle.Modell.EPV, Bewertungsmodelle.Modell.KGV_HISTORIE,
        )
        val erg = modelle.mapIndexed { i, m -> Bewertungsmodelle.Ergebnis(m, 110.0 + i * 10.0, emptyList(), true, null) }
        // the function overallOf() only takes models with an overall rating; the test checks equality for any scale
        val ohne = Bewertungsmodelle.overallOf(erg, 150.0, null)
        val mitPlus = Bewertungsmodelle.overallOf(erg, 150.0, 60)
        val mitMinus = Bewertungsmodelle.overallOf(erg, 150.0, -60)
        assertNotNull(ohne)
        assertEquals(ohne!!.median, mitPlus!!.median, 0.0)
        assertEquals(ohne.sicherheitsmarge, mitMinus!!.sicherheitsmarge)
        assertEquals(ohne.anzahl, mitPlus.anzahl)
        assertEquals(ohne.abstandMedian, mitMinus.abstandMedian)
        // fewer than four values: no verdict on either path
        assertNull(Bewertungsmodelle.overallOf(erg.take(3), 150.0, null))
        assertNull(Bewertungsmodelle.overallOf(erg.take(3), 150.0, 60))
    }
}
