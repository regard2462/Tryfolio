package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Lot
import app.tryfolio.data.Position
import app.tryfolio.data.TaxState
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class Fassung594SteuerTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(d: String): Long = LocalDate.parse(d).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun fifoConsumesOldestLotsFirst() {
        var acc = Account(cash = 10_000.0, tax = TaxState(year = 2026))
        acc = Trading.buy(acc, "SAP.DE", "SAP", "SAP.DE", 10.0, 100.0, now = at("2026-02-01"), fee = 0.0).account
        acc = Trading.buy(acc, "SAP.DE", "SAP", "SAP.DE", 10.0, 200.0, now = at("2026-03-01"), fee = 0.0).account
        assertEquals(150.0, acc.positions.single().avgPrice, 1e-9)
        val r = Trading.sell(acc, "SAP.DE", 10.0, 200.0, at("2026-04-01"), fee = 0.0)
        val tx = r.account.transactions.first { it.type == TxType.SELL }
        // Example from § 20 para. 4 sentence 7 EStG: 1,000 EUR gain, not 500
        assertEquals(1000.0, tx.realized, 1e-9)
        val rest = r.account.positions.single()
        assertEquals(200.0, rest.avgPrice, 1e-9)
        assertEquals(listOf(Lot(10.0, 200.0, at("2026-03-01"))), rest.lots)
    }

    @Test fun buyAndSellFeesReduceProfit() {
        var acc = Account(cash = 10_000.0, tax = TaxState(year = 2026))
        acc = Trading.buy(acc, "SAP.DE", "SAP", "SAP.DE", 10.0, 100.0, now = at("2026-02-01"), fee = 1.0).account
        val r = Trading.sell(acc, "SAP.DE", 10.0, 150.0, at("2026-04-01"), fee = 1.0)
        val tx = r.account.transactions.first { it.type == TxType.SELL }
        assertEquals(500.0, tx.realized, 1e-9)
        assertEquals(Tax.taxOf(498.0), tx.tax, 1e-9)
    }

    @Test fun oldPositionWithoutLotsCountsAsOneLot() {
        val p = Position("SAP.DE", "SAP", "SAP.DE", 5.0, 80.0, at("2025-01-01"))
        assertEquals(listOf(Lot(5.0, 80.0, at("2025-01-01"))), Posten.von(p))
    }

    @Test fun lossInSameYearRefundsTax() {
        // Example from C1: 1,500 EUR gain, tax allowance 1,000 EUR, then 800 EUR loss
        val t = at("2026-01-15")
        val gewinn = Tax.apply(TaxState(year = 2026), 1500.0, Tax.Kind.GENERAL, 1000.0, t)
        assertEquals(Tax.taxOf(500.0), gewinn.tax, 1e-9)
        val verlust = Tax.apply(gewinn.state, -800.0, Tax.Kind.GENERAL, 1000.0, at("2026-03-15"))
        assertEquals(-gewinn.tax, verlust.tax, 1e-9)
        assertEquals(700.0, verlust.state.allowanceUsed, 1e-9)
        assertEquals(0.0, verlust.state.lossPotGeneral, 1e-9)
        assertEquals(0.0, verlust.state.taxPaid, 1e-9)
    }

    @Test fun stockLossDoesNotRefundTaxOnInterest() {
        val zinsen = Tax.apply(TaxState(year = 2026), 300.0, Tax.Kind.GENERAL, 0.0, at("2026-01-15"))
        val verlust = Tax.apply(zinsen.state, -200.0, Tax.Kind.STOCK, 0.0, at("2026-02-15"))
        assertEquals(0.0, verlust.tax, 1e-9)
        assertEquals(200.0, verlust.state.lossPotStocks, 1e-9)
    }

    @Test fun soliIsRoundedDown() {
        // 25 % of 500 = 125, solidarity surcharge 6.875 -> 6.87
        assertEquals(131.87, Tax.taxOf(500.0), 1e-9)
    }

    @Test fun stockEtfWithPartialExemption() {
        assertEquals(0.30, Trading.partialExemption("EUNL.DE", "iShares Core MSCI World"), 1e-9)
        assertEquals(0.0, Trading.partialExemption("4GLD.DE", "Xetra-Gold"), 1e-9)
        assertEquals(0.0, Trading.partialExemption("SAP.DE", "SAP"), 1e-9)
        val acc = Account(cash = 0.0, positions = listOf(Position("EUNL.DE", "iShares Core MSCI World", "EUNL.DE", 10.0, 100.0, at("2026-01-02"))), tax = TaxState(year = 2026))
        val tx = Trading.sell(acc, "EUNL.DE", 10.0, 200.0, at("2026-05-01"), fee = 0.0).account.transactions.first { it.type == TxType.SELL }
        assertEquals(Tax.taxOf(700.0), tx.tax, 1e-9)
    }

    @Test fun cryptoTaxFreeAfterOneYear() {
        val btc = Position("BTC-EUR", "Bitcoin", "BTC-EUR", 1.0, 20_000.0, at("2025-03-01"), lots = listOf(Lot(0.5, 20_000.0, at("2025-03-01")), Lot(0.5, 40_000.0, at("2026-02-01"))))
        val acc = Account(cash = 0.0, positions = listOf(btc), tax = TaxState(year = 2026))
        val r = Trading.sell(acc, "BTC-EUR", 1.0, 50_000.0, at("2026-06-01"), fee = 0.0)
        val tx = r.account.transactions.first { it.type == TxType.SELL }
        assertEquals(0.0, tx.tax, 1e-9)
        // Only the second lot is under one year: 0.5 * (50,000 - 40,000)
        assertEquals(5_000.0, r.account.tax.privateGains, 1e-9)
        assertEquals(0.0, r.account.tax.allowanceUsed, 1e-9)
    }

    @Test fun dividendByHoldingOnExDay() {
        var acc = Account(cash = 10_000.0, tax = TaxState(year = 2026))
        acc = Trading.buy(acc, "SAP.DE", "SAP", "SAP.DE", 10.0, 100.0, now = at("2026-02-01"), fee = 0.0).account
        // Half sold after the ex-date, but before payment
        acc = Trading.sell(acc, "SAP.DE", 5.0, 100.0, at("2026-05-11"), fee = 0.0).account
        val d = Trading.Dividend("SAP.DE", at("2026-05-10"), 2.0)
        val div = Trading.bookDividends(acc, listOf(d), at("2026-05-20")).transactions.first { it.type == TxType.DIVIDEND }
        assertEquals(10.0, div.qty, 1e-9)
        assertEquals(20.0, div.amount + div.tax, 1e-9)
    }

    @Test fun currencySubunitsOfPoundAndDollar() {
        assertEquals("p", Derivatives.currencySymbol("GBp"))
        assertEquals("£", Derivatives.currencySymbol("GBP"))
        assertEquals("¢", Derivatives.currencySymbol("USd"))
        assertEquals(400.0, ExchangeRates.rate("ILA", mapOf("ILS" to 4.0))!!, 1e-9)
        assertEquals(2000.0, ExchangeRates.rate("ZAc", mapOf("ZAR" to 20.0))!!, 1e-9)
    }

    @Test fun shortFactorReceivesInterestLongPays() {
        assertTrue(Pricing.dailyFinancing(-5.0, 0.03) > 1.0)
        assertTrue(Pricing.dailyFinancing(5.0, 0.03) < 1.0)
    }

    @Test fun miniFuturePaysResidualBetweenBarrierAndStrike() {
        val d = Derivative(id = "k", underlying = "SAP.DE", underlyingName = "SAP", kind = DerivativeKind.KO_LONG, strike = 80.0, barrier = 82.0, ratio = 1.0)
        // Stop-loss price is the detected price, at most the threshold
        assertEquals(1.0, Pricing.residualValue(d, 81.0), 1e-9)
        assertEquals(2.0, Pricing.residualValue(d, 85.0), 1e-9)
        // Price gap below the strike: only the minimum value
        assertEquals(Pricing.KO_RESIDUAL, Pricing.residualValue(d, 70.0), 1e-12)
        assertTrue(Pricing.knockedOutToday(d, dayLow = 81.5, dayHigh = 90.0))
    }

    @Test fun splitConvertsLots() {
        val lots = listOf(Lot(10.0, 100.0, at("2026-01-01")), Lot(5.0, 30.0, at("2026-06-01")))
        assertEquals(listOf(Lot(40.0, 25.0, at("2026-01-01")), Lot(5.0, 30.0, at("2026-06-01"))), Posten.split(lots, 4.0, at("2026-03-01")))
    }
}
