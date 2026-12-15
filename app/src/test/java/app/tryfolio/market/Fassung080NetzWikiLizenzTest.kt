package app.tryfolio.market

import app.tryfolio.data.Lang
import app.tryfolio.engine.Netz
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.WikiQuellen
import app.tryfolio.ui.netzBlattQuellen
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

// Lizenzpflichten bei Wikipedia-Text (CC BY-SA 4.0) und Commons-Bildern: extmetadata lesen, unfreie Bilder weglassen,
// Quellentexte mit Titel, Lizenzlink, Kuerzungshinweis, Urheber.
class Fassung080NetzWikiLizenzTest {

    // [0.90] Die Quellentexte folgen der globalen Sprache: der Test setzt Deutsch und stellt die vorherige Sprache danach wieder her,
    // damit er in jeder Reihenfolge der Testklassen gleich ausfaellt
    private var vorherigeSprache = I18n.lang
    @Before fun spracheDeutsch() { vorherigeSprache = I18n.lang; I18n.lang = Lang.DE }
    @After fun spracheZurueck() { I18n.lang = vorherigeSprache }

    private fun antwort(meta: String) =
        """{"batchcomplete":"","query":{"pages":{"4711":{"pageid":4711,"ns":6,"title":"File:Beispiel.jpg","imageinfo":[{"extmetadata":{$meta}}]}}}}"""

    private fun feld(name: String, wert: String) = """"$name":{"value":"$wert","source":"commons-desc-page"}"""

    // ------------------------------------------------------------ extmetadata lesen

    @Test fun fassung080BildLizenzAusExtmetadataMitHtmlImUrheber() {
        val artist = """<a href=\"//commons.wikimedia.org/wiki/User:Foo\" title=\"User:Foo\">Foo&nbsp;Bar</a> &amp; <span>Baz</span><br />Fotograf O&#39;Brien"""
        val l = NetzWiki.bildLizenz(antwort(listOf(
            feld("LicenseShortName", "CC BY-SA 4.0"),
            feld("LicenseUrl", "http://creativecommons.org/licenses/by-sa/4.0"),
            feld("Artist", artist),
        ).joinToString(",")))!!
        assertEquals("Foo Bar & Baz Fotograf O'Brien", l.urheber)
        assertEquals("CC BY-SA 4.0", l.lizenz)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0", l.lizenzUrl)
    }

    @Test fun fassung080BildLizenzOhneUrheberUndOhneLizenzadresse() {
        val l = NetzWiki.bildLizenz(antwort(feld("LicenseShortName", "Public domain")))!!
        assertEquals("", l.urheber)
        assertEquals("Public domain", l.lizenz)
        assertEquals("", l.lizenzUrl)
        // Eine Lizenzadresse ausserhalb von Creative Commons wird nicht verlinkt
        val f = NetzWiki.bildLizenz(antwort(feld("LicenseShortName", "CC0") + "," + feld("LicenseUrl", "https://example.org/x")))!!
        assertEquals("", f.lizenzUrl)
    }

    @Test fun fassung080BildLizenzFehlendeAngabenGebenKeinBild() {
        // Ohne Lizenz, ohne Metadaten, ohne Datei, kaputte Antwort
        assertNull(NetzWiki.bildLizenz(antwort(feld("Artist", "Foo"))))
        assertNull(NetzWiki.bildLizenz("""{"query":{"pages":{"-1":{"ns":6,"title":"File:X.jpg","missing":"","imagerepository":""}}}}"""))
        assertNull(NetzWiki.bildLizenz("""{"query":{"pages":{"1":{"imageinfo":[{}]}}}}"""))
        assertNull(NetzWiki.bildLizenz(antwort(feld("LicenseShortName", ""))))
        assertNull(NetzWiki.bildLizenz("<html>gesperrt</html>"))
        assertNull(NetzWiki.bildLizenz("""{"error":{"code":"ratelimited"}}"""))
    }

    @Test fun fassung080UnfreieLizenzGibtKeinBild() {
        for (l in listOf("CC BY-NC 4.0", "CC BY-ND 4.0", "CC BY-NC-SA 3.0", "GFDL", "Fair use", "Copyrighted free use", "All rights reserved", "Attribution")) {
            assertNull(l, NetzWiki.bildLizenz(antwort(feld("LicenseShortName", l))))
        }
        // Von Commons als unfrei gekennzeichnet, auch bei sonst freiem Kurznamen
        assertNull(NetzWiki.bildLizenz(antwort(feld("LicenseShortName", "CC BY 4.0") + "," + feld("NonFree", "true"))))
    }

