package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Country sheet 0.78: economy section from Wikipedia (own article, otherwise the section of the country article), scale of the
// share bars, distribution of the fields, labelling of the tiles and common year.
class Fassung078LaenderblattTest {
    private val titel = """{"stand":"x","t":{
        "BW":["Wirtschaft Botswanas","Economy of Botswana","Botswana","Botswana"],
        "AD":["","Economy of Andorra","Andorra","Andorra"],
        "XX":["","","","Somewhere"]}}"""

    // Shortened responses of the Wikimedia API: summary after a redirect to the country article
    private val zusammenfassungLand = """{"type":"standard","title":"Botswana","titles":{"canonical":"Botswana","normalized":"Botswana"},
        "extract":"Botswana, nach amtlicher deutscher Schreibweise Republik Botsuana, ist ein Binnenstaat im südlichen Afrika.",
        "content_urls":{"desktop":{"page":"https://de.wikipedia.org/wiki/Botswana"}}}"""
    private val zusammenfassungWirtschaft = """{"type":"standard","title":"Economy of Botswana",
        "extract":"The economy of Botswana is currently one of the world's fastest growing economies.",
        "content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Economy_of_Botswana"}}}"""

    // Full text of the country article with a redirect to the section
    private val seite = """{"batchcomplete":true,"query":{
        "normalized":[{"fromencoded":false,"from":"Wirtschaft_Botswanas","to":"Wirtschaft Botswanas"}],
        "redirects":[{"from":"Wirtschaft Botswanas","to":"Botswana","tofragment":"Wirtschaft"}],
        "pages":[{"pageid":1,"ns":0,"title":"Botswana","extract":"Botswana ist ein Binnenstaat im südlichen Afrika.\n\n\n== Geographie ==\nDas Land liegt im Kalahari-Becken.\n\n\n=== Klima ===\nEs ist trocken.\n\n\n== Wirtschaft ==\n\n\n=== Allgemeines ===\nDas Bruttoinlandsprodukt (BIP) Botswanas betrug im Jahr 2023 19,4 Milliarden US-Dollar.\nIm Global Competitiveness Index belegt Botswana Platz 63 von 137 Ländern.\n\n\n=== Bodenschätze ===\n\nDas Einkommen beruht auf Diamanten.\n\n\n== Infrastruktur ==\nStraßen und Bahn."}]}}"""

    @Test
    fun ownArticleOnlyInAppLanguage() {
        val de = LaenderDaten.parseOwnWikiTitle(titel, "BW", true)!!
        assertEquals(LaenderDaten.Artikel("de", "Wirtschaft Botswanas"), de.wirtschaft)
        assertEquals(LaenderDaten.Artikel("de", "Botswana"), de.land)
        assertEquals(LaenderDaten.Artikel("en", "Economy of Botswana"), LaenderDaten.parseOwnWikiTitle(titel, "BW", false)!!.wirtschaft)
        // Without a German economy article there is no English substitute: then the section of the German country article counts
        val ad = LaenderDaten.parseOwnWikiTitle(titel, "AD", true)!!
        assertNull(ad.wirtschaft)
        assertEquals(LaenderDaten.Artikel("de", "Andorra"), ad.land)
        // If the country article is missing in the own language, the one in the other
        assertEquals(LaenderDaten.Artikel("en", "Somewhere"), LaenderDaten.parseOwnWikiTitle(titel, "XX", true)!!.land)
        assertNull(LaenderDaten.parseOwnWikiTitle(titel, "ZZ", true))
    }

    @Test
    fun redirectToCountryArticleDoesNotCount() {
        // "Wirtschaft Botswanas" redirects to "Botswana": the introduction of the country is not an economy text
        assertEquals("Botswana", LaenderDaten.extractTitle(zusammenfassungLand))
        assertFalse(LaenderDaten.isEconomyArticle("Botswana", "Wirtschaft Botswanas", "Botswana"))
        assertTrue(LaenderDaten.isEconomyArticle(LaenderDaten.extractTitle(zusammenfassungWirtschaft), "Economy of Botswana", "Botswana"))
        // Underscores and spelling of the requested title
        assertTrue(LaenderDaten.isEconomyArticle("Wirtschaft Islands", "Wirtschaft_Islands", "Island"))
        // A redirect to a differently named economy article stays valid
        assertTrue(LaenderDaten.isEconomyArticle("Economy of the Republic of Ireland", "Economy of Ireland", "Republic of Ireland"))
        // A redirect to a differently named country article does not count
        assertFalse(LaenderDaten.isEconomyArticle("Timor-Leste", "Wirtschaft Osttimors", "Osttimor"))
        assertFalse(LaenderDaten.isEconomyArticle(null, "Wirtschaft Botswanas", "Botswana"))
        assertNull(LaenderDaten.extractTitle("""{"type":"disambiguation","title":"Wirtschaft"}"""))
    }

    @Test
    fun economySectionOfTheCountryArticle() {
        val s = LaenderDaten.pageFor(seite)!!
        assertEquals("Botswana", s.titel)
        assertEquals("Wirtschaft", s.abschnitt)
        val a = LaenderDaten.sectionOf(s.text, listOfNotNull(s.abschnitt) + LaenderDaten.economySectionNames("de"))!!
        assertEquals("Wirtschaft", a.kopf)
        assertTrue(a.text.startsWith("Das Bruttoinlandsprodukt (BIP) Botswanas betrug im Jahr 2023 19,4 Milliarden US-Dollar."))
        // Subheadings are not part of the text, the next main section does not belong to it
        assertFalse("==" in a.text)
        assertFalse("Allgemeines" in a.text)
        assertTrue("Diamanten" in a.text)
        assertFalse("Straßen" in a.text)
        assertFalse("Binnenstaat" in a.text)
        assertEquals("https://de.wikipedia.org/wiki/Botswana#Wirtschaft", LaenderDaten.sectionUrl("de", "Botswana", a.kopf))
    }

