package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Parser against a real excerpt of the English Wikipedia list (fetched 26.11.2026, Parsoid HTML with
// absolute links, tree lists and data-mw attributes). No network in the test.
class KonfliktWikiEchtTest {
    private fun excerptOf(): String {
        val f = listOf(
            File("src/test/resources/konflikte/wiki-en-auszug.html"),
            File("app/src/test/resources/konflikte/wiki-en-auszug.html"),
            File("../app/src/test/resources/konflikte/wiki-en-auszug.html"),
        ).first { it.isFile }
        return f.readText(Charsets.UTF_8)
    }

    private val eintraege by lazy { KonfliktWiki.parseHtml(excerptOf(), "en") }

    @Test
    fun titlesAreCleanAndSingle() {
        val namen = eintraege.map { it.name }
        assertTrue(namen.toString(), "Ecuadorian conflict" in namen)
        assertTrue(namen.toString(), "Civil conflict in the Philippines" in namen)
        assertTrue(namen.toString(), "Jamaican political conflict" in namen)
        assertTrue(namen.toString(), "Congolese conflicts" in namen)
        assertTrue(namen.toString(), "Myanmar civil war" in namen)
        assertTrue(namen.toString(), "Aftermath / Spillover of the Syrian civil war" in namen)
        assertTrue(namen.toString(), "Arab\u2013Israeli / Iran\u2013Israel proxy wars" in namen)
        assertTrue(namen.all { '(' !in it && '<' !in it && "--" !in it && it.length <= 60 })
    }

    @Test
    fun rankingsAreIgnored() {
        assertFalse(eintraege.any { it.name.startsWith("Rank") || it.name.contains("Deaths") })
        assertEquals(8, eintraege.size)
    }

    @Test
    fun yearLinkAndRegion() {
        val ecu = eintraege.first { it.name == "Ecuadorian conflict" }
        assertEquals("1993", ecu.beginn)
        assertEquals("South America", ecu.region)
        assertEquals("https://en.wikipedia.org/wiki/Terrorism_in_Ecuador", ecu.url)
        assertEquals("1943", eintraege.first { it.name == "Jamaican political conflict" }.beginn)
        assertNotNull(eintraege.firstOrNull { it.name == "Congolese conflicts" && it.beginn == "1960" })
        eintraege.forEach { assertTrue(it.url.startsWith("https://en.wikipedia.org/wiki/")) }
    }

    @Test
    fun intensitiesOfSections() {
        assertEquals(KonfliktWiki.INT_SCHWER, eintraege.first { it.name == "Myanmar civil war" }.intensitaet)
        assertEquals(KonfliktWiki.INT_KRIEG, eintraege.first { it.name == "Ecuadorian conflict" }.intensitaet)
        assertEquals(KonfliktWiki.INT_BEGRENZT, eintraege.first { it.name == "Jamaican political conflict" }.intensitaet)
        assertEquals(KonfliktWiki.INT_SCHARMUETZEL, eintraege.first { it.name == "Ethnic conflict in Ghana" }.intensitaet)
    }

    @Test
    fun regionInAppLanguage() {
        assertEquals("S\u00fcdamerika", KonfliktWiki.localizedRegion("South America", true))
        assertEquals("Nordamerika", KonfliktWiki.localizedRegion("North America", true))
        assertEquals("Asien", KonfliktWiki.localizedRegion("Asia", true))
        assertEquals("Oceania", KonfliktWiki.localizedRegion("Oceania", false))
        assertEquals("Africa", KonfliktWiki.localizedRegion("Afrika", false))
        assertEquals("Unbekannt", KonfliktWiki.localizedRegion("Unbekannt", true))
    }
}
