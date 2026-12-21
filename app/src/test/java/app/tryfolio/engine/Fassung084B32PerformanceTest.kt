package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import kotlin.math.exp

// task B32: chaining of the time-weighted return. Takeovers count in the chain at market value, a negative cash balance
// is a shortfall, a minimum denominator and a self-check prevent chains with jumps of several hundred percent.
class Fassung084B32PerformanceTest {

    private val h = 3_600_000L
    private fun d(n: Int) = n * 24 * h
    private val zone = ZoneOffset.UTC

    private fun tx(id: String, ts: Long, type: TxType, amount: Double, qty: Double = 0.0, price: Double = 0.0, tag: String = "") =
        Transaction(id, ts, type, id, amount = amount, qty = qty, price = price, symbol = "AAA", key = "AAA", tag = tag)

    @Test
    fun transferAtCostIsNoReturn() {
        // 100 shares with cost basis 10 euros at market price 100 euros, prices constant: the return is 0
        val buchungen = listOf(tx("i", d(0) + h, TxType.BUY, 0.0, qty = 100.0, price = 10.0, tag = "TRANSFER_IN"))
        val reihe = listOf(d(0) + 12 * h to 10_000.0, d(1) + 12 * h to 10_000.0, d(2) + 12 * h to 10_000.0)
        val markt = Performanceanalyse.calculate(reihe, buchungen, 0.0, 0L, d(2) + 12 * h, zone) { _ -> 100.0 }
        assertNotNull(markt)
        assertEquals(0.0, markt!!.ttwror, 1e-9)
        assertFalse(markt.unsicher)
        assertTrue(markt.risikoZahlenSichtbar)
        // without market price the cost basis applies as before: +900 %, detected as unreliable by the self-check
        val alt = Performanceanalyse.calculate(reihe, buchungen, 0.0, 0L, d(2) + 12 * h, zone)!!
        assertEquals(9.0, alt.ttwror, 1e-9)
        assertTrue(alt.unsicher)
        assertFalse(alt.risikoZahlenSichtbar)
        // cost basis equals market: unchanged, also with market price
        val gleich = listOf(tx("i", d(0) + h, TxType.BUY, 0.0, qty = 100.0, price = 100.0, tag = "TRANSFER_IN"))
        val a = Performanceanalyse.calculate(reihe, gleich, 0.0, 0L, d(2) + 12 * h, zone)!!
        val b = Performanceanalyse.calculate(reihe, gleich, 0.0, 0L, d(2) + 12 * h, zone) { _ -> 100.0 }!!
        assertEquals(a.ttwror, b.ttwror, 1e-12)
        assertEquals(0.0, a.ttwror, 1e-9)
        assertFalse(a.unsicher)
        // capital balance and internal rate stay with the cost basis (externalFlow)
        assertEquals(1_000.0, markt.bilanz.einlagen, 1e-9)
    }

    // prices as in b32_beweis.py: random walk with a slightly negative trend
    private fun pricesOf(n: Int): DoubleArray {
        val r = PortfolioTools.Rng(7)
        val p = DoubleArray(n + 1)
        p[0] = 100.0
        for (i in 1..n) p[i] = p[i - 1] * exp(-0.003 + 0.025 * r.gaussian())
        return p
    }

    private class Szenario(val buchungen: List<Transaction>, val reihe: List<Pair<Long, Double>>, val kurs0: Double)

    // 450 shares taken over (cost basis = factor times market), then weekly 2,000 euros deposit equals purchase
    private fun scenarioAnalysis(faktor: Double, n: Int = 65): Szenario {
        val p = pricesOf(n)
        val ts = ArrayList<Transaction>()
        ts += tx("i", d(0) + h, TxType.BUY, 0.0, qty = 450.0, price = faktor * p[0], tag = "TRANSFER_IN")
        var menge = 450.0
        val reihe = ArrayList<Pair<Long, Double>>()
        reihe += d(0) + 12 * h to menge * p[0]
        for (t in 1..n) {
            if (t % 7 == 0) {
                val neu = 2000.0 / p[t]
                ts += tx("e$t", d(t) + h, TxType.DEPOSIT, 2000.0)
                ts += tx("k$t", d(t) + 2 * h, TxType.BUY, -2000.0, qty = neu, price = p[t])
                menge += neu
            }
            reihe += d(t) + 12 * h to menge * p[t]
        }
        return Szenario(ts, reihe, p[0])
    }

