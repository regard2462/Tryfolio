package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Position
import app.tryfolio.data.Quote
import app.tryfolio.data.Settings
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Sold options in the practice portfolio (0.77): opening, cover, buyback, expiry, spreads, valuation and backup.
class Fassung077StillhalterTest {

    private val tag = 86_400_000L
    private val basis = 20_000L * tag
    private fun d(n: Int) = basis + n * tag
    private val jetzt = d(1) + 10 * 3_600_000L
    private val verfall = d(30)
    // Allowance that makes the premiums in these examples tax-free
    private val frei = 1_000.0

    private fun shortOptionFixture(kind: DerivativeKind, strike: Double, gruppe: String, verkauft: Boolean) = Derivative(
        id = Derivatives.idOf(kind, "ACME", strike, verfall, 1.0, gruppe + if (verkauft) "V" else ""),
        underlying = "ACME", underlyingName = "Acme", kind = kind, strike = strike, ratio = 1.0, expiry = verfall,
        vol = 0.3, createdAt = jetzt, ccy = "EUR", issuer = Derivatives.HOUSE, verkauft = verkauft, gruppe = gruppe,
    )
    private fun optionLegFixture(d: Derivative, stueck: Double, preis: Double) = StillhalterDepot.Bein(d.id, "Acme Option", "ACME", stueck, d, preis)
    private fun stockOf(stueck: Double, preis: Double = 100.0) = StillhalterDepot.Bein("ACME", "Acme", "ACME", stueck, null, preis)
    private fun stocksOf(qty: Double) = Position("ACME", "Acme", "ACME", qty, 90.0, d(0))
    private fun priceQuoteOf(preis: Double, t: Long) = mapOf("ACME" to Quote("ACME", price = preis, prevClose = preis, updatedAt = t))
    private fun accountOf(cash: Double, vararg p: Position) = Account(
        cash = cash, deposited = cash, positions = p.toList(),
        transactions = listOf(Transaction("e", d(0), TxType.DEPOSIT, "Einzahlung", amount = cash)),
    )

    // Cash-secured put: 1 contract put 100 at 3.00
    private val put = shortOptionFixture(DerivativeKind.PUT, 100.0, "G1", true)
    private fun cashSecuredPutFixture(acc: Account = accountOf(20_000.0), allowance: Double = frei) =
        StillhalterDepot.openStrategy(acc, listOf(optionLegFixture(put, -100.0, 3.0)), "G1", 1.0, jetzt, allowance = allowance)

    @Test
    fun cashSecuredPutBindsStrikeTimesHundred() {
        val r = cashSecuredPutFixture()
        assertTrue(r.ok)
        val a = r.account
        val p = a.positions.single()
        assertEquals(-100.0, p.qty, 0.0)
        assertTrue(p.verkauft)
        assertEquals(3.0, p.avgPrice, 1e-9)
        // Premium credited to the cash balance, fee deducted
        assertEquals(20_299.0, a.cash, 1e-9)
        assertEquals(10_000.0, a.gebunden, 1e-9)
        assertEquals(10_299.0, a.frei, 1e-9)
        val tx = a.transactions.first { it.type == TxType.SELL }
        assertEquals(StillhalterDepot.TAG_OEFFNEN, tx.tag)
        assertTrue(tx.verkaufteOption)
        assertEquals(-100.0, tx.bestandsDelta, 0.0)
        // Reserved cash is not available for purchases
        assertFalse(Trading.buy(a, "ACME", "Acme", "ACME", 105.0, 100.0, now = jetzt).ok)
        assertTrue(Trading.buy(a, "ACME", "Acme", "ACME", 100.0, 100.0, now = jetzt).ok)
    }

    @Test
    fun premiumIsTaxableOnReceipt() {
        val a = cashSecuredPutFixture(allowance = 0.0).account
        val tx = a.transactions.first { it.type == TxType.SELL }
        val erwartet = Tax.apply(Account().tax, 299.0, Tax.Kind.GENERAL, 0.0, jetzt).tax
        assertTrue(erwartet > 0)
        assertEquals(erwartet, tx.tax, 1e-9)
        assertEquals(20_299.0 - erwartet, a.cash, 1e-9)
    }

