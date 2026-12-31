package app.tryfolio.market

import app.tryfolio.engine.Netz
import app.tryfolio.engine.Schrift
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Wikipedia and Wikidata over the network: matched only via IDs or connections (ambiguity gives nothing), Latin
// names from the GLEIF register. Sample responses are shortened copies of real responses (Wikidata, GLEIF, Wikipedia REST).
class Fassung080NetzWikiTest {

    private val json = Json

    private fun entity(text: String) = json.parseToJsonElement(text).jsonObject

    // Responses by address part: the first matching row wins; unknown gives an empty search
    private class Falsch(val antworten: List<Pair<String, String>>) {
        val adressen = ArrayList<String>()
        suspend fun fetchOrGet(url: String): String? {
            adressen += url
            return antworten.firstOrNull { url.contains(it.first) }?.second ?: """{"query":{"search":[]}}"""
        }
    }

    private fun suche(vararg q: String) = """{"query":{"searchinfo":{"totalhits":${q.size}},"search":[${q.joinToString(",") { """{"ns":0,"title":"$it"}""" }}]}}"""

    private fun entityLabels(vararg p: Pair<String, String>) =
        """{"entities":{${p.joinToString(",") { """"${it.first}":{"labels":{"en":{"language":"en","value":"${it.second}"}}}""" }}}}"""

    // ------------------------------------------------------------ Selection

    @Test fun version080ChooseNothingWhenAmbiguousOrNoHits() {
        // Mellanox: the same CIK is on two entries (Wikidata error), so nothing
        assertNull(NetzWiki.chooseValue(listOf(listOf("Q6813052", "Q7680886"), emptyList())))
        assertNull(NetzWiki.chooseValue(listOf(emptyList(), emptyList())))
        assertNull(NetzWiki.chooseValue(emptyList()))
    }

    @Test fun version080ChooseIdUniquely() {
        assertEquals("Q182477", NetzWiki.chooseValue(listOf(listOf("Q182477"), emptyList())))
        // The LEI matches exactly one, the CIK two, among them the same one: unique
        assertEquals("Q6813052", NetzWiki.chooseValue(listOf(listOf("Q6813052"), listOf("Q6813052", "Q7680886"))))
        // Two different single hits are a contradiction
        assertNull(NetzWiki.chooseValue(listOf(listOf("Q1"), listOf("Q2"))))
        // Single hit that is missing in the ambiguous list
        assertNull(NetzWiki.chooseValue(listOf(listOf("Q1"), listOf("Q2", "Q3"))))
    }

    @Test fun version080HitsFromSearch() {
        val antwort = """{"batchcomplete":"","query":{"searchinfo":{"totalhits":1},"search":[{"ns":0,"title":"Q182477","pageid":181572,"size":448841,"wordcount":557,"snippet":"Nvidia"}]}}"""
        assertEquals(listOf("Q182477"), NetzWiki.matchFor(antwort))
        assertEquals(emptyList<String>(), NetzWiki.matchFor("""{"query":{"searchinfo":{"totalhits":0},"search":[]}}"""))
        assertNull(NetzWiki.matchFor("<html>gesperrt</html>"))
    }

    @Test fun version080CikWithAndWithoutZeros() {
        assertEquals(listOf("1045810", "0001045810"), NetzWiki.cikVariants("0001045810"))
        assertEquals(listOf("1045810", "0001045810"), NetzWiki.cikVariants("1045810"))
    }

    @Test fun version080InvalidIdIsNeverQueried() = runBlocking {
        val f = Falsch(emptyList())
        val k = Netz.Knoten("x", Netz.Typ.FIRMA, "X Corp", lei = "ABC&srlimit=500", cik = "12 34")
        assertNull(NetzWiki.companyIdentifier(k, "kaputt") { f.fetchOrGet(it) })
        assertTrue(f.adressen.isEmpty())
    }

    @Test fun version080CompanyWithAmbiguousCikGivesNothing() = runBlocking {
        val f = Falsch(listOf("P5531=0001356104" to suche("Q6813052", "Q7680886")))
        val k = Netz.Knoten("mlnx", Netz.Typ.FIRMA, "Mellanox Technologies", cik = "1356104")
        val g = Netz.Graph(mapOf(k.id to k), emptyList())
        assertNull(NetzWiki.companyQid(k, null, g) { f.fetchOrGet(it) })
    }

    // ------------------------------------------------------------ Company via the neighbouring company

    private fun edgeOf(von: String, nach: String) = Netz.Kante(
        "gleif:$von:$nach", von, nach, Netz.Art.TOCHTER, null, null, null, Netz.Status.DEFINITIV, Netz.Guete.A,
        Netz.Quelle("GLEIF", "https://search.gleif.org/#/record/x", true), emptyList(), "2026-11-14", null, null, null, false, null, false,
        Netz.Herkunft.GEMELDET,
    )

