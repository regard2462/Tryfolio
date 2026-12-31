package app.tryfolio.engine

import app.tryfolio.i18n.Konflikte084Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// pure offline unit test (no network!) for Wikipedia conflict parsing, matching against UCDP conflicts
// from assets/globus/konflikte.json, Wikipedia link mapping and bilingual texts.
class Fassung084KonflikteTest {

    private fun loadUcdpSnapshot(): Konflikte.Stand {
        val kandidaten = listOf(
            File("src/main/assets/globus/konflikte.json"),
            File("app/src/main/assets/globus/konflikte.json"),
            File("../app/src/main/assets/globus/konflikte.json"),
        )
        val datei = kandidaten.firstOrNull { it.isFile }
            ?: error("assets/globus/konflikte.json nicht gefunden (cwd=${File(".").absolutePath})")
        return requireNotNull(Konflikte.readFrom(datei.readText(Charsets.UTF_8)))
    }

    private fun loadConflictExplanations(): LageErklaerungen.Datei? {
        val kandidaten = listOf(
            File("src/main/assets/welt/erklaerungen.json"),
            File("app/src/main/assets/welt/erklaerungen.json"),
            File("../app/src/main/assets/welt/erklaerungen.json"),
        )
        return kandidaten.firstOrNull { it.isFile }?.let { LageErklaerungen.readFrom(it.readText(Charsets.UTF_8)) }
    }

    private val beispielEnHtml = """
        <!DOCTYPE html>
        <html lang="en"><body>
        <div id="mw-content-text">
          <h2><span class="mw-headline">Major wars (10,000 or more combat-related deaths in current or past year)</span></h2>
          <table class="wikitable sortable"><tbody>
            <tr><th>Start of conflict</th><th>Conflict</th><th>Continent</th><th>Location</th><th>Cumulative fatalities</th></tr>
            <tr><td>2014</td><td><a href="/wiki/Russo-Ukrainian_war" title="Russo-Ukrainian war">Russo-Ukrainian war</a><sup><a href="#cite_note-1">[1]</a></sup></td><td>Europe</td><td><a href="/wiki/Ukraine">Ukraine</a>, <a href="/wiki/Russia">Russia</a></td><td>500,000+</td></tr>
            <tr><td>2023</td><td><a href="/wiki/Sudanese_civil_war_(2023%E2%80%93present)">Sudanese civil war</a></td><td>Africa</td><td><a href="/wiki/Sudan">Sudan</a></td><td>150,000+</td></tr>
            <tr><td>2021</td><td><a href="/wiki/Myanmar_civil_war_(2021%E2%80%93present)">Myanmar civil war</a></td><td>Asia</td><td><a href="/wiki/Myanmar">Myanmar</a></td><td>75,000+</td></tr>
            <tr><td>2023</td><td><a href="/wiki/Gaza_war">Gaza war</a></td><td>Middle East</td><td><a href="/wiki/Israel">Israel</a>, <a href="/wiki/Palestine">Palestine</a></td><td>50,000+</td></tr>
          </tbody></table>
          <h2><span class="mw-headline">Wars (1,000–9,999 combat-related deaths in current or past year)</span></h2>
          <table class="wikitable sortable"><tbody>
            <tr><th>Start of conflict</th><th>Conflict</th><th>Continent</th><th>Location</th><th>Cumulative fatalities</th></tr>
            <tr><td>2006</td><td><a href="/wiki/Mexican_drug_war">Mexican drug war</a></td><td>Americas</td><td><a href="/wiki/Mexico">Mexico</a></td><td>400,000+</td></tr>
            <tr><td>2020</td><td><a href="/wiki/Gang_war_in_Haiti">Gang war in Haiti</a></td><td>Americas</td><td><a href="/wiki/Haiti">Haiti</a></td><td>12,000+</td></tr>
          </tbody></table>
          <h2><span class="mw-headline">Minor conflicts (100–999 combat-related deaths in current or past year)</span></h2>
          <table class="wikitable sortable"><tbody>
            <tr><th>Start of conflict</th><th>Conflict</th><th>Continent</th><th>Location</th><th>Cumulative fatalities</th></tr>
            <tr><td>2024</td><td><a href="/wiki/Ecuadorian_conflict">Ecuadorian conflict</a></td><td>Americas</td><td><a href="/wiki/Ecuador">Ecuador</a></td><td>1,200+</td></tr>
            <tr><td>2012</td><td><a href="/wiki/Mali_War">Mali War</a></td><td>Africa</td><td><a href="/wiki/Mali">Mali</a></td><td>25,000+</td></tr>
          </tbody></table>
        </div>
        </body></html>
    """.trimIndent()

