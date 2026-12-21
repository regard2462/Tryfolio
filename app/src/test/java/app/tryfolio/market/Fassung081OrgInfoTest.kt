package app.tryfolio.market

import app.tryfolio.engine.Konzern
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.engine.OrgGrafik.InfoArt
import app.tryfolio.i18n.OrgInfoTexte
import app.tryfolio.ui.behoerdenOrg
import app.tryfolio.ui.konzernOrg
import app.tryfolio.ui.orgInfoQuellen
import app.tryfolio.ui.systemOrg
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Info sheet on the boxes of the org charts: mapping name to search query, ambiguity, license line, reading Wikipedia's
// responses (shortened real responses from search/page and page/summary, fetched 14.11.2026) and the path to the profile.
class Fassung081OrgInfoTest {

    private val enc: (String) -> String = { java.net.URLEncoder.encode(it, "UTF-8") }

    // Real response (shortened to two hits): https://en.wikipedia.org/w/rest.php/v1/search/page?q=Supreme%20Court%20Japan&limit=3
    private val SUCHE = """{"pages":[{"id":2251732,"key":"Supreme_Court_of_Japan","title":"Supreme Court of Japan","excerpt":"The <span class=\"searchmatch\">Supreme</span> <span class=\"searchmatch\">Court</span> of <span class=\"searchmatch\">Japan</span> is the highest <span class=\"searchmatch\">court</span> in Japan","matched_title":null,"anchor":null,"description":"Highest court of Japan","thumbnail":{"mimetype":"image/jpeg","width":60,"height":27,"duration":null,"url":"//thumb.wikimedia.org/wikipedia/commons/thumb/a/a7/Supreme_Court_of_Japan_%2810357245203%29.jpg/60px-Supreme_Court_of_Japan_%2810357245203%29.jpg"}},{"id":24380307,"key":"Supreme_Court_of_Judicature_of_Japan","title":"Supreme Court of Judicature of Japan","excerpt":"The Supreme Court of Judicature was the highest judicial body in the Empire of Japan.","matched_title":null,"anchor":null,"description":"1875–1947 highest judicial body in Japan","thumbnail":null}]}"""

    // Real response (shortened): https://en.wikipedia.org/api/rest_v1/page/summary/Supreme_Court_of_Japan
    private val KURZ = """{"type":"standard","title":"Supreme Court of Japan","namespace":{"id":0,"text":""},"wikibase_item":"Q1142255","titles":{"canonical":"Supreme_Court_of_Japan","normalized":"Supreme Court of Japan"},"pageid":2251732,"thumbnail":{"source":"https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a7/Supreme_Court_of_Japan_%2810357245203%29.jpg/330px-Supreme_Court_of_Japan_%2810357245203%29.jpg","width":330,"height":150},"lang":"en","dir":"ltr","description":"Highest court of Japan","content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Supreme_Court_of_Japan"}},"extract":"The Supreme Court of Japan , located in Hayabusachō, Chiyoda, Tokyo, is the highest court in Japan. It has ultimate judicial authority to interpret the Japanese constitution and decide questions of national law."}"""

    private fun waehleT(treffer: List<OrgInfo.Treffer>, name: String, art: InfoArt, land: String, a2: String = "") =
        OrgInfo.waehle(treffer, OrgInfo.Anfrage(name, art, land, land, landA2 = a2), "en")

    private fun bestaetigtT(art: InfoArt, land: String, titel: String, beschreibung: String, auszug: String, a2: String = "", firma: String = "") =
        OrgInfo.bestaetigt(OrgInfo.Anfrage("X", art, land, land, landA2 = a2, firma = firma), "en", titel, beschreibung, auszug)

    private fun t(titel: String, beschreibung: String = "") = OrgInfo.Treffer(titel, titel.replace(' ', '_'), beschreibung)

    // ------------------------------------------------------------ Mapping name to search query

