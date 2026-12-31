package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.docs.Documents
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// [0.90] Counting of the sales record, tax overview, capital balance, Sankey, securities balance, risk rules and statement with the
// rate of the respective day (display in dollars). The euro display stays unchanged.
class Fassung090TageskursAuswertungTest {
    private val tag = 86_400_000L
    private val t0 = 20_000L * tag

    private fun candleAt(tage: Long, kurs: Double) = Candle(t0 + tage * tag, kurs, kurs, kurs, kurs)

    // Day 0 to 4: 1.20; day 5 to 10 (today): 1.05. Whoever buys at the start and sells later loses the rate advantage in dollars.
    private val fallend = (0L..10L).map { candleAt(it, if (it < 5) 1.20 else 1.05) }

    // Day 0 to 4: 1.05; day 5 to 9: 1.10; day 10 (today): 1.15
    private val steigend = (0L..10L).map { candleAt(it, if (it < 5) 1.05 else if (it < 10) 1.10 else 1.15) }

    @Before fun prepareFor() { I18n.lang = Lang.EN }

    @After fun navigateBack() {
        KaufTagKurs.clearAll(); VerkaufTagKurs.quelle = { emptyList() }
        Fmt.stufe = 0; Fmt.usdJeEuro = 0.0; Fmt.basis = "EUR"; Fmt.basisJeEuro = 0.0
        I18n.lang = Lang.DE
    }

    private fun usd(verlauf: List<Candle>, heute: Double, txs: List<Transaction>) {
        Fmt.stufe = 0; Fmt.basis = "USD"; Fmt.basisJeEuro = heute; Fmt.usdJeEuro = heute
        KaufTagKurs.setTo("USD", verlauf)
        KaufTagKurs.anzeige = { Fmt.anzeigeWaehrung to Fmt.anzeigeJeEuro }
        VerkaufTagKurs.quelle = { txs }
    }

    private fun purchaseOf(id: String, tage: Long, qty: Double, preis: Double, sym: String = "SAP.DE") = Transaction(
        id = id, ts = t0 + tage * tag + 3_600_000L, type = TxType.BUY, title = sym, amount = -qty * preis, qty = qty, price = preis,
        symbol = sym, key = sym, tag = "BUY",
    )

    private fun saleOf(id: String, tage: Long, qty: Double, preis: Double, realisiert: Double, sym: String = "SAP.DE", steuer: Double = 0.0, gebuehr: Double = 0.0) = Transaction(
        id = id, ts = t0 + tage * tag + 3_600_000L, type = TxType.SELL, title = sym, amount = qty * preis - steuer, qty = qty, price = preis,
        symbol = sym, key = sym, tag = "SELL", realized = realisiert, tax = steuer, fee = gebuehr,
    )

    // Five sales with a gain in euros (10 times 5 each) that end in a loss in dollars: bought at 1.20, sold at 1.05
    private fun fiveSales(): List<Transaction> =
        (1..5).flatMap { i -> listOf(purchaseOf("k$i", 2, 10.0, 100.0), saleOf("v$i", 7, 10.0, 105.0, 50.0)) }

    @Test fun countingFollowsDollarResult() {
        val txs = fiveSales()
        // Euro: five winners
        VerkaufTagKurs.quelle = { txs }
        val euro = Verkaufsbilanz.evaluate(txs)!!
        assertEquals(5, euro.anzahl); assertEquals(5, euro.gewinne)
        assertEquals(1.0, euro.trefferquote, 0.0)
        // Dollar: 10 x 105 x 1.05 = 1102.50 vs. 10 x 100 x 1.20 = 1200 gives -97.50 per sale
        usd(fallend, 1.05, txs)
        val dollar = Verkaufsbilanz.evaluate(txs)!!
        assertEquals(5, dollar.anzahl); assertEquals(0, dollar.gewinne)
        assertEquals(0.0, dollar.trefferquote, 0.0)
        Verkaufsbilanz.resultsOf(txs).forEach { assertEquals(-97.5, it * 1.05, 1e-6) }
    }

