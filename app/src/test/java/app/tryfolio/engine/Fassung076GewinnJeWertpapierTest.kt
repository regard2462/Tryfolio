package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Profits and return per security: the sum of all rows is the capital balance.
class Fassung076GewinnJeWertpapierTest {

    private val tag = Depotzerlegung.TAG
    private fun d(n: Int) = n * tag
    private val h = 3_600_000L

    private fun tx(id: String, ts: Long, type: TxType, amount: Double, key: String = "", qty: Double = 0.0, price: Double = 0.0,
                   tax: Double = 0.0, realized: Double = 0.0, note: String = "") =
        Transaction(id, ts, type, id, amount = amount, qty = qty, price = price, tax = tax, realized = realized, symbol = key, key = key, note = note)

    // Day 0: 1000 deposited. Day 1: 10 AAA at 50 (fee 1), 5 BBB at 20. Day 3: 4 AAA sold at 60 (tax 5, fee 1).
    // Day 4: dividend AAA 10 (2.50 tax), account tax 3, interest 2. Day 5: BBB sold completely at 22.
    private val buchungen = listOf(
        tx("e", d(0) + 10 * h, TxType.DEPOSIT, 1000.0),
        tx("k1", d(1) + 10 * h, TxType.BUY, -500.0, "AAA", 10.0, 50.0),
        tx("g1", d(1) + 10 * h, TxType.FEE, -1.0, note = "AAA"),
        tx("k2", d(1) + 11 * h, TxType.BUY, -100.0, "BBB", 5.0, 20.0),
        tx("v1", d(3) + 10 * h, TxType.SELL, 235.0, "AAA", 4.0, 60.0, tax = 5.0, realized = 40.0),
        tx("g2", d(3) + 10 * h, TxType.FEE, -1.0, note = "AAA"),
        tx("dv", d(4) + 10 * h, TxType.DIVIDEND, 7.5, "AAA", 6.0, 0.0, tax = 2.5),
        tx("st", d(4) + 11 * h, TxType.TAX, -3.0),
        tx("zi", d(4) + 12 * h, TxType.INTEREST, 2.0),
        tx("v2", d(5) + 10 * h, TxType.SELL, 110.0, "BBB", 5.0, 22.0, realized = 10.0),
    )

    // Prices at the end of days 0 to 5
    private val kursAaa = listOf(0.0, 52.0, 55.0, 60.0, 58.0, 59.0)
    private val kursBbb = listOf(0.0, 21.0, 20.0, 19.0, 21.0, 22.0)

    private fun piecesOf(k: String, tagNr: Int): Double = buchungen.filter { it.posKey == k && it.ts < d(tagNr + 1) }.sumOf {
        when (it.type) { TxType.BUY -> it.qty; TxType.SELL -> -it.qty; else -> 0.0 }
    }

    private fun valueFor(k: String, t: Long): Double {
        val n = (t / tag).toInt()
        val kurse = if (k == "AAA") kursAaa else kursBbb
        return piecesOf(k, n) * kurse[n.coerceAtMost(5)]
    }

    private val zufluesse: Map<Pair<String, Long>, Double> = buchungen.filter { Depotzerlegung.affectsPortfolio(it.type) }
        .groupBy { it.posKey to Depotzerlegung.utcDayStart(it.ts) }.mapValues { (_, l) -> l.sumOf { Depotzerlegung.flowOf(it) } }

    private val tage = Depotzerlegung.daysOf(d(1), d(5), listOf("AAA", "BBB"), zufluesse) { k, t -> valueFor(k, t) }

    private fun endingCash(tagNr: Int) = buchungen.filter { it.ts < d(tagNr + 1) }.sumOf { it.amount }
    private fun endingWealth(tagNr: Int) = if (tagNr < 0) 0.0 else valueFor("AAA", d(tagNr)) + valueFor("BBB", d(tagNr)) + endingCash(tagNr)

    private fun calculateIt(vonTag: Int, bisTag: Int) = Wertpapierbilanz.calculate(
        tage, buchungen, mapOf("AAA" to "Alpha", "BBB" to "Beta"), mapOf("AAA" to "AAA", "BBB" to "BBB"), setOf("AAA"),
        d(vonTag) + 5 * h, d(bisTag) + 5 * h,
    )

    // Capital balance for the same whole days as the calculation per security
    private fun balanceOf(vonTag: Int, bisTag: Int) =
        Performanceanalyse.balanceOf(buchungen, d(vonTag) - 1, d(bisTag + 1) - 1, endingWealth(vonTag - 1), endingWealth(bisTag))