    @Test fun fassung081SuchanfrageInstitutionMitLandZuerst() {
        val a = OrgInfo.Anfrage("Supreme Court", InfoArt.INSTITUTION, "Japan", "Japan")
        assertEquals(listOf("Supreme Court Japan", "Supreme Court"), OrgInfo.suchbegriffe(a, "en"))
        assertEquals("Supreme Court Japan", OrgInfo.suchtext(a, "en"))
        assertEquals(
            "https://en.wikipedia.org/w/rest.php/v1/search/page?q=Supreme+Court+Japan&limit=5",
            OrgInfo.suchAdresse("en", "Supreme Court Japan", enc),
        )
        assertEquals("https://de.wikipedia.org/w/index.php?search=Bundestag+Deutschland", OrgInfo.suchLink("de", "Bundestag Deutschland", enc))
    }

    @Test fun fassung081SuchanfrageNutztLandNamenDerSprache() {
        val a = OrgInfo.Anfrage("Oberster Gerichtshof", InfoArt.INSTITUTION, "Japan", "Japan")
        assertEquals("Oberster Gerichtshof Japan", OrgInfo.suchtext(a, "de"))
        val b = OrgInfo.Anfrage("Bundestag", InfoArt.INSTITUTION, "Deutschland", "Germany")
        assertEquals("Bundestag Deutschland", OrgInfo.suchtext(b, "de"))
        assertEquals("Bundestag Germany", OrgInfo.suchtext(b, "en"))
    }

    @Test fun fassung081SuchanfrageOhneLandZusatz() {
        // Name already names the country, company and person without suffix
        assertEquals(listOf("Bank of Japan"), OrgInfo.suchbegriffe(OrgInfo.Anfrage("Bank of Japan", InfoArt.INSTITUTION, "Japan", "Japan"), "en"))
        assertEquals(listOf("Novo Nordisk A/S"), OrgInfo.suchbegriffe(OrgInfo.Anfrage("Novo Nordisk A/S", InfoArt.FIRMA, "Dänemark", "Denmark"), "de"))
        assertEquals(listOf("Olaf Scholz"), OrgInfo.suchbegriffe(OrgInfo.Anfrage("Olaf Scholz", InfoArt.PERSON, "Deutschland", "Germany"), "de"))
        assertEquals(listOf("Zentralbank"), OrgInfo.suchbegriffe(OrgInfo.Anfrage("Zentralbank", InfoArt.INSTITUTION), "de"))
    }

    @Test fun fassung081SchluesselTrenntSpracheArtLandUndKennung() {
        val a = OrgInfo.Anfrage("X", InfoArt.FIRMA, "", "", "Q1")
        assertTrue(a.schluessel("de") != a.schluessel("en"))
        assertTrue(a.schluessel("de") != OrgInfo.Anfrage("X", InfoArt.PERSON, "", "", "Q1").schluessel("de"))
        assertTrue(a.schluessel("de") != OrgInfo.Anfrage("X", InfoArt.FIRMA, "", "", "Q2").schluessel("de"))
    }

    // ------------------------------------------------------------ Ambiguity

    @Test fun fassung081TrefferLesen() {
        val l = OrgInfo.treffer(SUCHE)!!
        assertEquals(listOf("Supreme Court of Japan", "Supreme Court of Judicature of Japan"), l.map { it.titel })
        assertEquals("Supreme_Court_of_Japan", l[0].schluessel)
        assertEquals("Highest court of Japan", l[0].beschreibung)
        assertNull(OrgInfo.treffer("<html>gesperrt</html>"))
        assertNull(OrgInfo.treffer("""{"error":"x"}"""))
        assertEquals(emptyList<OrgInfo.Treffer>(), OrgInfo.treffer("""{"pages":[]}"""))
    }

    @Test fun fassung081SupremeCourtMitLandIstEindeutigObwohlZweiTreffer() {
        val l = OrgInfo.treffer(SUCHE)!!
        assertEquals("Supreme Court of Japan", waehleT(l, "Supreme Court", InfoArt.INSTITUTION, "Japan")?.titel)
        // With the country of another state nothing is found
        assertNull(waehleT(l, "Supreme Court", InfoArt.INSTITUTION, "Brazil"))
        // Without a country "Supreme Court" is not unique
        assertNull(waehleT(l, "Supreme Court", InfoArt.INSTITUTION, ""))
        assertEquals(
            "Supreme Court of the United States",
            waehleT(listOf(t("Supreme Court of the United States", "Highest court of jurisdiction in the U.S."), t("State supreme court")), "Supreme Court", InfoArt.INSTITUTION, "United States")?.titel,
        )
    }

