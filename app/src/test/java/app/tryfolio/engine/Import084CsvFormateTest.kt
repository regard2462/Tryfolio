package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.TxType
import app.tryfolio.engine.BrokerExport.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.84] Parqet, Portfolio Performance and the Finanzfluss/extraETF template. All rows are made up.
class Import084CsvFormateTest {

    private val jetzt = 1_900_000_000_000L
    private val kuerzel = mapOf(
        "DE0000000001" to "BSP.DE", "IE0000000003" to "ETF.DE", "US0000000002" to "USB", "BTC" to "BTC-EUR",
    )

    private fun accountOf(format: Format, text: String): Pair<TradeRepublicImport.Ergebnis, BrokerExport.Bericht> {
        val (z, b) = BrokerExport.parseWithReport(format, text)
        return TradeRepublicImport.accountOf(z, kuerzel, Account(), jetzt, format.anzeige, format.praefix) to b
    }

    private fun positionOrValue(e: TradeRepublicImport.Ergebnis, symbol: String) = e.konto.positions.single { it.key == symbol }

    // ------------------------------------------------------------ Template

    @Test(timeout = 20_000)
    fun templateOf() {
        val text = """
            Datum;ISIN;Name;Typ;Transaktion;Preis;Anzahl;Gebühren;Steuern;Währung;Wechselkurs
            02.01.2025;DE0000000001;Beispiel AG;Aktie;Kauf;50,00;10;1,00;0,00;EUR;1,00
            15.02.2025;DE0000000001;Beispiel AG;Aktie;Dividende;0,50;10;;1,32;EUR;1,00
            20.03.2025;DE0000000001;Beispiel AG;Aktie;Verkauf;60,00;4;1,00;5,00;EUR;1,00
            gestern;DE0000000001;Beispiel AG;Aktie;Kauf;50,00;1;0;0;EUR;1,00
            01.04.2025;DE0000000001;Beispiel AG;Aktie;Tausch;50,00;1;0;0;EUR;1,00
        """.trimIndent()
        assertEquals(Format.VORLAGE, BrokerExport.recognize(text))
        assertEquals(Format.VORLAGE, BrokerExport.recognize("﻿" + text.replace("\n", "\r\n")))
        val (e, b) = accountOf(Format.VORLAGE, text)
        val k = e.konto
        assertEquals(2, b.ungelesen)
        // The file has only orders: the deposit in the amount of the lowest balance is added as a computed one
        assertEquals(501.0, k.deposited, 1e-9)
        // 501 - 501 + (5 - 1,32) + (240 - 1 - 5)
        assertEquals(237.68, k.cash, 1e-6)
        assertEquals(6.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        assertEquals(50.0, positionOrValue(e, "BSP.DE").avgPrice, 1e-9)
        assertEquals(1.32, k.transactions.single { it.type == TxType.DIVIDEND }.tax, 1e-9)
        assertEquals(k.cash, k.transactions.sumOf { it.amount }, 0.011)
    }

    @Test(timeout = 20_000)
    fun templateExtraEtfColumnsBookingAndForeignCurrency() {
        // Columns of the extraETF import template: without type and currency, different order, without line break at the end
        val text = "Datum;Name;ISIN;Transaktion;Preis;Anzahl;Gebühren;Steuern;Wechselkurs\n" +
            "01.02.2025;Beispiel ETF;IE0000000003;Einbuchung;20,00;5;;;1,00\n" +
            "03.02.2025;Beispiel Inc;US0000000002;Kauf;100,00;1;0;0;"
        assertEquals(Format.VORLAGE, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.VORLAGE, text)
        assertEquals(0, b.ungelesen)
        // Transfer in with cost price, without cash movement
        assertEquals(5.0, positionOrValue(e, "ETF.DE").qty, 1e-9)
        assertEquals(20.0, positionOrValue(e, "ETF.DE").avgPrice, 1e-9)
        assertEquals(100.0, e.konto.deposited, 1e-9)

        val usd = "Datum;ISIN;Name;Typ;Transaktion;Preis;Anzahl;Gebühren;Steuern;Währung;Wechselkurs\n" +
            "03.02.2025;US0000000002;Beispiel Inc;Aktie;Kauf;100,00;1;0;0;USD;1,25\n" +
            "04.02.2025;US0000000002;Beispiel Inc;Aktie;Kauf;100,00;1;0;0;USD;\n"
        val (z, b2) = BrokerExport.parseWithReport(Format.VORLAGE, usd)
        assertEquals(80.0, z.first { it.stueck == 1.0 }.preis!!, 1e-9)
        assertEquals(1, b2.ohneWechselkurs)
    }

    // ------------------------------------------------------------ Portfolio Performance

    @Test(timeout = 20_000)
    fun portfolioPerformanceGerman() {
        val text = """
            Datum;Typ;Wert;Buchungswährung;Bruttobetrag;Währung Bruttobetrag;Wechselkurs;Gebühren;Steuern;Stück;ISIN;WKN;Ticker-Symbol;Wertpapiername;Notiz
            2025-01-02T00:00;Einlage;1.000,00;EUR;;;;;;;;;;;
            2025-01-03T09:30;Kauf;-501,00;EUR;;;;1,00;0,00;;DE0000000001;000001;BSP;Beispiel AG;
            2025-01-03T09:30;Kauf;501,00;EUR;;;;1,00;0,00;10;DE0000000001;000001;BSP;Beispiel AG;"Notiz
            mit Umbruch"
            2025-02-15T00:00;Dividende;3,68;EUR;;;;0,00;1,32;10;DE0000000001;000001;BSP;Beispiel AG;
            2025-03-20T10:00;Verkauf;234,00;EUR;;;;1,00;5,00;4;DE0000000001;000001;BSP;Beispiel AG;
            2025-04-01T00:00;Einlieferung;1.500,00;EUR;;;;0,00;0,00;1.000;IE0000000003;A00001;ETF;Beispiel ETF;
            2025-04-02T00:00;Entnahme;100,00;EUR;;;;;;;;;;;
            2025-05-01T00:00;Sondervorgang;10,00;EUR;;;;;;;;;;;
        """.trimIndent()
        assertEquals(Format.PORTFOLIO_PERFORMANCE, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.PORTFOLIO_PERFORMANCE, text)
        val k = e.konto
        // Only the unknown type is reported, the cash side of the purchase is not
        assertEquals(1, b.ungelesen)
        assertEquals(1000.0, k.deposited, 1e-9)
        assertEquals(100.0, k.withdrawn, 1e-9)
        // 1000 - 501 + 3,68 + 234 - 100
        assertEquals(636.68, k.cash, 1e-6)
        assertEquals(6.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        assertEquals(50.0, positionOrValue(e, "BSP.DE").avgPrice, 1e-9)
        assertEquals(1000.0, positionOrValue(e, "ETF.DE").qty, 1e-9)
        assertEquals(1.5, positionOrValue(e, "ETF.DE").avgPrice, 1e-9)
        assertEquals(3.68, k.transactions.single { it.type == TxType.DIVIDEND }.amount, 1e-9)
        assertEquals(1.32, k.transactions.single { it.type == TxType.DIVIDEND }.tax, 1e-9)
        assertEquals(k.cash, k.transactions.sumOf { it.amount }, 0.011)
    }

    @Test(timeout = 20_000)
    fun portfolioPerformanceEnglish() {
        val text = "Date;Type;Value;Transaction Currency;Gross Amount;Currency Gross Amount;Exchange Rate;Fees;Taxes;Shares;ISIN;WKN;Ticker Symbol;Security Name;Note\n" +
            "2025-01-03T09:30;Buy;501,00;EUR;;;;1,00;0,00;10;DE0000000001;000001;BSP;Beispiel AG;\n" +
            "2025-01-04T09:30;Sell;300,00;EUR;;;;0,00;0,00;5;DE0000000001;000001;BSP;Beispiel AG;\n"
        assertEquals(Format.PORTFOLIO_PERFORMANCE, BrokerExport.recognize(text))
        val (e, b) = accountOf(Format.PORTFOLIO_PERFORMANCE, text)
        assertEquals(0, b.ungelesen)
        assertEquals(5.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        assertEquals(501.0, e.konto.deposited, 1e-9)
    }

    // ------------------------------------------------------------ Parqet

    @Test(timeout = 20_000)
    fun parqetImportTemplate() {
        val text = """
            date;price;shares;tax;fee;type;assetType;identifier
            2025-01-02;50,00;10;0;1,00;Buy;Security;DE0000000001
            2025-02-15;0.50;10;1,32;0;Dividend;Security;DE0000000001
            2025-03-20;60,00;4;5;1,00;Sell;Security;DE0000000001
            2025-04-01;40000,00;0,01;0;0;Buy;Crypto;BTC
            07.05.2025;1;1;0;0;Split;Security;DE0000000001
            irgendwann;1;1;0;0;Buy;Security;DE0000000001
        """.trimIndent()
        assertEquals(Format.PARQET, BrokerExport.recognize(text))
        assertTrue(Format.PARQET.ungeprueft)
        val (e, b) = accountOf(Format.PARQET, text)
        val k = e.konto
        assertEquals(2, b.ungelesen)
        assertEquals(0.0, k.cash, 1e-6)
        assertEquals(663.32, k.deposited, 1e-6)
        assertEquals(6.0, positionOrValue(e, "BSP.DE").qty, 1e-9)
        assertEquals(0.01, positionOrValue(e, "BTC-EUR").qty, 1e-12)
        assertEquals(1.32, k.transactions.single { it.type == TxType.DIVIDEND }.tax, 1e-9)
    }

    @Test(timeout = 20_000)
    fun parqetExportWithTimeCurrencyAndCash() {
        val kopf = "datetime;date;time;price;shares;amount;tax;fee;realizedgains;type;broker;isin;wkn;originalcurrency;currency;fxrate;holding;holdingname;holdingnickname;exchange;avgholdingperiod"
        val text = "$kopf\n" +
            "2025-01-02T10:15:30.000Z;2025-01-02;10:15:30;50.00;2;100.00;0;0;0;Buy;Broker;DE0000000001;;EUR;EUR;1;h1;Beispiel AG;;XETR;0\n" +
            "2025-01-03T08:00:00Z;2025-01-03;08:00:00;110.00;1;110.00;0;0;0;Buy;Broker;US0000000002;;USD;USD;1.10;h2;Beispiel Inc;;XNAS;0\n"
        assertEquals(Format.PARQET, BrokerExport.recognize(text))
        val (z, _) = BrokerExport.parseWithReport(Format.PARQET, text)
        assertEquals(java.time.Instant.parse("2025-01-02T10:15:30Z").toEpochMilli(), z.first { it.symbol == "DE0000000001" }.zeit)
        assertEquals(100.0, z.first { it.symbol == "US0000000002" }.preis!!, 1e-9)

        val bar = "date;price;shares;tax;fee;type;assetType;identifier;holding;amount\n2025-01-01;1;1000;0;0;Buy;Cash;;h9;1000\n"
        assertEquals(Format.PARQET, BrokerExport.recognize(bar))
        val (e, _) = accountOf(Format.PARQET, bar)
        assertEquals(1000.0, e.konto.cash, 1e-9)
    }

    // ------------------------------------------------------------ delimitation and robustness

    @Test(timeout = 20_000)
    fun existingFormatsStayRecognized() {
        val scalable = "date;time;status;reference;description;assetType;type;isin;shares;price;amount;fee;tax;currency\n"
        assertEquals(Format.SCALABLE, BrokerExport.recognize(scalable))
        val tr = "datetime,date,account_type,category,type,asset_class,name,symbol,shares,price,amount,fee,tax,currency\n"
        assertEquals(Format.TRADE_REPUBLIC, BrokerExport.recognize(tr))
        assertNull(BrokerExport.recognize("Datum;Betrag;Text\n01.01.2025;1;a"))
    }

    @Test(timeout = 20_000)
    fun brokenFilesDoNotCrash() {
        val koepfe = mapOf(
            Format.VORLAGE to "Datum;ISIN;Name;Typ;Transaktion;Preis;Anzahl;Gebühren;Steuern;Währung;Wechselkurs",
            Format.PARQET to "date;price;shares;tax;fee;type;assetType;identifier",
            Format.PORTFOLIO_PERFORMANCE to "Datum;Typ;Wert;Buchungswährung;Steuern;Stück;ISIN;WKN;Ticker-Symbol;Wertpapiername;Notiz",
        )
        for ((format, kopf) in koepfe) {
            assertEquals(format, BrokerExport.recognize("$kopf\n"))
            assertTrue(BrokerExport.readFrom(format, "$kopf\n").isEmpty())
            assertTrue(BrokerExport.readFrom(format, "").isEmpty())
            assertTrue(BrokerExport.readFrom(format, "kein csv \u0000 \"offen;;;").isEmpty())
            // Too short, empty and foreign rows, truncated quotation marks, text numbers
            val muell = "$kopf\n;;;\nx\n\"abc\n1;2\nNaN;Infinity;-;;;;;;;;;;;;\n31.12.2025;;;;;;\n"
            val (z, b) = BrokerExport.parseWithReport(format, muell)
            assertTrue(z.all { it.zeit > 0 })
            assertTrue(b.ungelesen >= 0)
        }
    }
}