    @Test fun tradeEvaluationAndSankeyCountInDollars() {
        val txs = fiveSales()
        usd(fallend, 1.05, txs)
        val g = Geschaeftsauswertung.tradesOf(txs, emptyList())
        assertEquals(5, g.size)
        g.forEach { assertEquals(-97.5, it.euro * 1.05, 1e-6); assertTrue(Verkaufsbilanz.bookLoss(it.euro)) }
        assertEquals(5, Geschaeftsauswertung.evaluate(txs, emptyList())!!.verlustserie)
        val s = Sankey.salesOf(txs, t0, t0 + 20 * tag)
        assertTrue(s.knoten.any { it.id == Sankey.NETTO_MINUS })
        assertFalse(s.knoten.any { it.id == Sankey.NETTO_PLUS })
        assertEquals(5 * 97.5, s.fluesse.first { it.von == Sankey.ERGEBNIS }.wert * 1.05, 1e-6)
        // Euro: gain
        KaufTagKurs.clearAll(); VerkaufTagKurs.quelle = { txs }
        assertEquals(0, Geschaeftsauswertung.tradesOf(txs, emptyList()).count { Verkaufsbilanz.bookLoss(it.euro) })
        assertTrue(Sankey.salesOf(txs, t0, t0 + 20 * tag).knoten.any { it.id == Sankey.NETTO_PLUS })
    }

    @Test fun dailyLossRiskRuleUsesDollarResult() {
        val k = purchaseOf("k", 2, 10.0, 100.0)
        val v = saleOf("v", 7, 10.0, 105.0, 50.0)
        usd(fallend, 1.05, listOf(k, v))
        val heute = Risikoregeln.todaysTradeStats(listOf(k, v), t0 + 7 * tag + 7_200_000L, java.time.ZoneOffset.UTC)
        assertEquals(97.5, heute.verlust * 1.05, 1e-6)
        KaufTagKurs.clearAll()
        assertEquals(0.0, Risikoregeln.todaysTradeStats(listOf(k, v), t0 + 7 * tag + 7_200_000L, java.time.ZoneOffset.UTC).verlust, 0.0)
    }

    @Test fun taxOverviewGainsCountOnlyDollarGains() {
        // Sale A: gain in euros and in dollars (bought 1.05, sold 1.10); sale B: gain only in euros
        val kA = purchaseOf("kA", 2, 10.0, 100.0, "AAA"); val vA = saleOf("vA", 7, 10.0, 110.0, 100.0, "AAA")
        val txs = listOf(kA, vA)
        usd(steigend, 1.15, txs)
        // Dollar gain 160 instead of euro gain 100 times today's 1.15 = 115: booked 100 euros, display 160/1.15 euro equivalent
        val anzeige = VerkaufTagKurs.displayGains(100.0, txs) { true }
        assertEquals(160.0, anzeige * 1.15, 1e-6)
        // Filter off: nothing is counted, the booked row stays
        assertEquals(100.0, VerkaufTagKurs.displayGains(100.0, txs) { false }, 0.0)

        // Gain in euros, loss in dollars (falling rate): the row counts nothing
        val kB = purchaseOf("kB", 2, 10.0, 100.0, "BBB"); val vB = saleOf("vB", 7, 10.0, 105.0, 50.0, "BBB")
        usd(fallend, 1.05, listOf(kB, vB))
        assertEquals(0.0, VerkaufTagKurs.displayGains(50.0, listOf(kB, vB)) { true }, 1e-9)

        // Loss in euros, loss in dollars: unchanged zero (losses are in the loss pot, not in the row)
        val kC = purchaseOf("kC", 2, 10.0, 100.0, "CCC"); val vC = saleOf("vC", 7, 10.0, 90.0, -100.0, "CCC")
        usd(fallend, 1.05, listOf(kC, vC))
        assertEquals(0.0, VerkaufTagKurs.displayGains(0.0, listOf(kC, vC)) { true }, 1e-9)

        // Euro display: nothing overlaid
        KaufTagKurs.clearAll(); VerkaufTagKurs.quelle = { txs }
        assertEquals(100.0, VerkaufTagKurs.displayGains(100.0, txs) { true }, 0.0)
    }