    @Test fun fassung081InstitutionGleicherTitelNurMitLandesbezug() {
        val bund = listOf(t("Bundestag", "Federal parliament of Germany"), t("Bundestag (disambiguation)"))
        assertEquals("Bundestag", waehleT(bund, "Bundestag", InfoArt.INSTITUTION, "Germany")?.titel)
        // Other suffix in the title: only with a country reference in the short description and only one hit
        val eins = listOf(t("Deutscher Bundestag", "Gesetzgebungsorgan Deutschlands"))
        assertEquals("Deutscher Bundestag", waehleT(eins, "Bundestag", InfoArt.INSTITUTION, "Deutschland")?.titel)
        val zwei = listOf(t("Deutscher Bundestag", "Gesetzgebungsorgan Deutschlands"), t("Alter Bundestag", "Gesetzgebungsorgan Deutschlands"))
        assertNull(waehleT(zwei, "Bundestag", InfoArt.INSTITUTION, "Deutschland"))
        assertNull(waehleT(listOf(t("Deutscher Bundestag", "Gesetzgebungsorgan Oesterreichs")), "Bundestag", InfoArt.INSTITUTION, "Deutschland"))
    }

    @Test fun fassung081FirmaOhneRechtsformZaehlt() {
        assertEquals("Novo Nordisk", waehleT(listOf(t("Novo Nordisk"), t("Novo Nordisk Foundation")), "Novo Nordisk A/S", InfoArt.FIRMA, "")?.titel)
        assertNull(waehleT(listOf(t("Novo Nordisk Foundation")), "Novo Nordisk A/S", InfoArt.FIRMA, ""))
        // Name with legal form hits the group, not the thing of the same name
        assertEquals("Apple Inc.", waehleT(listOf(t("Apple"), t("Apple Inc.")), "Apple Inc.", InfoArt.FIRMA, "")?.titel)
        // Without legal form "Apple" is ambiguous
        assertNull(waehleT(listOf(t("Apple"), t("Apple Inc.")), "Apple", InfoArt.FIRMA, ""))
    }

    @Test fun fassung081PersonNurBeiGleichemNamenOhneKlammerzusatz() {
        assertEquals("Olaf Scholz", waehleT(listOf(t("Olaf Scholz"), t("Scholz (Familienname)")), "Olaf Scholz", InfoArt.PERSON, "Deutschland")?.titel)
        assertNull(waehleT(listOf(t("John Smith (politician)"), t("John Smith (footballer)")), "John Smith", InfoArt.PERSON, ""))
        assertNull(waehleT(listOf(t("Angela Müller")), "Angela Merkel", InfoArt.PERSON, ""))
    }

    @Test fun fassung081LandBelegHinterBeschreibungOderText() {
        assertTrue(bestaetigtT(InfoArt.PERSON, "Germany", "Friedrich Merz", "Chancellor of Germany since 2025", ""))
        // Adjective is enough
        assertTrue(bestaetigtT(InfoArt.PERSON, "Deutschland", "Olaf Scholz", "", "Olaf Scholz ist ein deutscher Politiker."))
        // Other country
        assertFalse(bestaetigtT(InfoArt.PERSON, "Germany", "Friedrich Merz", "Brazilian footballer", "Friedrich Merz is a Brazilian footballer."))
        // Title names the country
        assertTrue(bestaetigtT(InfoArt.INSTITUTION, "Japan", "Supreme Court of Japan", "", ""))
        // Companies and boxes without a country need no evidence
        assertTrue(bestaetigtT(InfoArt.FIRMA, "Germany", "X", "", ""))
        assertTrue(bestaetigtT(InfoArt.PERSON, "", "X", "", ""))
    }