    @Test
    fun coveredCallBindsExistingSharesWithoutBuy() {
        val call = shortOptionFixture(DerivativeKind.CALL, 110.0, "G2", true)
        val r = StillhalterDepot.openStrategy(accountOf(1_000.0, stocksOf(100.0)), listOf(stockOf(100.0), optionLegFixture(call, -100.0, 2.0)), "G2", 1.0, jetzt, allowance = frei)
        assertTrue(r.ok)
        val a = r.account
        assertEquals(100.0, a.positions.first { it.key == "ACME" }.qty, 0.0)
        assertTrue(a.transactions.none { it.type == TxType.BUY })
        assertEquals(100.0, a.boundShares("ACME"), 0.0)
        assertEquals(0.0, a.gebunden, 1e-9)
        assertEquals(1_199.0, a.cash, 1e-9)
        // Reserved shares cannot be sold
        val v = Trading.sell(a, "ACME", 1.0, 100.0, jetzt)
        assertFalse(v.ok)
        assertEquals(Err.GEBUNDEN, v.error)
    }

    @Test
    fun coveredCallAlsoBuysMissingShares() {
        val call = shortOptionFixture(DerivativeKind.CALL, 110.0, "G3", true)
        val r = StillhalterDepot.openStrategy(accountOf(20_000.0, stocksOf(30.0)), listOf(stockOf(100.0), optionLegFixture(call, -100.0, 2.0)), "G3", 1.0, jetzt, allowance = frei)
        assertTrue(r.ok)
        // 30 are already in the portfolio, 70 are bought
        assertEquals(100.0, r.account.positions.first { it.key == "ACME" }.qty, 1e-9)
        assertEquals(70.0, r.account.transactions.single { it.type == TxType.BUY }.qty, 1e-9)
        assertEquals(20_000.0 + 200.0 - 1.0 - 7_000.0 - 1.0, r.account.cash, 1e-9)
        assertEquals(100.0, r.account.boundShares("ACME"), 0.0)
        assertFalse(Trading.sell(r.account, "ACME", 1.0, 100.0, jetzt).ok)
    }

    @Test
    fun nakedIsRejected() {
        val acc = accountOf(1_000_000.0)
        val call = shortOptionFixture(DerivativeKind.CALL, 110.0, "G4", true)
        val nackt = StillhalterDepot.openStrategy(acc, listOf(optionLegFixture(call, -100.0, 2.0)), "G4", 1.0, jetzt)
        assertEquals(Err.UNGEDECKT, nackt.error)
        assertSame(acc, nackt.account)
        // Two sold calls against one bought: unlimited
        val lang = shortOptionFixture(DerivativeKind.CALL, 100.0, "G4", false)
        assertEquals(Err.UNGEDECKT, StillhalterDepot.openStrategy(acc, listOf(optionLegFixture(lang, 100.0, 5.0), optionLegFixture(call, -200.0, 2.0)), "G4", 1.0, jetzt).error)
        // Short sale of stocks
        assertEquals(Err.LEERVERKAUF, StillhalterDepot.openStrategy(acc, listOf(stockOf(-100.0)), "G4", 1.0, jetzt).error)
        // Put without enough cash for the strike
        val knapp = accountOf(5_000.0)
        val r = cashSecuredPutFixture(knapp)
        assertFalse(r.ok)
        assertSame(knapp, r.account)
    }

    @Test
    fun buyToCloseRealizesAndReleasesCommitment() {
        val a = cashSecuredPutFixture(allowance = 0.0).account
        val r = StillhalterDepot.buyBackOption(a, put.id, 100.0, 1.0, jetzt + tag)
        assertTrue(r.ok)
        val b = r.account
        assertTrue(b.positions.isEmpty())
        assertTrue(b.bindungen.isEmpty())
        assertEquals(b.cash, b.frei, 1e-9)
        val tx = b.transactions.first { it.tag == StillhalterDepot.TAG_RUECKKAUF }
        assertEquals(TxType.BUY, tx.type)
        assertEquals(200.0, tx.realized, 1e-9)
        assertEquals(100.0, tx.bestandsDelta, 0.0)
        // Tax on the premium and refund on buyback add up to the tax on the result after fees
        val gesamt = Tax.apply(Account().tax, 198.0, Tax.Kind.GENERAL, 0.0, jetzt).tax
        assertEquals(gesamt, b.transactions.sumOf { it.tax }, 0.02)
        assertEquals(20_000.0 + 300.0 - 100.0 - 2.0 - b.transactions.sumOf { it.tax }, b.cash, 1e-9)
        // Partial buyback: the reservation falls proportionally
        val halb = StillhalterDepot.buyBackOption(a, put.id, 40.0, 1.0, jetzt + tag, allowance = frei).account
        assertEquals(-60.0, halb.positions.single().qty, 0.0)
        assertEquals(6_000.0, halb.gebunden, 1e-9)
        assertEquals(3.0, halb.positions.single().avgPrice, 1e-9)
    }

