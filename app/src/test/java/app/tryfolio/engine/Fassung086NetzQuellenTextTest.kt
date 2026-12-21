package app.tryfolio.engine

import app.tryfolio.i18n.NetzTexte
import org.junit.Assert.assertEquals
import org.junit.Test

// source labels of the edges: generated German names appear in English, maintained ones carry nameEn.
class Fassung086NetzQuellenTextTest {

    @Test fun generatedNamesBecomeEnglish() {
        assertEquals("GLEIF, dataset", NetzTexte.sourceInEnglish("GLEIF, Datensatz"))
        assertEquals("Wikidata, entry", NetzTexte.sourceInEnglish("Wikidata, Eintrag"))
        assertEquals("SEC, annual report 2025", NetzTexte.sourceInEnglish("SEC, Jahresbericht 2025"))
        assertEquals("SEC, 10-K of Beispiel AG (2025)", NetzTexte.sourceInEnglish("SEC, 10-K von Beispiel AG (2025)"))
        assertEquals("USAspending.gov, ABC123", NetzTexte.sourceInEnglish("USAspending.gov, ABC123"))
        assertEquals("ETF holdings data", NetzTexte.sourceInEnglish("ETF-Bestandsdaten"))
        assertEquals("Unbekannte Quelle", NetzTexte.sourceInEnglish("Unbekannte Quelle"))
    }

    @Test fun displayUsesNameEnBeforeTranslation() {
        val q = Netz.Quelle("Beispiel, Mitteilung", "https://example.org", true, "Example, announcement")
        assertEquals("Beispiel, Mitteilung", q.displayOf(true))
        assertEquals("Example, announcement", q.displayOf(false))
        assertEquals("GLEIF, dataset", Netz.Quelle("GLEIF, Datensatz", "https://example.org", true).displayOf(false))
    }

    @Test fun maintainedSourcesHaveNameEn() {
        val datei = listOf(java.io.File("src/main/assets/netz/kanten.json"), java.io.File("app/src/main/assets/netz/kanten.json"))
            .firstOrNull { it.exists() } ?: return
        val roh = datei.readText()
        val b = Netz.readFrom(roh) ?: error("kanten.json nicht lesbar")
        for (k in b.graph.kanten) for (q in listOf(k.quelle) + k.weitere) assertEquals(q.name, true, !q.nameEn.isNullOrBlank())
    }
}
