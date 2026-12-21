package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Position
import app.tryfolio.data.Snapshot
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.BrokerExport.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

// Limit of bookings, buy lots over a longer period, tax pots, merging with overlap,
// maximum drawdown and cash balance with DEGIRO.
class ImportFolgenZweiTest {

    private val jetzt = Instant.parse("2025-06-01T12:00:00Z").toEpochMilli()
    private val kuerzel = mapOf("DE0000000001" to "BSP.DE", "IE0000000003" to "ETF.DE", "BTC" to "BTC-EUR", "US0000000002" to "USB")

    private fun res(name: String) = javaClass.getResourceAsStream("/import/$name")!!.readBytes().toString(Charsets.UTF_8)

    private val kopf = "\"datetime\",\"date\",\"account_type\",\"category\",\"type\",\"asset_class\",\"name\",\"symbol\",\"shares\",\"price\",\"amount\",\"fee\",\"tax\",\"currency\",\"original_amount\",\"original_currency\",\"fx_rate\",\"description\",\"transaction_id\",\"counterparty_name\",\"counterparty_iban\",\"payment_reference\",\"mcc_code\""
    private fun z(t: String, kat: String, typ: String, kl: String, name: String, sym: String, sh: String, pr: String, am: String, fee: String = "", tax: String = "", i: String) =
        "\"$t\",\"${t.take(10)}\",\"DEFAULT\",\"$kat\",\"$typ\",\"$kl\",\"$name\",\"$sym\",\"$sh\",\"$pr\",\"$am\",\"$fee\",\"$tax\",\"EUR\",\"\",\"\",\"\",\"\",\"$i\",\"\",\"\",\"\",\"\""
    private fun fileOf(vararg zeilen: String) = (listOf(kopf) + zeilen).joinToString("\n")
    private fun depositFixture(i: String = "e") = z("2025-01-02T09:00:00Z", "CASH", "CUSTOMER_INPAYMENT", "", "", "", "", "", "5000", i = i)

    // ------------------------------------------------------------ Limit of bookings

    private fun fillRatio(n: Int) = (0 until n).map {
        Transaction("x$it", 1_000L + it, TxType.BUY, "X", amount = -1.0, qty = 1.0, price = 1.0, symbol = "X", key = "X")
    }

    @Test(timeout = 20_000)
    fun limitHoldsManyBookingsAndCutsOnlyAbove() {
        // 20,000 bookings (a long import) are kept in full
        assertEquals(20_000, Trading.trimDown(fillRatio(20_000)).size)
        assertEquals(Trading.MAX_BUCHUNGEN, Trading.trimDown(fillRatio(Trading.MAX_BUCHUNGEN)).size)
        // Beyond that the oldest are dropped, dividends stay
        val mit = fillRatio(Trading.MAX_BUCHUNGEN + 5) + Transaction("dv", 1L, TxType.DIVIDEND, "D", amount = 1.0)
        val k = Trading.trimDown(mit)
        assertEquals(Trading.MAX_BUCHUNGEN, k.size)
        assertTrue(k.any { it.id == "dv" })
    }

    @Test(timeout = 30_000)
    fun previewWarnsBeforeTheLimit() {
        val depot = Account(transactions = fillRatio(Trading.MAX_BUCHUNGEN - 3))
        val zeilen = TradeRepublicImport.readFrom(res("tr_export.csv"))
        val e = TradeRepublicImport.previewOf(zeilen, kuerzel, depot, jetzt)
        // 15 bookings are added: 12 too many when merging, none when replacing
        assertEquals(15 - 3, e.ueberGrenze)
        val leer = TradeRepublicImport.previewOf(zeilen, kuerzel, Account(), jetzt)
        assertEquals(0, leer.ueberGrenze)
    }

    @Test(timeout = 60_000)
    fun twentyThousandBookingsRunThrough() {
        val t0 = 1_400_000_000_000L
        val tx = ArrayList<Transaction>()
        tx += Transaction("d0", t0, TxType.DEPOSIT, "E", amount = 1_000_000.0, tag = "DEPOSIT")
        var cash = 1_000_000.0
        var i = 1
        while (tx.size < 20_000) {
            cash -= 100.0
            tx += Transaction("b$i", t0 + i * 10_800_000L, TxType.BUY, "W", amount = -100.0, qty = 1.0, price = 100.0, symbol = "W${i % 60}", key = "W${i % 60}")
            i++
        }
        val a = Account(cash = cash, deposited = 1_000_000.0, transactions = tx)
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        val text = json.encodeToString(Account.serializer(), a)
        assertEquals(20_000, json.decodeFromString(Account.serializer(), text).transactions.size)
        val reihe = (0 until 3000).map { (t0 + it * 72_000_000L) to (100_000.0 + it) }
        assertTrue(Performanceanalyse.calculate(reihe, a.transactions, a.cash, 0L, reihe.last().first) != null)
        assertEquals(20_000, Trading.trimDown(a.transactions).size)
    }