    @Test fun fassung081LandNamenAusAllgemeinenTeilenBrauchenKurzform() {
        assertTrue(OrgInfo.erwaehnt("Highest court of jurisdiction in the U.S.", "United States"))
        assertTrue(OrgInfo.erwaehnt("American politician", "United States"))
        assertFalse(OrgInfo.erwaehnt("A state-owned company", "United States"))
        assertTrue(OrgInfo.erwaehnt("British economist", "United Kingdom"))
        assertFalse(OrgInfo.erwaehnt("Irish economist", "United Kingdom"))
        assertTrue(OrgInfo.erwaehnt("Chinese central bank", "China"))
        assertFalse(OrgInfo.erwaehnt("Zentralbank von Oesterreich", "Deutschland"))
    }

    // ------------------------------------------------------------ Reading the summary

    @Test fun fassung081KurzfassungAusEchterAntwort() {
        val l = OrgInfo.lesen(KURZ, "en")!!
        assertEquals("Q1142255", l.qid)
        assertEquals("Highest court of Japan", l.beschreibung)
        assertEquals("Supreme Court of Japan", l.z.titel)
        assertEquals("https://en.wikipedia.org/wiki/Supreme_Court_of_Japan", l.z.seite)
        assertTrue(l.z.auszug.startsWith("The Supreme Court of Japan"))
        // Image from Commons: license is only checked at Commons
        assertTrue(l.z.bild.startsWith("https://thumb.wikimedia.org/"))
        assertEquals("https://commons.wikimedia.org/wiki/File:Supreme_Court_of_Japan_%2810357245203%29.jpg", l.z.bildSeite)
    }

    @Test fun fassung081BegriffsklaerungUndKurzeTexteGebenNichts() {
        assertNull(OrgInfo.lesen("""{"type":"disambiguation","title":"Supreme Court","extract":"Supreme Court is the highest court in a jurisdiction, for example in many countries."}""", "en"))
        assertNull(OrgInfo.lesen("""{"type":"standard","title":"X","extract":"Kurz."}""", "en"))
        assertNull(OrgInfo.lesen("<html>gesperrt</html>", "en"))
    }

    // ------------------------------------------------------------ License line

    @Test fun fassung081LizenzzeileNenntAutorenUndLizenz() {
        val l = OrgInfo.lesen(KURZ, "en")!!
        val p = OrgInfo.profil(l, NetzWiki.BildErgebnis("", "", null))
        val q = orgInfoQuellen(p, false)
        assertEquals("Wikipedia authors, “Supreme Court of Japan” (CC BY-SA 4.0, shortened)", q[0].name)
        assertEquals("https://en.wikipedia.org/wiki/Supreme_Court_of_Japan", q[0].url)
        assertEquals("License CC BY-SA 4.0", q[1].name)
        assertEquals(2, q.size)
        val de = orgInfoQuellen(p, true)
        assertEquals("Wikipedia-Autoren, „Supreme Court of Japan“ (CC BY-SA 4.0, gekürzt)", de[0].name)
        assertEquals("Lizenz CC BY-SA 4.0", de[1].name)
    }

    @Test fun fassung081BildNurMitLizenzimAnhang() {
        val l = OrgInfo.lesen(KURZ, "en")!!
        val frei = OrgInfo.profil(l, NetzWiki.BildErgebnis(l.z.bild, l.z.bildSeite, NetzWiki.BildLizenz("Foto Graf", "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0")))
        assertTrue(frei.bildFrei())
        assertTrue(orgInfoQuellen(frei, false).any { it.name == "Image: Foto Graf, CC BY-SA 4.0" })
        val ohne = OrgInfo.profil(l, NetzWiki.BildErgebnis("", "", null))
        assertFalse(ohne.bildFrei())
        assertFalse(orgInfoQuellen(ohne, false).any { it.name.startsWith("Image") })
        // Without text no source
        assertTrue(orgInfoQuellen(null, false).isEmpty())
    }

    // ------------------------------------------------------------ Path to the profile