    private val beispielDeHtml = """
        <!DOCTYPE html>
        <html lang="de"><body>
        <div id="mw-content-text">
          <h2>Afrika</h2>
          <table class="wikitable"><tbody>
            <tr><th>Beginn</th><th>Konflikt</th><th>Länder</th><th>Art</th></tr>
            <tr><td>2023</td><td><a href="/wiki/Krieg_im_Sudan_(seit_2023)">Krieg im Sudan</a></td><td><a href="/wiki/Sudan">Sudan</a></td><td>Großer Krieg</td></tr>
          </tbody></table>
          <h2>Amerika</h2>
          <table class="wikitable"><tbody>
            <tr><th>Beginn</th><th>Konflikt</th><th>Länder</th><th>Art</th></tr>
            <tr><td>2006</td><td><a href="/wiki/Drogenkrieg_in_Mexiko">Drogenkrieg in Mexiko</a></td><td><a href="/wiki/Mexiko">Mexiko</a></td><td>Krieg</td></tr>
            <tr><td>2024</td><td><a href="/wiki/Konflikt_in_Ecuador">Konflikt in Ecuador</a></td><td><a href="/wiki/Ecuador">Ecuador</a></td><td>Begrenzter Konflikt</td></tr>
          </tbody></table>
        </div>
        </body></html>
    """.trimIndent()

    @Test
    fun parseEnHtmlExtractsFactsAndLinks() {
        val stand = KonfliktWiki.parseConflictPage(beispielEnHtml, "en", 1_700_000_000_000L)
        assertNotNull(stand)
        stand!!
        assertEquals("en", stand.sprache)
        assertEquals(KonfliktWiki.EN_LISTE_URL, stand.listeUrl)
        assertTrue(stand.listeUrl.startsWith("https://en.wikipedia.org/wiki/"))
        assertEquals(8, stand.eintraege.size)

        val ukr = stand.eintraege.first { it.name == "Russo-Ukrainian war" }
        assertEquals("Europe", ukr.region)
        assertEquals("2014", ukr.beginn)
        assertEquals(KonfliktWiki.INT_SCHWER, ukr.intensitaet)
        assertEquals("https://en.wikipedia.org/wiki/Russo-Ukrainian_war", ukr.url)
        assertTrue("Ukraine" in ukr.laender)

        val mex = stand.eintraege.first { it.name == "Mexican drug war" }
        assertEquals("Americas", mex.region)
        assertEquals("2006", mex.beginn)
        assertEquals(KonfliktWiki.INT_KRIEG, mex.intensitaet)
        assertEquals("https://en.wikipedia.org/wiki/Mexican_drug_war", mex.url)

        val ecu = stand.eintraege.first { it.name == "Ecuadorian conflict" }
        assertEquals(KonfliktWiki.INT_BEGRENZT, ecu.intensitaet)
        assertEquals("2024", ecu.beginn)

        // no long running text (CC BY-SA 4.0)
        assertTrue(stand.eintraege.all { it.name.length <= 140 && it.region.length <= 60 })
    }

    @Test
    fun parseDeHtmlExtractsRegionAndIntensity() {
        val stand = KonfliktWiki.parseConflictPage(beispielDeHtml, "de", 1_700_000_000_000L)
        assertNotNull(stand)
        stand!!
        assertEquals("de", stand.sprache)
        assertEquals(KonfliktWiki.DE_LISTE_URL, stand.listeUrl)
        assertTrue(stand.listeUrl.startsWith("https://de.wikipedia.org/wiki/"))
        assertEquals(3, stand.eintraege.size)

        val mex = stand.eintraege.first { it.name == "Drogenkrieg in Mexiko" }
        assertEquals("Amerika", mex.region)
        assertEquals("2006", mex.beginn)
        assertEquals(KonfliktWiki.INT_KRIEG, mex.intensitaet)
        assertEquals("https://de.wikipedia.org/wiki/Drogenkrieg_in_Mexiko", mex.url)
    }

    @Test
    fun faultyResponseYieldsNullWithoutCrash() {
        assertNull(KonfliktWiki.parseConflictPage("", "en", 0L))
        assertNull(KonfliktWiki.parseConflictPage("   ", "en", 0L))
        assertNull(KonfliktWiki.parseConflictPage("<html><body><p>Kein Inhalt</p></body></html>", "en", 0L))
        assertNull(KonfliktWiki.parseConflictPage("<table class=\"wikitable\"><tr><th>Ohne Konflikt</th></tr><tr><td>x</td></tr></table>", "de", 0L))
    }