    @Test
    fun totalIsCapitalBalanceWholePeriod() {
        val e = calculateIt(0, 5)
        val b = balanceOf(0, 5)
        assertEquals(b.absolut, e.summe, 1e-9)
        assertEquals(b.dividenden, e.dividenden, 1e-9)
        assertEquals(b.gebuehren, e.gebuehren, 1e-9)
        assertEquals(b.steuern, e.steuern, 1e-9)
        assertEquals(b.zinsen, e.sonstiges.zinsen, 1e-9)
        assertEquals(b.realisiert, e.realisiert, 1e-9)
        assertEquals(b.kursgewinne, e.realisiert + e.unrealisiert, 1e-9)
    }

    @Test
    fun totalIsCapitalBalancePartialPeriod() {
        for ((v, b) in listOf(2 to 5, 3 to 4, 4 to 5, 1 to 3)) {
            val e = calculateIt(v, b)
            assertEquals("Zeitraum $v-$b", balanceOf(v, b).absolut, e.summe, 1e-9)
        }
    }

    @Test
    fun rowAaaWithBuyPartialSaleDividendFeeTax() {
        val e = calculateIt(0, 5)
        val a = e.zeilen.first { it.key == "AAA" }
        // 6 shares at 59 at the end, 500 bought, 240 sold
        val kursgewinn = 6 * 59.0 - 500.0 + 240.0
        assertEquals(kursgewinn, a.kursgewinn, 1e-9)
        assertEquals(40.0, a.realisiert, 1e-9)
        assertEquals(kursgewinn - 40.0, a.unrealisiert, 1e-9)
        assertEquals(10.0, a.dividenden, 1e-9)
        assertEquals(2.0, a.gebuehren, 1e-9)
        // Tax on the sale and on the dividend, the account tax does not belong to it
        assertEquals(7.5, a.steuern, 1e-9)
        assertEquals(kursgewinn + 10.0 - 2.0 - 7.5, a.summe, 1e-9)
        assertEquals(3.0, e.sonstiges.steuern, 1e-9)
        assertEquals(2.0, e.sonstiges.zinsen, 1e-9)
        assertTrue(a.imDepot)
    }

    @Test
    fun soldAssetStaysVisible() {
        val e = calculateIt(0, 5)
        val b = e.zeilen.first { it.key == "BBB" }
        assertEquals(110.0 - 100.0, b.summe, 1e-9)
        assertEquals(10.0, b.realisiert, 1e-9)
        assertEquals(0.0, b.unrealisiert, 1e-9)
        assertTrue(!b.imDepot)
        assertEquals("Beta", b.name)
        // Sorted by sum, largest first
        assertEquals(e.zeilen.sortedByDescending { it.summe }.map { it.key }, e.zeilen.map { it.key })
    }

    @Test
    fun returnTimeWeightedAndInternalRate() {
        val e = calculateIt(0, 5)
        val b = e.zeilen.first { it.key == "BBB" }
        // BBB: 5 shares bought at 20, day ends 21, 20, 19, 21, then sold at 22 on day 5
        // Day 1: 105 / 100, day 2: 100 / 105, day 3: 95 / 100, day 4: 105 / 95, day 5: outflow 110 at value 0 on 105
        val erwartet = (105.0 / 100.0) * (100.0 / 105.0) * (95.0 / 100.0) * (105.0 / 95.0) * (110.0 / 105.0) - 1
        assertEquals(erwartet, b.ttwror!!, 1e-9)
        assertNotNull(b.izf)
        // Until the sale 10 profit on 100 in four days: the internal rate of return is positive
        assertTrue(b.izf!! > 0)
        val a = e.zeilen.first { it.key == "AAA" }
        assertNotNull(a.ttwror)
        assertTrue(a.ttwror!! > 0)
    }

    @Test
    fun noRowWithoutHoldingInPeriod() {
        // Only day 0: there was no buy yet
        val e = calculateIt(0, 0)
        assertTrue(e.zeilen.isEmpty())
        assertEquals(0.0, e.summe, 1e-9)
        val leer = Wertpapierbilanz.calculate(emptyList(), emptyList(), emptyMap(), emptyMap(), emptySet(), 0L, d(3))
        assertTrue(leer.zeilen.isEmpty())
        assertNull(leer.zeilen.firstOrNull()?.ttwror)
    }
}
