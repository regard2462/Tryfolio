package app.tryfolio.engine

import app.tryfolio.engine.BrokerExport.Format
import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// 0.84: Postbank, Deutsche Bank and Kraken. All texts are self-written and only mimic the form of the receipts.
class BrokerPdfWeitereTest {

    private fun lies(vararg zeilen: String) = BrokerPdfImport.parseText(zeilen.joinToString("\n"))

    private fun postbankReceiptFixture(art: String, isin: String, stueck: String, kurs: String, tag: String, kurswert: String, endbetrag: String) = arrayOf(
        "Postbank Köln  51222 Köln", "Wertpapier Abrechnung $art", "Nominale Wertpapierbezeichnung ISIN (WKN)",
        "Stück $stueck BEISPIEL ETF $isin (A1XB5U)", "Schlusstag/-Zeit $tag 08:00:04 Auftragserteilung/ -ort Online-Banking",
        "Ausführungskurs $kurs EUR", "Kurswert $kurswert EUR", "Provision 9,95- EUR", "Ausmachender Betrag $endbetrag EUR",
    )

    @Test
    fun postbankUsesDkbLayout() {
        val a = lies(*postbankReceiptFixture("Kauf", "IE0000000001", "10", "50,00", "04.02.2020", "500,00-", "509,95-"))!!
        assertEquals(Broker.POSTBANK, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals(10.0, a.stueck, 1e-9)
        assertEquals(500.0, a.brutto!!, 1e-9)
        assertEquals(9.95, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2020, 2, 4), a.datum)
    }

    @Test
    fun postbankTwoReceiptsInOneFile() {
        val r = BrokerPdfImport.parseAllStatements(
            (postbankReceiptFixture("Kauf", "IE0000000001", "10", "50,00", "04.02.2020", "500,00-", "509,95-") +
                postbankReceiptFixture("Verkauf", "IE0000000002", "4", "25,00", "05.02.2020", "100,00", "90,05")).joinToString("\n"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(Richtung.KAUF, Richtung.VERKAUF), r.abrechnungen.map { it.richtung })
        assertEquals(listOf(Broker.POSTBANK, Broker.POSTBANK), r.abrechnungen.map { it.broker })
    }

    private fun db(art: String, stueck: String, kurs: String, kurswert: String, posten: List<String>, buchung: String, betrag: String) = arrayOf(
        "Deutsche Bank Privat- und Geschäftskunden AG", "7. April 2015", "Abrechnung: $art von Wertpapieren", "Depotinhaber: Max Mustermann",
        "Filialnummer Depotnummer Wertpapierbezeichnung Seite", "123 1234567 00 BEISPIEL SE", "WKN BSP111 Nominal ST $stueck",
        "ISIN DE0001234567 Kurs EUR $kurs", "Verwahrart Girosammeldepot", "Belegnummer 1 / 2 Schlusstag/-zeit MEZ 02.04.2015 / 09:04",
        "Abrechnung Währung Betrag", "Kurswert EUR $kurswert", *posten.toTypedArray(), buchung,
        "Buchung auf Kontonummer 1234567 40 mit Wertstellung 08.04.2015 EUR $betrag",
    )

    @Test
    fun deutscheBankBuyWithExchangeCosts() {
        val a = lies(*db("Kauf", "19", "35,00", "665,00", listOf("Provision EUR 7,90", "Weitere Provision der Bank bei der börslichen Orderausführung EUR 2,00", "Börsenkosten EUR 0,60"), "Belastung", "675,50"))!!
        assertEquals(Broker.DEUTSCHE_BANK, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals(19.0, a.stueck, 1e-9)
        assertEquals(665.0, a.brutto!!, 1e-9)
        assertEquals(10.5, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2015, 4, 2), a.datum)
    }

    @Test
    fun deutscheBankSaleWithTaxes() {
        val a = lies(
            *db(
                "Verkauf", "61", "36,31", "2.214,91",
                listOf("Provision EUR -7,90", "Kapitalertragsteuer EUR -122,94", "Solidaritätszuschlag auf Kapitalertragsteuer EUR -6,76"),
                "Gutschrift", "2.077,31",
            ),
        )!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(7.9, a.gebuehr, 1e-9)
        assertEquals(129.7, a.steuer, 1e-9)
    }

    @Test
    fun deutscheBankWithWrongTotalIsNotParsed() {
        // The booking amount does not match market value and items: rather nothing than wrong values
        assertNull(lies(*db("Kauf", "19", "35,00", "665,00", listOf("Provision EUR 7,90"), "Belastung", "700,00")))
        // unknown item with foreign currency
        assertNull(lies(*db("Kauf", "19", "35,00", "665,00", listOf("Devisenkurs 1,1"), "Belastung", "665,00")))
    }

    @Test
    fun deutscheBankTwoReceiptsInOneFile() {
        val ein = db("Kauf", "19", "35,00", "665,00", listOf("Provision EUR 7,90"), "Belastung", "672,90")
        val zwei = db("Verkauf", "5", "40,00", "200,00", listOf("Provision EUR -7,90"), "Gutschrift", "192,10")
        val r = BrokerPdfImport.parseAllStatements((ein + zwei).joinToString("\n"))
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(Richtung.KAUF, Richtung.VERKAUF), r.abrechnungen.map { it.richtung })
        assertNotNull(r.abrechnungen[1].brutto)
        assertEquals(200.0, r.abrechnungen[1].brutto!!, 1e-9)
    }

