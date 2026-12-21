package app.tryfolio.market

import app.tryfolio.data.Lang
import app.tryfolio.engine.Netz
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.WikiQuellen
import app.tryfolio.ui.netSheetSources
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

// License obligations with Wikipedia text (CC BY-SA 4.0) and Commons images: read extmetadata, leave out non-free images,
// source texts with title, license link, shortening notice, author.
class Fassung080NetzWikiLizenzTest {

    // [0.90] The source texts follow the global language: the test sets German and restores the previous language afterwards,
    // so that it comes out the same in any order of the test classes
    private var vorherigeSprache = I18n.lang
    @Before fun isLanguageGerman() { vorherigeSprache = I18n.lang; I18n.lang = Lang.DE }
    @After fun restoreLanguage() { I18n.lang = vorherigeSprache }

    private fun answerFor(meta: String) =
        """{"batchcomplete":"","query":{"pages":{"4711":{"pageid":4711,"ns":6,"title":"File:Beispiel.jpg","imageinfo":[{"extmetadata":{$meta}}]}}}}"""

    private fun fieldOf(name: String, wert: String) = """"$name":{"value":"$wert","source":"commons-desc-page"}"""

    // ------------------------------------------------------------ Reading extmetadata

    @Test fun version080ImageLicenceFromExtmetadataWithHtmlAuthor() {
        val artist = """<a href=\"//commons.wikimedia.org/wiki/User:Foo\" title=\"User:Foo\">Foo&nbsp;Bar</a> &amp; <span>Baz</span><br />Fotograf O&#39;Brien"""
        val l = NetzWiki.imageLicense(answerFor(listOf(
            fieldOf("LicenseShortName", "CC BY-SA 4.0"),
            fieldOf("LicenseUrl", "http://creativecommons.org/licenses/by-sa/4.0"),
            fieldOf("Artist", artist),
        ).joinToString(",")))!!
        assertEquals("Foo Bar & Baz Fotograf O'Brien", l.urheber)
        assertEquals("CC BY-SA 4.0", l.lizenz)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0", l.lizenzUrl)
    }

    @Test fun version080ImageLicenceWithoutAuthorAndUrl() {
        val l = NetzWiki.imageLicense(answerFor(fieldOf("LicenseShortName", "Public domain")))!!
        assertEquals("", l.urheber)
        assertEquals("Public domain", l.lizenz)
        assertEquals("", l.lizenzUrl)
        // A license address outside Creative Commons is not linked
        val f = NetzWiki.imageLicense(answerFor(fieldOf("LicenseShortName", "CC0") + "," + fieldOf("LicenseUrl", "https://example.org/x")))!!
        assertEquals("", f.lizenzUrl)
    }

    @Test fun version080ImageLicenceMissingDataGivesNoImage() {
        // Without license, without metadata, without file, broken response
        assertNull(NetzWiki.imageLicense(answerFor(fieldOf("Artist", "Foo"))))
        assertNull(NetzWiki.imageLicense("""{"query":{"pages":{"-1":{"ns":6,"title":"File:X.jpg","missing":"","imagerepository":""}}}}"""))
        assertNull(NetzWiki.imageLicense("""{"query":{"pages":{"1":{"imageinfo":[{}]}}}}"""))
        assertNull(NetzWiki.imageLicense(answerFor(fieldOf("LicenseShortName", ""))))
        assertNull(NetzWiki.imageLicense("<html>gesperrt</html>"))
        assertNull(NetzWiki.imageLicense("""{"error":{"code":"ratelimited"}}"""))
    }

    @Test fun version080NonFreeLicenceGivesNoImage() {
        for (l in listOf("CC BY-NC 4.0", "CC BY-ND 4.0", "CC BY-NC-SA 3.0", "GFDL", "Fair use", "Copyrighted free use", "All rights reserved", "Attribution")) {
            assertNull(l, NetzWiki.imageLicense(answerFor(fieldOf("LicenseShortName", l))))
        }
        // Marked as non-free by Commons, even with an otherwise free short name
        assertNull(NetzWiki.imageLicense(answerFor(fieldOf("LicenseShortName", "CC BY 4.0") + "," + fieldOf("NonFree", "true"))))
    }

