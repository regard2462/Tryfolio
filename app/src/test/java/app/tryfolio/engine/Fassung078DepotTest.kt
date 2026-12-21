package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.WidgetZiel
import app.tryfolio.i18n.DepotTexte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Portfolioverlauf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// 0.78, portfolio, analytics and portfolio tools: one counting rule for sales, expected dividends with payment date and
// tax, foreign currency with look-through, fund costs, savings plan review, dollar conversion, year length, index list.
class Fassung078DepotTest {

    private val tag = 86_400_000L

    private fun tx(typ: TxType, ergebnis: Double, id: String = "t$typ$ergebnis") =
        Transaction(id = id, ts = 1_000L, type = typ, title = "X", qty = 1.0, price = 100.0, symbol = "X", realized = ergebnis)

    // ------------------------------------------------------------ Sales

    @Test
    fun salesRecordCountsKnockoutAndExpiry() {
        val txs = listOf(
            tx(TxType.SELL, 50.0), tx(TxType.SELL, -20.0), tx(TxType.KNOCKOUT, -100.0), tx(TxType.EXPIRY, -30.0),
            tx(TxType.SELL, 10.0), tx(TxType.BUY, 0.0), tx(TxType.DIVIDEND, 0.0),
        )
        val v = Verkaufsbilanz.evaluate(txs)!!
        assertEquals(5, v.anzahl)
        assertEquals(2, v.gewinne)
        assertEquals(0.4, v.trefferquote, 1e-9)
        assertEquals(60.0 / 150.0, v.gewinnfaktor!!, 1e-9)
    }

    @Test
    fun salesRecordNeedsFiveSalesWithResult() {
        assertEquals(5, Verkaufsbilanz.MIN_VERKAEUFE)
        val vier = (1..4).map { tx(TxType.SELL, it.toDouble(), "a$it") }
        assertNull(Verkaufsbilanz.evaluate(vier))
        // A result below half a cent is neither profit nor loss and does not count
        assertNull(Verkaufsbilanz.evaluate(vier + tx(TxType.SELL, 0.004)))
        assertNotNull(Verkaufsbilanz.evaluate(vier + tx(TxType.SELL, -1.0)))
        assertTrue(Verkaufsbilanz.profitOf(0.01))
        assertTrue(!Verkaufsbilanz.profitOf(0.004) && !Verkaufsbilanz.bookLoss(-0.004))
    }

    @Test
    fun investorProfileAndCalendarUseSameRule() {
        val txs = listOf(
            tx(TxType.SELL, 50.0, "1"), tx(TxType.SELL, -20.0, "2"), tx(TxType.KNOCKOUT, -100.0, "3"), tx(TxType.EXPIRY, -30.0, "4"), tx(TxType.SELL, 10.0, "5"),
        )
        val v = Verkaufsbilanz.evaluate(txs)!!
        val treffer = Anlegerprofil.evaluate(txs).first { it.merkmal == Anlegerprofil.Merkmal.TREFFER }
        assertEquals(v.trefferquote, treffer.wert, 1e-9)
        assertEquals(v.anzahl, treffer.zahl)
        val zone = ZoneOffset.UTC
        val tage = TradeCalendar.daysOf(txs, emptyList(), zone)
        val monat = TradeCalendar.monthOf(tage, java.time.YearMonth.of(1970, 1))
        assertEquals(v.anzahl, monat.trades)
        assertEquals(v.gewinne, monat.gewinne)
        assertEquals(v.anzahl - v.gewinne, monat.verluste)
        assertEquals(Verkaufsbilanz.MIN_VERKAEUFE, Anlegerprofil.MIN_VERKAEUFE)
    }

    // ------------------------------------------------------------ Dividends