    private fun holer(antworten: Map<String, String?>, aufrufe: MutableList<String>): suspend (String) -> String? = { url ->
        aufrufe += url
        antworten.entries.firstOrNull { url.startsWith(it.key) }?.value
    }

    @Test fun fassung081SupremeCourtVonDerSucheBisZumProfil() = runBlocking {
        val aufrufe = ArrayList<String>()
        val a = OrgInfo.Anfrage("Supreme Court", InfoArt.INSTITUTION, "Japan", "Japan")
        val p = OrgInfo.laden(
            a, "en", enc, { false },
            holer(
                mapOf(
                    "https://en.wikipedia.org/w/rest.php/v1/search/page?q=Supreme+Court+Japan" to SUCHE,
                    "https://en.wikipedia.org/api/rest_v1/page/summary/Supreme_Court_of_Japan" to KURZ,
                    // Commons: file without license statement, no image
                    "https://commons.wikimedia.org/w/api.php" to """{"query":{"pages":{"-1":{"title":"File:X.jpg","missing":""}}}}""",
                ),
                aufrufe,
            ),
        )!!
        assertEquals("Supreme Court of Japan", p.titel)
        assertEquals("Q1142255", p.qid)
        assertTrue(p.auszug.isNotBlank())
        assertFalse(p.bildFrei())
        // Search, summary, license of the image: sparing
        assertEquals(3, aufrufe.size)
    }

    @Test fun fassung081KeinEindeutigerArtikelGibtNull() = runBlocking {
        val aufrufe = ArrayList<String>()
        val p = OrgInfo.laden(
            OrgInfo.Anfrage("Rat der Weisen", InfoArt.INSTITUTION, "Deutschland", "Germany"), "de", enc, { false },
            holer(mapOf("https://de.wikipedia.org/w/rest.php" to """{"pages":[]}""", "https://en.wikipedia.org/w/rest.php" to """{"pages":[]}"""), aufrufe),
        )
        assertNull(p)
        // Per language at most two searches, never a summary without a hit
        assertTrue(aufrufe.size <= 4)
        assertTrue(aufrufe.none { it.contains("page/summary") })
    }

    @Test fun fassung081BegriffsklaerungWirdUebersprungen() = runBlocking {
        val aufrufe = ArrayList<String>()
        val suche = """{"pages":[{"key":"Bundestag","title":"Bundestag","description":"Federal parliament of Germany"}]}"""
        val klaerung = """{"type":"disambiguation","title":"Bundestag","extract":"Bundestag steht für mehrere Einrichtungen in Deutschland und anderen Ländern."}"""
        val p = OrgInfo.laden(
            OrgInfo.Anfrage("Bundestag", InfoArt.INSTITUTION, "Deutschland", "Germany"), "de", enc, { false },
            holer(mapOf("https://de.wikipedia.org/w/rest.php" to suche, "https://en.wikipedia.org/w/rest.php" to suche, "https://de.wikipedia.org/api/rest_v1" to klaerung, "https://en.wikipedia.org/api/rest_v1" to klaerung), aufrufe),
        )
        assertNull(p)
    }

    @Test fun fassung081WikidataKennungFuehrtOhneSucheZumArtikel() = runBlocking {
        val aufrufe = ArrayList<String>()
        val eintrag = """{"entities":{"Q1142255":{"type":"item","id":"Q1142255","sitelinks":{"enwiki":{"site":"enwiki","title":"Supreme Court of Japan"}}}}}"""
        val p = OrgInfo.laden(
            OrgInfo.Anfrage("Nihon Saikō Saibansho", InfoArt.FIRMA, qid = "Q1142255"), "en", enc, { false },
            holer(
                mapOf(
                    "https://www.wikidata.org/w/api.php" to eintrag,
                    "https://en.wikipedia.org/api/rest_v1/page/summary/Supreme_Court_of_Japan" to KURZ,
                    "https://commons.wikimedia.org/w/api.php" to null,
                ),
                aufrufe,
            ),
        )!!
        assertEquals("Supreme Court of Japan", p.titel)
        assertTrue(aufrufe.none { it.contains("search/page") })
        // Commons not reachable: image stays noted, is checked again next time
        assertTrue(p.bildOffen())
        // A summary with a different ID does not count
        val falsch = OrgInfo.laden(
            OrgInfo.Anfrage("X", InfoArt.FIRMA, qid = "Q999"), "en", enc, { false },
            holer(mapOf("https://www.wikidata.org/w/api.php" to eintrag.replace("Q1142255", "Q999"), "https://en.wikipedia.org/api/rest_v1" to KURZ), ArrayList()),
        )
        assertNull(falsch)
    }