    @Test
    fun transferWithLowCostCreatesNo1000PercentSpike() {
        val s = scenarioAnalysis(0.09)
        val bis = s.reihe.last().first
        val alt = Performanceanalyse.calculate(s.reihe, s.buchungen, 0.0, 0L, bis, zone)!!
        assertTrue("vorher unplausibel: Hoch ${alt.hoch.second}", alt.hoch.second > 500.0)
        assertTrue(alt.unsicher)
        val neu = Performanceanalyse.calculate(s.reihe, s.buchungen, 0.0, 0L, bis, zone) { _ -> s.kurs0 }!!
        assertTrue("nachher plausibel: Hoch ${neu.hoch.second}", neu.hoch.second < 60.0)
        assertTrue("TWR ${neu.ttwror}", neu.ttwror > -0.6 && neu.ttwror < 0.6)
        assertFalse(neu.unsicher)
        assertNull(neu.kettenStart)
        // same market development as with cost basis equal to market
        val gleich = scenarioAnalysis(1.0)
        val ref = Performanceanalyse.calculate(gleich.reihe, gleich.buchungen, 0.0, 0L, gleich.reihe.last().first, zone)!!
        assertEquals(ref.ttwror, neu.ttwror, 1e-9)
        assertEquals(ref.maxRueckgang, neu.maxRueckgang, 1e-9)
    }

    @Test
    fun buyBeforeDepositMatchesSecuritiesChain() {
        // 4,500 bought with 50 euros deposit, 4,450 deposited one hour later, in between the price rises by 2 %
        val b = listOf(
            tx("e1", d(0) + h, TxType.DEPOSIT, 50.0),
            tx("k", d(0) + 2 * h, TxType.BUY, -4500.0, qty = 90.0, price = 50.0),
            tx("e2", d(0) + 3 * h, TxType.DEPOSIT, 4450.0),
        )
        val reihe = listOf(d(0) + 150 * 60_000L to 4500.0, d(0) + 170 * 60_000L to 4590.0, d(0) + 4 * h to 4590.0, d(1) to 4590.0)
        val e = Performanceanalyse.calculate(reihe, b, 0.0, 0L, d(1), zone)!!
        assertEquals(0.02, e.ttwror, 1e-4)
        assertEquals(e.nurWertpapiere!!, e.ttwror, 1e-4)
        assertFalse(e.unsicher)
        // the absolute gain remains that of the bookings
        assertEquals(90.0, e.bilanz.absolut, 1e-6)
    }

    @Test
    fun minimumDenominatorChainStartsLater() {
        // 0.50 euros in the portfolio, then 20,000 euros deposit and purchase: the section with 0.50 euros as denominator does not count
        val b = listOf(
            tx("e", d(0) + h, TxType.DEPOSIT, 0.5), tx("k", d(0) + 2 * h, TxType.BUY, -0.5, qty = 0.5, price = 1.0),
            tx("e2", d(1) + h, TxType.DEPOSIT, 20_000.0), tx("k2", d(1) + 2 * h, TxType.BUY, -20_000.0, qty = 20_000.0, price = 1.0),
        )
        val reihe = listOf(d(0) + 12 * h to 0.5, d(1) + 12 * h to 20_000.5, d(2) + 12 * h to 20_000.5 * 1.01, d(3) + 12 * h to 20_000.5 * 1.01)
        val e = Performanceanalyse.calculate(reihe, b, 0.0, 0L, d(3) + 12 * h, zone)!!
        assertEquals(d(0) + 12 * h, e.kettenStart)
        assertEquals(0.01, e.ttwror, 1e-9)
        assertFalse("fehlender Anfang ist keine Verzerrung", e.unsicher)
        // with the flows without minimum denominator the first section would have been a return on 0.50 euros: here the index stays at 1
        assertEquals(0.0, e.kurve.first().second, 1e-12)
        assertEquals(0.0, e.kurve[1].second, 1e-12)
    }

    @Test
    fun outlierIsMarkedUncertain() {
        // a section with a flow and more than +300 %: unreliable, risk figures are dropped
        val b = listOf(
            tx("e", d(0) + h, TxType.DEPOSIT, 1000.0), tx("k", d(0) + 2 * h, TxType.BUY, -1000.0, qty = 10.0, price = 100.0),
            tx("e2", d(2) + h, TxType.DEPOSIT, 100.0), tx("k2", d(2) + 2 * h, TxType.BUY, -100.0, qty = 1.0, price = 100.0),
        )
        val reihe = listOf(d(0) + 12 * h to 1000.0, d(1) + 12 * h to 1000.0, d(2) + 12 * h to 4_500.0, d(3) + 12 * h to 4_500.0)
        val e = Performanceanalyse.calculate(reihe, b, 0.0, 0L, d(3) + 12 * h, zone)!!
        assertTrue(e.unsicher)
        assertFalse(e.risikoZahlenSichtbar)
        // without a flow in the section the same jump is a real price movement
        val e2 = Performanceanalyse.calculate(reihe, b.take(2), 0.0, 0L, d(3) + 12 * h, zone)!!
        assertFalse(e2.unsicher)
        assertTrue(e2.risikoZahlenSichtbar)
    }