    @Test
    fun payDateUsesAnnouncedDateElseEstimate() {
        val now = 100 * tag
        val ex = 120 * tag
        // Without information: three days after the ex-date
        assertEquals(ex + 3 * tag, PortfolioTools.payDay(ex, 0L, 0L, now))
        // Announced, in the future and matching the expected ex-date
        assertEquals(140 * tag, PortfolioTools.payDay(ex, 121 * tag, 140 * tag, now))
        // Announced payment date already in the past: estimate
        assertEquals(ex + 3 * tag, PortfolioTools.payDay(ex, 80 * tag, 90 * tag, now))
        // Announced ex-date belongs to a different payment
        assertEquals(ex + 3 * tag, PortfolioTools.payDay(ex, 220 * tag, 230 * tag, now))
        // Payment date without an ex-date, close to the expected one
        assertEquals(130 * tag, PortfolioTools.payDay(ex, 0L, 130 * tag, now))
    }

    @Test
    fun expectedDividendsCarryPayDate() {
        val now = 400 * tag
        val q = PortfolioTools.DividendSource("A", "A", 10.0, listOf(60 * tag to 1.0, 240 * tag to 1.0), exAngekuendigt = 426 * tag, zahlungAngekuendigt = 440 * tag)
        val e = PortfolioTools.expectedDividends(listOf(q), now)
        assertEquals(2, e.size)
        // The next payment has the announced payment date, the one after it the estimate
        assertEquals(440 * tag, e[0].zahltag)
        assertEquals(e[1].date + PortfolioTools.ZAHLTAG_ABSTAND, e[1].zahltag)
    }

    @Test
    fun netConsumesPotAndAllowanceInPayDateOrder() {
        val e = listOf(
            PortfolioTools.ExpectedDividend("B", "B", 20 * tag, 100.0, 23 * tag),
            PortfolioTools.ExpectedDividend("A", "A", 10 * tag, 100.0, 13 * tag),
        )
        val z = Dividendenerwartung.expectedPayments(e, freibetragRest = 50.0, verlusttopf = 30.0, teilfrei = { 0.0 })
        // Order by payment date: A first. 100 - 30 loss pot - 50 allowance = 20 taxable
        assertEquals("A", z[0].key)
        assertEquals(100.0 - 20.0 * Tax.RATE, z[0].netto, 1e-9)
        assertEquals(100.0 - 100.0 * Tax.RATE, z[1].netto, 1e-9)
        // Sum of the tax as computed on the annual total
        assertEquals((200.0 - 80.0) * Tax.RATE, z.sumOf { it.brutto - it.netto }, 1e-9)
        // Someone else's portfolio: gross
        assertEquals(100.0, Dividendenerwartung.expectedPayments(e, null)[0].netto, 1e-9)
        // Partial exemption of a fund
        val f = Dividendenerwartung.expectedPayments(e.take(1), 0.0, teilfrei = { 0.3 })
        assertEquals(100.0 - 70.0 * Tax.RATE, f[0].netto, 1e-9)
    }

