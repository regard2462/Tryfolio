package app.tryfolio.ui

import app.tryfolio.market.WikiArtikel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Abschnitt Informationen: Ansicht je Zustand (zugeklappt, aufgeklappt, Laden, Fehler, Uebersetzung) und Blockliste des Artikels.
class Fassung0112WikiInlineTest {

    private val artikel = WikiArtikel.Artikel(
        "de", "Beispiel AG",
        listOf(
            WikiArtikel.Abschnitt(0, "", listOf("Einlei­tung der Beispiel AG.", "Zweiter Absatz.")),
            WikiArtikel.Abschnitt(1, "Geschichte", listOf("Gegründet 1901.")),
            WikiArtikel.Abschnitt(2, "Nachkriegszeit", listOf("Zweites Werk.")),
        ),
    )
    private val gut = WikiArtikel.Ergebnis(artikel, WikiArtikel.Fehler.KEINER)

    @Test fun stufe1ZugeklapptZeigtNurDenAuszug() {
        assertEquals(BeschreibungAnsicht.AUSZUG_KURZ, beschreibungAnsicht(false, false, true, gut))
        assertEquals(BeschreibungAnsicht.AUSZUG_KURZ, beschreibungAnsicht(false, true, true, null))
        assertEquals(BeschreibungAnsicht.AUSZUG_KURZ, beschreibungAnsicht(false, false, false, null))
    }

    @Test fun stufe2AufgeklapptZeigtDenGanzenAuszugOhneArtikel() {
        // Auch wenn der Artikel schon im Speicher liegt: ohne Tipp auf "Ganzen Artikel lesen" bleibt es beim Auszug
        assertEquals(BeschreibungAnsicht.AUSZUG_GANZ, beschreibungAnsicht(true, false, true, null))
        assertEquals(BeschreibungAnsicht.AUSZUG_GANZ, beschreibungAnsicht(true, false, true, gut))
    }

    @Test fun stufe3LaedtDannZeigtDenArtikel() {
        assertEquals(BeschreibungAnsicht.LAEDT, beschreibungAnsicht(true, true, true, null))
        assertEquals(BeschreibungAnsicht.ARTIKEL, beschreibungAnsicht(true, true, true, gut))
    }

    @Test fun ladefehlerLaesstDenGanzenAuszugStehen() {
        for (f in listOf(WikiArtikel.Fehler.NETZ, WikiArtikel.Fehler.GESPERRT, WikiArtikel.Fehler.LEER)) {
            assertEquals(BeschreibungAnsicht.AUSZUG_GANZ, beschreibungAnsicht(true, true, true, WikiArtikel.Ergebnis(null, f)))
        }
    }

    @Test fun ohneArtikelOderMitUebersetzungBleibtDerAuszug() {
        assertEquals(BeschreibungAnsicht.AUSZUG_GANZ, beschreibungAnsicht(true, true, false, null))
        assertEquals(BeschreibungAnsicht.AUSZUG_GANZ, beschreibungAnsicht(true, true, false, gut))
    }

    @Test fun bloeckeMitUeberschriftenOhneWeicheTrennstriche() {
        val b = artikelBloecke(artikel)
        assertEquals(6, b.size)
        // Die Einleitung hat keine Ueberschrift
        assertTrue(b[0] is ArtikelBlock.Absatz && (b[0] as ArtikelBlock.Absatz).text == "Einleitung der Beispiel AG.")
        assertEquals(1, (b[2] as ArtikelBlock.Kopf).ebene)
        assertEquals("Nachkriegszeit", (b[4] as ArtikelBlock.Kopf).titel)
    }

    // Der Link "Wikipedia" oeffnet die Adresse, aus der der Text stammt: Artikelseite in der Sprache des Textes, Titel kodiert
    @Test fun artikelLinkZeigtAufDenArtikel() {
        val api = app.tryfolio.market.MarketApi()
        val url = api.wikiArticle("de", "Beispiel & Söhne AG/Co")
        assertEquals("https://de.wikipedia.org/wiki/Beispiel_%26_S%C3%B6hne_AG%2FCo", url)
        assertEquals("de", WikiArtikel.sprache(url))
        assertEquals("Beispiel & Söhne AG/Co", WikiQuellen.titelAusAdresse(url))
        assertEquals("https://en.wikipedia.org/wiki/Example_Corp", api.wikiArticle("en", "Example Corp"))
        // Startseiten und Adressen ohne Titel gelten nicht als Artikel: dann gibt es keinen Link
        for (u in listOf("", "https://de.wikipedia.org/", "https://de.wikipedia.org/wiki/", "https://de.wikipedia.org/wiki/#x")) {
            assertEquals(u, null, WikiQuellen.titelAusAdresse(u))
        }
    }
}
