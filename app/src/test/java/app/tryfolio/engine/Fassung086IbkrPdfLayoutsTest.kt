package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Interactive Brokers PDF in the layouts of the Activity Statements (header row before or after the row of the asset class, cells on
// separate lines) and of the Trade Confirmation. All values invented.
class Fassung086IbkrPdfLayoutsTest {

    private val kopf = """
        Interactive Brokers LLC
        Activity Statement
    """.trimIndent()

    @Test
    fun headerBeforeAssetClassAndCodeCaCancelsCounterLine() {
        val text = kopf + "\n" + """
            Trades
            Symbol Date/Time Quantity T. Price C. Price Proceeds Comm/Fee Basis Realized P/L MTM P/L Code
            Stocks
            USD
            ABCD 2026-10-05, 10:14:07 200 12.5000 12.8000 -2,500.00 -1.00 2,501.00 0.00 60.00 O;P
            Total ABCD 200 -2,500.00 -1.00 2,501.00 0.00 60.00
            WXYZ 2026-10-06, 19:07:30 -0.50 40.0000 40.2000 20.00 0.00 -20.00 0.00 0.10 O
            WXYZ 2026-10-06, 19:07:30 0.50 40.0000 40.3000 -20.00 0.00 20.00 0.00 0.05 Ca
            WXYZ 2026-10-06, 19:07:30 -0.50 39.9000 40.3000 19.95 0.00 -25.00 -5.05 -0.20 C
            Total WXYZ -0.50 19.95 0.00 -25.00 -5.05 0.00
            Symbol Date/Time Quantity T. Price C. Price Proceeds Comm/Fee Basis Realized P/L MTM P/L Code
            Equity and Index Options
            USD
            ABCD 16JAN27 20.0 C 2026-10-07, 10:21:00 2 1.0000 1.1000 -200.00 -1.20 201.20 0.00 20.00 O
            Open Positions
            Symbol Quantity Mult Cost Price Cost Basis Close Price Value Unrealized P/L Code
            Stocks
            ABCD 200 1 12.5050 2,501.00 13.0000 2,600.00 99.00
        """.trimIndent()
        val g = BrokerPdfImport.parseAllStatements(text)
        assertEquals(0, g.nichtErkannt)
        assertEquals(2, g.abrechnungen.size)
        val kauf = g.abrechnungen[0]
        assertEquals(Broker.INTERACTIVE_BROKERS, kauf.broker)
        assertEquals(Richtung.KAUF, kauf.richtung)
        assertEquals("ABCD", kauf.isin)
        assertEquals(200.0, kauf.stueck, 1e-9)
        assertEquals(12.5, kauf.kurs, 1e-9)
        assertEquals("USD", kauf.waehrung)
        assertEquals(1.0, kauf.gebuehrFremd["USD"] ?: 0.0, 1e-9)
        assertEquals(LocalDate.of(2026, 10, 5), kauf.datum)
        val verkauf = g.abrechnungen[1]
        assertEquals(Richtung.VERKAUF, verkauf.richtung)
        assertEquals(0.5, verkauf.stueck, 1e-9)
        assertEquals(39.9, verkauf.kurs, 1e-9)
    }

    @Test
    fun cellsOnOwnLinesWithSplitDateAndTablesWithoutTrades() {
        val text = kopf + "\n" + """
            Transactions ( October 01, 2026 - October 31, 2026 )
            Account
            ID
            Symbol
            Date/
            Time
            Exchange Quantity T. Price T. Amount Comm/Tax Basis FIFO P/L Code
            Stocks
            EUR
            U1234567 ABCD
            2026-10-
            08,
            11:22:33
            -
            150 31.4000 4,710.00 -1.40 4,711.40 0.00 O
            U1234567 ABCD
            2026-10-
            09,
            16:44:10
            -
            -80 31.9000 -2,552.00 -1.50 -2,550.50 0.00 C
            Total ( ABCD )
            70
            -2.90 -2.90
            0.00 0.00
            Total in EUR
            -2.90 -2.90
        """.trimIndent()
        val g = BrokerPdfImport.parseAllStatements(text)
        assertEquals(0, g.nichtErkannt)
        assertEquals(2, g.abrechnungen.size)
        val kauf = g.abrechnungen[0]
        assertEquals("ABCD", kauf.isin)
        assertEquals(Richtung.KAUF, kauf.richtung)
        assertEquals(150.0, kauf.stueck, 1e-9)
        assertEquals(31.4, kauf.kurs, 1e-9)
        assertEquals(1.4, kauf.gebuehr, 1e-9)
        assertEquals("EUR", kauf.waehrung)
        assertEquals(LocalDate.of(2026, 10, 8), kauf.datum)
        val verkauf = g.abrechnungen[1]
        assertEquals(Richtung.VERKAUF, verkauf.richtung)
        assertEquals(80.0, verkauf.stueck, 1e-9)
        assertEquals(LocalDate.of(2026, 10, 9), verkauf.datum)
    }

    @Test
    fun tradeConfirmationCountsOnlyTotalLinePerOrder() {
        val text = """
            Trade Confirmation Report
            October 12, 2026
            Interactive Brokers LLC
            Trades
            Acct ID Symbol Trade Date/Time Settle Date Exchange Type Quantity Price Proceeds Comm Fee Code
            Stocks
            USD
            U1234567 ABCD 2026-10-09, 15:03:12 2026-10-13 - SELL -240 77.5000 18,600.00 -1.90 0.00 P
            U1234567 ABCD 2026-10-09, 15:03:12 2026-10-13 ARCA SELL -90 77.4000 6,966.00 -0.70 0.00 P
            U1234567 ABCD 2026-10-09, 15:03:12 2026-10-13 DARK SELL -150 77.5600 11,634.00 -1.20 0.00 P
            Total ABCD (Sold) -240 77.5000 18,600.00 -1.90 0.00
            U1234567 WXYZ 2026-10-09, 15:05:40 2026-10-13 - BUY 50 18.0000 -900.00 -1.00 0.10
            U1234567 WXYZ 2026-10-09, 15:05:40 2026-10-13 IEX BUY 50 18.0000 -900.00 -1.00 0.10
            Total WXYZ (Bought) 50 18.0000 -900.00 -1.00 0.10
            Total 17,700.00 -2.90 0.10
        """.trimIndent()
        assertEquals(Broker.INTERACTIVE_BROKERS, BrokerPdfImport.detectBroker(text))
        val g = BrokerPdfImport.parseAllStatements(text)
        assertEquals(0, g.nichtErkannt)
        assertEquals(2, g.abrechnungen.size)
        val verkauf = g.abrechnungen[0]
        assertEquals(Richtung.VERKAUF, verkauf.richtung)
        assertEquals(240.0, verkauf.stueck, 1e-9)
        assertEquals(77.5, verkauf.kurs, 1e-9)
        assertEquals(1.9, verkauf.gebuehrFremd["USD"] ?: 0.0, 1e-9)
        assertEquals(LocalDate.of(2026, 10, 9), verkauf.datum)
        val kauf = g.abrechnungen[1]
        assertEquals(Richtung.KAUF, kauf.richtung)
        assertEquals(50.0, kauf.stueck, 1e-9)
        assertEquals(1.1, kauf.gebuehrFremd["USD"] ?: 0.0, 1e-9)
    }

    @Test
    fun statementWithExchangeColumnCountsTotalNotPartialFills() {
        val text = kopf + "\n" + """
            Trades
            Symbol Date/Time Exchange Quantity T. Price C. Price Proceeds Comm/Fee Basis Realized P/L MTM P/L Code
            Stocks
            USD
            ABCD 2026-10-18, 12:09:18 - -20 38.0000 38.5000 760.00 -0.11 -760.00 0.00 10.00 O
            ABCD 2026-10-18, 12:09:18 ARCA -2 38.0000 38.5000 76.00 -0.01 -76.00 0.00 1.00 O
            ABCD 2026-10-18, 12:09:23 BATS -1 38.0000 38.5000 38.00 0.00 -38.00 0.00 0.50 O
            ABCD 2026-10-18, 12:10:57 ARCA -17 38.0000 38.5000 646.00 -0.09 -646.00 0.00 8.50 O
            ABCD 2026-10-19, 12:30:05 ARCA -100 38.2000 38.5000 3,820.00 -0.30 -3,800.00 0.00 30.00 O
            Total ABCD -120 4,584.00 -0.51 -4,560.00 0.00 40.00
            Generated: 2026-10-22, 21:56:45 EDT
        """.trimIndent()
        val g = BrokerPdfImport.parseAllStatements(text)
        assertEquals(0, g.nichtErkannt)
        assertEquals(2, g.abrechnungen.size)
        assertEquals(20.0, g.abrechnungen[0].stueck, 1e-9)
        assertEquals(100.0, g.abrechnungen[1].stueck, 1e-9)
        assertEquals(LocalDate.of(2026, 10, 19), g.abrechnungen[1].datum)
    }

    @Test
    fun otherBrokerWordsInIbkrReceiptDoNotChangeDetection() {
        val text = kopf + "\n" + """
            Financial Instrument Information
            Symbol Description Conid Security ID Multiplier Code
            Stocks
            ABCD EXAMPLE HOLDING ING 123456 US0000000000 1
            Trades
            Symbol Date/Time Quantity T. Price C. Price Proceeds Comm/Fee Basis Realized P/L MTM P/L Code
            Stocks
            USD
            ABCD 2026-10-05, 09:50:36 10 11.0000 11.0000 -110.00 -1.00 111.00 0.00 0.00 O
        """.trimIndent()
        assertEquals(Broker.INTERACTIVE_BROKERS, BrokerPdfImport.detectBroker(text))
        val g = BrokerPdfImport.parseAllStatements(text)
        assertEquals(1, g.abrechnungen.size)
        assertEquals("US0000000000", g.abrechnungen[0].isin)
        assertTrue(g.nichtErkannt == 0)
    }
}