    @Test
    fun netWithTaxStateOfAccount() {
        val now = LocalDate.of(2026, 6, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val e = listOf(PortfolioTools.ExpectedDividend("AKTIE", "Aktie", now + 10 * tag, 1_000.0))
        val steuer = TaxState(year = 2026, allowanceUsed = 400.0)
        val z = Dividendenerwartung.forAccount(e, steuer, 1_000.0, now)
        assertEquals(1_000.0 - 400.0 * Tax.RATE, z[0].netto, 1e-6)
        // The calendar sums expected dividends after tax
        val d = TradeCalendar.Dividende("AKTIE", "Aktie", "AKTIE", z[0].zahltag, z[0].brutto, z[0].brutto - z[0].netto, 1.0, 1_000.0, erwartet = true)
        val t = TradeCalendar.daysOf(emptyList(), listOf(d), ZoneOffset.UTC).values.single()
        assertEquals(z[0].netto, t.dividendenErwartet, 1e-9)
    }

    // ------------------------------------------------------------ Foreign currency and fund costs

    private fun valueFor(symbol: String, w: Double, art: DepotCheck.Art, waehrung: String, ter: Double? = null) =
        DepotCheck.Wert(symbol, w, art, waehrung, null, 0.0, ter = ter, symbol = symbol)

    private val welt = mapOf("US" to 0.70, "JP" to 0.06, "GB" to 0.04, "FR" to 0.03, "DE" to 0.03, "CH" to 0.03, "CA" to 0.03)

    @Test
    fun foreignCurrencyWithLookThroughLikeDiversificationPage() {
        val etf: (String) -> Map<String, Double>? = { if (it == "WELT.DE") welt else if (it == "SP.DE") mapOf("US" to 1.0) else null }
        // World ETF in euros: without look-through 0 %, with look-through the share outside the euro
        val nurWelt = listOf(valueFor("WELT.DE", 1_000.0, DepotCheck.Art.ETF, "EUR"))
        assertEquals(0.0, DepotCheck.foreignCurrencyShare(nurWelt, "EUR"), 1e-9)
        assertEquals(0.86, DepotCheck.foreignCurrencyShare(nurWelt, "EUR", etf), 1e-9)
        // The same number as from DepotStreuung.waehrungen
        val w = DepotStreuung.currencyShares(listOf(Triple("WELT.DE", 1_000.0, "EUR")), etf)
        assertEquals(1.0 - (w["EUR"] ?: 0.0) / 1_000.0, DepotCheck.foreignCurrencyShare(nurWelt, "EUR", etf), 1e-9)
        // Rule of thumb: world ETF good, S&P 500 ETF in euros one-sided
        fun levelOf(werte: List<DepotCheck.Wert>) =
            DepotCheck.verify(werte, 0.0, 0.0, 0.0, 0, 0, etf = etf).first { it.regel == DepotCheck.Regel.WAEHRUNG }.stufe
        assertEquals(DepotCheck.Stufe.GUT, levelOf(nurWelt))
        assertEquals(DepotCheck.Stufe.ACHTUNG, levelOf(listOf(valueFor("SP.DE", 1_000.0, DepotCheck.Art.ETF, "EUR"))))
        // Three quarters US stocks, one quarter euro: below the threshold
        val gemischt = listOf(valueFor("AAPL", 750.0, DepotCheck.Art.AKTIE, "USD"), valueFor("SAP.DE", 250.0, DepotCheck.Art.AKTIE, "EUR"))
        assertEquals(0.75, DepotCheck.foreignCurrencyShare(gemischt, "EUR", etf), 1e-9)
        assertEquals(DepotCheck.Stufe.GUT, levelOf(gemischt))
        assertEquals(0.95, DepotCheck.FREMD_ACHTUNG, 1e-12)
    }

    @Test
    fun foreignCurrencyWithoutLeveragedProductsAndWithPence() {
        val werte = listOf(
            valueFor("SHEL.L", 500.0, DepotCheck.Art.AKTIE, "GBp"), valueFor("SAP.DE", 300.0, DepotCheck.Art.AKTIE, "EUR"),
            valueFor("KO1", 200.0, DepotCheck.Art.DERIVAT, "USD"),
        )
        assertEquals(0.5, DepotCheck.foreignCurrencyShare(werte, "EUR"), 1e-9)
        // Home currency pound: pence count as pounds
        assertEquals(0.3, DepotCheck.foreignCurrencyShare(werte, "GBP"), 1e-9)
    }

    @Test
    fun fundCostsOneCalculationForRuleAndDiversification() {
        val f = DepotCheck.fundCosts(listOf(10_000.0 to 0.2, 5_000.0 to 0.5))!!
        assertEquals(45.0, f.kosten, 1e-9)
        assertEquals(0.3, f.ter, 1e-9)
        assertNull(DepotCheck.fundCosts(emptyList()))
        val werte = listOf(valueFor("A.DE", 10_000.0, DepotCheck.Art.ETF, "EUR", 0.2), valueFor("B.DE", 5_000.0, DepotCheck.Art.ETF, "EUR", 0.5))
        val b = DepotCheck.verify(werte, 0.0, 0.0, 0.0, 0, 0).first { it.regel == DepotCheck.Regel.FONDSKOSTEN }
        assertEquals(f.ter / 100, b.anteil, 1e-12)
        assertEquals(45, b.anzahl)
    }

    // ------------------------------------------------------------ Regions

    @Test
    fun regionsWithFundLookThrough() {
        val a = DepotStreuung.sharesOf(
            listOf(Triple("WELT.DE", 600.0, true), Triple("SAP.DE", 300.0, false), Triple("BTC-EUR", 100.0, false)),
            { if (it == "SAP.DE") "DE" else null }, { if (it == "WELT.DE") mapOf("US" to 0.7, "JP" to 0.1, "DE" to 0.2) else null },
        )
        val b = DepotStreuung.balanceOf(a, emptyMap(), "DE")!!
        // 900 of 1000 have a country; shares of the assigned part
        assertEquals(0.9, b.zugeordnet, 1e-9)
        assertEquals(420.0 / 900.0, b.regionen.getValue(DepotStreuung.Region.NORDAMERIKA), 1e-9)
        assertEquals(420.0 / 900.0, b.regionen.getValue(DepotStreuung.Region.EUROPA), 1e-9)
        assertEquals(60.0 / 900.0, b.regionen.getValue(DepotStreuung.Region.ASIEN_PAZIFIK), 1e-9)
    }

    // ------------------------------------------------------------ Savings plan review

    private fun ms(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun candlesFor(): List<Candle> {
        val aus = ArrayList<Candle>()
        var d = LocalDate.of(2023, 1, 2)
        var kurs = 100.0
        while (d.isBefore(LocalDate.of(2025, 7, 1))) {
            if (d.dayOfWeek.value <= 5) {
                aus += Candle(d.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), kurs, kurs, kurs, kurs, 0.0)
                kurs *= 1.0004
            }
            d = d.plusDays(1)
        }
        return aus
    }

    @Test
    fun savingsPlanReviewComputesLikeComparison() {
        val daily = candlesFor()
        val divs = listOf(MarketApi.DividendEvent(ms(2023, 6, 15), 1.0), MarketApi.DividendEvent(ms(2024, 6, 14), 1.2))
        val now = ms(2025, 7, 1)
        val von = ms(2023, 1, 1)
        val e = Analysis.savingsPlanWithIncome(daily, divs, 200.0, von, null, now, ZoneOffset.UTC)!!
        // The same calculation as in the comparison per security: total return series, then Analysis.savingsPlan
        val ang = Analysis.accumulating(daily, divs)
        val p = Analysis.savingsPlan(ang, 200.0, von, null, now, ZoneOffset.UTC)!!
        assertEquals(p.value, e.plan.value, 1e-9)
        assertEquals(p.invested, e.plan.invested, 1e-9)
        assertEquals(p.executions, e.plan.executions)
        assertEquals(30, e.plan.executions)
        // Purchase on the first trading day: 2 January 2023
        assertEquals(ms(2023, 1, 2), e.beginn)
        // Distributions reinvested: more than without
        val ohne = Analysis.savingsPlanWithIncome(daily, emptyList(), 200.0, von, null, now, ZoneOffset.UTC)!!
        assertTrue(e.plan.value > ohne.plan.value)
        // Lump sum: the whole amount on the first purchase day
        assertEquals(e.plan.invested / ang.first().close * ang.last().close, e.einmal, 1e-6)
        assertNotNull(e.plan.perYear)
    }

    @Test
    fun savingsPlanReviewWithLivePriceAndLaterStart() {
        val daily = candlesFor()
        val divs = listOf(MarketApi.DividendEvent(ms(2023, 6, 15), 1.0))
        val now = ms(2025, 7, 1)
        val ang = Analysis.accumulating(daily, divs)
        val faktor = ang.last().close / daily.last().close
        val e = Analysis.savingsPlanWithIncome(daily, divs, 100.0, ms(2015, 1, 1), 200.0, now, ZoneOffset.UTC)!!
        // The live price gets the factor of the last candle
        assertEquals(e.plan.units * 200.0 * faktor, e.plan.value, 1e-6)
        // The series starts later than selected: the start is the first price
        assertEquals(daily.first().t, e.beginn)
        assertNull(Analysis.savingsPlanWithIncome(emptyList(), divs, 100.0, 0L, null, now, ZoneOffset.UTC))
        assertNull(Analysis.savingsPlanWithIncome(daily, divs, 100.0, ms(2030, 1, 1), null, now, ZoneOffset.UTC))
    }

    // ------------------------------------------------------------ What if: dollar

    @Test
    fun dollarConversionLikeCurrencyShock() {
        val posten = listOf(
            Szenarien.Posten("AAPL", "Apple", 600.0, waehrung = mapOf("USD" to 1.0)),
            Szenarien.Posten("WELT.DE", "Welt", 200.0, waehrung = mapOf("USD" to 0.7, "EUR" to 0.3)),
            Szenarien.Posten("SAP.DE", "SAP", 100.0, waehrung = mapOf("EUR" to 1.0)),
            Szenarien.Posten("KO", "Schein", 100.0, messbar = false, waehrung = mapOf("USD" to 1.0)),
        )
        // Dollar -10 %: 60 % + 14 % dollar share lose 10 %
        assertEquals(-0.074, Szenarien.dollarConversionEffect(posten, "EUR", -10.0)!!, 1e-9)
        // The same move as the currency shock when the euro rises accordingly (dollar shares only)
        val schock = 1.0 / 0.9 - 1.0
        assertEquals(Waehrungsschock.conversionFactor(schock), -0.1, 1e-9)
        // Home currency dollar: the other currencies gain when the dollar falls
        val usd = Szenarien.dollarConversionEffect(posten, "USD", -10.0)!!
        assertEquals((0.06 + 0.1) * (1.0 / 0.9 - 1.0), usd, 1e-9)
        // Without a dollar share no figure
        assertNull(Szenarien.dollarConversionEffect(listOf(Szenarien.Posten("SAP.DE", "SAP", 100.0, waehrung = mapOf("EUR" to 1.0))), "EUR", -10.0))
    }

    // ------------------------------------------------------------ Year length, index list, targets, texts

    @Test
    fun yearHas36525DaysEverywhere() {
        assertEquals(365.25, PortfolioTools.YEAR_DAYS, 0.0)
        assertEquals((365.25 * 86_400_000.0).toLong(), PortfolioTools.JAHR_MS)
    }

    @Test
    fun oneIndexListForCurveAndComparison() {
        val m = Portfolioverlauf.MASSSTAEBE
        assertEquals(listOf("EUNL.DE", "VWCE.DE", "IUSQ.DE", "SXR8.DE", "SXRV.DE", "EXS1.DE", "XSX6.DE", "EUNM.DE"), m.map { it.symbol })
        assertEquals(
            listOf("MSCI_WORLD", "FTSE_ALL_WORLD", "MSCI_ACWI", "SP500", "NASDAQ100", "DAX", "STOXX600", "EM"), m.map { it.schluessel },
        )
        assertEquals(m.size, m.map { it.id }.toSet().size)
        // The previous identifiers of the curve remain
        assertTrue(m.map { it.id }.containsAll(listOf("msci", "acwi", "sp500", "nasdaq", "dax")))
    }

    @Test
    fun portfolioPerformanceTargetIsAllowed() {
        assertEquals("analytics/PERFORMANCE", WidgetZiel.verify(WidgetZiel.PERFORMANCE))
    }

    @Test
    fun portfolioTextsInBothLanguages() {
        assertEquals(DepotTexte.keyOf(true), DepotTexte.keyOf(false))
        for (k in DepotTexte.keyOf(true)) {
            assertTrue(k, DepotTexte.text(true, k, listOf("1")).isNotBlank())
            assertTrue(k, DepotTexte.text(false, k, listOf("1")).isNotBlank())
        }
        assertEquals("vor Steuern 12 €", DepotTexte.text(true, "div.vorSteuern", listOf("12 €")))
        assertEquals("", DepotTexte.text(true, "gibt.es.nicht", emptyList()))
    }
}