    // ------------------------------------------------------------ Buy lots over a longer period

    @Test(timeout = 20_000)
    fun buyLotsStayOverLongerPeriod() {
        val k1 = z("2025-01-03T10:00:00Z", "TRADING", "BUY", "STOCK", "Beispiel AG", "DE0000000001", "10", "50", "-500", i = "a")
        val k2 = z("2025-02-03T10:00:00Z", "TRADING", "BUY", "STOCK", "Beispiel AG", "DE0000000001", "10", "70", "-700", i = "b")
        val vk = z("2025-03-03T10:00:00Z", "TRADING", "SELL", "STOCK", "Beispiel AG", "DE0000000001", "-5", "80", "400", i = "c")
        val frueh = TradeRepublicImport.accountOf(TradeRepublicImport.readFrom(fileOf(depositFixture(), k1, k2)), kuerzel, Account(), jetzt).konto
        val voll = TradeRepublicImport.accountOf(TradeRepublicImport.readFrom(fileOf(depositFixture(), k1, k2, vk)), kuerzel, Account(), jetzt).konto
        // FIFO: the first five shares at 50 go, 5 at 50 and 10 at 70 remain
        val p = voll.positions.single()
        assertEquals(15.0, p.qty, 1e-9)
        assertEquals(listOf(5.0 to 50.0, 10.0 to 70.0), p.lots.map { it.qty to it.price })
        assertEquals(950.0 / 15, p.avgPrice, 1e-9)
        assertEquals(150.0, voll.transactions.single { it.type == TxType.SELL }.realized, 1e-9)
        // The second, longer export onto the portfolio of the first
        val e = TradeRepublicImport.previewOf(TradeRepublicImport.readFrom(fileOf(depositFixture(), k1, k2, vk)), kuerzel, frueh, jetzt)
        val q = e.ergaenzung!!.positions.single()
        assertEquals(p.lots.map { it.qty to it.price }, q.lots.map { it.qty to it.price })
        assertEquals(voll.cash, e.ergaenzung!!.cash, 1e-9)
        assertEquals(voll.transactions.size, e.ergaenzung!!.transactions.size)
        assertEquals(150.0, e.ergaenzung!!.transactions.single { it.type == TxType.SELL }.realized, 1e-9)
    }

    // ------------------------------------------------------------ Tax pots

    @Test(timeout = 20_000)
    fun lossPotsFromSales() {
        val csv = fileOf(
            depositFixture(),
            z("2025-01-03T10:00:00Z", "TRADING", "BUY", "STOCK", "Beispiel AG", "DE0000000001", "10", "100", "-1000", i = "a"),
            z("2025-01-04T10:00:00Z", "TRADING", "BUY", "FUND", "Welt ETF", "IE0000000003", "10", "50", "-500", i = "b"),
            // Stock with 300 loss, ETF with 100 gain and 26.38 withheld tax
            z("2025-02-03T10:00:00Z", "TRADING", "SELL", "STOCK", "Beispiel AG", "DE0000000001", "-10", "70", "700", i = "c"),
            z("2025-02-04T10:00:00Z", "TRADING", "SELL", "FUND", "Welt ETF", "IE0000000003", "-10", "60", "600", tax = "-20", i = "d"),
        )
        val k = TradeRepublicImport.accountOf(TradeRepublicImport.readFrom(csv), kuerzel, Account(), jetzt).konto
        // The stock loss sits in the stock loss pot and does not reduce the ETF gain
        assertEquals(300.0, k.tax.lossPotStocks, 1e-9)
        assertEquals(0.0, k.tax.lossPotGeneral, 1e-9)
        assertEquals(2025, k.tax.year)
        assertEquals(20.0, k.tax.taxPaid, 1e-9)
    }

    @Test(timeout = 20_000)
    fun lossPotsCarryLossToNextYear() {
        val csv = fileOf(
            depositFixture(),
            z("2024-01-03T10:00:00Z", "TRADING", "BUY", "STOCK", "Beispiel AG", "DE0000000001", "10", "100", "-1000", i = "a"),
            z("2024-06-03T10:00:00Z", "TRADING", "SELL", "STOCK", "Beispiel AG", "DE0000000001", "-10", "80", "800", i = "b"),
        )
        val k = TradeRepublicImport.accountOf(TradeRepublicImport.readFrom(csv), kuerzel, Account(), jetzt).konto
        assertEquals(200.0, k.tax.lossPotStocks, 1e-9)
        assertEquals(2025, k.tax.year)
    }

    // ------------------------------------------------------------ Merging with overlap

