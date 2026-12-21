package app.tryfolio.engine

import app.tryfolio.market.Kongress
import app.tryfolio.market.PdfText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Reading filings of the US House of Representatives. The test files are real, public transaction reports
// from the year 2026 (encrypted PDFs with a text layer) and an excerpt of the annual index.
class KongressTest {

    private fun fileOf(name: String) = javaClass.classLoader!!.getResourceAsStream("kongress/$name")!!.readBytes()
    private fun dayOf(s: String) = LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun tradesOf(doc: String) = Kongress.tradesOf(PdfText.linesFor(fileOf("$doc.pdf")))

    @Test
    fun readsEncryptedReportText() {
        val z = PdfText.linesFor(fileOf("20034836.pdf"))
        assertTrue(z.contains("Hon. Nancy Pelosi"))
        assertTrue(z.any { it.startsWith("Filing ID #20034836") })
        // Scanned paper filing: no text, no trades
        assertTrue(PdfText.linesFor(fileOf("9115809.pdf")).isEmpty())
        assertTrue(tradesOf("9115809").isEmpty())
        // Broken data does not throw
        assertTrue(PdfText.linesFor(ByteArray(100) { it.toByte() }).isEmpty())
    }

    @Test
    fun parsesOptionsSpouseAndRanges() {
        val g = tradesOf("20034836")
        assertEquals(2, g.size)
        val intel = g[0]
        assertEquals("INTC", intel.kuerzel)
        assertEquals("Intel Corporation - Common Stock", intel.wert)
        assertEquals("OP", intel.typ)
        assertEquals("SP", intel.inhaber)
        assertEquals(Kongress.Art.KAUF, intel.art)
        assertEquals(dayOf("2026-05-29"), intel.datum)
        assertEquals(1_000_001L, intel.von)
        assertEquals(5_000_000L, intel.bis)
        assertEquals("UBER", g[1].kuerzel)
        assertEquals(500_001L, g[1].von)
    }

    @Test
    fun parsesSalesJointAccountsAndLongReports() {
        val hern = tradesOf("20033829").single()
        assertEquals("UNH", hern.kuerzel)
        assertEquals("JT", hern.inhaber)
        assertEquals(Kongress.Art.VERKAUF, hern.art)
        assertEquals(dayOf("2025-12-23"), hern.datum)
        assertEquals(dayOf("2025-12-24"), hern.gemeldet)
        // Three pages, stocks, options, partial sales and an exchange with a cent amount
        val pelosi = tradesOf("20033725")
        assertEquals(18, pelosi.size)
        assertTrue(pelosi.any { it.kuerzel == "GOOGL" && it.typ == "OP" && it.art == Kongress.Art.KAUF })
        assertTrue(pelosi.any { it.kuerzel == "AAPL" && it.verkauf && it.von == 5_000_001L })
        assertEquals(15L, pelosi.first { it.kuerzel == "VSNT" }.von)
        // Row split across a page break: type, dates and start of amount before the page header, ticker after it
        val tempus = pelosi.first { it.kuerzel == "TEM" }
        assertEquals("Tempus AI, Inc. - Class A Common Stock", tempus.wert)
        assertEquals(Kongress.Art.KAUF, tempus.art)
        assertEquals(50_001L, tempus.von)
        assertEquals(100_000L, tempus.bis)
        // Sub-accounts without owner code (trust); snippets of the sub-account row do not belong to the name
        val taylor = tradesOf("20033845")
        assertEquals(9, taylor.size)
        assertTrue(taylor.all { it.inhaber.isEmpty() && !it.wert.contains("Taylor") })
        assertEquals("International Business Machines Corporation Common Stock", taylor.first { it.kuerzel == "IBM" }.wert)
        // Depositary receipts and long names over three lines
        val gott = tradesOf("20033756")
        assertTrue(gott.any { it.kuerzel == "SE" && it.wert.startsWith("Sea Limited American Depositary Shares") })
        assertTrue(tradesOf("20033830").all { it.art == Kongress.Art.TAUSCH })
    }

