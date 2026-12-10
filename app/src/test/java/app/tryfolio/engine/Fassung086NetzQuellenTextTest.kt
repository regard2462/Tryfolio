package app.tryfolio.engine

import app.tryfolio.i18n.NetzTexte
import org.junit.Assert.assertEquals
import org.junit.Test

// Quellenbeschriftungen der Kanten: erzeugte deutsche Namen erscheinen in Englisch, gepflegte tragen nameEn.
class Fassung086NetzQuellenTextTest {

    @Test fun erzeugteNamenWerdenEnglisch() {
        assertEquals("GLEIF, dataset", NetzTexte.quelleEnglisch("GLEIF, Datensatz"))
        assertEquals("Wikidata, entry", NetzTexte.quelleEnglisch("Wikidata, Eintrag"))
        assertEquals("SEC, annual report 2025", NetzTexte.quelleEnglisch("SEC, Jahresbericht 2025"))
        assertEquals("SEC, 10-K of Beispiel AG (2025)", NetzTexte.quelleEnglisch("SEC, 10-K von Beispiel AG (2025)"))
        assertEquals("USAspending.gov, ABC123", NetzTexte.quelleEnglisch("USAspending.gov, ABC123"))
        assertEquals("ETF holdings data", NetzTexte.quelleEnglisch("ETF-Bestandsdaten"))
        assertEquals("Unbekannte Quelle", NetzTexte.quelleEnglisch("Unbekannte Quelle"))
    }

    @Test fun anzeigeNutztNameEnVorUebersetzung() {
        val q = Netz.Quelle("Beispiel, Mitteilung", "https://example.org", true, "Example, announcement")
        assertEquals("Beispiel, Mitteilung", q.anzeige(true))
        assertEquals("Example, announcement", q.anzeige(false))
        assertEquals("GLEIF, dataset", Netz.Quelle("GLEIF, Datensatz", "https://example.org", true).anzeige(false))
    }

    @Test fun gepflegteQuellenHabenNameEn() {
        val datei = listOf(java.io.File("src/main/assets/netz/kanten.json"), java.io.File("app/src/main/assets/netz/kanten.json"))
            .firstOrNull { it.exists() } ?: return
        val roh = datei.readText()
        val b = Netz.lesen(roh) ?: error("kanten.json nicht lesbar")
        for (k in b.graph.kanten) for (q in listOf(k.quelle) + k.weitere) assertEquals(q.name, true, !q.nameEn.isNullOrBlank())
    }
}
