package app.tryfolio.engine

import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.Transkripte
import app.tryfolio.ui.anleihenGruppen
import app.tryfolio.ui.eigeneAnleihenItems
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

// Import von Unternehmensanleihen (CSV) und Transkripten (TXT, Markdown, PDF) mit ihrer Wirkung in der App.
class Import084AnleihenTranskriptTest {
    private fun datei(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun probe(ordner: String, name: String) =
        datei("src/test/resources/import/$ordner/$name", "../app/src/test/resources/import/$ordner/$name").readBytes()

    private fun asset(name: String) = datei("src/main/assets/$name", "../app/src/main/assets/$name")
    private val heute = LocalDate.of(2026, 11, 27).toEpochDay()

    @Before fun vorbereiten() {
        ImportKern.schemaLeser = { asset(it).readText() }
    }

    @After fun aufraeumen() {
        EigeneImporte.einrichten(null)
    }

    // ------------------------------------------------------------ Anleihen

    private fun anleihe(kupon: Double, freq: Int, faellig: LocalDate, kurs: Double = 100.0) =
        ImportAnleihen.Anleihe("XS1234567805", "Probe", kupon, faellig.toEpochDay(), kurs, "", "EUR", freq)

    @Test fun preisRechnetWieDieStaatsanleihenDerApp() {
        // Bundesanleihe: 10 Jahre ab 15.03.2026 mit 3,0 % Kupon, jaehrlich
        val gov = Anleihen.Anleihe(Anleihen.Aussteller.DE, 10, LocalDate.of(2026, 3, 15), 3000)
        val eigen = anleihe(3.0, 1, LocalDate.of(2036, 3, 15))
        for (tag in listOf(LocalDate.of(2026, 3, 15), LocalDate.of(2027, 9, 20), LocalDate.of(2031, 1, 2))) {
            for (y in listOf(0.5, 3.0, 3.7, 6.2)) {
                val a = Anleihen.preis(gov, tag, y)
                val b = ImportAnleihen.preis(eigen, tag.toEpochDay(), y)!!
                assertEquals("Kurs $tag $y", a.kurs, b.first, 1e-9)
                assertEquals("Stueckzinsen $tag $y", a.stueckzinsen, b.second, 1e-9)
            }
        }
        // Halbjaehrlich wie die US Treasuries
        val us = Anleihen.Anleihe(Anleihen.Aussteller.US, 5, LocalDate.of(2026, 5, 15), 4125)
        val e2 = anleihe(4.125, 2, LocalDate.of(2031, 5, 15))
        assertEquals(Anleihen.preis(us, LocalDate.of(2027, 2, 3), 4.4).kurs, ImportAnleihen.preis(e2, LocalDate.of(2027, 2, 3).toEpochDay(), 4.4)!!.first, 1e-9)
    }

    @Test fun renditeKehrtDenPreisUm() {
        val tag = heute
        for (y in listOf(-0.3, 0.0, 1.9, 4.0, 9.5)) {
            val a0 = anleihe(3.5, 1, LocalDate.of(2032, 6, 15))
            val kurs = ImportAnleihen.preis(a0, tag, y)!!.first
            val r = ImportAnleihen.rendite(ImportAnleihen.Anleihe(a0.isin, a0.name, a0.kupon, a0.faelligkeit, kurs, "", "EUR", 1), tag)!!
            assertEquals("Rendite $y", y, r, 1e-7)
        }
        // Kurs 100 am Ausgabetag: Rendite gleich Kupon
        val par = anleihe(4.0, 1, LocalDate.of(2036, 3, 15))
        assertEquals(4.0, ImportAnleihen.rendite(par, LocalDate.of(2026, 3, 15).toEpochDay())!!, 1e-9)
        // Abgelaufen oder Kurs unsinnig: keine Rendite
        assertNull(ImportAnleihen.rendite(anleihe(4.0, 1, LocalDate.of(2020, 1, 1)), heute))
        assertNull(ImportAnleihen.rendite(anleihe(4.0, 1, LocalDate.of(2030, 1, 1), kurs = 0.0), heute))
        val st = ImportAnleihen.stand(anleihe(3.5, 1, LocalDate.of(2032, 6, 15), 98.0), heute)!!
        assertTrue(st.duration in 3.0..6.0)
        assertTrue(st.rendite > 3.5)
    }

    @Test fun deutscheCsvMitSemikolonDezimalkommaUndFehlerzeilen() {
        val v = ImportAnleihen.vorschau(ImportKern.tabelle(probe("anleihen", "unternehmensanleihen_de.csv")))!!
        assertEquals(';', v.tabelle.trenner)
        val e = ImportAnleihen.lesen(v, heute)
        assertEquals(3, e.daten.size)
        val a = e.daten[0]
        assertEquals(3.25, a.kupon, 1e-9)
        assertEquals(98.4, a.kurs, 1e-9)
        assertEquals(LocalDate.of(2031, 6, 15).toEpochDay(), a.faelligkeit)
        assertEquals("BBB+", a.rating)
        assertEquals(listOf(5 to "isin", 6 to "zahl", 7 to "faellig"), e.fehler.map { it.zeile to it.grund })
    }

    @Test fun englischeCsvMitBomUndZahlungsfrequenz() {
        val e = ImportAnleihen.lesen(ImportAnleihen.vorschau(ImportKern.tabelle(probe("anleihen", "corporate_bonds_en.csv")))!!, heute)
        assertEquals(3, e.daten.size)
        assertTrue(e.fehler.isEmpty())
        assertEquals(listOf(1, 2, 2), e.daten.map { it.frequenz })
        assertEquals(5.125, e.daten[1].kupon, 1e-9)
        assertEquals("USD", e.daten[1].waehrung)
    }

    @Test fun anleihenSpeichernErscheinenInDerListeUndVerschwindenBeimLoeschen() {
        val ordner = kotlin.io.path.createTempDirectory("b36anl").toFile()
        try {
            EigeneImporte.einrichten(ordner)
            val jetzt = LocalDate.of(2026, 11, 27).atTime(12, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
            assertTrue(eigeneAnleihenItems(jetzt, true).isEmpty())
            assertFalse("BOND_EIGEN" in anleihenGruppen())
            val s = ImportAnleihen.sitzung("unternehmensanleihen_de.csv", probe("anleihen", "unternehmensanleihen_de.csv")) { heute }!!
            val m = s.modell()
            assertTrue(m.bereit)
            assertEquals(3, m.fehlerGesamt)
            assertEquals(3, s.speichern())
            val items = eigeneAnleihenItems(jetzt, true)
            assertEquals(3, items.size)
            assertTrue(items.all { it.group == "BOND_EIGEN" && it.symbol.startsWith(ImportAnleihen.PRAEFIX) })
            assertTrue(items[0].subtitle.contains("Rendite") && items[0].subtitle.contains("BBB+"))
            assertTrue("BOND_EIGEN" in anleihenGruppen())
            assertNotNull(ImportAnleihen.finden("XS1234567805"))
            EigeneImporte.einrichten(ordner)
            assertEquals(3, ImportAnleihen.alle().size)
            EigeneImporte.alleLoeschen(EigeneImporte.Art.ANLEIHEN)
            assertTrue(eigeneAnleihenItems(jetzt, true).isEmpty())
        } finally {
            ordner.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ Transkripte

    @Test fun textDateiWirdInSprecherUndFragerundeGegliedert() {
        val text = ImportTranskript.textAus("ZZZ_2026-Q3.txt", probe("transkript", "ZZZ_2026-Q3.txt"))
        val abs = Transkripte.absaetze(text)
        val namen = abs.map { it.sprecher }.filter { it.isNotEmpty() }.toSet()
        assertTrue(namen.containsAll(setOf("Jane Doe", "John Roe", "Alex Moore", "Sam Lee", "Operator")))
        assertTrue(abs.any { it.teil == Transkripte.Teil.FRAGEN && it.sprecher == "Alex Moore" })
        assertTrue(abs.first { it.sprecher == "Jane Doe" }.rolle.contains("Chief Executive"))
        assertEquals("ZZZ", ImportTranskript.symbolAusName("ZZZ_2026-Q3.txt"))
        assertEquals("2026-11-20", ImportTranskript.datumFinden("ZZZ_2026-Q3.txt", text))
        assertEquals("2026-03-04", ImportTranskript.datumFinden("aapl-call-20260304.pdf", ""))
    }

    @Test fun markdownBehaeltDenWortlautOhneAuszeichnung() {
        val text = ImportTranskript.textAus("ZZZ_2026-Q2.md", probe("transkript", "ZZZ_2026-Q2.md"))
        assertFalse(text.contains("**") || text.contains("](") || text.contains("# ") || text.contains("---"))
        assertTrue(text.contains("Revenue grew 9 percent"))
        assertTrue(text.contains("investor page for details"))
        val abs = Transkripte.absaetze(text)
        assertTrue(abs.any { it.teil == Transkripte.Teil.FRAGEN && it.sprecher == "Alex Moore" })
        assertEquals("2026-07-22", ImportTranskript.datumFinden("ZZZ_2026-Q2.md", text))
    }

    @Test fun pdfAusDemBrowserMitZeichenzuordnungWirdGelesen() {
        val pdf = probe("transkript", "ZZZ_2026-Q3_edge.pdf")
        val text = ImportTranskript.textAus("ZZZ_2026-Q3_edge.pdf", pdf)
        val flach = text.replace(Regex("\\s+"), " ")
        assertTrue(flach.take(200), flach.contains("Revenue for the third quarter reached 4.2 billion dollars"))
        assertTrue(flach.contains("Free cash flow was 1.1 billion dollars"))
        assertTrue(flach.contains("capital spending of about 900 million dollars"))
        val abs = Transkripte.absaetze(text)
        assertTrue(abs.map { it.sprecher }.toSet().containsAll(setOf("Jane Doe", "John Roe", "Alex Moore")))
        assertTrue(abs.any { it.teil == Transkripte.Teil.FRAGEN })
        // Kaputtes PDF: kein Text, keine Ausnahme
        assertEquals("", ImportPdf.text("%PDF-1.4\nnichts".toByteArray()))
        assertEquals("", ImportPdf.text(ByteArray(3)))
    }

    @Test fun transkriptSpeichernZeigenUndKontextFuerDenAssistenten() {
        val ordner = kotlin.io.path.createTempDirectory("b36tr").toFile()
        try {
            EigeneImporte.einrichten(ordner)
            val s = ImportFormate.oeffnen(ImportFormate.TRANSKRIPT, "ZZZ_2026-Q3.txt", probe("transkript", "ZZZ_2026-Q3.txt"))!!
            val m = s.modell()
            assertTrue(m.bereit)
            assertEquals("ZZZ", m.parameter.first { it.id == "symbol" }.wert)
            assertEquals("2026-11-20", m.parameter.first { it.id == "datum" }.wert)
            // Falsches Datum sperrt den Import
            s.parameter("datum", "20.11.2026")
            assertFalse(s.modell().bereit)
            s.parameter("datum", "2026-11-20")
            assertEquals(1, s.speichern())
            assertEquals(1, ImportTranskript.fuer("ZZZ").size)
            assertEquals(1, ImportTranskript.fuer("ZZZ.DE").size)
            assertEquals(0, ImportTranskript.fuer("AAPL").size)
            val p = ImportTranskript.protokoll(ImportTranskript.fuer("ZZZ").first())
            assertEquals(ImportTranskript.QUELLE, p.quelle)
            assertTrue(p.hatFragen)
            val k = Erklaerer.kontextTranskript("Zeta Zeta", p)
            assertTrue(k.length <= Erklaerer.MAX_KONTEXT)
            assertTrue(k.contains("Revenue for the third quarter") && k.contains("Questions and answers"))
            EigeneImporte.einrichten(ordner)
            assertEquals(1, ImportTranskript.fuer("ZZZ").size)
            EigeneImporte.alleLoeschen(EigeneImporte.Art.TRANSKRIPT)
            assertEquals(0, ImportTranskript.fuer("ZZZ").size)
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun formatErkennungFuerAnleihenTranskriptUndPdf() {
        assertEquals(ImportFormate.ANLEIHEN, ImportFormate.erkennen("x.csv", probe("anleihen", "unternehmensanleihen_de.csv")))
        assertEquals(ImportFormate.ANLEIHEN, ImportFormate.erkennen("x.csv", probe("anleihen", "corporate_bonds_en.csv")))
        assertEquals(ImportFormate.TRANSKRIPT, ImportFormate.erkennen("a.txt", probe("transkript", "ZZZ_2026-Q3.txt")))
        assertEquals(ImportFormate.TRANSKRIPT, ImportFormate.erkennen("a", probe("transkript", "ZZZ_2026-Q3_edge.pdf")))
        assertEquals(ImportFormate.TRANSKRIPT, ImportFormate.erkennen("a.md", probe("transkript", "ZZZ_2026-Q2.md")))
        assertNull(ImportFormate.oeffnen(ImportFormate.TRANSKRIPT, "kurz.txt", "zu kurz".toByteArray()))
    }
}
