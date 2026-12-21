package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// 0.86 review 2: page's earnings from the annual statements, look back with real buy price, special-purpose entities, collective lists.
class Fassung0212DatenTest {
    private val zone = ZoneId.of("UTC")
    private fun dayOf(d: String) = LocalDate.parse(d).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun candleAt(d: String, close: Double) = Candle(dayOf(d), close, close, close, close)
    private fun yearFor(label: String, umsatz: Double, gewinn: Double) = MarketApi.FinPeriod(label, 0L, umsatz, gewinn)

    // ------------------------------------------------------------------ Earnings of the page

    @Test fun earningsComeFromAnnualStatementAndMatchReportGrowth() {
        val p = MarketApi.Profile(
            financialCurrency = "EUR",
            yearly = listOf(yearFor("2024", 30.0, 3.4), yearFor("2025", 36.8, 8.14)),
        )
        val abschluss = listOf(
            Qualitaet.Jahr("2024-12-31", "EUR", nettogewinn = 3.13, umsatz = 30.0),
            Qualitaet.Jahr("2025-12-31", "EUR", nettogewinn = 7.16, umsatz = 36.8),
        )
        val r = ProfilPlausibel.reconcileFiscalYears(p, abschluss)
        assertEquals(7.16, r.yearly[1].earnings, 1e-9)
        assertEquals(3.13, r.yearly[0].earnings, 1e-9)
        val wachstum = (r.yearly[1].earnings / r.yearly[0].earnings - 1.0) * 100.0
        assertEquals(128.8, wachstum, 0.1)
        // Revenue stays, it does not deviate by a fifth
        assertEquals(36.8, r.yearly[1].revenue, 0.0)
    }

    @Test fun equalEarningsInTwoYearsAreSeparatedByStatement() {
        val p = MarketApi.Profile(
            financialCurrency = "JPY",
            yearly = listOf(yearFor("2025", 45.0, 3.85), yearFor("2026", 48.0, 3.85)),
        )
        val abschluss = listOf(
            Qualitaet.Jahr("2025-03-31", "JPY", nettogewinn = 4.77),
            Qualitaet.Jahr("2026-03-31", "JPY", nettogewinn = 3.85),
        )
        val r = ProfilPlausibel.reconcileFiscalYears(p, abschluss)
        val wachstum = (r.yearly[1].earnings / r.yearly[0].earnings - 1.0) * 100.0
        assertEquals(-19.3, wachstum, 0.1)
    }

    @Test fun deviationUnderOnePercentStaysAndForeignCurrencyChangesNothing() {
        val p = MarketApi.Profile(financialCurrency = "EUR", yearly = listOf(yearFor("2025", 10.0, 5.0)))
        assertEquals(p, ProfilPlausibel.reconcileFiscalYears(p, listOf(Qualitaet.Jahr("2025-12-31", "EUR", nettogewinn = 5.02))))
        assertEquals(p, ProfilPlausibel.reconcileFiscalYears(p, listOf(Qualitaet.Jahr("2025-12-31", "USD", nettogewinn = 9.0))))
    }

    @Test fun missingChartEarningsAreFilledIn() {
        val p = MarketApi.Profile(financialCurrency = "EUR", yearly = listOf(yearFor("2024", 10.0, 0.0), yearFor("2025", 10.0, 2.0)))
        val r = ProfilPlausibel.reconcileFiscalYears(p, listOf(Qualitaet.Jahr("2024-12-31", "EUR", nettogewinn = 1.5)))
        assertEquals(1.5, r.yearly[0].earnings, 1e-9)
        assertEquals(2.0, r.yearly[1].earnings, 1e-9)
    }

    // ------------------------------------------------------------------ Look back