    @Test
    fun readsShortNameLinesAndDatesInBondNames() {
        // Rows as from PdfText: cells as whole lines, extra information in justified text as snippets
        val kopf = listOf("Filing ID #20099999", "ID", "Owner", "Asset", "Cap", ".", "G", "ai", "n", "s >", "$", "2", "0", "0", "?")
        val schnipsel = listOf("F", "S", ":", "N", "ew", "S", "O", ":", "Ex", "a", "m", "p", "le", "T", "ru", "st")
        // Name with a short last line („Bonds“), without owner code; before it, snippets of the previous trade
        val kurz = Kongress.tradesOf(
            kopf +
                listOf("Lakeview Water District Revenue", "Bonds", "[GS]", "S", "09/29/2026", "10/09/2026", "$100,001 -", "$250,000") +
                schnipsel +
                listOf("Hillcrest School District GO", "Bonds", "[GS]", "P", "09/29/2026", "10/09/2026", "$250,001 -", "$500,000") +
                schnipsel,
        )
        assertEquals(2, kurz.size)
        assertEquals("Lakeview Water District Revenue Bonds", kurz[0].wert)
        assertEquals(Kongress.Art.VERKAUF, kurz[0].art)
        assertEquals(100_001L, kurz[0].von)
        assertEquals("Hillcrest School District GO Bonds", kurz[1].wert)
        assertTrue(kurz.all { it.inhaber.isEmpty() && it.kuerzel == null && it.typ == "GS" })
        // Bond with maturity date in the name: name and owner are kept, the column data is not
        val anleihe = Kongress.tradesOf(
            kopf +
                listOf("JT", "Ridgeway County School Finance", "AUTH 5.000% MAT 09/01/2028", "[GS]", "P", "09/21/2026", "10/02/2026", "$50,001 -", "$100,000") +
                schnipsel +
                listOf("JT", "Example Industries Inc. Common", "Stock (EXIN)", "[ST]", "S (partial)", "09/17/2026", "10/02/2026", "$15,001 -", "$50,000"),
        )
        assertEquals(2, anleihe.size)
        val a = anleihe[0]
        assertEquals("JT", a.inhaber)
        assertEquals("Ridgeway County School Finance AUTH 5.000% MAT 09/01/2028", a.wert)
        assertNull(a.kuerzel)
        assertEquals(Kongress.Art.KAUF, a.art)
        assertEquals(dayOf("2026-09-21"), a.datum)
        assertEquals(dayOf("2026-10-02"), a.gemeldet)
        assertEquals(50_001L, a.von)
        assertEquals(100_000L, a.bis)
        assertEquals("EXIN", anleihe[1].kuerzel)
        assertEquals("Example Industries Inc. Common Stock", anleihe[1].wert)
        assertEquals(Kongress.Art.TEILVERKAUF, anleihe[1].art)
    }

    @Test
    fun aggregatesPositionsAndWeights() {
        val posten = Kongress.itemOf(tradesOf("20033725"))
        // Options count towards the underlying, the exchange and securities without ticker are dropped
        assertTrue(posten.none { it.kuerzel == "VSNT" })
        val nvda = posten.first { it.kuerzel == "NVDA" }
        assertTrue(nvda.optionen)
        assertEquals((100_001 + 250_000) / 2.0 + (250_001 + 500_000) / 2.0, nvda.kaeufe, 0.5)
        assertEquals((1_000_001 + 5_000_000) / 2.0, nvda.verkaeufe, 0.5)
        val w = Kongress.weightsOf(posten, 5)
        assertTrue(w.size <= 5)
        assertEquals(1.0, w.sumOf { it.second }, 1e-9)
        assertTrue(w.all { (k, _) -> posten.first { it.kuerzel == k }.netto > 0 })
        assertTrue(Kongress.weightsOf(emptyList(), 5).isEmpty())
    }

    @Test
    fun readsTheYearlyIndex() {
        val xml = String(fileOf("2026FD-auszug.xml"), Charsets.UTF_8)
        val m = Kongress.investorDirectory(xml)
        assertTrue(m.isNotEmpty())
        assertTrue(m.zipWithNext().all { (a, b) -> a.datum >= b.datum })
        val pelosi = m.filter { it.nachname == "Pelosi" }
        assertEquals(4, pelosi.size)
        assertTrue(pelosi.all { it.elektronisch && it.wahlkreis == "CA11" && it.name == "Nancy Pelosi" })
        assertEquals(dayOf("2026-10-02"), pelosi.first().datum)
        assertFalse(m.first { it.nachname == "Harshbarger" }.elektronisch)
        val personen = Kongress.personsOf(m)
        assertEquals(personen.map { it.schluessel }.toSet().size, personen.size)
        assertEquals("https://disclosures-clerk.house.gov/public_disc/ptr-pdfs/2026/20035553.pdf", Kongress.congressFilingUrl(2026, "20035553"))
        assertNull(Kongress.xmlFromZip(ByteArray(10)))
    }
}