    @Test
    fun dietzMultipleFlows() {
        // two deposits in the same section at different times. Start approach: both at the start, end approach: both at the end.
        val b = listOf(
            tx("e", d(0) + h, TxType.DEPOSIT, 1000.0), tx("k", d(0) + 2 * h, TxType.BUY, -1000.0, qty = 10.0, price = 100.0),
            tx("e2", d(1) + 2 * h, TxType.DEPOSIT, 1000.0), tx("k2", d(1) + 3 * h, TxType.BUY, -1000.0, qty = 10.0, price = 100.0),
            tx("e3", d(1) + 20 * h, TxType.DEPOSIT, 1000.0), tx("k3", d(1) + 21 * h, TxType.BUY, -1000.0, qty = 10.0, price = 100.0),
        )
        val reihe = listOf(d(0) + 12 * h to 1000.0, d(2) to 3300.0)
        val e = Performanceanalyse.calculate(reihe, b, 0.0, 0L, d(2), zone)!!
        val anfang = 3300.0 / 3000.0 - 1
        val ende = 3300.0 / 1000.0 - 1 - 2.0
        assertTrue("Dietz ${e.ttwror} zwischen $anfang und $ende", e.ttwror > minOf(anfang, ende) && e.ttwror < maxOf(anfang, ende) + 1e-9 && e.ttwror != anfang)
        // by hand: weights (T - t) / T
        val t0 = d(0) + 12 * h
        val l = (d(2) - t0).toDouble()
        val w1 = (d(2) - (d(1) + 2 * h)) / l
        val w2 = (d(2) - (d(1) + 20 * h)) / l
        assertEquals(300.0 / (1000.0 + 1000 * w1 + 1000 * w2), e.ttwror, 1e-9)
    }

    @Test
    fun normalPortfoliosStayUnchanged() {
        // portfolio without takeovers with regular deposits (one flow per section each): chaining as before
        val p = pricesOf(60)
        val ts = ArrayList<Transaction>()
        val reihe = ArrayList<Pair<Long, Double>>()
        var menge = 0.0
        var cash = 0.0
        val werte = ArrayList<Double>()
        val zu = ArrayList<Double>()
        ts += tx("e0", d(0) + h, TxType.DEPOSIT, 1000.0)
        ts += tx("k0", d(0) + 2 * h, TxType.BUY, -1000.0, qty = 1000.0 / p[0], price = p[0])
        menge = 1000.0 / p[0]
        reihe += d(0) + 12 * h to menge * p[0]
        werte += menge * p[0]; zu += 0.0
        for (t in 1..60) {
            var z = 0.0
            if (t % 5 == 0) {
                ts += tx("e$t", d(t) + h, TxType.DEPOSIT, 300.0)
                ts += tx("k$t", d(t) + 2 * h, TxType.BUY, -300.0, qty = 300.0 / p[t], price = p[t])
                menge += 300.0 / p[t]
                z = 300.0
            }
            reihe += d(t) + 12 * h to menge * p[t]
            werte += menge * p[t]; zu += z
        }
        var erwartet = 1.0
        for (t in 1..60) erwartet *= werte[t] / (werte[t - 1] + zu[t])
        // section 0 (opening): 1000 to 1000 * price change within the same day is 0
        val e = Performanceanalyse.calculate(reihe, ts, cash, 0L, d(60) + 12 * h, zone)!!
        assertEquals(erwartet - 1, e.ttwror, 1e-9)
        assertFalse(e.unsicher)
        assertNull(e.kettenStart)
        // portfolio without flows after the start
        val einfach = Performanceanalyse.calculate(
            listOf(d(0) + 12 * h to 1000.0, d(1) + 12 * h to 1100.0, d(2) + 12 * h to 1210.0),
            listOf(tx("e", d(0) + h, TxType.DEPOSIT, 1000.0), tx("k", d(0) + 2 * h, TxType.BUY, -1000.0, qty = 10.0, price = 100.0)),
            0.0, 0L, d(2) + 12 * h, zone,
        )!!
        assertEquals(0.21, einfach.ttwror, 1e-9)
        assertFalse(einfach.unsicher)
    }

    @Test
    fun portfolioHistoryWithMinimumDenominator() {
        // small initial value (1 euro), then purchase of 50,000: the start of the history has no jump above 100 percent
        val werte = listOf(1L to 1.0, 2L to 50_001.0, 3L to 51_000.0)
        val fluesse = listOf(2L to 50_000.0)
        val r = PortfolioTools.timeWeighted(werte, fluesse)
        assertEquals(0.0, r[0].second, 1e-9)
        assertTrue("Sprung ${r[1].second}", r[1].second < 1.0)
        // almost everything withdrawn: the rest (below 0.5 percent of the largest denominator) does not make +900 % a chain
        val leer = PortfolioTools.timeWeighted(listOf(1L to 50_000.0, 2L to 100.0, 3L to 1_000.0), listOf(2L to -49_900.0))
        assertEquals(0.0, leer[1].second, 1e-9)
        assertEquals(0.0, leer[2].second, 1e-9)
        // normal course stays: 1000 to 1100 to 1210
        val n = PortfolioTools.timeWeighted(listOf(1L to 1000.0, 2L to 1100.0, 3L to 1210.0), emptyList())
        assertEquals(21.0, n[2].second, 1e-9)
    }
}