    @Test fun version080CompanyWithoutIdViaParentAndName() = runBlocking {
        val nvidia = Netz.Knoten("NVDA", Netz.Typ.FIRMA, "NVIDIA", symbole = listOf("NVDA"), cik = "1045810")
        val mlnx = Netz.Knoten("lei:5299007E0TX53VXVFJ97", Netz.Typ.FIRMA, "Mellanox Technologies, Ltd.", lei = "5299007E0TX53VXVFJ97")
        val g = Netz.Graph(mapOf(nvidia.id to nvidia, mlnx.id to mlnx), listOf(edgeOf(nvidia.id, mlnx.id)))
        val f = Falsch(listOf(
            "P5531=0001045810" to suche("Q182477"),
            "haswbstatement:P749=Q182477" to suche("Q6813052", "Q7680886", "Q111"),
            "ids=Q6813052|Q7680886|Q111" to entityLabels("Q6813052" to "Mellanox Technologies", "Q7680886" to "Tamares Group", "Q111" to "Andere Firma"),
        ))
        assertEquals("Q6813052", NetzWiki.companyQid(mlnx, null, g) { f.fetchOrGet(it) })
    }

    @Test fun version080CompanyViaNeighboursOnlyWithOneNameMatch() = runBlocking {
        val nvidia = Netz.Knoten("NVDA", Netz.Typ.FIRMA, "NVIDIA", cik = "1045810", wikidata = "Q182477")
        val mlnx = Netz.Knoten("lei:1", Netz.Typ.FIRMA, "Mellanox Technologies, Ltd.", lei = "5299007E0TX53VXVFJ97")
        val g = Netz.Graph(mapOf(nvidia.id to nvidia, mlnx.id to mlnx), listOf(edgeOf(nvidia.id, mlnx.id)))
        val f = Falsch(listOf(
            "haswbstatement:P749=Q182477" to suche("Q1", "Q2"),
            "ids=Q1|Q2" to entityLabels("Q1" to "Mellanox Technologies", "Q2" to "Mellanox Technologies Ltd"),
        ))
        assertNull(NetzWiki.companyQid(mlnx, null, g) { f.fetchOrGet(it) })
        // Without neighbours with an ID it stays at nothing
        val allein = Netz.Graph(mapOf(mlnx.id to mlnx), emptyList())
        assertNull(NetzWiki.companyQid(mlnx, null, allein) { f.fetchOrGet(it) })
    }

    // ------------------------------------------------------------ Person

    @Test fun version080PersonNameMustMatch() {
        assertTrue(NetzWiki.personMatches("Aarti S. Shah", "Aarti Shah"))
        assertTrue(NetzWiki.personMatches("Timothy D Cook", "Tim Cook"))
        assertFalse(NetzWiki.personMatches("Jensen Huang", "Jenny Huang"))
        assertFalse(NetzWiki.personMatches("Michael J Jones", "Michael K Jones"))
        assertFalse(NetzWiki.personMatches("Aarti Shah", "Anita Shah"))
        assertFalse(NetzWiki.personMatches("Aarti Shah", "Aarti Patel"))
        assertFalse(NetzWiki.personMatches("Shah", "Aarti Shah"))
    }

    private val firmaClaims = """{"entities":{"Q182477":{"claims":{"P3320":[
        {"mainsnak":{"datavalue":{"value":{"entity-type":"item","id":"Q7340009"}}}},
        {"mainsnak":{"datavalue":{"value":{"entity-type":"item","id":"Q113509387"}}}},
        {"mainsnak":{"datavalue":{"value":{"entity-type":"item","id":"Q6769848"}}},"qualifiers":{"P582":[{}]}}]}}}}"""

    @Test fun version080PersonViaCompanyBoard() = runBlocking {
        val aarti = Netz.Knoten("person:1725292", Netz.Typ.PERSON, "Aarti S. Shah", cik = "1725292")
        val f = Falsch(listOf(
            "P5531=" to suche(),
            "ids=Q182477&props=claims" to firmaClaims,
            "haswbstatement:P108=Q182477" to suche("Q29167831"),
            "props=labels" to entityLabels("Q7340009" to "Jensen Huang", "Q113509387" to "Aarti Shah", "Q29167831" to "Jemand Anderes"),
        ))
        assertEquals("Q113509387", NetzWiki.personQid(aarti, listOf("Q182477")) { f.fetchOrGet(it) })
    }