    @Test fun fassung080FreieLizenzenWerdenErkannt() {
        for (l in listOf("CC0", "CC0 1.0", "Public domain", "PD-textlogo", "Gemeinfrei", "CC BY 2.0", "CC BY 4.0", "CC BY-SA 3.0", "CC BY-SA 4.0", "CC BY-SA 2.5 de", "CC-BY-SA-4.0")) {
            assertTrue(l, NetzWiki.freieLizenz(l))
            assertNotNull(l, NetzWiki.bildLizenz(antwort(feld("LicenseShortName", l))))
        }
        assertFalse(NetzWiki.freieLizenz("PDF"))
    }

    @Test fun fassung080KlartextAusHtml() {
        assertEquals("A & B <c> \"d\"", NetzWiki.klartext("<b>A</b>  &amp;\n B &lt;c&gt; &quot;d&quot;"))
        assertEquals("Jörg", NetzWiki.klartext("J&#246;rg"))
        assertEquals("Jörg", NetzWiki.klartext("J&#xF6;rg"))
        assertEquals("&lt;", NetzWiki.klartext("&amp;lt;"))
        assertEquals("", NetzWiki.klartext("<span></span>"))
    }

    // ------------------------------------------------------------ Ganzer Weg

    private class Falsch(val antworten: List<Pair<String, String>>) {
        val adressen = ArrayList<String>()
        suspend fun holen(url: String): String? {
            adressen += url
            return antworten.firstOrNull { url.contains(it.first) }?.second ?: """{"query":{"search":[]}}"""
        }
    }

    private val nvidia = Netz.Knoten("NVDA", Netz.Typ.FIRMA, "NVIDIA", cik = "1045810", wikidata = "Q182477")
    private val graph = Netz.Graph(mapOf(nvidia.id to nvidia), emptyList())
    private val eintrag = """{"entities":{"Q182477":{"labels":{"en":{"language":"en","value":"Nvidia"}},"descriptions":{},
        "sitelinks":{"dewiki":{"site":"dewiki","title":"Nvidia"}},"claims":{}}}}"""
    private val kurzfassung = """{"type":"standard","title":"Nvidia","wikibase_item":"Q182477","lang":"de",
        "thumbnail":{"source":"https://upload.wikimedia.org/wikipedia/commons/thumb/2/21/Nvidia_logo.svg/330px-Nvidia_logo.svg.png","width":330,"height":222},
        "content_urls":{"desktop":{"page":"https://de.wikipedia.org/wiki/Nvidia"}},
        "extract":"Die Nvidia Corporation ist ein US-amerikanisches Unternehmen mit Sitz in Santa Clara, Kalifornien."}"""

    private fun laden(commons: String?): NetzWiki.Profil? = runBlocking {
        val f = Falsch(listOf("ids=Q182477" to eintrag, "page/summary/Nvidia" to kurzfassung, "commons.wikimedia.org/w/api.php" to (commons ?: "")))
        NetzWiki.laden(nvidia, graph, null, "de", { it }, { false }) { url ->
            if (url.contains("commons.wikimedia.org") && commons == null) null else f.holen(url)
        }
    }

    @Test fun fassung080ProfilMitFreiemBildTraegtUrheberUndLizenz() {
        val p = laden(antwort(feld("LicenseShortName", "CC BY-SA 4.0") + "," + feld("Artist", "Foo")))!!
        assertTrue(p.bildFrei())
        assertFalse(p.bildOffen())
        assertEquals("Foo", p.bildUrheber)
        assertEquals("CC BY-SA 4.0", p.bildLizenz)
        assertEquals("https://commons.wikimedia.org/wiki/File:Nvidia_logo.svg", p.bildSeite)
    }

    @Test fun fassung080ProfilMitUnfreiemBildHatKeinBild() {
        val p = laden(antwort(feld("LicenseShortName", "CC BY-NC 4.0")))!!
        assertEquals("", p.bild)
        assertEquals("", p.bildSeite)
        assertFalse(p.bildFrei())
        assertFalse(p.bildOffen())
        assertTrue(p.auszug.startsWith("Die Nvidia Corporation"))
    }

    @Test fun fassung080ProfilOhneErreichbaresCommonsFragtSpaeterNeu() {
        val p = laden(null)!!
        assertEquals("", p.bild)
        assertFalse(p.bildFrei())
        assertTrue(p.bildOffen())
        assertTrue(p.auszug.startsWith("Die Nvidia Corporation"))
    }

    @Test fun fassung080AlterSpeicherstandOhneLizenzIstOffenUndZeigtKeinBild() {
        val alt = Json { ignoreUnknownKeys = true }.decodeFromString(
            NetzWiki.Profil.serializer(),
            """{"qid":"Q1","bild":"https://upload.wikimedia.org/x.jpg","bildSeite":"https://commons.wikimedia.org/wiki/File:A.jpg"}""",
        )
        assertTrue(alt.bildOffen())
        assertFalse(alt.bildFrei())
    }