    @Test fun lossPotInDollarsFromDollarResult() {
        // Loss in euros -100, in dollars 10 * 90 * 1.05 - 10 * 100 * 1.20 = -255 (purchase at 1.20, sale at 1.05, today 1.05)
        val kC = purchaseOf("kC", 2, 10.0, 100.0, "CCC"); val vC = saleOf("vC", 7, 10.0, 90.0, -100.0, "CCC")
        val nurVerlust = listOf(kC, vC)
        usd(fallend, 1.05, nurVerlust)
        assertEquals(255.0, VerkaufTagKurs.displayLossPot(100.0, nurVerlust) { true } * 1.05, 1e-6)
        // The previous year's pot stays below: booked 150 (50 carried forward plus 100) gives 50 plus 255 dollars
        assertEquals(50.0 * 1.05 + 255.0, VerkaufTagKurs.displayLossPot(150.0, nurVerlust) { true } * 1.05, 1e-6)
        // Filter off: nothing is counted, the booked row stays
        assertEquals(100.0, VerkaufTagKurs.displayLossPot(100.0, nurVerlust) { false }, 0.0)

        // Then a gain: euro +300 (pot 0), dollar 10 * 130 * 1.05 - 1200 = 165 offsets the pot from 255 to 90
        val kD = purchaseOf("kD", 2, 10.0, 100.0, "DDD"); val vD = saleOf("vD", 8, 10.0, 130.0, 300.0, "DDD")
        val beide = listOf(kC, vC, kD, vD)
        usd(fallend, 1.05, beide)
        assertEquals(90.0, VerkaufTagKurs.displayLossPot(0.0, beide) { true } * 1.05, 1e-6)

        // Euro display: nothing overlaid
        KaufTagKurs.clearAll(); VerkaufTagKurs.quelle = { beide }
        assertEquals(100.0, VerkaufTagKurs.displayLossPot(100.0, nurVerlust) { true }, 0.0)
        assertEquals(0.0, VerkaufTagKurs.displayLossPot(0.0, beide) { true }, 0.0)
    }

    @Test fun taxesAndIncomeAtBookingDayRate() {
        val v1 = saleOf("v1", 2, 10.0, 110.0, 100.0, steuer = 10.0)   // Rate 1.05
        val v2 = saleOf("v2", 7, 10.0, 110.0, 100.0, steuer = 20.0)   // Rate 1.10
        val txs = listOf(v1, v2)
        usd(steigend, 1.15, txs)
        assertEquals(10.0 * 1.05 + 20.0 * 1.10, VerkaufTagKurs.displayTaxes(txs) { true } * 1.15, 1e-6)
        assertEquals(20.0 * 1.10, VerkaufTagKurs.displayTaxes(txs) { it > t0 + 5 * tag } * 1.15, 1e-6)
        val d1 = Transaction("d1", t0 + 2 * tag + 1000, TxType.DIVIDEND, "X", amount = 80.0, tax = 20.0, symbol = "X", key = "X")
        val d2 = Transaction("d2", t0 + 7 * tag + 1000, TxType.DIVIDEND, "X", amount = 100.0, tax = 0.0, symbol = "X", key = "X")
        // Gross 100 and 100: mean factor (1.05 + 1.10) / 2 divided by today's 1.15; booked 150 euros
        assertEquals(150.0 * (1.05 + 1.10) / 2.0, VerkaufTagKurs.displayIncome(150.0, listOf(d1, d2)) { true } * 1.15, 1e-6)
        KaufTagKurs.clearAll()
        assertEquals(150.0, VerkaufTagKurs.displayIncome(150.0, listOf(d1, d2)) { true }, 0.0)
        assertEquals(30.0, VerkaufTagKurs.displayTaxes(txs) { true }, 0.0)
    }

