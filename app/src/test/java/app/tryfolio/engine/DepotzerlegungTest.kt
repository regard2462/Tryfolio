package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Position
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Portfolio history: result per day and position without the cash flows of buy and sell.
class DepotzerlegungTest {

    private val tag = Depotzerlegung.TAG
    // Monday, 5 October 2026, 00:00 UTC.
    private val montag = java.time.LocalDate.of(2026, 10, 5).toEpochDay() * tag

    private fun purchaseOf(id: String, k: String, ts: Long, qty: Double, preis: Double, sym: String = k, d: Derivative? = null) =
        Transaction(id, ts, TxType.BUY, k, qty = qty, price = preis, symbol = sym, key = k, tag = "BUY", derivative = d)

    private fun saleOf(id: String, k: String, ts: Long, qty: Double, preis: Double, sym: String = k, d: Derivative? = null) =
        Transaction(id, ts, TxType.SELL, k, qty = qty, price = preis, symbol = sym, key = k, tag = "SELL", derivative = d)

    @Test fun buyAndSaleDoNotDistortResult() {
        // 10 shares at 100 on Monday, close 110 on Tuesday, sale at 120 on Wednesday: 200 profit
        val acc = Account(transactions = listOf(purchaseOf("a", "AAA", montag + 9 * 3_600_000L, 10.0, 100.0), saleOf("b", "AAA", montag + 2 * tag + 10 * 3_600_000L, 10.0, 120.0)))
        val schluss = mapOf(montag to 100.0, montag + tag to 110.0)
        val tage = Depotzerlegung.daysOf(montag, montag + 2 * tag, listOf("AAA"), Depotzerlegung.inflows(acc)) { k, t ->
            val stueck = Depotzerlegung.holdingOf(acc, t + tag - 1)[k] ?: return@daysOf 0.0
            stueck * (schluss[t] ?: return@daysOf null)
        }
        assertEquals(3, tage.size)
        assertEquals(0.0, tage[0].je["AAA"] ?: 0.0, 1e-9)
        assertEquals(100.0, tage[1].je["AAA"]!!, 1e-9)
        assertEquals(100.0, tage[2].je["AAA"]!!, 1e-9)
        assertEquals(1_000.0, tage[1].wertVorher, 1e-9)
        assertEquals(200.0, Depotzerlegung.totalOf(tage).single().second, 1e-9)
    }

    @Test fun causesOfRise() {
        val a = Depotzerlegung.Abschnitt(montag, montag + tag - 1, mapOf("KO-NVDA" to 1_240.0, "NVDA" to 310.0, "SAP" to -50.0), 20_000.0)
        assertEquals(listOf("KO-NVDA", "NVDA", "SAP"), Depotzerlegung.crashCauses(a).map { it.first })
        assertEquals(7.5, a.prozent!!, 1e-9)
        val b = Depotzerlegung.Abschnitt(montag, montag + tag - 1, mapOf("KO-NVDA" to -900.0, "SAP" to 40.0), 0.0)
        assertEquals("KO-NVDA", Depotzerlegung.crashCauses(b).first().first)
        assertNull("ohne Bestand am Vortag kein Prozentwert", b.prozent)
    }

    @Test fun largestRisesAndDrops() {
        val tage = listOf(50.0, -400.0, 300.0, -20.0, 900.0).mapIndexed { i, v ->
            Depotzerlegung.Tag(montag + i * tag, mapOf("A" to v), 10_000.0)
        }
        val abschnitte = Depotzerlegung.comexSections(tage, Depotzerlegung.Raster.TAG)
        assertEquals(listOf(900.0, 300.0), Depotzerlegung.largestSegments(abschnitte, 2, anstieg = true).map { it.summe })
        assertEquals(listOf(-400.0, -20.0), Depotzerlegung.largestSegments(abschnitte, 3, anstieg = false).map { it.summe })
    }

    @Test fun weeksAndMonths() {
        // Monday 5.10. to Sunday 18.10.2026: two calendar weeks; plus 1.11. in a new month
        val tage = (0 until 14).map { Depotzerlegung.Tag(montag + it * tag, mapOf("A" to 1.0), 100.0) } +
            Depotzerlegung.Tag(java.time.LocalDate.of(2026, 11, 1).toEpochDay() * tag, mapOf("A" to 5.0), 100.0)
        val wochen = Depotzerlegung.comexSections(tage, Depotzerlegung.Raster.WOCHE)
        assertEquals(listOf(7.0, 7.0, 5.0), wochen.map { it.summe })
        assertEquals(montag, wochen[0].beginn)
        val monate = Depotzerlegung.comexSections(tage, Depotzerlegung.Raster.MONAT)
        assertEquals(listOf(14.0, 5.0), monate.map { it.summe })
    }

