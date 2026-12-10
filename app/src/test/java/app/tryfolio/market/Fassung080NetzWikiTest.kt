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

// Wikipedia und Wikidata im Netz: nur ueber Kennungen oder Verbindungen zugeordnet (Mehrdeutigkeit gibt nichts), lateinische
// Namen aus dem GLEIF-Register. Beispielantworten sind gekuerzte Kopien echter Antworten (Wikidata, GLEIF, Wikipedia-REST).
class Fassung080NetzWikiTest {

    private val json = Json

    private fun entity(text: String) = json.parseToJsonElement(text).jsonObject

    // Antworten nach Adressteil: erste passende Zeile gewinnt; unbekannt gibt eine leere Suche
    private class Falsch(val antworten: List<Pair<String, String>>) {
        val adressen = ArrayList<String>()
        suspend fun holen(url: String): String? {
            adressen += url
            return antworten.firstOrNull { url.contains(it.first) }?.second ?: """{"query":{"search":[]}}"""
        }
    }

    private fun suche(vararg q: String) = """{"query":{"searchinfo":{"totalhits":${q.size}},"search":[${q.joinToString(",") { """{"ns":0,"title":"$it"}""" }}]}}"""

    private fun etiketten(vararg p: Pair<String, String>) =
        """{"entities":{${p.joinToString(",") { """"${it.first}":{"labels":{"en":{"language":"en","value":"${it.second}"}}}""" }}}}"""

    // ------------------------------------------------------------ Auswahl

    @Test fun fassung080WaehleLeerBeiMehrdeutigkeitUndOhneTreffer() {
        // Mellanox: dieselbe CIK steht bei zwei Eintraegen (Wikidata-Fehler), also nichts
        assertNull(NetzWiki.waehle(listOf(listOf("Q6813052", "Q7680886"), emptyList())))
        assertNull(NetzWiki.waehle(listOf(emptyList(), emptyList())))
        assertNull(NetzWiki.waehle(emptyList()))
    }

    @Test fun fassung080WaehleKennungEindeutig() {
        assertEquals("Q182477", NetzWiki.waehle(listOf(listOf("Q182477"), emptyList())))
        // Die LEI trifft genau einen, die CIK zwei, darunter denselben: eindeutig
        assertEquals("Q6813052", NetzWiki.waehle(listOf(listOf("Q6813052"), listOf("Q6813052", "Q7680886"))))
        // Zwei verschiedene Einzeltreffer sind ein Widerspruch
        assertNull(NetzWiki.waehle(listOf(listOf("Q1"), listOf("Q2"))))
        // Einzeltreffer, der in der mehrdeutigen Liste fehlt
        assertNull(NetzWiki.waehle(listOf(listOf("Q1"), listOf("Q2", "Q3"))))
    }

    @Test fun fassung080TrefferAusDerSuche() {
        val antwort = """{"batchcomplete":"","query":{"searchinfo":{"totalhits":1},"search":[{"ns":0,"title":"Q182477","pageid":181572,"size":448841,"wordcount":557,"snippet":"Nvidia"}]}}"""
        assertEquals(listOf("Q182477"), NetzWiki.treffer(antwort))
        assertEquals(emptyList<String>(), NetzWiki.treffer("""{"query":{"searchinfo":{"totalhits":0},"search":[]}}"""))
        assertNull(NetzWiki.treffer("<html>gesperrt</html>"))
    }

    @Test fun fassung080CikMitUndOhneNullen() {
        assertEquals(listOf("1045810", "0001045810"), NetzWiki.cikFormen("0001045810"))
        assertEquals(listOf("1045810", "0001045810"), NetzWiki.cikFormen("1045810"))
    }

    @Test fun fassung080UngueltigeKennungWirdNieAbgefragt() = runBlocking {
        val f = Falsch(emptyList())
        val k = Netz.Knoten("x", Netz.Typ.FIRMA, "X Corp", lei = "ABC&srlimit=500", cik = "12 34")
        assertNull(NetzWiki.firmaKennung(k, "kaputt") { f.holen(it) })
        assertTrue(f.adressen.isEmpty())
    }

