package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Broker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// 0.84: PDFs with the filter chain ASCII85 and Flate (e.g. from ReportLab). The two receipts are self-generated,
// structured like Commerzbank's (letters with spaces), numbers invented. Two files at once as with the
// multiple selection in the file dialog.
class BrokerPdfAscii85Test {

    private fun pdf(name: String) = listOf("src/test/resources/import/commerz/$name", "../app/src/test/resources/import/commerz/$name")
        .map { File(it) }.first { it.exists() }.readBytes()

    @Test
    fun isinFromGermanWkn() {
        assertEquals("DE0008404005", BrokerPdfImport.isinFromWkn("840400"))
        assertEquals("DE0007164600", BrokerPdfImport.isinFromWkn("716460"))
        assertEquals("DE000BASF111", BrokerPdfImport.isinFromWkn("BASF11"))
        assertEquals("DE000BAY0017", BrokerPdfImport.isinFromWkn("BAY001"))
        assertEquals(null, BrokerPdfImport.isinFromWkn("84040"))
        assertEquals(null, BrokerPdfImport.isinFromWkn("84-400"))
    }

    @Test
    fun periodAscendingEvenWithReversedFileOrder() {
        val g = BrokerPdfImport.parseMultiplePdfs(listOf(pdf("commerz_kauf_allianz.pdf"), pdf("commerz_kauf_sap.pdf")))
        val zeilen = g.abrechnungen.map { BrokerPdfImport.toImportRow(it, mapOf("EUR" to 1.0)) }
        val e = TradeRepublicImport.previewOf(zeilen, mapOf("716460" to "SAP.DE", "840400" to "ALV.DE"), app.tryfolio.data.Account(), System.currentTimeMillis())
        assertTrue(e.von <= e.bis)
        assertEquals(LocalDate.of(2026, 11, 3), java.time.Instant.ofEpochMilli(e.von).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
    }

    @Test
    fun twoCommerzbankReceiptsWithAscii85() {
        val g = BrokerPdfImport.parseMultiplePdfs(listOf(pdf("commerz_kauf_sap.pdf"), pdf("commerz_kauf_allianz.pdf")))
        assertEquals(0, g.nichtErkannt)
        assertEquals(2, g.abrechnungen.size)
        val sap = g.abrechnungen.first { it.isin == "716460" }
        assertEquals(Broker.COMMERZBANK, sap.broker)
        assertEquals(10.0, sap.stueck, 1e-9)
        assertEquals(10.0, sap.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2026, 11, 3), sap.datum)
        // Spaced-out type with word gaps: "S A P   S E" becomes "SAP SE"
        assertEquals("SAP SE", sap.name)
        val alv = g.abrechnungen.first { it.isin == "840400" }
        assertEquals(5.0, alv.stueck, 1e-9)
        assertEquals(8.75, alv.gebuehr, 1e-9)
        assertEquals("Allianz SE", alv.name)
    }

    @Test
    fun pdfTextReadsAscii85() {
        val zeilen = app.tryfolio.market.PdfText.linesFor(pdf("commerz_kauf_sap.pdf"))
        assertTrue(zeilen.first() == "COMMERZBANK")
        assertTrue(zeilen.any { it.startsWith("DE00 0000") && it.endsWith("EUR 2.010,00") })
        // Full group "9jqo^" is "Man ", the remainder "9jqo" (four characters) three bytes "Man"
        assertEquals("Man ", String(app.tryfolio.market.PdfText.ascii85("9jqo^~>".toByteArray())!!, Charsets.ISO_8859_1))
        assertEquals("Man", String(app.tryfolio.market.PdfText.ascii85("9jqo~>".toByteArray())!!, Charsets.ISO_8859_1))
    }
}
