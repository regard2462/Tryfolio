package app.tryfolio.engine

import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Optionsanalyse.Kontrakt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.78: harmonisation of the security page (financials, options, valuation, indicators).
class Fassung078WertpapierseiteTest {
    private val jetzt = 1_800_000_000L
    private val tag = 86_400L

    // ------------------------------------------------------------ Earnings surprise

    @Test fun deviationRefersToAbsoluteExpectation() {
        assertEquals(10.0, Gewinnueberraschung.deviationFromEstimate(1.10, 1.00)!!, 1e-9)
        assertEquals(50.0, Gewinnueberraschung.deviationFromEstimate(-0.05, -0.10)!!, 1e-9)
        assertNull(Gewinnueberraschung.deviationFromEstimate(1.0, 0.0))
        assertNull(Gewinnueberraschung.deviationFromEstimate(null, 1.0))
        assertNull(Gewinnueberraschung.deviationFromEstimate(1.0, null))
    }

    @Test fun beatenOnlyBeyondThreshold() {
        assertEquals(Gewinnueberraschung.Urteil.WIE_ERWARTET, Gewinnueberraschung.verdictOf(2.0))
        assertEquals(Gewinnueberraschung.Urteil.UEBERTROFFEN, Gewinnueberraschung.verdictOf(2.1))
        assertEquals(Gewinnueberraschung.Urteil.WIE_ERWARTET, Gewinnueberraschung.verdictOf(-2.0))
        assertEquals(Gewinnueberraschung.Urteil.VERFEHLT, Gewinnueberraschung.verdictOf(-2.1))
        assertEquals(Gewinnueberraschung.Urteil.WIE_ERWARTET, Gewinnueberraschung.verdictOf(1.01, 1.00))
    }

    @Test fun allPlacesCalculateAlike() {
        val a = Gewinnueberraschung.deviationFromEstimate(1.23, 1.10)!!
        assertEquals(a, Bewertungsblick.surpriseOf(1.23, 1.10)!!.abweichung, 1e-9)
        assertEquals(a, Zahlenreaktion.surpriseOf(1.23, 1.10)!!, 1e-9)
    }

    @Test fun recordCountsOnlyLastFour() {
        // oldest first: the first pair drops out, one cent above the expectation does not count
        val b = Gewinnueberraschung.balanceOf(listOf(0.5 to 1.0, 1.2 to 1.0, 1.01 to 1.0, 0.9 to 1.0, 1.5 to 1.0))
        assertEquals(2, b.uebertroffen)
        assertEquals(1, b.verfehlt)
        assertEquals(4, b.gezaehlt)
    }

    @Test fun missingValuesStayNull() {
        val q = listOf(
            Gewinnueberraschung.Quartal("2026-03-31", 1.0, null), Gewinnueberraschung.Quartal("2026-06-30", 1.1, 1.0),
        )
        assertNull(q[0].abweichung)
        assertEquals(listOf("2026-06-30"), Gewinnueberraschung.isFactorDataComplete(q).map { it.ende })
    }

    // ------------------------------------------------------------ Earnings dates

    @Test fun pastDateIsNotListedAsUpcoming() {
        val ms = 86_400_000L
        val now = 2_000_000_000_000L
        assertTrue(Zahlentermine.isUpcoming(now + ms, now))
        assertTrue(Zahlentermine.isUpcoming(now - ms / 2, now))
        assertFalse(Zahlentermine.isUpcoming(now - 2 * ms, now))
    }

    @Test fun publicationDayForQuarterEnd() {
        assertEquals(20_030L, Zahlentermine.publicationDateFor(20_000L, listOf(19_990L, 20_030L, 20_121L, 20_100L)))
        assertNull(Zahlentermine.publicationDateFor(20_000L, listOf(20_000L, 20_121L)))
    }

    // ------------------------------------------------------------ Options volume

    private fun k(call: Boolean, strike: Double, umsatz: Long, offen: Long, mitte: Double = 2.0, tage: Int = 20, handel: Long = 0L) =
        Kontrakt(call, strike, jetzt + tage * tag, mitte, mitte - 0.05, mitte + 0.05, umsatz, offen, 0.3, handel)

    @Test fun volumeCountsOnlyLatestTradingDay() {
        val heute = jetzt - 3_600
        val kette = listOf(
            k(true, 100.0, 300, 10, handel = heute), k(false, 95.0, 100, 10, handel = heute - 1_800),
            k(false, 90.0, 5_000, 10, handel = heute - 3 * tag), // Volume of an earlier day
        )
        val u = Optionsanalyse.revenueOf(kette, jetzt)
        assertEquals(300L, u.calls)
        assertEquals(100L, u.puts)
        assertEquals(1.0 / 3, u.putCall!!, 1e-9)
    }