    @Test fun lumpSumWithReinvestmentFromPurchaseDayHasRealPurchasePrice() {
        // Dividend before the buy: the series from the start of the history would have raised the buy price
        val d = listOf(candleAt("2020-01-02", 100.0), candleAt("2021-06-01", 100.0), candleAt("2021-12-02", 100.0), candleAt("2022-06-01", 100.0), candleAt("2026-12-01", 150.0))
        val divs = listOf(
            MarketApi.DividendEvent(dayOf("2020-06-01"), 10.0),
            MarketApi.DividendEvent(dayOf("2022-03-01"), 5.0),
        )
        val ganz = Analysis.accumulating(d, divs)
        val ab = Analysis.accumulating(d.filter { it.t >= dayOf("2021-12-02") }, divs)
        val kauf = dayOf("2021-12-02")
        assertTrue(Analysis.closeFrom(ganz, kauf)!!.close > 100.0)
        val r = Analysis.lumpSum(ab, 1_000.0, kauf, priceNow = null, now = dayOf("2026-12-02"))!!
        assertEquals(100.0, r.start.close, 1e-9)
        assertEquals(10.0, r.units, 1e-9)
        // Value today: 10 shares plus reinvested dividend, more than shares times price
        assertTrue(r.value > 10.0 * 150.0)
    }

    @Test fun savingsPlanAveragesWithRealPrices() {
        val roh = listOf(candleAt("2026-06-01", 100.0), candleAt("2026-07-01", 50.0), candleAt("2026-08-03", 100.0))
        // Total return series: later higher than the real price
        val ang = roh.map { it.copy(close = it.close * (if (it.t >= dayOf("2026-07-01")) 1.1 else 1.0)) }
        val r = Analysis.savingsPlan(ang, 100.0, dayOf("2026-06-01"), priceNow = null, now = dayOf("2026-08-10"), zone = zone, roh = roh)!!
        assertEquals(300.0, r.invested, 1e-9)
        // 1 + 2 + 1 real shares at 300 euros: on average 75
        assertEquals(75.0, r.averageCost, 1e-9)
        assertEquals(4.0, r.kaufStueck, 1e-9)
    }

    @Test fun fixedPeriodStartsAtDayStartAndIncludesTokyo() {
        val jetzt = dayOf("2026-12-02") + 5 * 3_600_000L + 31 * 60_000L
        val beginn = RueckblickZeitraum.startOf(0L, jetzt, 1826, null)
        // 02.12.2021 0:00 UTC: the Tokyo candle of 02.12. (0:00 UTC) does not lie before it
        assertEquals(dayOf("2021-12-02"), beginn)
        val tokio = listOf(candleAt("2021-12-02", 20.0), candleAt("2021-12-03", 21.0))
        assertEquals(dayOf("2021-12-02"), Analysis.closeFrom(tokio, beginn)!!.t)
    }

    // ------------------------------------------------------------------ Interlinkages

    @Test fun bondSpecialPurposeEntitiesAreDetected() {
        assertTrue(NetzBasis.isSpecialPurposeEntity("Alpha Auto Loan Extended Note Trust 2026-1"))
        assertTrue(NetzBasis.isSpecialPurposeEntity("Beta UK 2 plc"))
        assertTrue(NetzBasis.isSpecialPurposeEntity("Gamma Lease Trust 2024-A"))
        assertTrue(NetzBasis.isSpecialPurposeEntity("Delta Credit Receivables LLC"))
        assertFalse(NetzBasis.isSpecialPurposeEntity("Alpha Motor Corporation"))
        assertFalse(NetzBasis.isSpecialPurposeEntity("Beta Financial Services Corp."))
        assertFalse(NetzBasis.isSpecialPurposeEntity("Gamma Trust Bank"))
    }

    @Test fun listWithSameCompaniesAsCustomersAndSuppliersIsRoundupList() {
        val namen = (1..10).map { "Firma $it" }
        val beide = namen.map { Lieferketten.Beziehung(Lieferketten.Typ.KUNDE, it, "") } + namen.map { Lieferketten.Beziehung(Lieferketten.Typ.LIEFERANT, it, "") }
        assertTrue(Lieferketten.isCollectiveList(beide))
        // Only few identical names, or different sides: real relationships
        val kurz = namen.take(4).flatMap { listOf(Lieferketten.Beziehung(Lieferketten.Typ.KUNDE, it, ""), Lieferketten.Beziehung(Lieferketten.Typ.LIEFERANT, it, "")) }
        assertFalse(Lieferketten.isCollectiveList(kurz))
        val verschieden = namen.map { Lieferketten.Beziehung(Lieferketten.Typ.KUNDE, it, "") } + listOf(Lieferketten.Beziehung(Lieferketten.Typ.LIEFERANT, "Andere", ""))
        assertFalse(Lieferketten.isCollectiveList(verschieden))
    }
}