    @Test fun fassung081DrosselungBrichtAbUndSpeichertNichts() = runBlocking {
        val aufrufe = ArrayList<String>()
        var fehlschlag = false
        try {
            OrgInfo.laden(OrgInfo.Anfrage("Bundesbank", InfoArt.INSTITUTION, "Deutschland", "Germany"), "de", enc, { true }, holer(emptyMap(), aufrufe))
        } catch (e: OrgInfo.Fehlschlag) { fehlschlag = true }
        assertTrue(fehlschlag)
        // Blocked: no fetch at all
        assertEquals(0, aufrufe.size)
        // First search without response (no network): failure, not "nothing found"
        var ohneNetz = false
        try {
            OrgInfo.laden(OrgInfo.Anfrage("Bundesbank", InfoArt.INSTITUTION, "Deutschland", "Germany"), "de", enc, { false }, holer(mapOf("https://de.wikipedia.org" to null), ArrayList()))
        } catch (e: OrgInfo.Fehlschlag) { ohneNetz = true }
        assertTrue(ohneNetz)
    }

    // ------------------------------------------------------------ Targets in the models

    @Test fun fassung081ToechterOhneKuerzelOeffnenInfoblattMitKennungen() {
        val d = Konzern.Daten(
            land = "DE", mutter = "", leitung = emptyList(),
            toechter = listOf(Konzern.Tochter("Beta GmbH", "DE", 100.0, lei = "529900T8BM49AURSDO55", qid = "Q42"), Konzern.Tochter("Gamma AG", "DE", 50.0, "GAM")),
        )
        val m = konzernOrg(d, "Alpha", emptyList(), mapOf("Gamma AG" to "GAM"), { it }, true, setOf("land-DE"))
        val beta = m.knoten.first { it.titel == "Beta GmbH" }.ziel as OrgGrafik.Ziel.Info
        assertEquals(InfoArt.FIRMA, beta.art)
        assertEquals("529900T8BM49AURSDO55", beta.lei)
        assertEquals("Q42", beta.qid)
        assertEquals("GAM", (m.knoten.first { it.titel == "Gamma AG" }.ziel as OrgGrafik.Ziel.Wert).symbol)
    }

    private fun text(s: String) = LaenderPolitik.Text(s, s)

    private fun behoerde(art: LaenderPolitik.Art, name: String, url: String?) = LaenderPolitik.Behoerde(art, text(name), null, null, url, null, null)

    @Test fun fassung081BehoerdenOeffnenInfoblattMitWebseiteLandUndVerband() {
        val l = LaenderPolitik.Land(
            null, null, null, null, null, null,
            listOf(behoerde(LaenderPolitik.Art.ZENTRALBANK, "Bundesbank", "https://www.bundesbank.de"), behoerde(LaenderPolitik.Art.BOERSE, "Börse Frankfurt", null)),
        )
        val m = behoerdenOrg(true, l, null, "Deutschland", "Germany")
        val zb = m.knoten.first { it.titel == "Bundesbank" }.ziel as OrgGrafik.Ziel.Info
        assertEquals("https://www.bundesbank.de", zb.url)
        assertEquals("Deutschland", zb.landDe)
        assertEquals("Germany", zb.landEn)
        assertEquals("BIS", zb.verband?.first)
        assertEquals(InfoArt.INSTITUTION, zb.art)
        // A target even without website, without association
        val bo = m.knoten.first { it.titel == "Börse Frankfurt" }.ziel as OrgGrafik.Ziel.Info
        assertNull(bo.url)
        assertNull(bo.verband)
    }