    @Test fun barsAndPutCallFromOneCalculation() {
        val heute = jetzt - 3_600
        val kette = listOf(k(true, 100.0, 600, 10, handel = heute), k(false, 95.0, 200, 10, handel = heute))
        val u = Optionsanalyse.revenueOf(kette, jetzt)
        val posten = kette.map { Triple(it.call, it.umsatz, it.handel * 1000L) }
        val balken = Optionsanalyse.dailyOptionVolume(posten)
        assertEquals(u.calls, balken.calls)
        assertEquals(u.puts, balken.puts)
        // 75 % calls in the bar, put/call 0.33
        assertEquals(0.75, balken.calls.toDouble() / balken.gesamt, 1e-9)
    }

    @Test fun noCallsNoRatio() {
        assertNull(Optionsanalyse.dailyOptionVolume(listOf(Triple(false, 10L, 0L))).putCall)
    }

    // ------------------------------------------------------------ Unusual options

    @Test fun basicRuleOfUnusualOptions() {
        // Volume equal to open contracts, premium exactly 50,000 $, expiry in 60 days
        assertTrue(Optionsanalyse.isNotable(k(true, 100.0, 250, 250, tage = 60), jetzt))
        assertFalse(Optionsanalyse.isNotable(k(true, 100.0, 249, 250, tage = 60), jetzt))
        assertFalse(Optionsanalyse.isNotable(k(true, 100.0, 250, 250, tage = 61), jetzt))
        assertFalse(Optionsanalyse.isNotable(k(true, 100.0, 250, 250, mitte = 1.9, tage = 30), jetzt))
        assertEquals(50_000.0, Optionsanalyse.premiumOf(k(true, 100.0, 250, 250)), 1e-6)
    }

    @Test fun toolFollowsTheBasicRule() {
        val kette = listOf(
            k(true, 105.0, 3_000, 500), k(true, 100.0, 5_000, 4_000),
            k(false, 90.0, 400, 100), // below the selected minimum volume
            k(false, 95.0, 2_000, 4_000), // less volume than open contracts
        )
        val w = AuffaelligeKontrakte.evaluate(100.0, kette, 500, AuffaelligeKontrakte.Art.ALLE, jetzt)!!
        assertEquals(setOf(105.0, 100.0), w.zeilen.map { it.kontrakt.strike }.toSet())
        assertTrue(w.zeilen.all { Optionsanalyse.isNotable(it.kontrakt, jetzt) })
    }

    // ------------------------------------------------------------ Option writer and calculator

    @Test fun optionWriterRowOpensCalculatorWithContract() {
        val kette = listOf(k(true, 110.0, 10, 10), k(false, 90.0, 10, 10))
        val call = OptionsrechnerPlan.Start(true, 110.0, jetzt + 20 * tag)
        val put = OptionsrechnerPlan.Start(false, 90.0, jetzt + 20 * tag)
        assertTrue(OptionsrechnerPlan.isStartValid(call, kette))
        assertFalse(OptionsrechnerPlan.isStartValid(OptionsrechnerPlan.Start(true, 111.0, jetzt + 20 * tag), kette))
        assertFalse(OptionsrechnerPlan.isStartValid(null, kette))
        assertEquals(Optionsrechner.Vorlage.COVERED_CALL, OptionsrechnerPlan.initialTemplate(call))
        assertEquals(Optionsrechner.Vorlage.CASH_SECURED_PUT, OptionsrechnerPlan.initialTemplate(put))
        assertEquals(2, OptionsrechnerPlan.initialLegs(call).size)
        assertEquals(90.0, OptionsrechnerPlan.initialLegs(put).single().strike, 1e-9)
    }

    // ------------------------------------------------------------ Warrant page

    private fun warrantDerivative(kind: DerivativeKind, strike: Double, ivKontrakt: Boolean = false) = Derivative(
        id = "T1", underlying = "AAA", underlyingName = "AAA", kind = kind, strike = strike, ratio = 10.0, expiry = jetzt * 1000, ivKontrakt = ivKontrakt,
    )

    @Test fun breakEvenFromCostBasis() {
        // 0.50 EUR per warrant, ten warrants per share, 1 USD = 0.80 EUR: 6.25 USD per share
        assertEquals(106.25, Derivatives.breakEvenPrice(warrantDerivative(DerivativeKind.CALL, 100.0), 0.50, 0.80), 1e-9)
        assertEquals(93.75, Derivatives.breakEvenPrice(warrantDerivative(DerivativeKind.PUT, 100.0), 0.50, 0.80), 1e-9)
    }

