package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import app.tryfolio.i18n.WikiArtikelTexte
import app.tryfolio.market.WikiArtikel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Wikipedia article: own sheet instead of expanding in the security page, "Im Browser lesen" (read in browser) in the sheet, no sentence "Artikelstand" (article state).
class Fassung0112WikiBlattTest {

    private val artikel = WikiArtikel.Artikel(
        "de", "Beispiel AG",
        listOf(
            WikiArtikel.Abschnitt(0, "", listOf("Einlei­tung der Beispiel AG.", "Zweiter Absatz.")),
            WikiArtikel.Abschnitt(1, "Geschichte", listOf("Gegründet 1901.")),
            WikiArtikel.Abschnitt(2, "Nachkriegszeit", listOf("Zweites Werk.")),
        ),
    )

    @Test fun bloeckeMitUeberschriftenOhneWeicheTrennstriche() {
        val b = artikelBloecke(artikel)
        assertEquals(6, b.size)
        // The introduction has no heading
        assertTrue(b[0] is ArtikelBlock.Absatz && (b[0] as ArtikelBlock.Absatz).text == "Einleitung der Beispiel AG.")
        assertEquals(1, (b[2] as ArtikelBlock.Kopf).ebene)
        assertEquals("Nachkriegszeit", (b[4] as ArtikelBlock.Kopf).titel)
    }

    // The link "Wikipedia" opens the address the text comes from: article page in the language of the text, title encoded
    @Test fun artikelLinkZeigtAufDenArtikel() {
        val api = app.tryfolio.market.MarketApi()
        val url = api.wikiArticle("de", "Beispiel & Söhne AG/Co")
        assertEquals("https://de.wikipedia.org/wiki/Beispiel_%26_S%C3%B6hne_AG%2FCo", url)
        assertEquals("de", WikiArtikel.sprache(url))
        assertEquals("Beispiel & Söhne AG/Co", WikiQuellen.titelAusAdresse(url))
        assertEquals("https://en.wikipedia.org/wiki/Example_Corp", api.wikiArticle("en", "Example Corp"))
        // Home pages and addresses without title do not count as an article: then there is no link
        for (u in listOf("", "https://de.wikipedia.org/", "https://de.wikipedia.org/wiki/", "https://de.wikipedia.org/wiki/#x")) {
            assertEquals(u, null, WikiQuellen.titelAusAdresse(u))
        }
    }

    @Test fun artikelOeffnetAlsBlattNichtInDerSeite() {
        val ui = File(DauerregelnHilfe.quellen(), "ui")
        val seite = File(ui, "InstrumentScreen.kt").readText()
        assertTrue(seite.contains("WikiArtikelBlatt(state, beschreibung.artikel)"))
        assertTrue(seite.contains("rememberBlattOffen(\"InstrumentScreen:artikelBlatt#1\")"))
        assertFalse("Kein Aufklappen des Artikels in der Seite", seite.contains("BeschreibungInline"))
        assertFalse(File(ui, "WikiArtikelInline.kt").exists())
        val blatt = File(ui, "WikiArtikelBlatt.kt").readText()
        assertTrue(blatt.contains("ModalBottomSheet("))
        assertTrue(blatt.contains("blattZustandHier()"))
    }

    @Test fun blattHatImBrowserLesenUndKeinenArtikelstand() {
        assertEquals("Im Browser lesen", WikiArtikelTexte.text(true, "browser"))
        assertEquals("Read in browser", WikiArtikelTexte.text(false, "browser"))
        assertEquals("Ganzen Artikel lesen", WikiArtikelTexte.text(true, "lesen"))
        for (de in listOf(true, false)) for (k in WikiArtikelTexte.schluessel(de)) {
            val t = WikiArtikelTexte.text(de, k, "01.01.2026")
            assertFalse(k, t.contains("Artikelstand") || t.contains("Article as of") || t.contains("können älter sein") || t.contains("can be older"))
        }
        val blatt = File(File(DauerregelnHilfe.quellen(), "ui"), "WikiArtikelBlatt.kt").readText()
        assertTrue(blatt.contains("WikiArtikelTexte.t(\"browser\")"))
        // The sentence appears nowhere in the app's source code
        val funde = DauerregelnHilfe.quellen().walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { f -> f.readText().let { "Artikelstand" in it || "Article as of" in it } }.map { it.name }.toList()
        assertTrue(funde.toString(), funde.isEmpty())
    }
}