    @Test
    fun worthlessExpiryReleasesCommitment() {
        val a = cashSecuredPutFixture().account
        val nach = verfall + 60_000L
        val b = Trading.maintain(a, priceQuoteOf(110.0, nach), nach, allowance = frei)
        assertTrue(b.positions.isEmpty())
        assertTrue(b.bindungen.isEmpty())
        assertEquals(a.cash, b.cash, 1e-9)
        val tx = b.transactions.single { it.type == TxType.EXPIRY }
        assertEquals("EXPIRY_SOLD_WORTHLESS", tx.tag)
        assertEquals(300.0, tx.realized, 1e-9)
        assertEquals(100.0, tx.bestandsDelta, 0.0)
    }

    @Test
    fun inTheMoneyExpiryIsSettled() {
        val a = cashSecuredPutFixture().account
        val nach = verfall + 60_000L
        val b = Trading.maintain(a, priceQuoteOf(90.0, nach), nach, allowance = frei)
        assertTrue(b.positions.isEmpty())
        assertTrue(b.bindungen.isEmpty())
        val tx = b.transactions.single { it.type == TxType.EXPIRY }
        assertEquals("EXPIRY_SOLD", tx.tag)
        assertEquals(10.0, tx.price, 1e-9)
        assertEquals(-700.0, tx.realized, 1e-9)
        assertEquals(a.cash - 1_000.0 - tx.tax, b.cash, 1e-9)
    }

    @Test
    fun inTheMoneyCoveredCallSellsSharesToSettle() {
        val call = shortOptionFixture(DerivativeKind.CALL, 110.0, "G5", true)
        val a = StillhalterDepot.openStrategy(accountOf(0.0, stocksOf(100.0)), listOf(stockOf(100.0), optionLegFixture(call, -100.0, 2.0)), "G5", 1.0, jetzt, allowance = frei).account
        val nach = verfall + 60_000L
        val b = Trading.maintain(a, priceQuoteOf(120.0, nach), nach, allowance = frei)
        assertTrue(b.positions.none { it.verkauft })
        assertTrue(b.bindungen.isEmpty())
        assertTrue(b.cash >= 0.0)
        assertTrue(b.transactions.any { it.type == TxType.SELL && it.via == StillhalterDepot.VIA_AUSGLEICH })
        assertTrue(b.positions.first { it.key == "ACME" }.qty < 100.0)
    }

    @Test
    fun spreadsBindMaximumLoss() {
        val acc = accountOf(20_000.0)
        // Bull put spread: put 100 sold at 5, put 90 bought at 2
        val kurz = shortOptionFixture(DerivativeKind.PUT, 100.0, "G6", true)
        val lang = shortOptionFixture(DerivativeKind.PUT, 90.0, "G6", false)
        val a = StillhalterDepot.openStrategy(acc, listOf(optionLegFixture(kurz, -100.0, 5.0), optionLegFixture(lang, 100.0, 2.0)), "G6", 1.0, jetzt, allowance = frei).account
        assertEquals(1_000.0, a.gebunden, 1e-9)
        // The free cash falls by the maximum loss (width minus net premium) and the fees
        assertEquals(700.0 + 2.0, acc.frei - a.frei, 1e-9)

        // Bear call spread: call 100 sold at 5, call 110 bought at 2
        val c1 = shortOptionFixture(DerivativeKind.CALL, 100.0, "G7", true)
        val c2 = shortOptionFixture(DerivativeKind.CALL, 110.0, "G7", false)
        val bc = StillhalterDepot.openStrategy(acc, listOf(optionLegFixture(c1, -100.0, 5.0), optionLegFixture(c2, 100.0, 2.0)), "G7", 1.0, jetzt, allowance = frei).account
        assertEquals(1_000.0, bc.gebunden, 1e-9)
        // Selling the bought leg alone would leave the call uncovered
        assertEquals(Err.UNGEDECKT, Trading.sell(bc, c2.id, 100.0, 2.0, jetzt).error)

        // Bull call spread with a debit: no loss beyond the stake
        val l1 = shortOptionFixture(DerivativeKind.CALL, 100.0, "G8", false)
        val k1 = shortOptionFixture(DerivativeKind.CALL, 110.0, "G8", true)
        val bull = StillhalterDepot.openStrategy(acc, listOf(optionLegFixture(l1, 100.0, 5.0), optionLegFixture(k1, -100.0, 2.0)), "G8", 1.0, jetzt, allowance = frei).account
        assertEquals(0.0, bull.gebunden, 1e-9)
        assertEquals(1, bull.bindungen.size)

        // Iron condor: the wider side is binding
        val ic = listOf(
            optionLegFixture(shortOptionFixture(DerivativeKind.PUT, 90.0, "G9", false), 100.0, 1.0),
            optionLegFixture(shortOptionFixture(DerivativeKind.PUT, 95.0, "G9", true), -100.0, 2.0),
            optionLegFixture(shortOptionFixture(DerivativeKind.CALL, 105.0, "G9", true), -100.0, 2.0),
            optionLegFixture(shortOptionFixture(DerivativeKind.CALL, 115.0, "G9", false), 100.0, 1.0),
        )
        assertEquals(1_000.0, StillhalterDepot.openStrategy(acc, ic, "G9", 1.0, jetzt, allowance = frei).account.gebunden, 1e-9)

        // Butterfly: 1 / -2 / 1
        val fly = listOf(
            optionLegFixture(shortOptionFixture(DerivativeKind.CALL, 90.0, "GA", false), 100.0, 12.0),
            optionLegFixture(shortOptionFixture(DerivativeKind.CALL, 100.0, "GA", true), -200.0, 5.0),
            optionLegFixture(shortOptionFixture(DerivativeKind.CALL, 110.0, "GA", false), 100.0, 1.0),
        )
        val f = StillhalterDepot.openStrategy(acc, fly, "GA", 1.0, jetzt, allowance = frei)
        assertTrue(f.ok)
        assertEquals(0.0, f.account.gebunden, 1e-9)

        // Close as a group
        val zu = StillhalterDepot.closeGroup(a, "G6", { p -> if (p.verkauft) 4.0 else 1.5 }, jetzt + tag, allowance = frei)
        assertTrue(zu.ok)
        assertTrue(zu.account.positions.isEmpty())
        assertTrue(zu.account.bindungen.isEmpty())
    }