    @Test fun ownWarrantShowsModelVolatility() {
        assertTrue(Derivatives.usesModelVol(warrantDerivative(DerivativeKind.CALL, 100.0)))
        assertFalse(Derivatives.usesModelVol(warrantDerivative(DerivativeKind.CALL, 100.0, ivKontrakt = true)))
    }

    // ------------------------------------------------------------ Overall direction and balance sheet

    @Test fun trendCountsAsOwnFamily() {
        assertNull(Gesamtrichtung.trend(List(10) { 1.0 }, List(10) { 1.0 }, List(10) { 1.0 }))
        // Staircase upwards: higher highs and higher lows
        val schluss = ArrayList<Double>()
        var v = 100.0
        repeat(12) { repeat(8) { v += 2.0; schluss += v }; repeat(4) { v -= 1.5; schluss += v } }
        val d = Gesamtrichtung.trend(schluss.map { it + 0.5 }, schluss.map { it - 0.5 }, schluss)
        val zustand = Markttechnik.situationOf(schluss.map { it + 0.5 }, schluss.map { it - 0.5 }, schluss).zustand
        if (zustand == Markttechnik.Zustand.KEINER) { assertNull(d); return }
        assertEquals(Gesamtrichtung.TREND, d!!.art)
        assertEquals(Gesamtrichtung.TREND, Gesamtrichtung.indicatorFamily(d.art))
        assertEquals(if (zustand == Markttechnik.Zustand.AUF) 1 else if (zustand == Markttechnik.Zustand.AB) -1 else 0, d.stufe)
        // Without a recognisable trend no signal: a straight line has no highs and lows
        val linie = List(60) { 100.0 + it }
        if (Markttechnik.situationOf(linie, linie, linie).zustand == Markttechnik.Zustand.KEINER) assertNull(Gesamtrichtung.trend(linie, linie, linie))
    }

    @Test fun criticalStabilityCapsBalanceSheetLight() {
        val rot = Stabilitaet.Zeile(Stabilitaet.Kennzahl.GEARING, Stabilitaet.Lage.WERT, 250.0, Ampel.ROT)
        val gelb = Stabilitaet.Zeile(Stabilitaet.Kennzahl.TILGUNG, Stabilitaet.Lage.WERT, 4.0, Ampel.GELB)
        assertEquals(Ampel.GELB, Stabilitaet.sectionLight(Ampel.GRUEN, listOf(gelb, rot)))
        assertEquals(Ampel.GRUEN, Stabilitaet.sectionLight(Ampel.GRUEN, listOf(gelb)))
        assertEquals(Ampel.ROT, Stabilitaet.sectionLight(Ampel.ROT, listOf(rot)))
        assertEquals(rot, Stabilitaet.criticalRow(listOf(gelb, rot)))
        assertNull(Stabilitaet.criticalRow(listOf(gelb)))
    }

    // ------------------------------------------------------------ Valuation

    @Test fun onePeProfileBeforePriceFetch() {
        assertEquals(18.0, Bewertungsblick.priceEarningsOrNull(18.0, 21.0)!!, 1e-9)
        assertEquals(21.0, Bewertungsblick.priceEarningsOrNull(0.0, 21.0)!!, 1e-9)
        assertEquals(21.0, Bewertungsblick.priceEarningsOrNull(null, 21.0)!!, 1e-9)
        assertNull(Bewertungsblick.priceEarningsOrNull(-3.0, 0.0))
    }

    @Test fun ownCalculationStartsLikeTheValuationRow() {
        assertEquals(15.0, Bewertungsblick.targetPe(null), 1e-9)
        assertEquals(20.0, Bewertungsblick.targetPe(22.6), 1e-9)
        assertEquals(20.0, Bewertungsblick.targetPe(80.0), 1e-9)
        assertEquals(8.0, Bewertungsblick.targetPe(3.0), 1e-9)
        // Same inputs, same fair value: price 120, P/E 20, 12 % growth, target P/E 23
        val zeile = Bewertungsblick.fairPrice(120.0, 20.0, 12.0, 23.0)!!
        val selbst = Analysis.fairValue(120.0 / 20.0, 120.0, 12.0, Bewertungsblick.JAHRE, 23.0, Bewertungsblick.RENDITE)!!
        assertEquals(zeile, selbst.fair, 1e-6)
    }
}
