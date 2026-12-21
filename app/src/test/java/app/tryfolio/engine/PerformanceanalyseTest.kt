package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth
import java.time.ZoneOffset

// Return as in Portfolio Performance: securities and cash, money from outside, capital balance.
class PerformanceanalyseTest {

    private val h = 3_600_000L
    private fun d(n: Int) = n * 24 * h

    private fun tx(id: String, ts: Long, type: TxType, amount: Double, qty: Double = 0.0, price: Double = 0.0, tax: Double = 0.0, tag: String = "") =
        Transaction(id, ts, type, id, amount = amount, qty = qty, price = price, tax = tax, symbol = "AAA", key = "AAA", tag = tag)

    // 1000 paid in, 10 shares bought at 50 (1 fee), price rises to 55 and 60.50. In between 100 paid in
    // and 10 dividend (2.50 tax)
    private val buchungen = listOf(
        tx("e", d(0) + h, TxType.DEPOSIT, 1000.0),
        tx("k", d(1) + 10 * h, TxType.BUY, -500.0, qty = 10.0, price = 50.0),
        tx("g", d(1) + 10 * h, TxType.FEE, -1.0),
        tx("e2", d(2) + 13 * h, TxType.DEPOSIT, 100.0),
        tx("dv", d(2) + 14 * h, TxType.DIVIDEND, 7.5, tax = 2.5),
    )
    private val wertpapiere = listOf(d(1) + 12 * h to 500.0, d(2) + 12 * h to 550.0, d(3) + 12 * h to 605.0)
    private val cash = 1000.0 - 500 - 1 + 100 + 7.5

    @Test
    fun timeWeightedWithDepositAndDividend() {
        val e = Performanceanalyse.calculate(wertpapiere, buchungen, cash, 0L, d(3) + 12 * h, ZoneOffset.UTC)!!
        // The buy on the day of the first price counts (0.77). Section 0: 1000 to 999 (fee). Section 1: 999 to 1049.
        // Section 2: 1049 + 100 paid in to 605 + 606.50
        val erwartet = (999.0 / 1000.0) * (1049.0 / 999.0) * (1211.5 / 1149.0) - 1
        assertEquals(erwartet, e.ttwror, 1e-9)
        assertNull(e.ttwrorJahr)
        assertEquals(605.0 / 500.0 - 1, e.nurWertpapiere!!, 1e-9)
        // The fee of the buy is the only decline
        assertEquals(0.001, e.maxRueckgang, 1e-12)
        assertEquals(setOf(YearMonth.of(1970, 1)), e.monate.keys)
        assertEquals(e.ttwror, e.monate.getValue(YearMonth.of(1970, 1)), 1e-9)
        assertEquals(setOf(1970), e.jahre.keys)
    }

    @Test
    fun annualRateAndAnnualReturn() {
        // Since 0.78 a year has 365.25 days
        val jahr = (365.25 * 24 * h).toLong()
        // One year from 1000 to 1100 without cash flows: both returns 10 %
        val e = Performanceanalyse.calculate(listOf(0L to 1000.0, jahr to 1100.0), emptyList(), 0.0, 0L, jahr, ZoneOffset.UTC)!!
        assertEquals(0.1, e.ttwror, 1e-9)
        assertEquals(0.1, e.ttwrorJahr!!, 1e-6)
        assertEquals(0.1, e.izf!!, 1e-6)
        // 500 taken over after half a year: time-weighted it stays at 10 % if the price rises evenly
        val halb = jahr / 2
        val mitte = 1000.0 * Math.sqrt(1.1)
        val f = Performanceanalyse.calculate(
            listOf(0L to 1000.0, halb to mitte, halb + 2 to mitte + 500, jahr to (mitte + 500) * Math.sqrt(1.1)),
            listOf(tx("i", halb + 1, TxType.BUY, 0.0, qty = 5.0, price = 100.0, tag = "TRANSFER_IN")), 0.0, 0L, jahr, ZoneOffset.UTC,
        )!!
        assertEquals(0.1, f.ttwror, 1e-9)
        assertNotNull(f.izf)
        assertTrue(f.izf!! > 0.09 && f.izf!! < 0.11)
    }

    @Test
    fun capitalBalanceAddsUp() {
        val b = Performanceanalyse.calculate(wertpapiere, buchungen, cash, 0L, d(3) + 12 * h, ZoneOffset.UTC)!!.bilanz
        assertEquals(1000.0, b.anfang, 1e-9)
        assertEquals(1211.5, b.ende, 1e-9)
        assertEquals(100.0, b.einlagen, 1e-9)
        assertEquals(0.0, b.entnahmen, 1e-9)
        assertEquals(10.0, b.dividenden, 1e-9)
        assertEquals(2.5, b.steuern, 1e-9)
        // Buy and fee on the day of the first price lie within the period (0.77)
        assertEquals(1.0, b.gebuehren, 1e-9)
        assertEquals(105.0, b.kursgewinne, 1e-9)
        assertEquals(b.ende, b.anfang + b.einlagen - b.entnahmen + b.kursgewinne + b.dividenden + b.zinsen - b.gebuehren - b.steuern, 1e-9)
        assertEquals(1211.5 - 1000 - 100, b.absolut, 1e-9)
    }

    @Test
    fun externalMoney() {
        assertEquals(100.0, Performanceanalyse.externalFlow(tx("e", 0, TxType.DEPOSIT, 100.0)), 0.0)
        assertEquals(-40.0, Performanceanalyse.externalFlow(tx("a", 0, TxType.WITHDRAWAL, -40.0)), 0.0)
        assertEquals(-5.0, Performanceanalyse.externalFlow(tx("w", 0, TxType.BET, -5.0)), 0.0)
        // Taken over without money: at cost basis
        assertEquals(300.0, Performanceanalyse.externalFlow(tx("i", 0, TxType.BUY, 0.0, qty = 3.0, price = 100.0, tag = "TRANSFER_IN")), 0.0)
        assertEquals(0.0, Performanceanalyse.externalFlow(tx("k", 0, TxType.BUY, -300.0, qty = 3.0, price = 100.0)), 0.0)
        assertEquals(0.0, Performanceanalyse.externalFlow(tx("d", 0, TxType.DIVIDEND, 4.0)), 0.0)
    }

    @Test
    fun drawdownAndTooFewPoints() {
        val reihe = listOf(d(1) to 100.0, d(2) to 120.0, d(3) to 90.0, d(4) to 110.0)
        val e = Performanceanalyse.calculate(reihe, emptyList(), 0.0, 0L, d(4), ZoneOffset.UTC)!!
        assertEquals(0.25, e.maxRueckgang, 1e-9)
        assertEquals(0.1, e.ttwror, 1e-9)
        assertNull(Performanceanalyse.calculate(listOf(d(1) to 100.0), emptyList(), 0.0, d(1), d(1), ZoneOffset.UTC))
        assertNull(Performanceanalyse.calculate(emptyList(), emptyList(), 0.0, 0L, d(4), ZoneOffset.UTC))
    }
}