    @Test fun fassung080FirmaMitMehrdeutigerCikGibtNichts() = runBlocking {
        val f = Falsch(listOf("P5531=0001356104" to suche("Q6813052", "Q7680886")))
        val k = Netz.Knoten("mlnx", Netz.Typ.FIRMA, "Mellanox Technologies", cik = "1356104")
        val g = Netz.Graph(mapOf(k.id to k), emptyList())
        assertNull(NetzWiki.firmaQid(k, null, g) { f.holen(it) })
    }

    // ------------------------------------------------------------ Firma ueber die Nachbarfirma

    private fun kante(von: String, nach: String) = Netz.Kante(
        "gleif:$von:$nach", von, nach, Netz.Art.TOCHTER, null, null, null, Netz.Status.DEFINITIV, Netz.Guete.A,
        Netz.Quelle("GLEIF", "https://search.gleif.org/#/record/x", true), emptyList(), "2026-11-14", null, null, null, false, null, false,
        Netz.Herkunft.GEMELDET,
    )

    @Test fun fassung080FirmaOhneKennungUeberMutterUndName() = runBlocking {
        val nvidia = Netz.Knoten("NVDA", Netz.Typ.FIRMA, "NVIDIA", symbole = listOf("NVDA"), cik = "1045810")
        val mlnx = Netz.Knoten("lei:5299007E0TX53VXVFJ97", Netz.Typ.FIRMA, "Mellanox Technologies, Ltd.", lei = "5299007E0TX53VXVFJ97")
        val g = Netz.Graph(mapOf(nvidia.id to nvidia, mlnx.id to mlnx), listOf(kante(nvidia.id, mlnx.id)))
        val f = Falsch(listOf(
            "P5531=0001045810" to suche("Q182477"),
            "haswbstatement:P749=Q182477" to suche("Q6813052", "Q7680886", "Q111"),
            "ids=Q6813052|Q7680886|Q111" to etiketten("Q6813052" to "Mellanox Technologies", "Q7680886" to "Tamares Group", "Q111" to "Andere Firma"),
        ))
        assertEquals("Q6813052", NetzWiki.firmaQid(mlnx, null, g) { f.holen(it) })
    }

    @Test fun fassung080FirmaUeberNachbarnNurWennGenauEinNamePasst() = runBlocking {
        val nvidia = Netz.Knoten("NVDA", Netz.Typ.FIRMA, "NVIDIA", cik = "1045810", wikidata = "Q182477")
        val mlnx = Netz.Knoten("lei:1", Netz.Typ.FIRMA, "Mellanox Technologies, Ltd.", lei = "5299007E0TX53VXVFJ97")
        val g = Netz.Graph(mapOf(nvidia.id to nvidia, mlnx.id to mlnx), listOf(kante(nvidia.id, mlnx.id)))
        val f = Falsch(listOf(
            "haswbstatement:P749=Q182477" to suche("Q1", "Q2"),
            "ids=Q1|Q2" to etiketten("Q1" to "Mellanox Technologies", "Q2" to "Mellanox Technologies Ltd"),
        ))
        assertNull(NetzWiki.firmaQid(mlnx, null, g) { f.holen(it) })
        // Ohne Nachbarn mit Kennung bleibt es bei nichts
        val allein = Netz.Graph(mapOf(mlnx.id to mlnx), emptyList())
        assertNull(NetzWiki.firmaQid(mlnx, null, allein) { f.holen(it) })
    }

    // ------------------------------------------------------------ Person

