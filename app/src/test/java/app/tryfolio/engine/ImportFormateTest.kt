package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Position
import app.tryfolio.data.TxType
import app.tryfolio.engine.BrokerExport.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// One complete sample file per format (invented transactions in the layout of the real exports) under test/resources/import.
// Expected are holdings, cash balance, paid-in capital, result, taxes and fees, recalculated by hand.
class ImportFormateTest {

    private val jetzt = 1_900_000_000_000L
    private val kuerzel = mapOf(
        "DE0000000001" to "BSP.DE", "IE0000000003" to "ETF.DE", "US0000000002" to "USB", "BTC" to "BTC-EUR", "ETH" to "ETH-EUR",
        "MSFT" to "MSFT", "ABC" to "ABC",
    )

    private fun res(name: String) = javaClass.getResourceAsStream("/import/$name")!!.readBytes().toString(Charsets.UTF_8)

    private fun readFrom(format: Format, text: String) = BrokerExport.parseWithReport(format, text)

    private fun accountOf(format: Format, text: String): Pair<TradeRepublicImport.Ergebnis, BrokerExport.Bericht> {
        val (z, b) = readFrom(format, text)
        return TradeRepublicImport.accountOf(z, kuerzel, Account(), jetzt, format.anzeige, format.praefix) to b
    }

    private fun sumOfAmounts(e: TradeRepublicImport.Ergebnis) = e.konto.transactions.sumOf { it.amount }

    // The cash balance is the sum of the booking amounts: the performance tool calculates back from it.
    private fun checkSum(e: TradeRepublicImport.Ergebnis) = assertEquals(e.konto.cash, sumOfAmounts(e), 0.011)

    private fun positionOrValue(e: TradeRepublicImport.Ergebnis, symbol: String): Position = e.konto.positions.single { it.key == symbol }

    // ------------------------------------------------------------ Trade Republic

    @Test(timeout = 20_000)
    fun tradeRepublic() {
        val text = res("tr_export.csv")
        assertEquals(Format.TRADE_REPUBLIC, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.TRADE_REPUBLIC, text)
        val k = e.konto
        assertEquals(0, b.ungelesen)
        // 2000 - 501 - 100 + (240 - 1 - 3,5) + (12 - 3,17) + (1,5 - 0,4) - 25,4 + 3,5 - 1,23 - (9,88 + 1) - 100 = 1510,42
        assertEquals(1510.42, k.cash, 1e-6)
        checkSum(e)
        assertEquals(2000.0, k.deposited, 1e-9)
        assertEquals(125.4, k.withdrawn, 1e-9)
        // Beispiel AG: 10 bought, 4 sold, split adds 6 without cost basis
        val bsp = positionOrValue(e, "BSP.DE")
        assertEquals(12.0, bsp.qty, 1e-9)
        assertEquals(25.0, bsp.avgPrice, 1e-9)
        assertEquals(2.5, positionOrValue(e, "ETF.DE").qty, 1e-9)
        assertEquals(0.00012345, positionOrValue(e, "BTC-EUR").qty, 1e-12)
        assertEquals(15, k.transactions.size)
        assertEquals(40.0, k.transactions.single { it.type == TxType.SELL }.realized, 1e-9)
        assertEquals(3.5, k.transactions.single { it.type == TxType.SELL }.tax, 1e-9)
        assertEquals(3, k.transactions.count { it.type == TxType.FEE })
        assertEquals(8.83, k.transactions.single { it.type == TxType.DIVIDEND }.amount, 1e-9)
        assertEquals(3.17, k.transactions.single { it.type == TxType.DIVIDEND }.tax, 1e-9)
        // Tax correction (+3.50) and Vorabpauschale (tax only, -1.23) are there as bookings
        assertEquals(listOf(-1.23, 3.5), k.transactions.filter { it.type == TxType.TAX }.map { it.amount }.sorted())
        assertEquals(1.1, k.transactions.single { it.type == TxType.INTEREST }.amount, 1e-9)
        assertTrue(k.transactions.all { it.id.startsWith("tr-") })
        assertEquals(k.transactions.size, k.transactions.map { it.id }.toSet().size)
    }

