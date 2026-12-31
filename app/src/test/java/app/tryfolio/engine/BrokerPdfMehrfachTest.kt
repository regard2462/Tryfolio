package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.84: PDFs with several statements (collective statements, several pages with one receipt each). All texts are self-written
// and only mimic the form of the statements.
class BrokerPdfMehrfachTest {

    private fun allOf(vararg zeilen: String) = BrokerPdfImport.parseAllStatements(zeilen.joinToString("\n"))

    // ------------------------------------------------------------------ Trade Republic

    private fun tradeRepublicReceipt(art: String, datum: String, name: String, stueck: String, kurs: String, summe: String, isin: String) = arrayOf(
        "TRADE REPUBLIC BANK GMBH", "WERTPAPIERABRECHNUNG", "ÜBERSICHT", "Market-Order $art am $datum, um 10:15 Uhr.",
        "POSITION ANZAHL KURS BETRAG", "$name $stueck Stk. $kurs EUR $summe EUR", "ISIN: $isin", "GESAMT $summe EUR",
        "ABRECHNUNG", "POSITION BETRAG", "Fremdkostenzuschlag -1,00 EUR", "GESAMT -1,00 EUR", "BUCHUNG",
    )

    @Test
    fun tradeRepublicTwoReceiptsInOneFile() {
        val r = allOf(
            *tradeRepublicReceipt("Kauf", "12.03.2024", "A AG", "10", "10,00", "100,00", "DE0001234567"),
            *tradeRepublicReceipt("Verkauf", "13.03.2024", "B AG", "5", "20,00", "100,00", "DE0007654321"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(2, r.abrechnungen.size)
        val (a, b) = r.abrechnungen
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals("DE0001234567", a.isin)
        assertEquals(10.0, a.stueck, 1e-9)
        assertEquals(100.0, a.brutto!!, 1e-9)
        assertEquals(LocalDate.of(2024, 3, 12), a.datum)
        assertEquals(Richtung.VERKAUF, b.richtung)
        assertEquals("DE0007654321", b.isin)
        assertEquals(5.0, b.stueck, 1e-9)
        assertEquals(LocalDate.of(2024, 3, 13), b.datum)
        assertEquals(1.0, b.gebuehr, 1e-9)
    }

    @Test
    fun singleReceiptStaysLikeParseText() {
        val z = tradeRepublicReceipt("Kauf", "12.03.2024", "A AG", "10", "10,00", "100,00", "DE0001234567").joinToString("\n")
        val r = BrokerPdfImport.parseAllStatements(z)
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(BrokerPdfImport.parseText(z)), r.abrechnungen)
        assertTrue(BrokerPdfImport.parseAllStatements("Nichts Brauchbares").abrechnungen.isEmpty())
        assertEquals(0, BrokerPdfImport.parseAllStatements("").nichtErkannt)
    }

    @Test
    fun unclearPartIsReportedNotGuessed() {
        // The second receipt has no amount line: it counts as not recognized, the first one stays
        val r = allOf(
            *tradeRepublicReceipt("Kauf", "12.03.2024", "A AG", "10", "10,00", "100,00", "DE0001234567"),
            "TRADE REPUBLIC BANK GMBH", "WERTPAPIERABRECHNUNG", "Market-Order Kauf am 13.03.2024, um 10:15 Uhr.",
            "POSITION ANZAHL KURS BETRAG", "B AG ? Stk.", "ISIN: DE0007654321",
        )
        assertEquals(1, r.abrechnungen.size)
        assertEquals(1, r.nichtErkannt)
        assertEquals("DE0001234567", r.abrechnungen[0].isin)
    }

    @Test
    fun parseTextStaysNullForSeveralReceipts() {
        val z = (tradeRepublicReceipt("Kauf", "12.03.2024", "A AG", "10", "10,00", "100,00", "DE0001234567") +
            tradeRepublicReceipt("Kauf", "12.03.2024", "B AG", "1", "20,00", "20,00", "DE0007654321")).joinToString("\n")
        assertNull(BrokerPdfImport.parseText(z))
        assertEquals(2, BrokerPdfImport.parseEveryStatement(z).size)
    }

    // ------------------------------------------------------------------ Scalable Capital

    private fun scalableReceipt(datum: String, art: String, name: String, stueck: String, kurs: String, betrag: String, isin: String, total: String) = arrayOf(
        "Scalable Capital GmbH", "Wertpapierabrechnung", "für Kundenauftrag", "Ausführung $datum 10:00:00 Geschäft 123",
        "Typ Wertpapier Anzahl Kurs Betrag", "$art $name $stueck Stk. $kurs EUR $betrag EUR", isin,
        "Ordergebühren +0,99 EUR", "Total $total EUR", "Der Betrag wird mit dem Verrechnungskonto DE00 (Valuta: 07.02.2025) verrechnet.",
    )

    @Test
    fun scalableTwoReceipts() {
        val r = allOf(
            *scalableReceipt("05.02.2025", "Kauf", "World ETF", "10,00", "20,50", "205,00", "IE00B4L5Y983", "205,99"),
            *scalableReceipt("06.02.2025", "Verkauf", "Anleihen ETF", "2,00", "50,00", "100,00", "IE00B3RBWM25", "99,01"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(Richtung.KAUF, Richtung.VERKAUF), r.abrechnungen.map { it.richtung })
        assertEquals(listOf("IE00B4L5Y983", "IE00B3RBWM25"), r.abrechnungen.map { it.isin })
        assertEquals(listOf(LocalDate.of(2025, 2, 5), LocalDate.of(2025, 2, 6)), r.abrechnungen.map { it.datum })
        assertTrue(r.abrechnungen.all { it.broker == Broker.SCALABLE && Math.abs(it.gebuehr - 0.99) < 1e-9 })
    }

    // ------------------------------------------------------------------ ING

    private fun ingReceipt(art: String, isin: String, stueck: String, kurs: String, tag: String, kurswert: String, endbetrag: String) = arrayOf(
        "ING-DiBa AG", "Wertpapierabrechnung $art", "ISIN (WKN) $isin (123456)", "Wertpapierbezeichnung Beispiel AG Inhaber-Aktien o.N.",
        "Nominale Stück $stueck", "Kurs EUR $kurs", "Ausführungstag / -zeit $tag um 11:43:33 Uhr", "Kurswert EUR $kurswert",
        "Provision EUR 10,00", "Endbetrag zu Ihren ${if (art == "Kauf") "Lasten" else "Gunsten"} EUR $endbetrag", "Abrechnungs-IBAN DE00",
    )

    @Test
    fun ingBuyAndSaleBackToBack() {
        val r = allOf(
            *ingReceipt("Kauf", "DE0001234567", "20,00", "50,00", "12.03.2024", "1.000,00", "1.010,00"),
            *ingReceipt("Verkauf", "DE0007654321", "10,00", "40,00", "13.03.2024", "400,00", "390,00"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(2, r.abrechnungen.size)
        assertEquals(1000.0, r.abrechnungen[0].brutto!!, 1e-9)
        assertEquals(10.0, r.abrechnungen[0].gebuehr, 1e-9)
        assertEquals(Richtung.VERKAUF, r.abrechnungen[1].richtung)
        assertEquals(LocalDate.of(2024, 3, 13), r.abrechnungen[1].datum)
    }

    // ------------------------------------------------------------------ DKB

    private fun dkbReceipt(art: String, isin: String, stueck: String, kurs: String, tag: String, kurswert: String, endbetrag: String) = arrayOf(
        "Deutsche Kreditbank AG", "Wertpapier Abrechnung $art", "Nominale Wertpapierbezeichnung ISIN (WKN)",
        "Stück $stueck BEISPIEL AG $isin (123456)", "Schlusstag/-Zeit $tag 09:04:03", "Ausführungskurs $kurs EUR Auftraggeber Max",
        "Kurswert $kurswert EUR", "Provision 10,00- EUR", "Ausmachender Betrag $endbetrag EUR",
    )

    @Test
    fun dkbTwoSales() {
        val r = allOf(
            *dkbReceipt("Verkauf", "DE0001234567", "20", "50,00", "12.03.2024", "1.000,00", "990,00"),
            *dkbReceipt("Verkauf", "DE0007654321", "10", "40,00", "13.03.2024", "400,00", "390,00"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf("DE0001234567", "DE0007654321"), r.abrechnungen.map { it.isin })
        assertEquals(listOf(20.0, 10.0), r.abrechnungen.map { it.stueck })
    }

    // ------------------------------------------------------------------ Comdirect

    private fun comdirectReceipt(datum: String, art: String, isin: String, stueck: String, kurs: String, wert: String, endbetrag: String) = arrayOf(
        "comdirect bank AG", "ABRECHNUNG VOM $datum", "Wertpapier$art", "Geschäftstag : $datum Ausführungsplatz : XETRA",
        "Wertpapier-Bezeichnung WPKNR/ISIN", "Beispiel AG A12345", "Inhaber-Aktien o.N. $isin",
        "Handelszeit Nennwert Zum Kurs von Kurswert", "11:03 St. $stueck EUR $kurs EUR $wert",
        "Eigene Entgelte", "Summe Entgelte : EUR 9,90", "IBAN Valuta Zu Ihren Lasten vor Steuern", "DE00 EUR 18.03.2024 EUR $endbetrag",
        "Verwahrungs-Art: GIROSAMMELDEPOT",
    )

    @Test
    fun comdirectTwoReceipts() {
        val r = allOf(
            *comdirectReceipt("15.03.2024", "kauf", "DE0001234567", "100", "10,00", "1.000,00", "1.009,90"),
            *comdirectReceipt("18.03.2024", "verkauf", "DE0007654321", "50", "20,00", "1.000,00", "990,10"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(Richtung.KAUF, Richtung.VERKAUF), r.abrechnungen.map { it.richtung })
        assertEquals(listOf(100.0, 50.0), r.abrechnungen.map { it.stueck })
    }

    // ------------------------------------------------------------------ Consorsbank

    private fun consorsbankReceipt(art: String, isin: String, tag: String, stueck: String, kurs: String, kurswert: String, endbetrag: String) = arrayOf(
        "Consorsbank", "WERTPAPIERABRECHNUNG", "$art AM $tag UM 10:00:00 TRADEGATE NR. 1.001",
        "Wertpapier WKN ISIN", "BEISPIEL AG A12345 $isin", "Einheit Umsatz", "ST $stueck",
        "Kurs $kurs EUR P.ST. NETTO", "Kurswert EUR $kurswert", "Provision EUR 4,95", "Wert 12.04.2024 EUR $endbetrag",
    )

    @Test
    fun consorsbankTwoReceiptsWithSameHeader() {
        val r = allOf(
            *consorsbankReceipt("KAUF", "DE0001234567", "10.04.2024", "10,00000", "20,500000", "205,00", "209,95"),
            *consorsbankReceipt("VERKAUF", "DE0007654321", "11.04.2024", "5,00000", "30,000000", "150,00", "145,05"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(Richtung.KAUF, Richtung.VERKAUF), r.abrechnungen.map { it.richtung })
        assertEquals(listOf(LocalDate.of(2024, 4, 10), LocalDate.of(2024, 4, 11)), r.abrechnungen.map { it.datum })
    }

    // ------------------------------------------------------------------ Flatex collective statement

    private fun flatexReceipt(nr: String, art: String, name: String, isin: String, menge: String, tag: String, kurs: String, kurswert: String, endbetrag: String) = arrayOf(
        "Nr.$nr $art $name ($isin/A12345)",
        "Ordervolumen : $menge St. Handelsplatz : Tradegate", "davon ausgef.: $menge St. Schlusstag : $tag, 12:50 Uhr",
        "Kurs : $kurs EUR Kurswert : $kurswert EUR", "Devisenkurs : Provision : 3,90 EUR", "Eigene Spesen : 1,00 EUR",
        "*Fremde Spesen : 1,00 EUR", "**Einbeh. Steuer : 0,00 EUR", "Valuta : 30.01.2014 Endbetrag : $endbetrag EUR",
    )

    @Test
    fun flatexBatchStatementWithThreeBlocksOverTwoPages() {
        val r = allOf(
            "flatex Bank AG", "Sammelabrechnung (Wertpapierkauf/-verkauf)", "Ihre Depotnummer: 1",
            *flatexReceipt("111/1", "Kauf", "A AG", "DE0001234567", "150,00", "28.01.2014", "39,2480", "5.887,20", "-5.893,10"),
            "Seite 1/2", "BLZ 101 308 00 / BIC: BIWBDE33XXX", "2000000375833380",
            *flatexReceipt("222/1", "Kauf", "B AG", "DE0007654321", "100,00", "28.01.2014", "59,4890", "5.948,90", "-5.954,80"),
            *flatexReceipt("222/1", "Verkauf", "B AG", "DE0007654321", "100,00", "29.01.2014", "60,0000", "6.000,00", "5.994,10"),
            "Die Verrechnung der Endbeträge erfolgt über Ihr Konto Nr.: 1", "Seite 2/2",
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(3, r.abrechnungen.size)
        assertEquals(listOf(Richtung.KAUF, Richtung.KAUF, Richtung.VERKAUF), r.abrechnungen.map { it.richtung })
        assertEquals(listOf(150.0, 100.0, 100.0), r.abrechnungen.map { it.stueck })
        assertEquals(listOf(5887.20, 5948.90, 6000.0), r.abrechnungen.map { it.brutto!! })
        assertEquals(LocalDate.of(2014, 1, 29), r.abrechnungen[2].datum)
        assertEquals(5.9, r.abrechnungen[0].gebuehr, 1e-9)
    }

    @Test
    fun flatexTwoIdenticalPartialFillsStayTwo() {
        val b = flatexReceipt("333/1", "Kauf", "A AG", "DE0001234567", "10,00", "28.01.2014", "10,0000", "100,00", "-105,90")
        val r = allOf("flatex Bank AG", *b, *b)
        assertEquals(2, r.abrechnungen.size)
        assertEquals(r.abrechnungen[0], r.abrechnungen[1])
    }

    // ------------------------------------------------------------------ DAB, onvista, Smartbroker (layout "Gattungsbezeichnung")

    private fun stockCategory(art: String, verb: String, name: String, isin: String, stueck: String, kurs: String, tag: String, kurswert: String, betrag: String) = arrayOf(
        "BELEGDRUCK=J", "Wertpapierabrechnung $art Kommissionsgeschäft", "Wir haben für Sie $verb", "Gattungsbezeichnung ISIN",
        "$name $isin", "Nominal Kurs", "STK $stueck EUR $kurs", "Handelstag $tag Kurswert EUR $kurswert-", "Handelszeit 09:15*",
        "Orderprovision EUR 5,00-", "Wert Konto-Nr. Betrag zu Ihren ${if (art == "Kauf") "Lasten" else "Gunsten"}", "06.05.2024 123456 EUR $betrag",
        "Es folgt Seite 2",
    )

    @Test
    fun onvistaBuyAndSaleWithFollowingPage() {
        val r = allOf(
            "onvista bank",
            *stockCategory("Kauf", "gekauft", "Beispiel Fonds Inhaber-Anteile", "LU0000000001", "2,0000", "30,0000", "04.05.2024", "60,00", "65,00"),
            "Jahressteuerbescheinigung folgt", "Wir werden in Ihrem Depot wie angegeben buchen.",
            *stockCategory("Verkauf", "verkauft", "Beispiel Zertifikat", "DE000GD8RHG7", "200,000", "2,6230", "10.05.2024", "524,60", "519,60"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(2, r.abrechnungen.size)
        assertTrue(r.abrechnungen.all { it.broker == Broker.ONVISTA })
        assertEquals(listOf(Richtung.KAUF, Richtung.VERKAUF), r.abrechnungen.map { it.richtung })
        assertEquals(listOf("LU0000000001", "DE000GD8RHG7"), r.abrechnungen.map { it.isin })
        assertEquals(524.6, r.abrechnungen[1].brutto!!, 1e-9)
        assertEquals(5.0, r.abrechnungen[1].gebuehr, 1e-9)
    }

    // ------------------------------------------------------------------ Baader Bank

    private fun baaderReceipt(art: String, isin: String, stueck: String, kurs: String, kurswert: String, tag: String, endbetrag: String) = arrayOf(
        "Baader Bank AG", "Wertpapierabrechnung: $art", "Nominale ISIN: $isin WKN: A1B2C3 Kurs",
        "STK $stueck Beispiel ETF EUR $kurs", "Kurswert EUR $kurswert", "Provision EUR 0,21",
        "Zu Lasten Konto 123 Valuta: 22.03.2024 EUR $endbetrag", "Details zur Ausführung:", "Handelsdatum Handelsuhrzeit", "$tag 15:31:10:00",
    )

    @Test
    fun baaderBankTwoReceipts() {
        val r = allOf(
            *baaderReceipt("Kauf", "IE0000000002", "2", "104,37", "208,74", "20.03.2024", "208,95"),
            *baaderReceipt("Kauf", "IE0000000003", "3", "10,00", "30,00", "21.03.2024", "30,21"),
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf("IE0000000002", "IE0000000003"), r.abrechnungen.map { it.isin })
        assertEquals(listOf(2.0, 3.0), r.abrechnungen.map { it.stueck })
    }

    @Test
    fun repeatedTitleWithoutSecuritySplitsNoReceipt() {
        // Second title on the following page of the same receipt: one receipt, no error
        val einzeln = baaderReceipt("Kauf", "IE0000000002", "2", "104,37", "208,74", "20.03.2024", "208,95")
        val r = allOf(*einzeln.sliceArray(0..3), "Wertpapierabrechnung: Kauf", *einzeln.sliceArray(4 until einzeln.size))
        assertEquals(0, r.nichtErkannt)
        assertEquals(1, r.abrechnungen.size)
        assertEquals(208.74, r.abrechnungen[0].brutto!!, 1e-9)
    }

    // ------------------------------------------------------------------ Safeguarding

    @Test
    fun dividendInSameTextIsNotParsedAsReceipt() {
        // Without a receipt header no hit, no matter how often Dividende occurs
        val r = allOf("Trade Republic", "DIVIDENDE", "Beispiel AG 12 Stk. 0,50 EUR 6,00 EUR", "DIVIDENDE", "ISIN: DE0001234567")
        assertTrue(r.abrechnungen.isEmpty())
        assertEquals(0, r.nichtErkannt)
    }

    // ------------------------------------------------------------------ Several files

    // The files here are texts as bytes; parseMultiplePdfs gets the text reader instead of the PDF text extraction
    private fun multiStockLine(vararg dateien: Array<String>) =
        BrokerPdfImport.parseMultiplePdfs(dateien.map { it.joinToString("\n").toByteArray() }) { BrokerPdfImport.parseAllStatements(it.decodeToString()) }

    @Test
    fun severalFilesAreMerged() {
        val r = multiStockLine(
            tradeRepublicReceipt("Kauf", "12.03.2024", "A AG", "10", "10,00", "100,00", "DE0001234567"),
            tradeRepublicReceipt("Verkauf", "13.03.2024", "B AG", "5", "20,00", "100,00", "DE0007654321"),
            arrayOf("Nichts Brauchbares"),
        )
        assertEquals(listOf("DE0001234567", "DE0007654321"), r.abrechnungen.map { it.isin })
        assertEquals(1, r.nichtErkannt)
    }

    @Test
    fun sameFileTwiceCountsOnce() {
        val beleg = tradeRepublicReceipt("Kauf", "12.03.2024", "A AG", "10", "10,00", "100,00", "DE0001234567")
        val r = multiStockLine(beleg, beleg)
        assertEquals(1, r.abrechnungen.size)
        assertEquals(0, r.nichtErkannt)
    }

    @Test
    fun fileWithoutReceiptStaysWithoutMessage() {
        val r = multiStockLine(arrayOf("Nichts Brauchbares"))
        assertTrue(r.abrechnungen.isEmpty())
        assertEquals(0, r.nichtErkannt)
    }
}