    @Test fun fassung081SystemKastenOeffnenInfoblatt() {
        val amt = LaenderPolitik.Amt(text("Bundeskanzler"), text("Friedrich Merz"), "2025-05-06")
        val parlament = LaenderPolitik.Parlament(
            text("Bundestag und Bundesrat"),
            listOf(LaenderPolitik.Kammer(text("Bundestag"), 630, LaenderPolitik.KammerArt.UNTER), LaenderPolitik.Kammer(text("Bundesrat"), 69, LaenderPolitik.KammerArt.OBER)),
            null, emptyList(), null,
        )
        val m = systemOrg(true, "Republik", null, null, null, "Friedrich Merz", amt, parlament, "Bundesverfassungsgericht", null, "PARL_REP", "Deutschland", "Germany")
        val chef = m.knoten.first { it.id == "spitze" || it.id == "chef" }.ziel as OrgGrafik.Ziel.Info
        assertEquals(InfoArt.PERSON, chef.art)
        assertEquals("Friedrich Merz", chef.name)
        assertEquals("Deutschland", chef.landDe)
        assertTrue(chef.unter!!.startsWith("Bundeskanzler"))
        val p = m.knoten.first { it.id == "parlament" }
        assertEquals("Bundestag und Bundesrat", (p.ziel as OrgGrafik.Ziel.Info).name)
        assertEquals(listOf("Bundestag", "Bundesrat"), p.zeilen.map { (it.ziel as OrgGrafik.Ziel.Info).name })
        val g = m.knoten.first { it.id == "gericht" }.ziel as OrgGrafik.Ziel.Info
        assertEquals("Bundesverfassungsgericht", g.name)
        assertEquals(InfoArt.INSTITUTION, g.art)
        // Form of government stays without target
        assertNull(m.knoten.first { it.id == "form" }.ziel)
    }

    // ------------------------------------------------------------ Country adjectives and demonyms

    @Test fun fassung081LandesadjektiveBelegenDasLand() {
        val faelle = listOf(
            Triple("FR", "France", "French politician"), Triple("FR", "Frankreich", "französischer Politiker"),
            Triple("DE", "Deutschland", "deutscher Politiker"), Triple("DE", "Germany", "German economist"),
            Triple("JP", "Japan", "Japanese court"), Triple("CH", "Schweiz", "Swiss banker"), Triple("CH", "Switzerland", "Schweizer Bank"),
            Triple("NL", "Niederlande", "Dutch company"), Triple("NL", "Netherlands", "niederländischer Politiker"),
            Triple("GB", "United Kingdom", "British economist"), Triple("US", "United States", "American politician"),
            Triple("US", "Vereinigte Staaten", "US senator"), Triple("ES", "Spain", "Spanish party"), Triple("PL", "Polen", "polnische Partei"),
            Triple("CN", "China", "Chinese central bank"), Triple("GR", "Griechenland", "griechischer Ministerpräsident"),
            Triple("DK", "Dänemark", "dänische Reederei"), Triple("TR", "Türkei", "türkischer Präsident"),
        )
        for ((a2, land, text) in faelle) assertTrue("$a2 $text", OrgInfo.erwaehnt(text, land, a2))
        // Another country proves nothing
        assertFalse(OrgInfo.erwaehnt("Spanish party", "France", "FR"))
        assertFalse(OrgInfo.erwaehnt("Irish economist", "United Kingdom", "GB"))
        assertFalse(OrgInfo.erwaehnt("a user", "United States", "US"))
    }

    @Test fun fassung081TabelleHatKeineLeerenOderKurzenEintraege() {
        for (a2 in listOf("FR", "DE", "NL", "GB", "US", "CH", "IT", "JP")) {
            for (w in app.tryfolio.engine.LaenderAdjektive.woerter(a2)) assertTrue("$a2 $w", w == w.lowercase() && w.length >= 2)
        }
        assertTrue(app.tryfolio.engine.LaenderAdjektive.passt("french", "FR"))
        assertTrue(app.tryfolio.engine.LaenderAdjektive.passt("uk", "GB"))
        assertFalse(app.tryfolio.engine.LaenderAdjektive.passt("ukraine", "GB"))
    }