    @Test fun version080AmbiguousPersonGivesNothing() = runBlocking {
        val aarti = Netz.Knoten("person:1", Netz.Typ.PERSON, "Aarti Shah")
        val f = Falsch(listOf(
            "ids=Q182477&props=claims" to firmaClaims,
            "haswbstatement:P108=Q182477" to suche("Q5"),
            "props=labels" to entityLabels("Q113509387" to "Aarti Shah", "Q5" to "Aarti Shah", "Q7340009" to "Jensen Huang"),
        ))
        assertNull(NetzWiki.personQid(aarti, listOf("Q182477")) { f.fetchOrGet(it) })
        // Without company and without CIK there is no way
        assertNull(NetzWiki.personQid(aarti, emptyList()) { f.fetchOrGet(it) })
    }

    @Test fun version080PersonWithAmbiguousCikGivesNothing() = runBlocking {
        val p = Netz.Knoten("person:9", Netz.Typ.PERSON, "Aarti Shah", cik = "0000000009")
        val f = Falsch(listOf("P5531=0000000009" to suche("Q1", "Q2")))
        assertNull(NetzWiki.personQid(p, listOf("Q182477")) { f.fetchOrGet(it) })
    }

    @Test fun version080PersonWithNodeIdIsUnique() = runBlocking {
        val p = Netz.Knoten("wd:Q113509387", Netz.Typ.PERSON, "Aarti Shah", wikidata = "Q113509387")
        val f = Falsch(emptyList())
        assertEquals("Q113509387", NetzWiki.personQid(p, emptyList()) { f.fetchOrGet(it) })
        assertTrue(f.adressen.isEmpty())
    }

    // ------------------------------------------------------------ Wikipedia

    private val nvidiaDe = """{"type":"standard","title":"Nvidia","wikibase_item":"Q182477","lang":"de",
        "thumbnail":{"source":"https://thumb.wikimedia.org/wikipedia/commons/thumb/7/75/2788-2888_San_Tomas_Expwy.jpg/330px-2788-2888_San_Tomas_Expwy.jpg?utm_source=de.wikipedia.org","width":330,"height":222},
        "content_urls":{"desktop":{"page":"https://de.wikipedia.org/wiki/Nvidia"}},
        "extract":"Die Nvidia Corporation ist ein US-amerikanisches Unternehmen mit Sitz in Santa Clara, Kalifornien."}"""

    @Test fun version080SummaryWithImageFromCommons() {
        val z = NetzWiki.summaryOf(nvidiaDe, "de", "Q182477")!!
        assertEquals("https://de.wikipedia.org/wiki/Nvidia", z.seite)
        assertTrue(z.auszug.startsWith("Die Nvidia Corporation"))
        assertTrue(z.bild.startsWith("https://thumb.wikimedia.org/"))
        assertEquals("https://commons.wikimedia.org/wiki/File:2788-2888_San_Tomas_Expwy.jpg", z.bildSeite)
    }

    @Test fun version080SummaryOnlyForOwnEntry() {
        // Other entry, disambiguation and logo only in the language version (not free)
        assertNull(NetzWiki.summaryOf(nvidiaDe, "de", "Q999"))
        assertNull(NetzWiki.summaryOf(nvidiaDe.replace("\"standard\"", "\"disambiguation\""), "de", "Q182477"))
        val lokal = nvidiaDe.replace("https://thumb.wikimedia.org/wikipedia/commons/thumb/7/75/2788-2888_San_Tomas_Expwy.jpg/330px", "https://upload.wikimedia.org/wikipedia/en/thumb/a/a4/Logo.svg/330px")
        val z = NetzWiki.summaryOf(lokal, "de", "Q182477")!!
        assertEquals("", z.bild)
        assertEquals("", z.bildSeite)
        assertNull(NetzWiki.summaryOf("""{"type":"standard","extract":"kurz"}""", "de", "Q1"))
    }

    // ------------------------------------------------------------ Script of the names

    private val mellanox = """{"legalName":{"name":"מלאנוקס טכנולוגיות, בע\"מ","language":"he"},
        "otherNames":[],"transliteratedOtherNames":[{"name":"MELLANOX TECHNOLOGIES, LTD.","language":"he","type":"PREFERRED_ASCII_TRANSLITERATED_LEGAL_NAME"}]}"""

    @Test fun version080ScriptChoiceLatinFromTransliteration() {
        assertEquals("MELLANOX TECHNOLOGIES, LTD.", Gleif.displayNameOf(entity(mellanox)))
    }