    @Test fun fassung080PersonNameMussPassen() {
        assertTrue(NetzWiki.personPasst("Aarti S. Shah", "Aarti Shah"))
        assertTrue(NetzWiki.personPasst("Timothy D Cook", "Tim Cook"))
        assertFalse(NetzWiki.personPasst("Jensen Huang", "Jenny Huang"))
        assertFalse(NetzWiki.personPasst("Michael J Jones", "Michael K Jones"))
        assertFalse(NetzWiki.personPasst("Aarti Shah", "Anita Shah"))
        assertFalse(NetzWiki.personPasst("Aarti Shah", "Aarti Patel"))
        assertFalse(NetzWiki.personPasst("Shah", "Aarti Shah"))
    }

    private val firmaClaims = """{"entities":{"Q182477":{"claims":{"P3320":[
        {"mainsnak":{"datavalue":{"value":{"entity-type":"item","id":"Q7340009"}}}},
        {"mainsnak":{"datavalue":{"value":{"entity-type":"item","id":"Q113509387"}}}},
        {"mainsnak":{"datavalue":{"value":{"entity-type":"item","id":"Q6769848"}}},"qualifiers":{"P582":[{}]}}]}}}}"""

    @Test fun fassung080PersonUeberVerwaltungsratDerFirma() = runBlocking {
        val aarti = Netz.Knoten("person:1725292", Netz.Typ.PERSON, "Aarti S. Shah", cik = "1725292")
        val f = Falsch(listOf(
            "P5531=" to suche(),
            "ids=Q182477&props=claims" to firmaClaims,
            "haswbstatement:P108=Q182477" to suche("Q29167831"),
            "props=labels" to etiketten("Q7340009" to "Jensen Huang", "Q113509387" to "Aarti Shah", "Q29167831" to "Jemand Anderes"),
        ))
        assertEquals("Q113509387", NetzWiki.personQid(aarti, listOf("Q182477")) { f.holen(it) })
    }

    @Test fun fassung080PersonMehrdeutigGibtNichts() = runBlocking {
        val aarti = Netz.Knoten("person:1", Netz.Typ.PERSON, "Aarti Shah")
        val f = Falsch(listOf(
            "ids=Q182477&props=claims" to firmaClaims,
            "haswbstatement:P108=Q182477" to suche("Q5"),
            "props=labels" to etiketten("Q113509387" to "Aarti Shah", "Q5" to "Aarti Shah", "Q7340009" to "Jensen Huang"),
        ))
        assertNull(NetzWiki.personQid(aarti, listOf("Q182477")) { f.holen(it) })
        // Ohne Firma und ohne CIK gibt es keinen Weg
        assertNull(NetzWiki.personQid(aarti, emptyList()) { f.holen(it) })
    }

    @Test fun fassung080PersonMitMehrdeutigerCikGibtNichts() = runBlocking {
        val p = Netz.Knoten("person:9", Netz.Typ.PERSON, "Aarti Shah", cik = "0000000009")
        val f = Falsch(listOf("P5531=0000000009" to suche("Q1", "Q2")))
        assertNull(NetzWiki.personQid(p, listOf("Q182477")) { f.holen(it) })
    }

    @Test fun fassung080PersonMitKennungDesKnotensIstEindeutig() = runBlocking {
        val p = Netz.Knoten("wd:Q113509387", Netz.Typ.PERSON, "Aarti Shah", wikidata = "Q113509387")
        val f = Falsch(emptyList())
        assertEquals("Q113509387", NetzWiki.personQid(p, emptyList()) { f.holen(it) })
        assertTrue(f.adressen.isEmpty())
    }

    // ------------------------------------------------------------ Wikipedia

    private val nvidiaDe = """{"type":"standard","title":"Nvidia","wikibase_item":"Q182477","lang":"de",
        "thumbnail":{"source":"https://thumb.wikimedia.org/wikipedia/commons/thumb/7/75/2788-2888_San_Tomas_Expwy.jpg/330px-2788-2888_San_Tomas_Expwy.jpg?utm_source=de.wikipedia.org","width":330,"height":222},
        "content_urls":{"desktop":{"page":"https://de.wikipedia.org/wiki/Nvidia"}},
        "extract":"Die Nvidia Corporation ist ein US-amerikanisches Unternehmen mit Sitz in Santa Clara, Kalifornien."}"""

