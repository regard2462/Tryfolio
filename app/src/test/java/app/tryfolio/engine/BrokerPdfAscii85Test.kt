package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Broker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// 0.84: PDFs mit der Filterkette ASCII85 und Flate (z. B. aus ReportLab). Die beiden Belege sind selbst erzeugt,
// im Aufbau der Commerzbank (Buchstaben mit Leerzeichen), Zahlen erfunden. Zwei Dateien auf einmal wie bei der
// Mehrfachauswahl im Dateidialog.
class BrokerPdfAscii85Test {

    private fun pdf(name: String) = listOf("src/test/resources/import/commerz/$name", "../app/src/test/resources/import/commerz/$name")
        .map { File(it) }.first { it.exists() }.readBytes()

    @Test
    fun isinAusDeutscherWkn() {
        assertEquals("DE0008404005", BrokerPdfImport.isinAusWkn("840400"))
        assertEquals("DE0007164600", BrokerPdfImport.isinAusWkn("716460"))
        assertEquals("DE000BASF111", BrokerPdfImport.isinAusWkn("BASF11"))
        assertEquals("DE000BAY0017", BrokerPdfImport.isinAusWkn("BAY001"))
        assertEquals(null, BrokerPdfImport.isinAusWkn("84040"))
        assertEquals(null, BrokerPdfImport.isinAusWkn("84-400"))
    }

    @Test
    fun zeitraumAufsteigendAuchBeiUmgekehrterDateifolge() {
        val g = BrokerPdfImport.lesenMehrere(listOf(pdf("commerz_kauf_allianz.pdf"), pdf("commerz_kauf_sap.pdf")))
        val zeilen = g.abrechnungen.map { BrokerPdfImport.zuZeile(it, mapOf("EUR" to 1.0)) }
        val e = TradeRepublicImport.vorschau(zeilen, mapOf("716460" to "SAP.DE", "840400" to "ALV.DE"), app.tryfolio.data.Account(), System.currentTimeMillis())
        assertTrue(e.von <= e.bis)
        assertEquals(LocalDate.of(2026, 11, 3), java.time.Instant.ofEpochMilli(e.von).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
    }

    @Test
    fun zweiCommerzbankBelegeMitAscii85() {
        val g = BrokerPdfImport.lesenMehrere(listOf(pdf("commerz_kauf_sap.pdf"), pdf("commerz_kauf_allianz.pdf")))
        assertEquals(0, g.nichtErkannt)
        assertEquals(2, g.abrechnungen.size)
        val sap = g.abrechnungen.first { it.isin == "716460" }
        assertEquals(Broker.COMMERZBANK, sap.broker)
        assertEquals(10.0, sap.stueck, 1e-9)
        assertEquals(10.0, sap.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2026, 11, 3), sap.datum)
        // Gesperrter Satz mit Wortluecken: "S A P   S E" wird "SAP SE"
        assertEquals("SAP SE", sap.name)
        val alv = g.abrechnungen.first { it.isin == "840400" }
        assertEquals(5.0, alv.stueck, 1e-9)
        assertEquals(8.75, alv.gebuehr, 1e-9)
        assertEquals("Allianz SE", alv.name)
    }

    @Test
    fun pdfTextLiestAscii85() {
        val zeilen = app.tryfolio.market.PdfText.zeilen(pdf("commerz_kauf_sap.pdf"))
        assertTrue(zeilen.first() == "COMMERZBANK")
        assertTrue(zeilen.any { it.startsWith("DE00 0000") && it.endsWith("EUR 2.010,00") })
        // Volle Gruppe "9jqo^" ist "Man ", der Rest "9jqo" (vier Zeichen) drei Bytes "Man"
        assertEquals("Man ", String(app.tryfolio.market.PdfText.ascii85("9jqo^~>".toByteArray())!!, Charsets.ISO_8859_1))
        assertEquals("Man", String(app.tryfolio.market.PdfText.ascii85("9jqo~>".toByteArray())!!, Charsets.ISO_8859_1))
    }
}