    @Test fun capitalBalanceWithDailyRates() {
        val einzahlung = Transaction("e", t0 + 2 * tag, TxType.DEPOSIT, "", amount = 1000.0, tag = "DEPOSIT")
        usd(fallend, 1.05, listOf(einzahlung))
        // Booked 1000 euros at 1.20 are 1200 dollars; today 1000 euros of balance sit at 1.05 as 1050 dollars: -150 pure exchange loss
        val b = Performanceanalyse.balanceOf(listOf(einzahlung), t0, t0 + 10 * tag, 0.0, 1000.0)
        assertEquals(1200.0, b.einlagen * 1.05, 1e-6)
        assertEquals(1050.0, b.ende * 1.05, 1e-6)
        assertEquals(-150.0, b.kursgewinne * 1.05, 1e-6)
        assertEquals(-150.0, b.absolut * 1.05, 1e-6)
        // The money flow diagram stays balanced: left 1200, right final value 1050 plus exchange loss 150
        val s = Sankey.portfolioOf(b)
        val links = s.fluesse.filter { f -> s.knoten.first { it.id == f.von }.spalte == 0 }.sumOf { it.wert }
        val rechts = s.fluesse.filter { f -> s.knoten.first { it.id == f.nach }.spalte == 2 }.sumOf { it.wert }
        assertEquals(links, rechts, 1e-9)
        // Euro: as before
        KaufTagKurs.clearAll()
        val e = Performanceanalyse.balanceOf(listOf(einzahlung), t0, t0 + 10 * tag, 0.0, 1000.0)
        assertEquals(1000.0, e.einlagen, 0.0); assertEquals(1000.0, e.ende, 0.0); assertEquals(0.0, e.kursgewinne, 0.0)
    }

    @Test fun securitiesBalanceWithDailyRates() {
        val d = Depotzerlegung.TAG
        val e = Transaction("e", 0 * d + 10 * 3_600_000L, TxType.DEPOSIT, "", amount = 1000.0)
        val k = Transaction("k", 1 * d + 10 * 3_600_000L, TxType.BUY, "AAA", amount = -500.0, qty = 10.0, price = 50.0, symbol = "AAA", key = "AAA", tag = "BUY")
        val txs = listOf(e, k)
        val kurse = listOf(0.0, 50.0, 52.0, 55.0)
        fun piecesOf(t: Long) = if (t >= 1 * d) 10.0 else 0.0
        val zufluesse = txs.filter { Depotzerlegung.affectsPortfolio(it.type) }.groupBy { it.posKey to Depotzerlegung.utcDayStart(it.ts) }
            .mapValues { (_, l) -> l.sumOf { Depotzerlegung.flowOf(it) } }
        val tage = Depotzerlegung.daysOf(1 * d, 3 * d, listOf("AAA"), zufluesse) { _, t -> piecesOf(t) * kurse[(t / d).toInt().coerceAtMost(3)] }
        // History day 0 to 3 with 1.20 up to day 1, then 1.05; day 3 is the last, there today (1.05) applies
        val verlauf = (0L..3L).map { Candle(it * d, if (it < 2) 1.20 else 1.05, 0.0, 0.0, if (it < 2) 1.20 else 1.05) }
        usd(verlauf.map { it.copy(t = it.t) }, 1.05, txs)
        val ergebnis = Wertpapierbilanz.calculate(tage, txs, mapOf("AAA" to "Alpha"), mapOf("AAA" to "AAA"), setOf("AAA"), 1 * d + 5 * 3_600_000L, 3 * d + 5 * 3_600_000L)
        val z = ergebnis.zeilen.single()
        // Purchase 500 euros at 1.20 = 600 dollars, value at the end 550 euros at 1.05 = 577.50 dollars: -22.50 (in euros it would be +50)
        assertEquals(-22.5, z.unrealisiert * 1.05, 1e-6)
        // The capital balance additionally books the exchange rate change of the balance (500 euros: 600 vs. 525 dollars)
        val b = Performanceanalyse.balanceOf(txs, 0L, 3 * d + 5 * 3_600_000L, 0.0, 1050.0)
        assertEquals(-97.5, b.absolut * 1.05, 1e-6)
        assertEquals(-22.5 + -75.0, b.absolut * 1.05, 1e-6)
        // Euro: sum equals capital balance
        KaufTagKurs.clearAll()
        val eu = Wertpapierbilanz.calculate(tage, txs, mapOf("AAA" to "Alpha"), mapOf("AAA" to "AAA"), setOf("AAA"), 1 * d + 5 * 3_600_000L, 3 * d + 5 * 3_600_000L)
        assertEquals(50.0, eu.zeilen.single().unrealisiert, 1e-9)
        assertEquals(50.0, Performanceanalyse.balanceOf(txs, 0L, 3 * d + 5 * 3_600_000L, 0.0, 1050.0).absolut, 1e-9)
    }