    @Test(timeout = 20_000)
    fun tradeRepublicVariants() {
        val basis = accountOf(Format.TRADE_REPUBLIC, res("tr_export.csv")).first.konto
        val text = res("tr_export.csv")
        // BOM, Unix line endings, changed column order, new column in front
        val varianten = listOf(
            "﻿" + text.replace("\r\n", "\n"),
            reorderedExport(text, ','),
            reorderedExport("﻿" + text, ','),
        )
        for (v in varianten) {
            assertEquals(Format.TRADE_REPUBLIC, BrokerExport.recognize(v))
            val k = accountOf(Format.TRADE_REPUBLIC, v).first.konto
            assertEquals(basis.cash, k.cash, 1e-9)
            assertEquals(basis.transactions.size, k.transactions.size)
            assertEquals(basis.positions.map { it.key to it.qty }, k.positions.map { it.key to it.qty })
        }
    }

    // ------------------------------------------------------------ Scalable Capital

    @Test(timeout = 20_000)
    fun scalable() {
        val text = res("scalable_export.csv")
        assertEquals(Format.SCALABLE, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.SCALABLE, text)
        val k = e.konto
        // The transfer of shares is in no known type and is reported, the cancelled order is not
        assertEquals(1, b.ungelesen)
        assertTrue(b.beispiele.single().contains("Security transfer"))
        // 2000 - 500,99 - 100 + (240 - 0,99 - 3,5) + (12 - 3,17) + (1,5 - 0,4) - 4 - 20,5 - 100
        assertEquals(1519.95, k.cash, 1e-6)
        checkSum(e)
        assertEquals(2000.0, k.deposited, 1e-9)
        assertEquals(100.0, k.withdrawn, 1e-9)
        assertEquals(6.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        assertEquals(50.0, positionOrValue(e, "BSP.DE").avgPrice, 1e-9)
        // Savings plan executions with fractional shares: 2.5 at 40 and 0.5 at 41
        assertEquals(3.0, positionOrValue(e, "ETF.DE").qty, 1e-9)
        assertEquals(120.5 / 3, positionOrValue(e, "ETF.DE").avgPrice, 1e-9)
        assertEquals(40.0, k.transactions.single { it.type == TxType.SELL }.realized, 1e-9)
        assertEquals(2, k.transactions.count { it.type == TxType.FEE && it.tag == "FEE" && it.amount == -0.99 })
    }

    @Test(timeout = 20_000)
    fun scalableVariants() {
        val text = res("scalable_export.csv")
        val basis = accountOf(Format.SCALABLE, text).first.konto
        val varianten = listOf(
            "﻿" + text.replace("\n", "\r\n"),
            reorderedExport(text, ';'),
            // Decimal point and thousands comma as in the English UI
            text.replace("2.000,00", "2,000.00").replace(Regex("(\\d),(\\d\\d)(?=;)"), "$1.$2").replace("2,5;", "2.5;").replace("0,5;", "0.5;"),
        )
        for (v in varianten) {
            assertEquals(Format.SCALABLE, BrokerExport.recognize(v))
            val k = accountOf(Format.SCALABLE, v).first.konto
            assertEquals(basis.cash, k.cash, 1e-9)
            assertEquals(basis.positions.map { it.key to it.qty }, k.positions.map { it.key to it.qty })
        }
    }

    // ------------------------------------------------------------ Trading 212

    @Test(timeout = 20_000)
    fun trading212() {
        val text = res("trading212_export.csv")
        assertEquals(Format.TRADING212, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.TRADING212, text)
        val k = e.konto
        assertEquals(0, b.ungelesen)
        // 1000 - 200,30 + 119,70 + 0,77 + 0,50 + 1,23 + 0,10 + 0,25 - 12 - 5 - 100
        assertEquals(805.25, k.cash, 1e-6)
        checkSum(e)
        assertEquals(1000.0, k.deposited, 1e-9)
        assertEquals(112.0, k.withdrawn, 1e-9)
        // 2 bought, 1 sold, stock split 1 -> 2 keeps the cost basis of 100 on 2 shares
        assertEquals(2.0, positionOrValue(e, "USB").qty, 1e-9)
        assertEquals(50.0, positionOrValue(e, "USB").avgPrice, 1e-9)
        assertEquals(20.0, k.transactions.single { it.type == TxType.SELL && it.tag == "SELL" }.realized, 1e-9)
        // Withholding tax in the same currency as the amount belongs to the dividend, the one in USD does not
        val dividenden = k.transactions.filter { it.type == TxType.DIVIDEND }.sortedBy { it.ts }
        assertEquals(listOf(0.77, 0.5), dividenden.map { it.amount })
        assertEquals(listOf(0.15, 0.0), dividenden.map { it.tax })
        // Cashback counts as income, not as a deposit
        assertEquals(3, k.transactions.count { it.type == TxType.INTEREST })
        assertEquals(1, k.transactions.count { it.type == TxType.FEE && it.title == "new card cost" })
    }

    @Test(timeout = 20_000)
    fun trading212NewColumnAndCrLf() {
        val text = res("trading212_export.csv")
        val basis = accountOf(Format.TRADING212, text).first.konto
        // New column at the end and Windows line endings
        val neu = text.trim().lines().mapIndexed { i, z -> z + if (i == 0) ",Merchant name" else ",x" }.joinToString("\r\n")
        for (v in listOf(neu, "﻿$neu")) {
            assertEquals(Format.TRADING212, BrokerExport.recognize(v))
            val k = accountOf(Format.TRADING212, v).first.konto
            assertEquals(basis.cash, k.cash, 1e-9)
            assertEquals(basis.transactions.size, k.transactions.size)
        }
    }

    // ------------------------------------------------------------ DEGIRO

    @Test(timeout = 20_000)
    fun degiroTransactions() {
        val text = res("degiro_transactions.csv")
        assertEquals(Format.DEGIRO, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.DEGIRO, text)
        val k = e.konto
        assertEquals(0, b.ungelesen)
        // Total EUR of the three rows: -502 + 238 - 201.50
        assertEquals(-465.5, k.cash, 1e-6)
        checkSum(e)
        assertEquals(6.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        assertEquals(50.0, positionOrValue(e, "BSP.DE").avgPrice, 1e-9)
        assertEquals(2.0, positionOrValue(e, "USB").qty, 1e-9)
        assertEquals(100.0, positionOrValue(e, "USB").avgPrice, 1e-9)
        assertEquals(40.0, k.transactions.single { it.type == TxType.SELL }.realized, 1e-9)
        assertEquals(2.0 + 2.0 + 1.5, -k.transactions.filter { it.type == TxType.FEE }.sumOf { it.amount }, 1e-9)
    }

    @Test(timeout = 20_000)
    fun degiroTransactionsEnglishAndDutch() {
        val basis = accountOf(Format.DEGIRO, res("degiro_transactions.csv")).first.konto
        val en = res("degiro_transactions.csv")
            .replace("Datum,Uhrzeit,Produkt,ISIN,Referenzbörse,Ausführungsort,Anzahl,Kurs,,Lokaler Wert,,Wert EUR,Wechselkurs,AutoFX-Gebühr,Transaktionsgebühren und/oder Fremdkosten EUR,Gesamt EUR,Order-ID",
                "Date,Time,Product,ISIN,Reference exchange,Venue,Quantity,Price,,Local value,,Value EUR,Exchange rate,AutoFX Fee,Transaction and/or third party fees EUR,Total EUR,Order ID")
        // English files use decimal points
        val enPunkt = en.replace(Regex("\"(-?\\d+),(\\d+)\""), "\"$1.$2\"")
        val nl = res("degiro_transactions.csv")
            .replace("Datum,Uhrzeit,Produkt,ISIN,Referenzbörse,Ausführungsort,Anzahl,Kurs,,Lokaler Wert,,Wert EUR,Wechselkurs,AutoFX-Gebühr,Transaktionsgebühren und/oder Fremdkosten EUR,Gesamt EUR,Order-ID",
                "Datum,Tijd,Product,ISIN,Referentiebeurs,Uitvoeringsplaats,Aantal,Koers,,Lokale waarde,,Waarde EUR,Wisselkoers,AutoFX kosten,Transactiekosten en/of kosten van derden EUR,Totaal EUR,Order ID")
        for (v in listOf(enPunkt, nl)) {
            assertEquals(Format.DEGIRO, BrokerExport.recognize(v))
            val k = accountOf(Format.DEGIRO, v).first.konto
            assertEquals(basis.cash, k.cash, 1e-6)
            assertEquals(basis.positions.map { it.key to it.qty }, k.positions.map { it.key to it.qty })
        }
    }

    @Test(timeout = 20_000)
    fun degiroStatement() {
        val text = res("degiro_konto.csv")
        assertEquals(Format.DEGIRO_KONTO, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.DEGIRO_KONTO, text)
        val k = e.konto
        // The row with unknown special text is reported, buy, fee and currency rows are deliberately not included
        assertEquals(1, b.ungelesen)
        // 1000 + 0.77 (dividend in USD with the euro amount of the exchange) + 6 - 1.58 + 0.40 - 2.50 - 100
        assertEquals(903.09, k.cash, 1e-6)
        checkSum(e)
        assertEquals(1000.0, k.deposited, 1e-9)
        assertEquals(100.0, k.withdrawn, 1e-9)
        assertEquals(listOf(0.77, 6.0), k.transactions.filter { it.type == TxType.DIVIDEND }.sortedBy { it.ts }.map { it.amount })
        assertEquals(-1.58, k.transactions.single { it.type == TxType.TAX }.amount, 1e-9)
    }

    @Test(timeout = 20_000)
    fun degiroStatementMultilingual() {
        // Rows in the layout of a real file with mixed languages (Portuguese, Spanish, French, Dutch)
        val text = """
            Datum,Tijd,Valutadatum,Product,ISIN,Omschrijving,FX,Mutatie,,Saldo,,Order Id
            02-01-2024,14:42,02-01-2024,BEISPIEL ETF,IE0000000003,Compra 1 BEISPIEL ETF@82,055 EUR (IE0000000003),,EUR,"-82,06",EUR,"2,54",a
            02-01-2024,14:42,02-01-2024,BEISPIEL ETF,IE0000000003,Comissões de transação DEGIRO e/ou taxas de terceiros,,EUR,-1.00,EUR,2.54,a
            03-01-2024,10:00,03-01-2024,BEISPIEL ETF,IE0000000003,Impôts sur dividende,,EUR,"-0,10",EUR,"2,44",
            03-01-2024,10:00,03-01-2024,BEISPIEL ETF,IE0000000003,Dividende,,EUR,"0,50",EUR,"2,94",
            04-01-2024,10:00,04-01-2024,,,Ingreso,,EUR,"100,00",EUR,"102,94",
            05-01-2024,10:00,05-01-2024,,,flatex terugstorting,,EUR,"-20,00",EUR,"82,94",
            06-01-2024,10:00,06-01-2024,,,Variation Fonds Monétaires (EUR),,EUR,"0,01",EUR,"82,95",
        """.trimIndent()
        assertEquals(Format.DEGIRO_KONTO, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.DEGIRO_KONTO, text)
        assertEquals(0, b.ungelesen)
        assertEquals(100.0 - 20.0 + 0.5 - 0.1, e.konto.cash, 1e-9)
        assertEquals(100.0, e.konto.deposited, 1e-9)
    }

    // ------------------------------------------------------------ Interactive Brokers

    @Test(timeout = 20_000)
    fun ibkrFlexQuery() {
        val text = res("ibkr_flex.csv")
        assertEquals(Format.IBKR, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.IBKR, text)
        val k = e.konto
        // The option is reported, the row of level ORDER duplicates the execution and does not count
        assertEquals(1, b.ungelesen)
        // The stock in USD without FXRateToBase is taken over as euro and is reported
        assertEquals(1, b.ohneWechselkurs)
        val fx = 0.9091
        val erwartet = 2000.0 - 501.0 + (-550.0 - 1.10) * fx + 239.0 - 11.0 + (10.0 - 1.5) * fx + 0.5 - 3.0 - 100.0
        assertEquals(erwartet, k.cash, 0.011)
        checkSum(e)
        assertEquals(2000.0, k.deposited, 1e-9)
        assertEquals(6.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        assertEquals(5.0, positionOrValue(e, "USB").qty, 1e-9)
        assertEquals(110.0 * fx, positionOrValue(e, "USB").avgPrice, 1e-3)
        // Without a price at Yahoo the value from the portfolio stays, but is there with its bookings
        assertEquals(listOf("OHNE KURS INC"), e.ohneKurs.map { it.first })
        assertEquals(-1.5 * fx, k.transactions.single { it.type == TxType.TAX }.amount, 1e-9)
    }

    @Test(timeout = 20_000)
    fun ibkrWithHeaderDataAndVariant() {
        val text = res("ibkr_flex.csv")
        val basis = accountOf(Format.IBKR, text).first.konto
        // The same with HEADER and DATA column in front
        val mit = text.trim().lines().mapIndexed { i, z ->
            val vorn = if (z.startsWith("\"ClientAccountID\"")) "\"HEADER\"," else "\"DATA\","
            "$vorn\"X\",$z"
        }.joinToString("\r\n")
        val a = accountOf(Format.IBKR, mit).first.konto
        assertEquals(basis.cash, a.cash, 1e-9)
        assertEquals(basis.transactions.size, a.transactions.size)
        val b = accountOf(Format.IBKR, reorderedExport(text, ',')).first.konto
        assertEquals(basis.cash, b.cash, 1e-9)
    }

    // ------------------------------------------------------------ Revolut

    @Test(timeout = 20_000)
    fun revolut() {
        val text = res("revolut_invest.csv")
        assertEquals(Format.REVOLUT, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.REVOLUT, text)
        val k = e.konto
        // The transfer row between the Revolut companies is unknown and is reported
        assertEquals(1, b.ungelesen)
        // 1000 - 200 + 60 + 1 - 0,20 - 0,10 - 100 - 40
        assertEquals(720.7, k.cash, 1e-6)
        checkSum(e)
        assertEquals(1000.0, k.deposited, 1e-9)
        assertEquals(100.0, k.withdrawn, 1e-9)
        // 2 bought, 0.5 sold, split adds 1.5 without cost basis
        assertEquals(3.0, positionOrValue(e, "MSFT").qty, 1e-9)
        assertEquals(50.0, positionOrValue(e, "MSFT").avgPrice, 1e-9)
        assertEquals(1.0, positionOrValue(e, "ABC").qty, 1e-9)
        assertEquals(10.0, k.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
        assertEquals(-0.2, k.transactions.single { it.type == TxType.TAX }.amount, 1e-9)
    }

    // ------------------------------------------------------------ ING and flatex (orders only)

    @Test(timeout = 20_000)
    fun ing() {
        val text = res("ing_orders.csv")
        assertEquals(Format.ING, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.ING, text)
        val k = e.konto
        assertEquals(0, b.ungelesen)
        // The cancelled order does not count; the cash balance ends at zero, the deposit is derived from the orders
        assertEquals(0.0, k.cash, 1e-6)
        assertEquals(3260.0, k.deposited, 1e-6)
        assertEquals(6.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        assertEquals(2.5, positionOrValue(e, "USB").qty, 1e-9)
        assertEquals(1200.0, positionOrValue(e, "USB").avgPrice, 1e-9)
    }

    @Test(timeout = 20_000)
    fun flatex() {
        val text = res("flatex_umsaetze.csv")
        assertEquals(Format.FLATEX, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.FLATEX, text)
        val k = e.konto
        assertEquals(0, b.ungelesen)
        assertEquals(240.0, k.cash, 1e-6)
        assertEquals(500.0, k.deposited, 1e-6)
        assertEquals(6.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        // Delivery in without price: shares without cost basis
        assertEquals(3.0, positionOrValue(e, "USB").qty, 1e-9)
        assertEquals(0.0, positionOrValue(e, "USB").avgPrice, 1e-9)
    }

    // ------------------------------------------------------------ Bitpanda

    @Test(timeout = 20_000)
    fun bitpanda() {
        val text = res("bitpanda.csv")
        assertEquals(Format.BITPANDA, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.BITPANDA, text)
        val k = e.konto
        // The incoming ETH from outside is unknown and is reported
        assertEquals(1, b.ungelesen)
        // 1000 - 501,50 + 199,50 - 100
        assertEquals(598.0, k.cash, 1e-6)
        checkSum(e)
        assertEquals(1000.0, k.deposited, 1e-9)
        assertEquals(100.0, k.withdrawn, 1e-9)
        val btc = positionOrValue(e, "BTC-EUR")
        assertEquals(0.00376, btc.qty, 1e-12)
        assertEquals(300.0 / 0.00376, btc.avgPrice, 1e-6)
        assertEquals(0.0025 * (80000.0 - 80000.0), k.transactions.single { it.type == TxType.SELL }.realized, 1e-9)
    }

    // ------------------------------------------------------------ nothing skipped silently

    @Test(timeout = 20_000)
    fun unreadableRowsAreCounted() {
        // Two good rows, one without a readable date, one with unknown type
        val text = """
            Orderart;Ordernummer;Ausführungsdatum;ISIN;Wertpapiername;Stück/Nominale;Ausführungskurs;Status
            Kauf;1;03.01.2025;DE0000000001;Beispiel AG;10;50,00;Ausgeführt
            Kauf;2;gestern;DE0000000001;Beispiel AG;10;50,00;Ausgeführt
            Tausch;3;05.01.2025;DE0000000001;Beispiel AG;10;50,00;Ausgeführt
            Verkauf;4;06.01.2025;DE0000000001;Beispiel AG;5;60,00;Ausgeführt
        """.trimIndent()
        val (z, b) = readFrom(Format.ING, text)
        // Two orders and the deposit derived from them
        assertEquals(3, z.size)
        assertEquals(2, b.ungelesen)
        assertEquals(2, b.beispiele.size)
    }

    @Test(timeout = 20_000)
    fun emptyFileWithoutRows() {
        val (z, b) = readFrom(Format.SCALABLE, "date;time;status;reference;description;assetType;type;isin;shares;price;amount;fee;tax;currency")
        assertTrue(z.isEmpty())
        assertEquals(0, b.ungelesen)
    }

    // ------------------------------------------------------------ Numbers and dates

    @Test(timeout = 20_000)
    fun numberFormats() {
        assertEquals(1234.5, BrokerExport.numberFrom("1'234.50", false)!!, 1e-9)
        assertEquals(1234.5, BrokerExport.numberFrom("1 234,50", true)!!, 1e-9)
        assertEquals(-12.5, BrokerExport.numberFrom("(12,5)", true)!!, 1e-9)
        assertEquals(-12.5, BrokerExport.numberFrom("12,5-", true)!!, 1e-9)
        assertEquals(1234567.89, BrokerExport.numberFrom("1.234.567,89", true)!!, 1e-9)
        assertEquals(1234567.89, BrokerExport.numberFrom("1,234,567.89", false)!!, 1e-9)
        assertEquals(0.00012345, BrokerExport.numberFrom("0.00012345", false)!!, 1e-12)
        assertEquals(5.0, BrokerExport.numberFrom("5 %", true)!!, 1e-9)
        assertNull(BrokerExport.numberFrom("", true))
        assertNull(BrokerExport.numberFrom("n/a", true))
    }

    @Test(timeout = 20_000)
    fun dateFormats() {
        val z = java.time.Instant.parse("2025-01-31T14:30:03Z").toEpochMilli()
        assertEquals(z, BrokerExport.timeOf("2025-01-31T14:30:03Z"))
        assertEquals(z, BrokerExport.timeOf("2025-01-31 14:30:03"))
        assertEquals(z, BrokerExport.timeOf("31.01.2025 14:30:03"))
        assertEquals(z, BrokerExport.timeOf("31/01/2025", "14:30:03"))
        // 31 as a month does not exist: unreadable rather than misread
        assertEquals(0L, BrokerExport.timeOf("01/31/2025"))
        assertEquals(0L, BrokerExport.timeOf("gestern"))
    }

    // ------------------------------------------------------------ double import, merging

    private val trZeilen get() = TradeRepublicImport.readFrom(res("tr_export.csv"))

    @Test(timeout = 20_000)
    fun sameExportTwiceDoesNotBookTwice() {
        val z = trZeilen
        val erst = TradeRepublicImport.accountOf(z, kuerzel, Account(), jetzt).konto
        val zweit = TradeRepublicImport.previewOf(z, kuerzel, erst, jetzt)
        assertEquals(z.size, zweit.bekannt)
        val erg = zweit.ergaenzung!!
        assertEquals(erst.cash, erg.cash, 1e-9)
        assertEquals(erst.deposited, erg.deposited, 1e-9)
        assertEquals(erst.transactions.size, erg.transactions.size)
        assertEquals(erst.positions.map { it.key to it.qty }, erg.positions.map { it.key to it.qty })
    }

    @Test(timeout = 20_000)
    fun longerPeriodAddsOnlyTheNew() {
        val z = trZeilen
        // First export up to the sale, second export with everything
        val frueh = z.filter { it.zeit < java.time.Instant.parse("2025-01-12T00:00:00Z").toEpochMilli() }
        val erst = TradeRepublicImport.accountOf(frueh, kuerzel, Account(), jetzt).konto
        val voll = TradeRepublicImport.accountOf(z, kuerzel, Account(), jetzt).konto
        val schritt = TradeRepublicImport.previewOf(z, kuerzel, erst, jetzt)
        assertEquals(frueh.size, schritt.bekannt)
        val erg = schritt.ergaenzung!!
        assertEquals(voll.cash, erg.cash, 1e-6)
        assertEquals(voll.deposited, erg.deposited, 1e-9)
        assertEquals(voll.withdrawn, erg.withdrawn, 1e-9)
        assertEquals(voll.transactions.size, erg.transactions.size)
        assertEquals(voll.positions.associate { it.key to it.qty }, erg.positions.associate { it.key to it.qty })
        assertEquals(voll.positions.single { it.key == "BSP.DE" }.avgPrice, erg.positions.single { it.key == "BSP.DE" }.avgPrice, 1e-9)
    }

    @Test(timeout = 20_000)
    fun noSupplementWithoutKnownRows() {
        val e = TradeRepublicImport.previewOf(trZeilen, kuerzel, Account(), jetzt)
        assertEquals(0, e.bekannt)
        assertNull(e.ergaenzung)
    }

    @Test(timeout = 20_000)
    fun importIntoPortfolioWithHoldings() {
        val vorher = Account(
            cash = 500.0, deposited = 500.0,
            positions = listOf(Position("BSP.DE", "Beispiel AG", "BSP.DE", 3.0, 40.0, 1_700_000_000_000L)),
        )
        val e = TradeRepublicImport.accountOf(trZeilen, kuerzel, Account(), jetzt)
        val zusammen = Zusammenfuehren.mergedAccounts(vorher, e.konto)
        assertEquals(500.0 + 1510.42, zusammen.cash, 1e-6)
        assertEquals(2500.0, zusammen.deposited, 1e-9)
        val p = zusammen.positions.single { it.key == "BSP.DE" }
        assertEquals(15.0, p.qty, 1e-9)
        assertEquals((3 * 40.0 + 12 * 25.0) / 15, p.avgPrice, 1e-9)
        assertNotNull(zusammen.positions.singleOrNull { it.key == "ETF.DE" })
    }

    @Test(timeout = 20_000)
    fun idsStayWithChangedExport() {
        fun ids(f: Format, t: String) = BrokerExport.readFrom(f, t).map { it.id }.sorted()
        val sc = res("scalable_export.csv")
        assertEquals(ids(Format.SCALABLE, sc), ids(Format.SCALABLE, reorderedExport(sc, ';')))
        val t = res("trading212_export.csv")
        val neu = t.trim().lines().mapIndexed { i, z -> z + if (i == 0) ",Merchant name" else ",x" }.joinToString("\n")
        assertEquals(ids(Format.TRADING212, t), ids(Format.TRADING212, neu))
        val ib = res("ibkr_flex.csv")
        assertEquals(ids(Format.IBKR, ib), ids(Format.IBKR, reorderedExport(ib, ',')))
        // Two identical transactions in one file remain two bookings
        val doppelt = BrokerExport.readFrom(Format.FLATEX, res("flatex_umsaetze.csv") + "03.01.2025;DE0000000001;Beispiel AG;10;Kauf;111;50,00\n")
        // four orders and the deposit derived from them
        assertEquals(5, doppelt.size)
        assertEquals(5, doppelt.map { it.id }.toSet().size)
    }

    // Reverses the columns and puts a new column in front.
    private fun reorderedExport(text: String, trenner: Char): String {
        fun fieldOf(s: String) = if (s.any { it == trenner || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        val z = TradeRepublicImport.csv(text.trimStart(Char(0xFEFF)), trenner)
        return z.mapIndexed { i, r -> (listOf(if (i == 0) "neue_spalte" else "x") + r.reversed()).joinToString(trenner.toString()) { fieldOf(it) } }.joinToString("\n")
    }
}