    @Test
    fun maximumPaymentComputesPerUnit() {
        val o = StillhalterDepot.Option(-100.0, true, 110.0)
        assertNull(StillhalterDepot.maximumPayment(listOf(o), 0.0))
        assertEquals(0.0, StillhalterDepot.maximumPayment(listOf(o), 100.0)!!, 1e-9)
        assertEquals(100.0, StillhalterDepot.requiredShares(listOf(o)), 0.0)
        assertEquals(9_500.0, StillhalterDepot.maximumPayment(listOf(StillhalterDepot.Option(-100.0, false, 95.0)), 0.0)!!, 1e-9)
    }

    @Test
    fun portfolioValueCountsLiability() {
        val a = cashSecuredPutFixture().account
        // Without a price the cost basis applies: value minus 300, total assets smaller only by the fee
        val v = Trading.value(a, emptyMap(), jetzt)
        val vp = v.positions.single()
        assertEquals(-300.0, vp.value, 1e-9)
        assertEquals(-300.0, vp.invested, 1e-9)
        assertEquals(0.0, vp.profit, 1e-9)
        assertEquals(19_999.0, v.total, 1e-9)
        assertEquals(-1.0, v.profit, 1e-9)
        // With a price: the result is premium minus buyback value, percent relative to the premium
        val mit = Trading.value(a, priceQuoteOf(100.0, jetzt), jetzt).positions.single()
        assertTrue(mit.value < 0)
        assertEquals(mit.value + 300.0, mit.profit, 1e-9)
        assertEquals(mit.profit / 300.0 * 100.0, mit.profitPct, 1e-9)
        // Holding retroactively negative
        assertEquals(-100.0, Trading.holdingsAt(a, jetzt + 1)[put.id]!!.qty, 0.0)
        assertFalse(Trading.holdingsAt(a, jetzt - 1).containsKey(put.id))
        assertEquals(-100.0, Depotzerlegung.holdingOf(a, jetzt + 1)[put.id]!!, 0.0)
    }