    @Test fun fassung081AdjektivImTitelOeffnetInstitution() {
        val eins = listOf(t("Deutscher Bundestag"), t("Alter Bundestag"))
        val a = OrgInfo.Anfrage("Bundestag", InfoArt.INSTITUTION, "Deutschland", "Germany", landA2 = "DE")
        assertEquals("Deutscher Bundestag", OrgInfo.waehle(eins, a, "de")?.titel)
        assertTrue(OrgInfo.bestaetigt(a, "de", "Deutscher Bundestag", "", ""))
        val fr = OrgInfo.Anfrage("Senat", InfoArt.INSTITUTION, "Frankreich", "France", landA2 = "FR")
        assertTrue(OrgInfo.bestaetigt(fr, "de", "Senat", "Oberhaus des französischen Parlaments", ""))
        assertFalse(OrgInfo.bestaetigt(fr, "de", "Senat", "Oberhaus des polnischen Parlaments", ""))
    }

    // ------------------------------------------------------------ Persons in the group without ID

    @Test fun fassung081PersonMitFirmaNurWennKurzfassungDieFirmaNennt() {
        val a = OrgInfo.Anfrage("Carla Chefin", InfoArt.PERSON, firma = "Alpha Holding AG")
        assertEquals(listOf("Carla Chefin", "Carla Chefin Alpha Holding AG"), OrgInfo.suchbegriffe(a, "de"))
        assertTrue(OrgInfo.bestaetigt(a, "de", "Carla Chefin", "Managerin", "Carla Chefin ist Vorstandschefin der Alpha Holding."))
        assertFalse(OrgInfo.bestaetigt(a, "de", "Carla Chefin", "Politikerin", "Carla Chefin ist Politikerin."))
        assertTrue(OrgInfo.firmaErwaehnt("CEO of Novo Nordisk since 2017", "Novo Nordisk A/S"))
        assertFalse(OrgInfo.firmaErwaehnt("Nordisk Film", "Novo Nordisk A/S"))
        // Key separates companies
        assertTrue(a.schluessel("de") != OrgInfo.Anfrage("Carla Chefin", InfoArt.PERSON, firma = "Beta AG").schluessel("de"))
    }

    @Test fun fassung081KonzernPersonOhneKennungOeffnetInfoblattMitFirma() {
        val d = Konzern.Daten(
            land = "DE", mutter = "", toechter = emptyList(),
            leitung = listOf(Konzern.Person("Anna Aufsicht", "Q1", listOf(Konzern.Rolle.VORSITZ)), Konzern.Person("Bernd Beirat", "", listOf(Konzern.Rolle.MITGLIED))),
        )
        val m = konzernOrg(d, "Alpha", emptyList(), emptyMap(), { it }, true, emptySet())
        val ar = m.knoten.first { it.id == "organ-aufsichtsrat" }
        assertTrue(ar.zeilen[0].ziel is OrgGrafik.Ziel.Person)
        val z = ar.zeilen[1].ziel as OrgGrafik.Ziel.Info
        assertEquals(InfoArt.PERSON, z.art)
        assertEquals("Alpha", z.firma)
        assertEquals("Bernd Beirat", z.name)
    }

    // ------------------------------------------------------------ Texts

    @Test fun fassung081TexteInBeidenSprachen() {
        assertEquals(OrgInfoTexte.schluessel(true), OrgInfoTexte.schluessel(false))
        for (s in OrgInfoTexte.schluessel(true)) {
            assertTrue(s, OrgInfoTexte.text(true, s, listOf("X")).isNotBlank())
            assertTrue(s, OrgInfoTexte.text(false, s, listOf("X")).isNotBlank())
        }
        // no dashes
        for (de in listOf(true, false)) for (s in OrgInfoTexte.schluessel(de)) assertFalse(s, OrgInfoTexte.text(de, s).contains('–') || OrgInfoTexte.text(de, s).contains('—'))
        assertNotNull(OrgInfoTexte.text(false, "quelle.wikipedia", listOf("A")))
    }
}