    @Test fun version080FreeLicencesAreRecognized() {
        for (l in listOf("CC0", "CC0 1.0", "Public domain", "PD-textlogo", "Gemeinfrei", "CC BY 2.0", "CC BY 4.0", "CC BY-SA 3.0", "CC BY-SA 4.0", "CC BY-SA 2.5 de", "CC-BY-SA-4.0")) {
            assertTrue(l, NetzWiki.isFreeLicense(l))
            assertNotNull(l, NetzWiki.imageLicense(answerFor(fieldOf("LicenseShortName", l))))
        }
        assertFalse(NetzWiki.isFreeLicense("PDF"))
    }

    @Test fun version080PlainTextFromHtml() {
        assertEquals("A & B <c> \"d\"", NetzWiki.toPlainText("<b>A</b>  &amp;\n B &lt;c&gt; &quot;d&quot;"))
        assertEquals("Jörg", NetzWiki.toPlainText("J&#246;rg"))
        assertEquals("Jörg", NetzWiki.toPlainText("J&#xF6;rg"))
        assertEquals("&lt;", NetzWiki.toPlainText("&amp;lt;"))
        assertEquals("", NetzWiki.toPlainText("<span></span>"))
    }

    // ------------------------------------------------------------ Whole path

    private class Falsch(val antworten: List<Pair<String, String>>) {
        val adressen = ArrayList<String>()
        suspend fun fetchOrGet(url: String): String? {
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

    private fun loadFrom(commons: String?): NetzWiki.Profil? = runBlocking {
        val f = Falsch(listOf("ids=Q182477" to eintrag, "page/summary/Nvidia" to kurzfassung, "commons.wikimedia.org/w/api.php" to (commons ?: "")))
        NetzWiki.loadFrom(nvidia, graph, null, "de", { it }, { false }) { url ->
            if (url.contains("commons.wikimedia.org") && commons == null) null else f.fetchOrGet(url)
        }
    }

    @Test fun version080ProfileWithFreeImageCarriesAuthorAndLicence() {
        val p = loadFrom(answerFor(fieldOf("LicenseShortName", "CC BY-SA 4.0") + "," + fieldOf("Artist", "Foo")))!!
        assertTrue(p.isImageFree())
        assertFalse(p.isImagePending())
        assertEquals("Foo", p.bildUrheber)
        assertEquals("CC BY-SA 4.0", p.bildLizenz)
        assertEquals("https://commons.wikimedia.org/wiki/File:Nvidia_logo.svg", p.bildSeite)
    }

    @Test fun version080ProfileWithNonFreeImageHasNoImage() {
        val p = loadFrom(answerFor(fieldOf("LicenseShortName", "CC BY-NC 4.0")))!!
        assertEquals("", p.bild)
        assertEquals("", p.bildSeite)
        assertFalse(p.isImageFree())
        assertFalse(p.isImagePending())
        assertTrue(p.auszug.startsWith("Die Nvidia Corporation"))
    }

    @Test fun version080ProfileAsksAgainLaterWhenCommonsUnreachable() {
        val p = loadFrom(null)!!
        assertEquals("", p.bild)
        assertFalse(p.isImageFree())
        assertTrue(p.isImagePending())
        assertTrue(p.auszug.startsWith("Die Nvidia Corporation"))
    }

    @Test fun version080OldCacheWithoutLicenceIsOpenAndShowsNoImage() {
        val alt = Json { ignoreUnknownKeys = true }.decodeFromString(
            NetzWiki.Profil.serializer(),
            """{"qid":"Q1","bild":"https://upload.wikimedia.org/x.jpg","bildSeite":"https://commons.wikimedia.org/wiki/File:A.jpg"}""",
        )
        assertTrue(alt.isImagePending())
        assertFalse(alt.isImageFree())
    }

    @Test fun version080LicenceQueryUsesCommonsApiUrl() {
        assertEquals(
            "https://commons.wikimedia.org/w/api.php?action=query&titles=File:A_b.jpg&prop=imageinfo&iiprop=extmetadata&format=json",
            NetzWiki.imageLicenseUrl("A_b.jpg"),
        )
    }

    // ------------------------------------------------------------ Source texts

    @Test fun version080WikipediaSourceWithTitleLicenceLinkAndAbridgement() {
        val de = WikiQuellen.wikiArticleSourceLink("https://de.wikipedia.org/wiki/Nvidia", "Nvidia", true, true)
        assertEquals("Wikipedia, „Nvidia“ (CC BY-SA 4.0, gekürzt)", de[0].name)
        assertEquals("https://de.wikipedia.org/wiki/Nvidia", de[0].url)
        assertEquals("Lizenz CC BY-SA 4.0", de[1].name)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/deed.de", de[1].url)
        val en = WikiQuellen.wikiArticleSourceLink("https://en.wikipedia.org/wiki/Nvidia", "Nvidia", true, false)
        assertEquals("Wikipedia, “Nvidia” (CC BY-SA 4.0, shortened)", en[0].name)
        assertEquals("License CC BY-SA 4.0", en[1].name)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/deed.en", en[1].url)
    }

    @Test fun version080WikipediaTitleFromUrlAndWithoutTitle() {
        assertEquals("München (Stadt)", WikiQuellen.titleFromUrl("https://de.wikipedia.org/wiki/M%C3%BCnchen_(Stadt)#Geschichte"))
        assertEquals("Nvidia", WikiQuellen.titleFromUrl("https://en.wikipedia.org/wiki/Nvidia?x=1"))
        assertNull(WikiQuellen.titleFromUrl("https://www.wikipedia.org/"))
        assertNull(WikiQuellen.titleFromUrl(null))
        val ohne = WikiQuellen.wikiArticleSourceLink(null, null, true, true)
        assertEquals("Wikipedia (CC BY-SA 4.0, gekürzt)", ohne[0].name)
        assertNull(ohne[0].url)
        // Tables and lists without text excerpt carry no shortening notice
        assertEquals("Wikipedia, „List of x“ (CC BY-SA 4.0)", WikiQuellen.name("List of x", false, true))
    }

    @Test fun version080ImageSourceWithAuthorLicenceAndLinks() {
        val l = WikiQuellen.pictureOf("Foo Bar", "CC BY 2.0", "https://creativecommons.org/licenses/by/2.0", "https://commons.wikimedia.org/wiki/File:A.jpg", true)
        assertEquals("Bild: Foo Bar, CC BY 2.0", l[0].name)
        assertEquals("https://commons.wikimedia.org/wiki/File:A.jpg", l[0].url)
        assertEquals("Lizenz CC BY 2.0", l[1].name)
        assertEquals("https://creativecommons.org/licenses/by/2.0", l[1].url)
        val ohne = WikiQuellen.pictureOf("", "Public domain", "", "https://commons.wikimedia.org/wiki/File:A.jpg", false)
        assertEquals(1, ohne.size)
        assertEquals("Image: Public domain", ohne[0].name)
        assertTrue(WikiQuellen.pictureOf("Foo", "", "", "x", true).isEmpty())
    }

    @Test fun version080SheetSourcesListImageOnlyWithKnownLicence() {
        val frei = NetzWiki.Profil(
            qid = "Q182477", titel = "Nvidia", artikel = "https://de.wikipedia.org/wiki/Nvidia", auszug = "Text",
            bild = "https://upload.wikimedia.org/a.jpg", bildSeite = "https://commons.wikimedia.org/wiki/File:A.jpg",
            bildUrheber = "Foo", bildLizenz = "CC BY 4.0", bildLizenzUrl = "https://creativecommons.org/licenses/by/4.0",
        )
        val namen = netSheetSources(nvidia, frei).map { it.name }
        assertTrue(namen.toString(), namen.any { it.startsWith("Wikipedia, „Nvidia“") && it.contains("gekürzt") })
        assertTrue(namen.contains("Bild: Foo, CC BY 4.0"))
        assertTrue(namen.contains("Lizenz CC BY 4.0"))
        assertTrue(namen.contains("Lizenz CC BY-SA 4.0"))
        val offen = NetzWiki.Profil(qid = "Q182477", bild = frei.bild, bildSeite = frei.bildSeite)
        assertTrue(netSheetSources(nvidia, offen).none { it.name.startsWith("Bild:") })
    }
}