    @Test
    fun performanceWithLiability() {
        val offen = cashSecuredPutFixture(allowance = 0.0).account
        val zu = d(3) + 10 * 3_600_000L
        val a = StillhalterDepot.buyBackOption(offen, put.id, 100.0, 1.0, zu).account
        val ende = a.cash
        // Capital balance: price gain equals realised result
        val bil = Performanceanalyse.balanceOf(a.transactions, d(0) - 1, d(4), 0.0, ende)
        assertEquals(20_000.0, bil.einlagen, 1e-9)
        assertEquals(200.0, bil.realisiert, 1e-9)
        assertEquals(200.0, bil.kursgewinne, 1e-6)
        assertEquals(2.0, bil.gebuehren, 1e-9)

        // Balance per security: value at end of day 1: -300, day 2: -200, day 3: 0
        val werte = mapOf(1 to -300.0, 2 to -200.0)
        val tage = Depotzerlegung.daysOf(d(1), d(3), listOf(put.id), Depotzerlegung.inflows(a)) { _, t -> werte[((t - basis) / tag).toInt()] ?: 0.0 }
        val e = Wertpapierbilanz.calculate(tage, a.transactions, emptyMap(), emptyMap(), emptySet(), d(1), d(3))
        val z = e.zeilen.single()
        assertEquals(200.0, z.realisiert, 1e-6)
        assertEquals(0.0, z.unrealisiert, 1e-6)
        assertEquals(2.0, z.gebuehren, 1e-9)
        assertEquals(a.transactions.sumOf { it.tax }, z.steuern, 1e-9)
        assertEquals(200.0 - 2.0 - z.steuern, z.summe, 1e-6)
        assertNull(z.ttwror)
        assertNull(z.izf)
        // While the option is open: result from premium and liability
        val tage2 = Depotzerlegung.daysOf(d(1), d(2), listOf(put.id), Depotzerlegung.inflows(offen)) { _, t -> werte[((t - basis) / tag).toInt()] ?: 0.0 }
        val z2 = Wertpapierbilanz.calculate(tage2, offen.transactions, emptyMap(), emptyMap(), emptySet(), d(1), d(2)).zeilen.single()
        assertEquals(100.0, z2.unrealisiert, 1e-6)
    }

    @Test
    fun transactionExportKnowsSoldOptions() {
        val a = StillhalterDepot.buyBackOption(cashSecuredPutFixture(allowance = 0.0).account, put.id, 100.0, 1.0, jetzt + tag).account
        val zeilen = PortfolioPerformance.csv(a, { "" }, true).lines().filter { it.isNotBlank() }
        assertTrue(zeilen.any { it.contains("Verkauf") })
        assertTrue(zeilen.any { it.contains("Kauf") && !it.contains("Verkauf") })
        assertTrue(zeilen.any { it.contains("Steuer") })
    }

    @Test
    fun oldBackupLoadsUnchanged() {
        val alt = "{\"app\":\"troetenrepublik\",\"format\":2,\"account\":{\"cash\":5.0,\"positions\":[" +
            "{\"key\":\"X\",\"name\":\"X\",\"symbol\":\"X\",\"qty\":2.0,\"avgPrice\":10.0,\"openedAt\":1}," +
            "{\"key\":\"D\",\"name\":\"D\",\"symbol\":\"X\",\"qty\":3.0,\"avgPrice\":1.0,\"openedAt\":1," +
            "\"derivative\":{\"id\":\"D\",\"underlying\":\"X\",\"underlyingName\":\"X\",\"kind\":\"CALL\",\"strike\":10.0}}]}}"
        val p = (Backup.parse(alt) as Backup.Outcome.Ok).payload
        assertTrue(p.account.bindungen.isEmpty())
        assertEquals(2, p.account.positions.size)
        assertTrue(p.account.positions.none { it.verkauft })
        assertEquals("", p.account.positions[1].derivative!!.gruppe)
        assertEquals(5.0, p.account.frei, 1e-9)
        // A negative share count without a sold option remains an error
        val kaputt = alt.replace("\"qty\":2.0", "\"qty\":-2.0")
        assertTrue(Backup.parse(kaputt) is Backup.Outcome.Error)
    }

    @Test
    fun newBackupWithSoldOptionLoads() {
        val a = cashSecuredPutFixture().account
        val text = Backup.export(a, Settings(), jetzt)
        val b = (Backup.parse(text) as Backup.Outcome.Ok).payload.account
        assertEquals(a.positions, b.positions)
        assertEquals(a.bindungen, b.bindungen)
        assertEquals(a.frei, b.frei, 1e-9)
        assertTrue(b.positions.single().verkauft)
    }

    @Test
    fun mergingKeepsCommitment() {
        val a = cashSecuredPutFixture().account
        val z = Zusammenfuehren.mergedAccounts(a, accountOf(1_000.0, stocksOf(5.0)))
        assertEquals(a.bindungen, z.bindungen)
        assertEquals(-100.0, z.positions.first { it.key == put.id }.qty, 0.0)
        assertTrue(StillhalterDepot.areSharesCovered(z))
    }
}