    @Test fun fassung080KurzfassungMitBildVonCommons() {
        val z = NetzWiki.zusammenfassung(nvidiaDe, "de", "Q182477")!!
        assertEquals("https://de.wikipedia.org/wiki/Nvidia", z.seite)
        assertTrue(z.auszug.startsWith("Die Nvidia Corporation"))
        assertTrue(z.bild.startsWith("https://thumb.wikimedia.org/"))
        assertEquals("https://commons.wikimedia.org/wiki/File:2788-2888_San_Tomas_Expwy.jpg", z.bildSeite)
    }

    @Test fun fassung080KurzfassungNurFuerDenEigenenEintrag() {
        // Anderer Eintrag, Begriffsklaerung und Logo nur in der Sprachversion (nicht frei)
        assertNull(NetzWiki.zusammenfassung(nvidiaDe, "de", "Q999"))
        assertNull(NetzWiki.zusammenfassung(nvidiaDe.replace("\"standard\"", "\"disambiguation\""), "de", "Q182477"))
        val lokal = nvidiaDe.replace("https://thumb.wikimedia.org/wikipedia/commons/thumb/7/75/2788-2888_San_Tomas_Expwy.jpg/330px", "https://upload.wikimedia.org/wikipedia/en/thumb/a/a4/Logo.svg/330px")
        val z = NetzWiki.zusammenfassung(lokal, "de", "Q182477")!!
        assertEquals("", z.bild)
        assertEquals("", z.bildSeite)
        assertNull(NetzWiki.zusammenfassung("""{"type":"standard","extract":"kurz"}""", "de", "Q1"))
    }

    // ------------------------------------------------------------ Schrift der Namen

    private val mellanox = """{"legalName":{"name":"מלאנוקס טכנולוגיות, בע\"מ","language":"he"},
        "otherNames":[],"transliteratedOtherNames":[{"name":"MELLANOX TECHNOLOGIES, LTD.","language":"he","type":"PREFERRED_ASCII_TRANSLITERATED_LEGAL_NAME"}]}"""

    @Test fun fassung080SchriftWahlLateinischAusDerUmschrift() {
        assertEquals("MELLANOX TECHNOLOGIES, LTD.", Gleif.anzeigeName(entity(mellanox)))
    }

    @Test fun fassung080SchriftWahlAlternativerRechtsnameVorAutomatischerUmschrift() {
        val dexcel = """{"legalName":{"name":"דקסל בע\"מ","language":"he"},
            "otherNames":[{"name":"DEXCEL LTD.","language":"en","type":"ALTERNATIVE_LANGUAGE_LEGAL_NAME"}],"transliteratedOtherNames":[]}"""
        assertEquals("DEXCEL LTD.", Gleif.anzeigeName(entity(dexcel)))
        val kyrillisch = """{"legalName":{"name":"ПАО Газпром","language":"ru"},
            "otherNames":[{"name":"Gazprom PJSC","language":"en","type":"ALTERNATIVE_LANGUAGE_LEGAL_NAME"}],
            "transliteratedOtherNames":[{"name":"PAO GAZPROM","language":"ru","type":"AUTO_ASCII_TRANSLITERATED_LEGAL_NAME"}]}"""
        assertEquals("Gazprom PJSC", Gleif.anzeigeName(entity(kyrillisch)))
        val nurAuto = """{"legalName":{"name":"ПАО Газпром","language":"ru"},
            "transliteratedOtherNames":[{"name":"PAO GAZPROM","language":"ru","type":"AUTO_ASCII_TRANSLITERATED_LEGAL_NAME"}]}"""
        assertEquals("PAO GAZPROM", Gleif.anzeigeName(entity(nurAuto)))
    }