    @Test
    fun matchingAgainstUcdpFiltersKnownAndKeepsNew() {
        val ucdp = loadUcdpSnapshot()
        val erk = loadConflictExplanations()
        val stand = requireNotNull(KonfliktWiki.parseConflictPage(beispielEnHtml, "en", 1_700_000_000_000L))

        val weitere = KonfliktWiki.reconcile(stand.eintraege, ucdp, null, erk)
        val namen = weitere.map { it.name }.toSet()

        // already contained in UCDP -> filtered out
        assertFalse("Russo-Ukrainian war" in namen)
        assertFalse("Sudanese civil war" in namen)
        assertFalse("Myanmar civil war" in namen)
        assertFalse("Gaza war" in namen)
        assertFalse("Gang war in Haiti" in namen)
        assertFalse("Mali War" in namen)

        // not in UCDP 2025 -> stays as additional conflict for the Wikipedia card
        assertTrue("Mexican drug war" in namen)
        assertTrue("Ecuadorian conflict" in namen)
        assertEquals(2, weitere.size)
    }

    @Test
    fun germanListMatchingDropsSudanKeepsMexicoAndEcuador() {
        val ucdp = loadUcdpSnapshot()
        val erk = loadConflictExplanations()
        val stand = requireNotNull(KonfliktWiki.parseConflictPage(beispielDeHtml, "de", 1_700_000_000_000L))

        val weitere = KonfliktWiki.reconcile(stand.eintraege, ucdp, null, erk)
        val namen = weitere.map { it.name }.toSet()

        assertFalse("Krieg im Sudan" in namen)
        assertTrue("Drogenkrieg in Mexiko" in namen)
        assertTrue("Konflikt in Ecuador" in namen)
    }

    @Test
    fun everyUcdpConflictHasValidWikipediaLink() {
        val ucdp = loadUcdpSnapshot()
        val alleSchluessel = ucdp.nachLand.values.flatten().map { it.seiteA + "|" + it.seiteB }.distinct()
        assertTrue("UCDP-Konflikte muessen geladen sein", alleSchluessel.size >= 50)

        for (schluessel in alleSchluessel) {
            assertTrue("Kuratierten Wikipedia-Link erwartet fuer: $schluessel", KonfliktWiki.hasCuratedLink(schluessel))
            val deLink = KonfliktWiki.wikiLink(schluessel, deutsch = true)
            val enLink = KonfliktWiki.wikiLink(schluessel, deutsch = false)
            assertTrue("Ungueltiger DE-Link fuer $schluessel: $deLink", deLink.startsWith("https://de.wikipedia.org/wiki/") || deLink.startsWith("https://en.wikipedia.org/wiki/"))
            assertTrue("Ungueltiger EN-Link fuer $schluessel: $enLink", enLink.startsWith("https://en.wikipedia.org/wiki/"))
        }

        // German preferred, otherwise English
        assertEquals(
            "https://de.wikipedia.org/wiki/Russisch-Ukrainischer_Krieg",
            KonfliktWiki.wikiLink("Government of Russia (Soviet Union)|Government of Ukraine", deutsch = true),
        )
        assertEquals(
            "https://en.wikipedia.org/wiki/Russo-Ukrainian_war",
            KonfliktWiki.wikiLink("Government of Russia (Soviet Union)|Government of Ukraine", deutsch = false),
        )
        // without German article, German falls back to the English Wikipedia article
        assertEquals(
            "https://en.wikipedia.org/wiki/Insurgency_in_Southeastern_Nigeria",
            KonfliktWiki.wikiLink("Government of Nigeria|IPOB", deutsch = true),
        )
        // unknown future conflict yields a clean fallback link
        val rueckfall = KonfliktWiki.wikiLink("Government of Fantasialand|Rebellen", deutsch = true)
        assertTrue(rueckfall.startsWith("https://de.wikipedia.org/"))
    }

    @Test
    fun bilingualTextsCompleteAndCompliant() {
        val deKeys = Konflikte084Texte.keyOf(true)
        val enKeys = Konflikte084Texte.keyOf(false)
        assertEquals(deKeys, enKeys)
        for (k in deKeys) {
            val de = Konflikte084Texte.text(true, k, "5")
            val en = Konflikte084Texte.text(false, k, "5")
            assertTrue("Leerer DE-Text fuer $k", de.isNotBlank())
            assertTrue("Leerer EN-Text fuer $k", en.isNotBlank())
            assertFalse("Gedankenstrich in DE $k: $de", "—" in de || "–" in de)
            assertFalse("Gedankenstrich in EN $k: $en", "—" in en || "–" in en)
            assertFalse("Semikolon in DE $k: $de", ";" in de)
            assertFalse("Semikolon in EN $k: $en", ";" in en)
        }
    }
}