    @Test fun holdingsAndInflowsWithKnockout() {
        val ko = Transaction("k", montag + 3 * tag, TxType.KNOCKOUT, "Turbo", qty = 100.0, price = 0.001, symbol = "NVDA", key = "KO1", tag = "KO_SETTLE")
        val acc = Account(
            positions = listOf(Position("SAP", "SAP", "SAP", 5.0, 200.0, montag)),
            transactions = listOf(purchaseOf("a", "KO1", montag, 100.0, 2.0, sym = "NVDA"), ko, purchaseOf("b", "SAP", montag + tag, 5.0, 200.0)),
        )
        assertEquals(mapOf("KO1" to 100.0), Depotzerlegung.holdingOf(acc, montag + 1))
        assertEquals(mapOf("KO1" to 100.0, "SAP" to 5.0), Depotzerlegung.holdingOf(acc, montag + 2 * tag))
        assertEquals(mapOf("SAP" to 5.0), Depotzerlegung.holdingOf(acc, montag + 4 * tag))
        val z = Depotzerlegung.inflows(acc)
        assertEquals(200.0, z["KO1" to montag]!!, 1e-9)
        assertEquals(-0.1, z["KO1" to montag + 3 * tag]!!, 1e-9)
        assertEquals(2.0, Depotzerlegung.priceUpTo(Depotzerlegung.tradePrices(acc)["KO1"], montag + tag)!!, 1e-9)
    }

    @Test fun soldDerivativesKeepTheirProduct() {
        val d = Derivative("ko-nvda", "NVDA", "NVIDIA", DerivativeKind.KO_LONG, strike = 150.0, barrier = 150.0, ratio = 10.0, ccy = "USD")
        val jetzt = montag + 5 * tag
        var acc = Trading.deposit(Account(), 10_000.0, montag)
        acc = Trading.buy(acc, d.id, "Turbo Long NVIDIA", "NVDA", 100.0, 3.0, d, now = montag + 3_600_000L).account
        assertEquals(d, acc.transactions.last { it.type == TxType.BUY }.derivative)
        acc = Trading.sell(acc, d.id, 100.0, 4.0, now = jetzt).account
        assertEquals(d, acc.transactions.last { it.type == TxType.SELL }.derivative)
        assertTrue("verkauft", acc.positions.none { it.key == d.id })
        // For the time it was in the portfolio, the product is there again
        val damals = Trading.holdingsAt(acc, montag + tag)[d.id]
        assertNotNull(damals)
        assertEquals(d, damals!!.derivative)
        assertEquals(100.0, damals.qty, 1e-9)
        assertEquals(d, Trading.derivativeProducts(acc)[d.id])
    }

    @Test fun oldSalesWithoutProductStayOut() {
        val acc = Account(transactions = listOf(
            purchaseOf("a", "alt", montag, 10.0, 5.0, sym = "NVDA"),
            saleOf("b", "alt", montag + 2 * tag, 10.0, 7.0, sym = "NVDA"),
        ))
        assertNull(Trading.holdingsAt(acc, montag + tag)["alt"])
        // The breakdown values them at the trade price: the result arises on the sale day
        val preise = Depotzerlegung.tradePrices(acc)
        val tage = Depotzerlegung.daysOf(montag, montag + 2 * tag, listOf("alt"), Depotzerlegung.inflows(acc)) { k, t ->
            val stueck = Depotzerlegung.holdingOf(acc, t + tag - 1)[k] ?: return@daysOf 0.0
            Depotzerlegung.priceUpTo(preise[k], t + tag - 1)?.let { stueck * it }
        }
        assertEquals(listOf(0.0, 0.0, 20.0), tage.map { it.je["alt"] ?: 0.0 })
    }

    @Test fun portfolioCurveKeepsSoldLeverageWithoutProduct() {
        // As the portfolio curve values them: turbo without a stored product bought at 2 and sold at 5,
        // next to it a stock that stays at 100. The turbo must appear in the curve with its 300 profit.
        val acc = Account(
            positions = listOf(Position("AAA", "AAA", "AAA", 10.0, 100.0, montag)),
            transactions = listOf(
                purchaseOf("a", "AAA", montag, 10.0, 100.0),
                purchaseOf("b", "KO-ALT", montag + 3_600_000L, 100.0, 2.0, sym = "NVDA"),
                saleOf("c", "KO-ALT", montag + 2 * tag + 3_600_000L, 100.0, 5.0, sym = "NVDA"),
            ),
        )
        val preise = Depotzerlegung.tradePrices(acc)
        val kurve = (0..3).map { montag + it * tag + 12 * 3_600_000L }.map { t ->
            val stueck = Depotzerlegung.holdingOf(acc, t)
            val wert = (stueck["AAA"] ?: 0.0) * 100.0 + (stueck["KO-ALT"] ?: 0.0) * (Depotzerlegung.priceUpTo(preise["KO-ALT"], t) ?: 0.0)
            Candle(t, wert, wert, wert, wert)
        }
        val fluesse = acc.transactions.filter { Depotzerlegung.affectsPortfolio(it.type) }.map { it.ts to Depotzerlegung.flowOf(it) }
        val neutral = Trading.flowNeutral(kurve, fluesse)
        assertEquals(300.0, neutral.last().close - neutral.first().close, 1e-9)
        // The sale does not make the curve drop: the result is on the sale day, before that it stays flat
        assertEquals(neutral[0].close, neutral[1].close, 1e-9)
        assertEquals(300.0, neutral[2].close - neutral[1].close, 1e-9)
        assertEquals(-500.0, Depotzerlegung.flowOf(acc.transactions[2]), 1e-9)
    }
}