    @Test fun fassung080SchriftWahlBleibtBeimOriginalOhneLateinischenNamen() {
        // Nur frueherer Rechtsname in Hebraeisch: kein lateinischer Name vorhanden
        val ohne = """{"legalName":{"name":"中国石油","language":"zh"},"otherNames":[{"name":"中石油","language":"zh","type":"PREVIOUS_LEGAL_NAME"}]}"""
        assertEquals("中国石油", Gleif.anzeigeName(entity(ohne)))
        // Lateinischer Rechtsname bleibt, auch mit Umlauten und Sonderzeichen
        val latein = """{"legalName":{"name":"Société Générale S.A.","language":"fr"},"transliteratedOtherNames":[{"name":"X","type":"AUTO_ASCII_TRANSLITERATED_LEGAL_NAME"}]}"""
        assertEquals("Société Générale S.A.", Gleif.anzeigeName(entity(latein)))
    }

    @Test fun fassung080SchriftErkennung() {
        assertTrue(Schrift.istLateinisch("Mellanox Technologies, Ltd. 3M"))
        assertTrue(Schrift.istLateinisch("Société Générale"))
        assertTrue(Schrift.istLateinisch("Białystok S.A."))
        assertTrue(Schrift.istLateinisch("123 - 45"))
        assertFalse(Schrift.istLateinisch("מלאנוקס"))
        assertFalse(Schrift.istLateinisch("ПАО Газпром"))
        assertFalse(Schrift.istLateinisch("中国石油"))
        assertFalse(Schrift.istLateinisch("ソニー Group"))
        assertFalse(Schrift.istLateinisch("أرامكو"))
        assertFalse(Schrift.istLateinisch("Πετρέλαιο"))
    }

    @Test fun fassung080LateinischerNameAusDerBeschriftungUeberKennung() = runBlocking {
        val k = Netz.Knoten("lei:x", Netz.Typ.FIRMA, "מלאנוקס", wikidata = "Q6813052")
        val f = Falsch(listOf(
            "ids=Q6813052" to """{"entities":{"Q6813052":{"labels":{"de":{"language":"de","value":"Mellanox Technologies"},"en":{"language":"en","value":"Mellanox Technologies Ltd"}}}}}""",
        ))
        assertEquals("Mellanox Technologies", NetzWiki.lateinName(k, "de") { f.holen(it) })
        assertEquals("Mellanox Technologies Ltd", NetzWiki.lateinName(k, "en") { f.holen(it) })
        // Ohne Kennung kein Name aus der Suche
        val ohne = Netz.Knoten("lei:y", Netz.Typ.FIRMA, "מלאנוקס")
        val g = Falsch(emptyList())
        assertNull(NetzWiki.lateinName(ohne, "de") { g.holen(it) })
        assertTrue(g.adressen.isEmpty())
    }

    @Test fun fassung080GraphErsetztFremdschriftNamen() {
        val alt = Netz.Knoten("lei:1", Netz.Typ.FIRMA, "מלאנוקס", lei = "5299007E0TX53VXVFJ97")
        val neu = Netz.Knoten("lei:1", Netz.Typ.FIRMA, "Mellanox Technologies, Ltd.", lei = "5299007E0TX53VXVFJ97")
        val a = Netz.Knoten("A", Netz.Typ.FIRMA, "A")
        val g = Netz.Graph(mapOf(alt.id to alt, a.id to a), emptyList()).mit(listOf(neu), emptyList())
        assertEquals("Mellanox Technologies, Ltd.", g.knoten.getValue("lei:1").name)
        assertEquals("5299007E0TX53VXVFJ97", g.knoten.getValue("lei:1").lei)
        // Lateinischer Name bleibt, wie er ist
        val g2 = g.mit(listOf(Netz.Knoten("lei:1", Netz.Typ.FIRMA, "Anderer Name")), emptyList())
        assertEquals("Mellanox Technologies, Ltd.", g2.knoten.getValue("lei:1").name)
    }
}