    @Test fun fassung080LizenzabfrageNutztDieAdresseDerCommonsApi() {
        assertEquals(
            "https://commons.wikimedia.org/w/api.php?action=query&titles=File:A_b.jpg&prop=imageinfo&iiprop=extmetadata&format=json",
            NetzWiki.bildLizenzAdresse("A_b.jpg"),
        )
    }

    // ------------------------------------------------------------ Quellentexte

    @Test fun fassung080WikipediaQuelleMitTitelLizenzlinkUndKuerzung() {
        val de = WikiQuellen.artikel("https://de.wikipedia.org/wiki/Nvidia", "Nvidia", true, true)
        assertEquals("Wikipedia, „Nvidia“ (CC BY-SA 4.0, gekürzt)", de[0].name)
        assertEquals("https://de.wikipedia.org/wiki/Nvidia", de[0].url)
        assertEquals("Lizenz CC BY-SA 4.0", de[1].name)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/deed.de", de[1].url)
        val en = WikiQuellen.artikel("https://en.wikipedia.org/wiki/Nvidia", "Nvidia", true, false)
        assertEquals("Wikipedia, “Nvidia” (CC BY-SA 4.0, shortened)", en[0].name)
        assertEquals("License CC BY-SA 4.0", en[1].name)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/deed.en", en[1].url)
    }

    @Test fun fassung080WikipediaTitelAusDerAdresseUndOhneTitel() {
        assertEquals("München (Stadt)", WikiQuellen.titelAusAdresse("https://de.wikipedia.org/wiki/M%C3%BCnchen_(Stadt)#Geschichte"))
        assertEquals("Nvidia", WikiQuellen.titelAusAdresse("https://en.wikipedia.org/wiki/Nvidia?x=1"))
        assertNull(WikiQuellen.titelAusAdresse("https://www.wikipedia.org/"))
        assertNull(WikiQuellen.titelAusAdresse(null))
        val ohne = WikiQuellen.artikel(null, null, true, true)
        assertEquals("Wikipedia (CC BY-SA 4.0, gekürzt)", ohne[0].name)
        assertNull(ohne[0].url)
        // Tabellen und Listen ohne Textauszug tragen keinen Kuerzungshinweis
        assertEquals("Wikipedia, „List of x“ (CC BY-SA 4.0)", WikiQuellen.name("List of x", false, true))
    }

    @Test fun fassung080BildQuelleMitUrheberLizenzUndLinks() {
        val l = WikiQuellen.bild("Foo Bar", "CC BY 2.0", "https://creativecommons.org/licenses/by/2.0", "https://commons.wikimedia.org/wiki/File:A.jpg", true)
        assertEquals("Bild: Foo Bar, CC BY 2.0", l[0].name)
        assertEquals("https://commons.wikimedia.org/wiki/File:A.jpg", l[0].url)
        assertEquals("Lizenz CC BY 2.0", l[1].name)
        assertEquals("https://creativecommons.org/licenses/by/2.0", l[1].url)
        val ohne = WikiQuellen.bild("", "Public domain", "", "https://commons.wikimedia.org/wiki/File:A.jpg", false)
        assertEquals(1, ohne.size)
        assertEquals("Image: Public domain", ohne[0].name)
        assertTrue(WikiQuellen.bild("Foo", "", "", "x", true).isEmpty())
    }

    @Test fun fassung080BlattQuellenFuehrenBildNurMitBekannterLizenz() {
        val frei = NetzWiki.Profil(
            qid = "Q182477", titel = "Nvidia", artikel = "https://de.wikipedia.org/wiki/Nvidia", auszug = "Text",
            bild = "https://upload.wikimedia.org/a.jpg", bildSeite = "https://commons.wikimedia.org/wiki/File:A.jpg",
            bildUrheber = "Foo", bildLizenz = "CC BY 4.0", bildLizenzUrl = "https://creativecommons.org/licenses/by/4.0",
        )
        val namen = netzBlattQuellen(nvidia, frei).map { it.name }
        assertTrue(namen.toString(), namen.any { it.startsWith("Wikipedia, „Nvidia“") && it.contains("gekürzt") })
        assertTrue(namen.contains("Bild: Foo, CC BY 4.0"))
        assertTrue(namen.contains("Lizenz CC BY 4.0"))
        assertTrue(namen.contains("Lizenz CC BY-SA 4.0"))
        val offen = NetzWiki.Profil(qid = "Q182477", bild = frei.bild, bildSeite = frei.bildSeite)
        assertTrue(netzBlattQuellen(nvidia, offen).none { it.name.startsWith("Bild:") })
    }
}