    @Test
    fun sectionWithTitleSuffixAndWithoutSection() {
        val text = "Einleitung.\n\n== History ==\nOld.\n\n== Economy and infrastructure ==\nMining dominates.\n\n== Culture ==\nMusic."
        val a = LaenderDaten.sectionOf(text, LaenderDaten.economySectionNames("en"))!!
        assertEquals("Economy and infrastructure", a.kopf)
        assertEquals("Mining dominates.", a.text)
        assertEquals("https://en.wikipedia.org/wiki/Some_Land#Economy_and_infrastructure", LaenderDaten.sectionUrl("en", "Some Land", a.kopf))
        // The exact heading takes precedence over one with a suffix
        val beide = "== Economy and trade ==\nA.\n\n== Economy ==\nB."
        assertEquals("B.", LaenderDaten.sectionOf(beide, listOf("Economy"))!!.text)
        // Without a section or with an empty section no text: then only the reference to the country article remains
        assertNull(LaenderDaten.sectionOf("Einleitung.\n\n== Geschichte ==\nAlt.", LaenderDaten.economySectionNames("de")))
        assertNull(LaenderDaten.sectionOf("== Wirtschaft ==\n\n== Kultur ==\nMusik.", LaenderDaten.economySectionNames("de")))
        // A subheading "Wirtschaft" in another section does not count
        assertNull(LaenderDaten.sectionOf("== Geschichte ==\n=== Wirtschaft ===\nFrueher.", LaenderDaten.economySectionNames("de")))
        assertNull(LaenderDaten.pageFor("""{"query":{"pages":[{"title":"X","missing":true}]}}"""))
        assertNull(LaenderDaten.pageFor("kaputt"))
        assertNotNull(LaenderDaten.articleTextUrl("de", "Vereinigte Staaten").takeIf { it.endsWith("titles=Vereinigte_Staaten") && "explaintext=1" in it })
    }

    @Test
    fun shareBarsOnScaleZeroToHundred() {
        // 63.9 % fills almost two thirds, even as the largest entry of the list
        assertEquals(0.639f, Blattaufbau.barFraction(63.9), 1e-6f)
        assertEquals(0.269f, Blattaufbau.barFraction(26.9), 1e-6f)
        assertEquals(1f, Blattaufbau.barFraction(100.0), 0f)
        assertEquals(1f, Blattaufbau.barFraction(140.0), 0f)
        assertEquals(0f, Blattaufbau.barFraction(-3.0), 0f)
        assertEquals(0f, Blattaufbau.barFraction(Double.NaN), 0f)
    }

    @Test
    fun fieldsSplitEvenlyIntoTwoColumns() {
        // Nine narrow fields: four pairs and a last field, not seven left and two right
        val neun = Blattaufbau.fieldRows(List(9) { false })
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4, 5), listOf(6, 7), listOf(8)), neun)
        // A wide field stands alone; if it follows an open narrow field, it waits for that field's neighbour
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4)), Blattaufbau.fieldRows(listOf(false, false, true, false, false)))
        assertEquals(listOf(listOf(0, 2), listOf(1), listOf(3)), Blattaufbau.fieldRows(listOf(false, true, false, false)))
        // Japan: capital, currency, form of government (wide), area, head of state, head of government, time zone, official language, memberships
        val japan = Blattaufbau.fieldRows(listOf(false, false, true, false, false, false, false, false, false))
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4), listOf(5, 6), listOf(7, 8)), japan)
        // Missing fields: every field appears exactly once, at most one row with a single narrow field
        for (n in 0..9) for (maske in 0 until (1 shl n)) {
            val breit = List(n) { (maske shr it) and 1 == 1 }
            val z = Blattaufbau.fieldRows(breit)
            assertEquals((0 until n).toList(), z.flatten().sorted())
            assertTrue(z.all { it.size == 2 && it.none { i -> breit[i] } || it.size == 1 })
            assertTrue(z.count { it.size == 1 && !breit[it[0]] } <= 1)
        }
        assertTrue(Blattaufbau.fieldRows(emptyList()).isEmpty())
    }

    @Test
    fun tileShowsOnlyWholeNames() {
        // Widths: full name, symbol. If the name fits, it is shown; otherwise the symbol; otherwise nothing
        assertEquals(0, Blattaufbau.tileNameIndex(listOf(80, 40), 100))
        assertEquals(1, Blattaufbau.tileNameIndex(listOf(120, 40), 100))
        assertEquals(-1, Blattaufbau.tileNameIndex(listOf(120, 110), 100))
        // Without a symbol (width 0) the tile stays empty instead of cutting off the name
        assertEquals(-1, Blattaufbau.tileNameIndex(listOf(120, 0), 100))
        assertEquals(0, Blattaufbau.tileNameIndex(listOf(100, 0), 100))
    }

    @Test
    fun yearOnceInsteadOfEveryRow() {
        assertEquals(2024, Blattaufbau.commonYear(listOf(2024, 2024, 2024, 2024)))
        // Different years or rows without a year: the year stays on the row
        assertNull(Blattaufbau.commonYear(listOf(2024, 2023, 2024)))
        assertNull(Blattaufbau.commonYear(listOf(2024, null, 2024)))
        assertNull(Blattaufbau.commonYear(listOf(null, null)))
        assertNull(Blattaufbau.commonYear(emptyList()))
    }
}