    // ------------------------------------------------------------------ Kraken (trade history)

    private val krakenKopf = "\"txid\",\"ordertxid\",\"pair\",\"time\",\"type\",\"ordertype\",\"price\",\"cost\",\"fee\",\"vol\",\"margin\",\"misc\",\"ledgers\""

    @Test
    fun krakenTradeHistoryBuyAndSaleAgainstEuro() {
        val text = listOf(
            krakenKopf,
            "\"T1\",\"O1\",\"XXBTZEUR\",\"2021-03-01 12:00:00.1234\",\"buy\",\"limit\",\"40000.0\",\"400.0\",\"1.04\",\"0.01\",\"0.0\",\"\",\"L1\"",
            "\"T2\",\"O2\",\"ETHEUR\",\"2021-03-02 10:00:00.0000\",\"sell\",\"market\",\"1500.0\",\"150.0\",\"0.39\",\"0.1\",\"0.0\",\"\",\"L2\"",
            "\"T3\",\"O3\",\"XBTUSD\",\"2021-03-03 10:00:00.0000\",\"buy\",\"market\",\"50000.0\",\"500.0\",\"1.3\",\"0.01\",\"0.0\",\"\",\"L3\"",
        ).joinToString("\n")
        assertEquals(Format.KRAKEN, BrokerExport.recognize(text))
        val (z, b) = BrokerExport.parseWithReport(Format.KRAKEN, text)
        val trades = z.filter { it.typ == "BUY" || it.typ == "SELL" }
        assertEquals(listOf("BTC", "ETH"), trades.map { it.symbol })
        assertEquals(0.01, trades[0].stueck!!, 1e-12)
        assertEquals(-400.0, trades[0].betrag, 1e-9)
        assertEquals(-1.04, trades[0].gebuehr, 1e-9)
        assertEquals(-0.1, trades[1].stueck!!, 1e-12)
        assertEquals(150.0, trades[1].betrag, 1e-9)
        // the USD pair stays unread and is reported
        assertEquals(1, b.ungelesen)
    }

    @Test
    fun krakenBaseFromPair() {
        assertEquals("BTC", BrokerExport.krakenBase("XXBTZEUR"))
        assertEquals("ETH", BrokerExport.krakenBase("XETHZEUR"))
        assertEquals("DOGE", BrokerExport.krakenBase("XDGEUR"))
        assertEquals("ADA", BrokerExport.krakenBase("ADAEUR"))
        assertNull(BrokerExport.krakenBase("XXBTZUSD"))
        assertNull(BrokerExport.krakenBase("EUR"))
    }
}
