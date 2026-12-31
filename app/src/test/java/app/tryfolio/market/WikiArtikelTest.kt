package app.tryfolio.market

import app.tryfolio.i18n.WikiArtikelTexte
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Whole Wikipedia article: processing of the interface's text (invented article), fetch with remembering and errors.
class WikiArtikelTest {

    private val lang = "Die Beispiel AG ist ein erfundenes Unternehmen mit Sitz in Musterstadt. Sie stellt Werkzeuge her und beschäftigt etwa 4000 Mitarbeiter."

    private val text = """
$lang Der Name ( , ) geht auf den Gründer zurück.

Zweiter Absatz der Einleitung mit [ˈbaɪʃpiːl] als Lautschrift im Text.


== Geschichte ==
Gegründet wurde das Unternehmen im Jahr 1901 von Erika Muster in einer Garage. In den folgenden Jahrzehnten wuchs der Betrieb stetig.

=== Nachkriegszeit ===
Nach dem Krieg baute die Firma ein zweites Werk und stellte neue Maschinen auf, die den Absatz verdoppelten.

== Produkte ==
=== Werkzeuge ===
Hämmer
Zangen
Schraubenzieher

=== Leer ===

== Weblinks ==
Offizielle Seite

=== Unterpunkt der Weblinks ===
Noch ein Verweis

== Einzelnachweise ==

== Rückblick ==
Das Unternehmen blickt auf ein langes Jahrhundert zurück und plant weitere Werke im Ausland.
""".trimIndent()

    private fun answerFor(extract: String, titel: String = "Beispiel AG") =
        """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":${JsonPrimitive(titel)},"extract":${JsonPrimitive(extract)}}]}}"""

    @Test fun sectionsAndHeadings() {
        val a = WikiArtikel.prepareSparkline(text)
        assertEquals(listOf("", "Geschichte", "Nachkriegszeit", "Produkte", "Werkzeuge", "Rückblick"), a.map { it.titel })
        assertEquals(listOf(0, 1, 2, 1, 2, 1), a.map { it.ebene })
        // Introduction: two paragraphs, empty parentheses and phonetic spelling are dropped
        assertEquals(2, a[0].absaetze.size)
        assertFalse(a[0].absaetze[0].contains("("))
        assertEquals("Zweiter Absatz der Einleitung mit als Lautschrift im Text.", a[0].absaetze[1])
    }

    @Test fun referenceSectionsWithSubsectionsAreDropped() {
        val titel = WikiArtikel.prepareSparkline(text).map { it.titel }
        assertFalse("Weblinks" in titel)
        assertFalse("Unterpunkt der Weblinks" in titel)
        assertFalse("Einzelnachweise" in titel)
        // A heading without text and without a deeper section is dropped, a parent section without text but with a child stays
        assertFalse("Leer" in titel)
        assertTrue("Produkte" in titel)
        assertEquals(listOf("Hämmer", "Zangen", "Schraubenzieher"), WikiArtikel.prepareSparkline(text).first { it.titel == "Werkzeuge" }.absaetze)
    }

    @Test fun englishReferenceSections() {
        val en = "Lead paragraph of a made up article.\n\n== History ==\nSome history text.\n\n== References ==\nRef one\n\n=== Notes ===\nNote\n\n== External links ==\nLink"
        assertEquals(listOf("", "History"), WikiArtikel.prepareSparkline(en).map { it.titel })
        // Reference lists with own title and titles with addition
        val de = "Einleitung eines erfundenen Artikels.\n\n== Auszeichnungen ==\nPreis 2001\n\n== Dokumentation und Rundfunkberichte ==\nBericht (Video, 8 min)\n\n== Literatur und Quellen ==\nBuch\n\n== Weblinks und mehr ==\nLink"
        assertEquals(listOf("", "Auszeichnungen"), WikiArtikel.prepareSparkline(de).map { it.titel })
    }

    @Test fun parseResponse() {
        val a = WikiArtikel.readFrom(answerFor(text), "de")
        assertNotNull(a)
        assertEquals("Beispiel AG", a!!.titel)
        assertEquals("de", a.sprache)
        assertEquals(6, a.abschnitte.size)
    }

    @Test fun unusableResponses() {
        // Page missing, disambiguation with too little text, no JSON, no pages
        assertNull(WikiArtikel.readFrom("""{"query":{"pages":[{"title":"X","missing":true}]}}""", "de"))
        assertNull(WikiArtikel.readFrom(answerFor("Kurz.\n\n== A ==\nNur wenig."), "de"))
        assertNull(WikiArtikel.readFrom("<html>Fehler</html>", "de"))
        assertNull(WikiArtikel.readFrom("""{"query":{"pages":[]}}""", "de"))
    }

