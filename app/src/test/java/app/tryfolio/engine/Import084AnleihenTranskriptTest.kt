package app.tryfolio.engine

import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.Transkripte
import app.tryfolio.ui.bondGroups
import app.tryfolio.ui.ownBondItems
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Import of corporate bonds (CSV) and transcripts (TXT, Markdown, PDF) with their effect in the app.
class Import084AnleihenTranskriptTest {
    private fun fileOf(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun liveProbe(ordner: String, name: String) =
        fileOf("src/test/resources/import/$ordner/$name", "../app/src/test/resources/import/$ordner/$name").readBytes()

    private fun asset(name: String) = fileOf("src/main/assets/$name", "../app/src/main/assets/$name")
    private val heute = LocalDate.of(2026, 11, 27).toEpochDay()

    @Before fun prepareFor() {
        ImportKern.schemaLeser = { asset(it).readText() }
    }

    @After fun cleanUp() {
        EigeneImporte.setUp(null)
    }

    // ------------------------------------------------------------ bonds

    private fun bondPosition(kupon: Double, freq: Int, faellig: LocalDate, kurs: Double = 100.0) =
        ImportAnleihen.Anleihe("XS1234567805", "Probe", kupon, faellig.toEpochDay(), kurs, "", "EUR", freq)

    @Test fun priceComputesLikeAppGovernmentBonds() {
        // German government bond: 10 years from 15.03.2026 with 3.0 % coupon, annual
        val gov = Anleihen.Anleihe(Anleihen.Aussteller.DE, 10, LocalDate.of(2026, 3, 15), 3000)
        val eigen = bondPosition(3.0, 1, LocalDate.of(2036, 3, 15))
        for (tag in listOf(LocalDate.of(2026, 3, 15), LocalDate.of(2027, 9, 20), LocalDate.of(2031, 1, 2))) {
            for (y in listOf(0.5, 3.0, 3.7, 6.2)) {
                val a = Anleihen.priceFor(gov, tag, y)
                val b = ImportAnleihen.priceFor(eigen, tag.toEpochDay(), y)!!
                assertEquals("Kurs $tag $y", a.kurs, b.first, 1e-9)
                assertEquals("Stueckzinsen $tag $y", a.stueckzinsen, b.second, 1e-9)
            }
        }
        // Semi-annual like the US Treasuries
        val us = Anleihen.Anleihe(Anleihen.Aussteller.US, 5, LocalDate.of(2026, 5, 15), 4125)
        val e2 = bondPosition(4.125, 2, LocalDate.of(2031, 5, 15))
        assertEquals(Anleihen.priceFor(us, LocalDate.of(2027, 2, 3), 4.4).kurs, ImportAnleihen.priceFor(e2, LocalDate.of(2027, 2, 3).toEpochDay(), 4.4)!!.first, 1e-9)
    }

    @Test fun yieldInvertsThePrice() {
        val tag = heute
        for (y in listOf(-0.3, 0.0, 1.9, 4.0, 9.5)) {
            val a0 = bondPosition(3.5, 1, LocalDate.of(2032, 6, 15))
            val kurs = ImportAnleihen.priceFor(a0, tag, y)!!.first
            val r = ImportAnleihen.yieldOf(ImportAnleihen.Anleihe(a0.isin, a0.name, a0.kupon, a0.faelligkeit, kurs, "", "EUR", 1), tag)!!
            assertEquals("Rendite $y", y, r, 1e-7)
        }
        // Price 100 on the issue day: yield equals coupon
        val par = bondPosition(4.0, 1, LocalDate.of(2036, 3, 15))
        assertEquals(4.0, ImportAnleihen.yieldOf(par, LocalDate.of(2026, 3, 15).toEpochDay())!!, 1e-9)
        // Expired or price nonsensical: no yield
        assertNull(ImportAnleihen.yieldOf(bondPosition(4.0, 1, LocalDate.of(2020, 1, 1)), heute))
        assertNull(ImportAnleihen.yieldOf(bondPosition(4.0, 1, LocalDate.of(2030, 1, 1), kurs = 0.0), heute))
        val st = ImportAnleihen.stateOf(bondPosition(3.5, 1, LocalDate.of(2032, 6, 15), 98.0), heute)!!
        assertTrue(st.duration in 3.0..6.0)
        assertTrue(st.rendite > 3.5)
    }

    @Test fun germanCsvWithSemicolonDecimalCommaAndErrorRows() {
        val v = ImportAnleihen.previewOf(ImportKern.tableOf(liveProbe("anleihen", "unternehmensanleihen_de.csv")))!!
        assertEquals(';', v.tabelle.trenner)
        val e = ImportAnleihen.readFrom(v, heute)
        assertEquals(3, e.daten.size)
        val a = e.daten[0]
        assertEquals(3.25, a.kupon, 1e-9)
        assertEquals(98.4, a.kurs, 1e-9)
        assertEquals(LocalDate.of(2031, 6, 15).toEpochDay(), a.faelligkeit)
        assertEquals("BBB+", a.rating)
        assertEquals(listOf(5 to "isin", 6 to "zahl", 7 to "faellig"), e.fehler.map { it.zeile to it.grund })
    }

    @Test fun englishCsvWithBomAndPaymentFrequency() {
        val e = ImportAnleihen.readFrom(ImportAnleihen.previewOf(ImportKern.tableOf(liveProbe("anleihen", "corporate_bonds_en.csv")))!!, heute)
        assertEquals(3, e.daten.size)
        assertTrue(e.fehler.isEmpty())
        assertEquals(listOf(1, 2, 2), e.daten.map { it.frequenz })
        assertEquals(5.125, e.daten[1].kupon, 1e-9)
        assertEquals("USD", e.daten[1].waehrung)
    }

    @Test fun savedBondsAppearInListAndVanishOnDelete() {
        val ordner = kotlin.io.path.createTempDirectory("b36anl").toFile()
        try {
            EigeneImporte.setUp(ordner)
            val jetzt = LocalDate.of(2026, 11, 27).atTime(12, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
            assertTrue(ownBondItems(jetzt, true).isEmpty())
            assertFalse("BOND_EIGEN" in bondGroups())
            val s = ImportAnleihen.sessionOf("unternehmensanleihen_de.csv", liveProbe("anleihen", "unternehmensanleihen_de.csv")) { heute }!!
            val m = s.modelOf()
            assertTrue(m.bereit)
            assertEquals(3, m.fehlerGesamt)
            assertEquals(3, s.persist())
            val items = ownBondItems(jetzt, true)
            assertEquals(3, items.size)
            assertTrue(items.all { it.group == "BOND_EIGEN" && it.symbol.startsWith(ImportAnleihen.PRAEFIX) })
            assertTrue(items[0].subtitle.contains("Rendite") && items[0].subtitle.contains("BBB+"))
            assertTrue("BOND_EIGEN" in bondGroups())
            assertNotNull(ImportAnleihen.findHits("XS1234567805"))
            EigeneImporte.setUp(ordner)
            assertEquals(3, ImportAnleihen.allOf().size)
            EigeneImporte.deleteAllOfKind(EigeneImporte.Art.ANLEIHEN)
            assertTrue(ownBondItems(jetzt, true).isEmpty())
        } finally {
            ordner.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ transcripts

    @Test fun textFileIsSplitIntoSpeakersAndQandA() {
        val text = ImportTranskript.textFromBytes("ZZZ_2026-Q3.txt", liveProbe("transkript", "ZZZ_2026-Q3.txt"))
        val abs = Transkripte.paragraphsOf(text)
        val namen = abs.map { it.sprecher }.filter { it.isNotEmpty() }.toSet()
        assertTrue(namen.containsAll(setOf("Jane Doe", "John Roe", "Alex Moore", "Sam Lee", "Operator")))
        assertTrue(abs.any { it.teil == Transkripte.Teil.FRAGEN && it.sprecher == "Alex Moore" })
        assertTrue(abs.first { it.sprecher == "Jane Doe" }.rolle.contains("Chief Executive"))
        assertEquals("ZZZ", ImportTranskript.symbolFromName("ZZZ_2026-Q3.txt"))
        assertEquals("2026-11-20", ImportTranskript.findDate("ZZZ_2026-Q3.txt", text))
        assertEquals("2026-03-04", ImportTranskript.findDate("aapl-call-20260304.pdf", ""))
    }

    @Test fun markdownKeepsWordingWithoutMarkup() {
        val text = ImportTranskript.textFromBytes("ZZZ_2026-Q2.md", liveProbe("transkript", "ZZZ_2026-Q2.md"))
        assertFalse(text.contains("**") || text.contains("](") || text.contains("# ") || text.contains("---"))
        assertTrue(text.contains("Revenue grew 9 percent"))
        assertTrue(text.contains("investor page for details"))
        val abs = Transkripte.paragraphsOf(text)
        assertTrue(abs.any { it.teil == Transkripte.Teil.FRAGEN && it.sprecher == "Alex Moore" })
        assertEquals("2026-07-22", ImportTranskript.findDate("ZZZ_2026-Q2.md", text))
    }

    @Test fun browserPdfWithCharacterMapIsRead() {
        val pdf = liveProbe("transkript", "ZZZ_2026-Q3_edge.pdf")
        val text = ImportTranskript.textFromBytes("ZZZ_2026-Q3_edge.pdf", pdf)
        val flach = text.replace(Regex("\\s+"), " ")
        assertTrue(flach.take(200), flach.contains("Revenue for the third quarter reached 4.2 billion dollars"))
        assertTrue(flach.contains("Free cash flow was 1.1 billion dollars"))
        assertTrue(flach.contains("capital spending of about 900 million dollars"))
        val abs = Transkripte.paragraphsOf(text)
        assertTrue(abs.map { it.sprecher }.toSet().containsAll(setOf("Jane Doe", "John Roe", "Alex Moore")))
        assertTrue(abs.any { it.teil == Transkripte.Teil.FRAGEN })
        // Broken PDF: no text, no exception
        assertEquals("", ImportPdf.text("%PDF-1.4\nnichts".toByteArray()))
        assertEquals("", ImportPdf.text(ByteArray(3)))
    }

    @Test fun saveShowTranscriptAndAssistantContext() {
        val ordner = kotlin.io.path.createTempDirectory("b36tr").toFile()
        try {
            EigeneImporte.setUp(ordner)
            val s = ImportFormate.openResource(ImportFormate.TRANSKRIPT, "ZZZ_2026-Q3.txt", liveProbe("transkript", "ZZZ_2026-Q3.txt"))!!
            val m = s.modelOf()
            assertTrue(m.bereit)
            assertEquals("ZZZ", m.parameter.first { it.id == "symbol" }.wert)
            assertEquals("2026-11-20", m.parameter.first { it.id == "datum" }.wert)
            // Wrong date blocks the import
            s.parameter("datum", "20.11.2026")
            assertFalse(s.modelOf().bereit)
            s.parameter("datum", "2026-11-20")
            assertEquals(1, s.persist())
            assertEquals(1, ImportTranskript.forItem("ZZZ").size)
            assertEquals(1, ImportTranskript.forItem("ZZZ.DE").size)
            assertEquals(0, ImportTranskript.forItem("AAPL").size)
            val p = ImportTranskript.toTranscript(ImportTranskript.forItem("ZZZ").first())
            assertEquals(ImportTranskript.QUELLE, p.quelle)
            assertTrue(p.hatFragen)
            val k = Erklaerer.transcriptContext("Zeta Zeta", p)
            assertTrue(k.length <= Erklaerer.MAX_KONTEXT)
            assertTrue(k.contains("Revenue for the third quarter") && k.contains("Questions and answers"))
            EigeneImporte.setUp(ordner)
            assertEquals(1, ImportTranskript.forItem("ZZZ").size)
            EigeneImporte.deleteAllOfKind(EigeneImporte.Art.TRANSKRIPT)
            assertEquals(0, ImportTranskript.forItem("ZZZ").size)
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun formatDetectionForBondsTranscriptAndPdf() {
        assertEquals(ImportFormate.ANLEIHEN, ImportFormate.recognize("x.csv", liveProbe("anleihen", "unternehmensanleihen_de.csv")))
        assertEquals(ImportFormate.ANLEIHEN, ImportFormate.recognize("x.csv", liveProbe("anleihen", "corporate_bonds_en.csv")))
        assertEquals(ImportFormate.TRANSKRIPT, ImportFormate.recognize("a.txt", liveProbe("transkript", "ZZZ_2026-Q3.txt")))
        assertEquals(ImportFormate.TRANSKRIPT, ImportFormate.recognize("a", liveProbe("transkript", "ZZZ_2026-Q3_edge.pdf")))
        assertEquals(ImportFormate.TRANSKRIPT, ImportFormate.recognize("a.md", liveProbe("transkript", "ZZZ_2026-Q2.md")))
        assertNull(ImportFormate.openResource(ImportFormate.TRANSKRIPT, "kurz.txt", "zu kurz".toByteArray()))
    }
}