    @Test(timeout = 20_000)
    fun mergingTwoBackupsWithOverlap() {
        val zeilen = TradeRepublicImport.readFrom(res("tr_export.csv"))
        val ref = TradeRepublicImport.accountOf(zeilen, kuerzel, Account(), jetzt).konto
        // Backup A up to the middle, backup B from the middle; the middle is in both
        val a = TradeRepublicImport.accountOf(zeilen.take(8), kuerzel, Account(), jetzt).konto
        val b = TradeRepublicImport.accountOf(zeilen.drop(5), kuerzel, Account(), jetzt).konto
        val z = Zusammenfuehren.mergedAccounts(a, b)
        assertEquals(ref.transactions.size, z.transactions.size)
        assertEquals(ref.cash, z.cash, 1e-6)
        assertEquals(ref.deposited, z.deposited, 1e-9)
        assertEquals(ref.withdrawn, z.withdrawn, 1e-9)
        assertEquals(ref.positions.associate { it.key to it.qty }, z.positions.associate { it.key to it.qty })
        // The other order gives the same
        val y = Zusammenfuehren.mergedAccounts(b, a)
        assertEquals(ref.cash, y.cash, 1e-6)
        assertEquals(ref.deposited, y.deposited, 1e-9)
        // Once more with the result is a no-op
        val w = Zusammenfuehren.mergedAccounts(z, a)
        assertEquals(z.cash, w.cash, 1e-9)
        assertEquals(z.positions, w.positions)
    }

    // ------------------------------------------------------------ maximum drawdown

    @Test(timeout = 20_000)
    fun drawdownFromCurveForTransferredPortfolio() {
        val t = { s: String -> Instant.parse(s).toEpochMilli() }
        val tx = listOf(
            Transaction("d", t("2025-01-02T09:00:00Z"), TxType.DEPOSIT, "E", amount = 1000.0),
            Transaction("k", t("2025-01-03T10:00:00Z"), TxType.BUY, "W", amount = -501.0, qty = 10.0, price = 50.0, symbol = "W", key = "W"),
        )
        // History only recorded since 1.5.: gap
        val acc = Account(cash = 499.0, transactions = tx, positions = listOf(Position("W", "W", "W", 10.0, 50.0, tx[1].ts)),
            history = listOf(Snapshot(t("2025-05-01T12:00:00Z"), 999.0, 500.0, 0.0)))
        assertTrue(Rueckgang.gapIn(acc))
        assertTrue(!Rueckgang.gapIn(acc.copy(history = listOf(Snapshot(t("2025-01-03T12:00:00Z"), 999.0, 500.0, 0.0)))))
        // Value of the securities 500, 550, 440, 520; total value with 499 cash 999, 1049, 939, 1019
        val reihe = listOf(
            t("2025-01-03T12:00:00Z") to 500.0, t("2025-02-03T12:00:00Z") to 550.0,
            t("2025-03-03T12:00:00Z") to 440.0, t("2025-04-03T12:00:00Z") to 520.0,
        )
        val r = Rueckgang.drawdownFromCurve(reihe, acc, t("2025-04-03T12:00:00Z"))!!
        assertEquals((939.0 / 1049.0 - 1) * 100, r, 1e-9)
        // Same value for Analytics and widget: both read it from AppState.maxRueckgang, the calculation is this one
        assertTrue(r < 0)
    }

    // ------------------------------------------------------------ DEGIRO: cash balance

    @Test(timeout = 20_000)
    fun degiroTradesAloneGiveNegativeCashNotWithStatement() {
        fun accountOf(f: Format, t: String) = TradeRepublicImport.accountOf(BrokerExport.readFrom(f, t), kuerzel, Account(), jetzt, f.anzeige, f.praefix).konto
        val tx = accountOf(Format.DEGIRO, res("degiro_transactions.csv"))
        val kontoauszug = accountOf(Format.DEGIRO_KONTO, res("degiro_konto.csv"))
        // On its own: negative, the preview blocks the takeover
        assertTrue(tx.cash < 0)
        // Together with the account statement: the deposits cover the buys
        val zusammen = Zusammenfuehren.mergedAccounts(kontoauszug, tx)
        assertTrue(zusammen.cash >= 0)
        assertEquals(kontoauszug.cash + tx.cash, zusammen.cash, 1e-6)
        assertEquals(1000.0, zusammen.deposited, 1e-9)
        // The preview reports DEGIRO's layout as not verified against a real export
        assertTrue(Format.DEGIRO.ungeprueft && Format.ING.ungeprueft && Format.FLATEX.ungeprueft && !Format.TRADING212.ungeprueft)
    }

    @Test(timeout = 20_000)
    fun timeZoneOffsetIsConverted() {
        assertEquals(Instant.parse("2022-07-02T06:53:13Z").toEpochMilli(), BrokerExport.timeOf("2022-07-02T08:53:13+02:00"))
        assertEquals(Instant.parse("2022-07-02T13:53:13Z").toEpochMilli(), BrokerExport.timeOf("2022-07-02T08:53:13-0500"))
        assertEquals(Instant.parse("2022-07-02T08:53:13Z").toEpochMilli(), BrokerExport.timeOf("2022-07-02T08:53:13Z"))
    }
}