    @Test fun settlementAtBookingDayRate() {
        val k = purchaseOf("k", 2, 10.0, 100.0)
        val v = saleOf("v", 7, 10.0, 110.0, 100.0, steuer = 10.0, gebuehr = 1.0)
        usd(steigend, 1.15, listOf(k, v))
        val zeilen = Documents.lines(v, "Alex").map { it.second }
        // Market value 1100 euros at 1.10 (sale day), not at 1.15 (today)
        assertTrue(zeilen.toString(), zeilen.contains(Fmt.moneyIn(1210.0, "$")))
        assertFalse(zeilen.contains(Fmt.moneyIn(1265.0, "$")))
        // Execution price 110 euros at 1.10 = 121 dollars; fee and tax at the same rate
        assertTrue(zeilen.contains(Fmt.moneyIn(121.0, "$")))
        assertTrue(zeilen.contains(Fmt.moneyIn(-1.1, "$")))
        assertTrue(zeilen.contains(Fmt.moneyIn(-11.0, "$")))
        // Credit: 1100 - 10 - 1 = 1089 euros at 1.10
        assertTrue(zeilen.contains(Fmt.moneyIn(1089.0 * 1.10, "$")))
        // Realized result at both rates: 1100 x 1.10 - 1000 x 1.05 = 160
        assertTrue(zeilen.contains("+" + Fmt.moneyIn(160.0, "$")))
        // Deposit on day 2 at 1.05
        val dep = Transaction("d", t0 + 2 * tag, TxType.DEPOSIT, "", amount = 1000.0, tag = "DEPOSIT")
        assertTrue(Documents.lines(dep, "").map { it.second }.contains(Fmt.moneyIn(1050.0, "$")))
        // Account statement: the booking is shown with the rate of its day
        val kontoStand = app.tryfolio.data.Account(transactions = listOf(dep))
        val monat = java.time.Instant.ofEpochMilli(dep.ts).atZone(java.time.ZoneId.systemDefault())
        val auszug = Documents.statement(kontoStand, monat.year, monat.monthValue, "")
        assertTrue(auszug.lines.toString(), auszug.lines.any { it.second == Fmt.moneyIn(1050.0, "$") })
        assertNotNull(auszug)
        // Euro: as booked
        KaufTagKurs.clearAll(); Fmt.stufe = 0; Fmt.basis = "EUR"; Fmt.usdJeEuro = 0.0
        assertTrue(Documents.lines(v, "Alex").map { it.second }.contains(Fmt.money(1100.0)))
    }
}