    @Test fun urlsAndLanguage() {
        assertEquals("de", WikiArtikel.detectLanguage("https://de.wikipedia.org/wiki/Nvidia"))
        assertEquals("en", WikiArtikel.detectLanguage("https://en.m.wikipedia.org/wiki/Nvidia"))
        assertNull(WikiArtikel.detectLanguage("https://example.org/wiki/Nvidia"))
        assertNull(WikiArtikel.detectLanguage("https://evil.com/https://de.wikipedia.org/"))
        val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
        val u = WikiArtikel.addressFrom("de", "Müller & Söhne", enc)
        assertTrue(u.startsWith("https://de.wikipedia.org/w/api.php?"))
        assertTrue(u.contains("explaintext=1"))
        assertTrue(u.endsWith("titles=M%C3%BCller+%26+S%C3%B6hne"))
        assertTrue(WikiArtikel.historyOf("en", "Foo Bar", enc).endsWith("title=Foo_Bar&action=history"))
    }

    @Test fun loadingCachesAndReportsError() = runBlocking {
        val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
        var abrufe = 0
        val gut: suspend (String) -> MarketApi.Antwort = { abrufe++; MarketApi.Antwort(200, answerFor(text)) }
        val r1 = WikiArtikel.loadFrom("de", "Beispiel AG", enc, { false }, gut)
        assertEquals(WikiArtikel.Fehler.KEINER, r1.fehler)
        assertNotNull(r1.artikel)
        // Second call comes from storage
        WikiArtikel.loadFrom("de", "Beispiel AG", enc, { false }, gut)
        assertEquals(1, abrufe)
        // Blocked: no fetch
        val g = WikiArtikel.loadFrom("de", "Andere AG", enc, { true }, gut)
        assertEquals(WikiArtikel.Fehler.GESPERRT, g.fehler)
        assertEquals(1, abrufe)
        // 429, no network, unreadable, invalid language
        assertEquals(WikiArtikel.Fehler.GESPERRT, WikiArtikel.loadFrom("de", "A1", enc, { false }, { MarketApi.Antwort(429, null) }).fehler)
        assertEquals(WikiArtikel.Fehler.NETZ, WikiArtikel.loadFrom("de", "A2", enc, { false }, { MarketApi.Antwort(0, null) }).fehler)
        assertEquals(WikiArtikel.Fehler.LEER, WikiArtikel.loadFrom("de", "A3", enc, { false }, { MarketApi.Antwort(200, "<html/>") }).fehler)
        assertEquals(WikiArtikel.Fehler.LEER, WikiArtikel.loadFrom("../x", "A4", enc, { false }, gut).fehler)
        Unit
    }

    @Test fun pronunciationParenthesisInLeadIsDropped() {
        val roh = "Beispiel AG [ˈbaɪʃpiːl] (kurz Beispiel, deutsche Aussprache, englisch) ist ein erfundenes Unternehmen aus Musterstadt. " +
            "Die Firma (englisch Example Inc.) baut Werkzeuge. Der Gründer (auch: Erika [ˈɛʁɪka]) kam 1901 (anhören)."
        val a = WikiArtikel.prepareSparkline(roh).first().absaetze.first()
        // Pronunciation and language parentheses removed, other parentheses stay, no double spaces and no space before punctuation
        assertEquals("Beispiel AG ist ein erfundenes Unternehmen aus Musterstadt. Die Firma (englisch Example Inc.) baut Werkzeuge. Der Gründer (auch: Erika) kam 1901.", a)
        assertFalse(a.contains("  "))
        assertEquals("Beispiel AG ist ein Unternehmen.", WikiArtikel.prepareSparkline("Beispiel AG (englisch, deutsch) ist ein Unternehmen.").first().absaetze.first())
    }

    @Test fun filmAndDocumentaryListsLikeReferences() {
        val t = "Einleitung eines erfundenen Artikels.\n\n== Geschichte ==\nText der Geschichte.\n\n" +
            "== Filme und Dokumentationen ==\nEin Film (Deutschland 2017, 45 Minuten)\n\n=== Dokumentarfilme ===\nNoch ein Film\n\n" +
            "== Künstlerische Rezeption ==\nRoman und Spielfilm\n\n== Kritik ==\nText der Kritik."
        assertEquals(listOf("", "Geschichte", "Kritik"), WikiArtikel.prepareSparkline(t).map { it.titel })
    }

    @Test fun textKeysEqualInBothLanguages() {
        assertEquals(WikiArtikelTexte.keyOf(true), WikiArtikelTexte.keyOf(false))
        for (k in WikiArtikelTexte.keyOf(true)) {
            assertTrue(k, WikiArtikelTexte.text(true, k, "x").isNotBlank() && WikiArtikelTexte.text(false, k, "x").isNotBlank())
        }
    }
}