    @Test fun version080ScriptChoiceAlternativeLegalNameBeforeAutomatic() {
        val dexcel = """{"legalName":{"name":"דקסל בע\"מ","language":"he"},
            "otherNames":[{"name":"DEXCEL LTD.","language":"en","type":"ALTERNATIVE_LANGUAGE_LEGAL_NAME"}],"transliteratedOtherNames":[]}"""
        assertEquals("DEXCEL LTD.", Gleif.displayNameOf(entity(dexcel)))
        val kyrillisch = """{"legalName":{"name":"ПАО Газпром","language":"ru"},
            "otherNames":[{"name":"Gazprom PJSC","language":"en","type":"ALTERNATIVE_LANGUAGE_LEGAL_NAME"}],
            "transliteratedOtherNames":[{"name":"PAO GAZPROM","language":"ru","type":"AUTO_ASCII_TRANSLITERATED_LEGAL_NAME"}]}"""
        assertEquals("Gazprom PJSC", Gleif.displayNameOf(entity(kyrillisch)))
        val nurAuto = """{"legalName":{"name":"ПАО Газпром","language":"ru"},
            "transliteratedOtherNames":[{"name":"PAO GAZPROM","language":"ru","type":"AUTO_ASCII_TRANSLITERATED_LEGAL_NAME"}]}"""
        assertEquals("PAO GAZPROM", Gleif.displayNameOf(entity(nurAuto)))
    }

    @Test fun version080ScriptChoiceKeepsOriginalWithoutLatinName() {
        // Only a former legal name in Hebrew: no Latin name present
        val ohne = """{"legalName":{"name":"中国石油","language":"zh"},"otherNames":[{"name":"中石油","language":"zh","type":"PREVIOUS_LEGAL_NAME"}]}"""
        assertEquals("中国石油", Gleif.displayNameOf(entity(ohne)))
        // Latin legal name stays, also with umlauts and special characters
        val latein = """{"legalName":{"name":"Société Générale S.A.","language":"fr"},"transliteratedOtherNames":[{"name":"X","type":"AUTO_ASCII_TRANSLITERATED_LEGAL_NAME"}]}"""
        assertEquals("Société Générale S.A.", Gleif.displayNameOf(entity(latein)))
    }

    @Test fun version080ScriptDetection() {
        assertTrue(Schrift.isLatinText("Mellanox Technologies, Ltd. 3M"))
        assertTrue(Schrift.isLatinText("Société Générale"))
        assertTrue(Schrift.isLatinText("Białystok S.A."))
        assertTrue(Schrift.isLatinText("123 - 45"))
        assertFalse(Schrift.isLatinText("מלאנוקס"))
        assertFalse(Schrift.isLatinText("ПАО Газпром"))
        assertFalse(Schrift.isLatinText("中国石油"))
        assertFalse(Schrift.isLatinText("ソニー Group"))
        assertFalse(Schrift.isLatinText("أرامكو"))
        assertFalse(Schrift.isLatinText("Πετρέλαιο"))
    }

    @Test fun version080LatinNameFromLabelViaId() = runBlocking {
        val k = Netz.Knoten("lei:x", Netz.Typ.FIRMA, "מלאנוקס", wikidata = "Q6813052")
        val f = Falsch(listOf(
            "ids=Q6813052" to """{"entities":{"Q6813052":{"labels":{"de":{"language":"de","value":"Mellanox Technologies"},"en":{"language":"en","value":"Mellanox Technologies Ltd"}}}}}""",
        ))
        assertEquals("Mellanox Technologies", NetzWiki.latinName(k, "de") { f.fetchOrGet(it) })
        assertEquals("Mellanox Technologies Ltd", NetzWiki.latinName(k, "en") { f.fetchOrGet(it) })
        // Without ID no name from the search
        val ohne = Netz.Knoten("lei:y", Netz.Typ.FIRMA, "מלאנוקס")
        val g = Falsch(emptyList())
        assertNull(NetzWiki.latinName(ohne, "de") { g.fetchOrGet(it) })
        assertTrue(g.adressen.isEmpty())
    }

    @Test fun version080GraphReplacesForeignScriptNames() {
        val alt = Netz.Knoten("lei:1", Netz.Typ.FIRMA, "מלאנוקס", lei = "5299007E0TX53VXVFJ97")
        val neu = Netz.Knoten("lei:1", Netz.Typ.FIRMA, "Mellanox Technologies, Ltd.", lei = "5299007E0TX53VXVFJ97")
        val a = Netz.Knoten("A", Netz.Typ.FIRMA, "A")
        val g = Netz.Graph(mapOf(alt.id to alt, a.id to a), emptyList()).mit(listOf(neu), emptyList())
        assertEquals("Mellanox Technologies, Ltd.", g.knoten.getValue("lei:1").name)
        assertEquals("5299007E0TX53VXVFJ97", g.knoten.getValue("lei:1").lei)
        // Latin name stays as it is
        val g2 = g.mit(listOf(Netz.Knoten("lei:1", Netz.Typ.FIRMA, "Anderer Name")), emptyList())
        assertEquals("Mellanox Technologies, Ltd.", g2.knoten.getValue("lei:1").name)
    }
}
