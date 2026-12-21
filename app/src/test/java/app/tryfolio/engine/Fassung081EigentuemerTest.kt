package app.tryfolio.engine

import app.tryfolio.market.FirmaWikidata
import app.tryfolio.market.FirmenSpeicher
import app.tryfolio.market.StrukturAbruf
import app.tryfolio.market.StrukturNetz
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// owners and rights (0.81): merge duplicate holders under a different spelling, omit weak entries from Wikidata,
// load the level below a holder (owners, shareholdings, subsidiaries) on expanding. All names are invented or corporate groups.
class Fassung081EigentuemerTest {

    private fun h(name: String, kapital: Double?, beleg: Int, art: String = Struktur.Art.FONDS, aktivist: Boolean = false) =
        Struktur.Halter(name, art, kapital = kapital, aktivist = aktivist, beleg = beleg)

    private fun evidenceOf(stand: String) = Struktur.Beleg("SEC Schedule 13G", "https://www.sec.gov/x", stand)

    // ---------------------------------------------------------------- names

    @Test
    fun spellingsOfSameHolderGiveSameKey() {
        val vanguard = listOf("The Vanguard Group", "VANGUARD GROUP INC", "Vanguard Group, Inc.", "Vanguard Group")
        assertEquals(1, vanguard.map { StrukturRegeln.holderKey(it) }.distinct().size)
        assertEquals("vanguard", StrukturRegeln.holderKey("The Vanguard Group"))
        assertEquals(StrukturRegeln.holderKey("BlackRock, Inc."), StrukturRegeln.holderKey("BLACKROCK INC"))
        // another unit of the group stays another row
        assertTrue(StrukturRegeln.holderKey("BlackRock Fund Advisors") != StrukturRegeln.holderKey("BlackRock, Inc."))
        // legal form only: no key, never merged
        assertEquals("", StrukturRegeln.holderKey("The Group Inc"))
    }

    // ---------------------------------------------------------------- duplicates

    @Test
    fun latestFilingWinsNotTheLargerStake() {
        val belege = listOf(evidenceOf("2025-07-29"), evidenceOf("2026-03-26"))
        val l = StrukturRegeln.deduplicateHeatmap(listOf(h("The Vanguard Group", 8.74, 0), h("VANGUARD GROUP INC", 7.31, 1)), belege)
        assertEquals(1, l.size)
        assertEquals("VANGUARD GROUP INC", l[0].name)
        assertEquals(7.31, l[0].kapital!!, 1e-9)
        // reversed order, same result
        val u = StrukturRegeln.deduplicateHeatmap(listOf(h("VANGUARD GROUP INC", 7.31, 1), h("The Vanguard Group", 8.74, 0)), belege)
        assertEquals(7.31, u[0].kapital!!, 1e-9)
    }

    @Test
    fun onSameDateLargerStakeAppliesAndPositionStays() {
        val belege = listOf(evidenceOf("2026-03-26"), evidenceOf("2026-03-26"))
        val l = StrukturRegeln.deduplicateHeatmap(
            listOf(h("BlackRock, Inc.", 7.25, 0), h("Andere AG", 3.0, 0), h("BLACKROCK INC", 7.43, 1, aktivist = true)),
            belege,
        )
        assertEquals(listOf("BLACKROCK INC", "Andere AG"), l.map { it.name })
        assertEquals(7.43, l[0].kapital!!, 1e-9)
        assertTrue(l[0].aktivist)
        // the activist stays one, even if the filing without intent is the newer one
        val b = listOf(evidenceOf("2026-01-01"), evidenceOf("2026-06-01"))
        val k = StrukturRegeln.deduplicateHeatmap(listOf(h("Beispiel Fonds LP", 5.0, 0, aktivist = true), h("Beispiel Fonds, LP", 4.0, 1)), b)
        assertEquals(1, k.size)
        assertTrue(k[0].aktivist)
        assertEquals(4.0, k[0].kapital!!, 1e-9)
    }

    @Test
    fun collectiveRowsAndUnnamedRemain() {
        val l = StrukturRegeln.deduplicateHeatmap(
            listOf(
                Struktur.Halter("", Struktur.Art.STREUBESITZ, kapital = 40.0),
                Struktur.Halter("", Struktur.Art.STREUBESITZ, kapital = 10.0),
                Struktur.Halter("Institutionen", Struktur.Art.INSTITUTIONEN, kapital = 20.0),
                Struktur.Halter("Institutionen", Struktur.Art.INSTITUTIONEN, kapital = 25.0),
            ),
            emptyList(),
        )
        assertEquals(4, l.size)
    }

    @Test
    fun impossibleStakesAreDroppedHolderStays() {
        val e = Struktur.Ergebnis(
            firma = "Testfirma",
            halter = listOf(h("Wikidata Eigner AG", 120.0, 0, Struktur.Art.HOLDING), h("Gueltig Fonds", 5.0, 0), h("Null Fonds", 0.0, 0)),
            belege = listOf(evidenceOf("2026-01-01")),
        )
        val b = StrukturRegeln.cleaned(e)
        assertEquals(3, b.halter.size)
        assertNull(b.halter[0].kapital)
        assertEquals(5.0, b.halter[1].kapital!!, 1e-9)
        assertNull(b.halter[2].kapital)
        // passing on to other parts of the app goes through the same cleanup
        val liste = app.tryfolio.holdersFromResult(e.copy(halter = listOf(h("The Vanguard Group", 8.0, 0), h("VANGUARD GROUP INC", 7.0, 0))))
        assertEquals(1, liste.size)
    }

    // ---------------------------------------------------------------- Wikidata

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun outdatedOwnerStatementsDoNotCount() {
        val text = """{"entities":{"Q1":{"claims":{"P127":[
            {"mainsnak":{"datavalue":{"value":{"id":"Q2"}}},"rank":"normal","qualifiers":{"P1107":[{"datavalue":{"value":{"amount":"+0.12"}}}]}},
            {"mainsnak":{"datavalue":{"value":{"id":"Q3"}}},"rank":"deprecated"},
            {"mainsnak":{"datavalue":{"value":{"id":"Q4"}}},"qualifiers":{"P582":[{}]}},
            {"mainsnak":{"datavalue":{"value":{"id":"Q5"}}}}
        ]}}}}"""
        val l = StrukturRegeln.wikidataOwners(text, "Q1")
        assertEquals(listOf("Q2", "Q5"), l.map { it.id })
        assertEquals(12.0, l[0].prozent!!, 1e-9)
        assertNull(l[1].prozent)
    }

    private fun websites(text: String): List<JsonObject> = json.parseToJsonElement(text).jsonArray.map { it.jsonObject }

    private fun w(url: String, rang: String = "normal", quali: String = "") =
        """{"mainsnak":{"datavalue":{"value":"$url"}},"rank":"$rang"$quali}"""

    @Test
    fun officialWebsiteInsteadOfCountryUrl() {
        // the address with country suffix and language tag loses against the general one
        val uk = w("https://www.vanguardinvestor.co.uk/", quali = sprachQuali)
        val com = w("https://investor.vanguard.com/")
        assertEquals("https://investor.vanguard.com/", FirmaWikidata.bestWebsite(websites("[$uk,$com]")))
        // without a qualifier the country suffix counts behind the general one
        val ukOhne = w("https://www.vanguardinvestor.co.uk/")
        assertEquals("https://investor.vanguard.com/", FirmaWikidata.bestWebsite(websites("[$ukOhne,$com]")))
        // the preferred rank of the database takes precedence
        val bevorzugt = w("https://www.vanguard.co.uk/", rang = "preferred")
        assertEquals("https://www.vanguard.co.uk/", FirmaWikidata.bestWebsite(websites("[$com,$bevorzugt]")))
        // deprecated and ended never count
        val veraltet = w("https://alt.example.com/", rang = "deprecated")
        val beendet = w("https://ende.example.com/", quali = beendetQuali)
        assertEquals("", FirmaWikidata.bestWebsite(websites("[$veraltet,$beendet]")))
        assertEquals("https://investor.vanguard.com/", FirmaWikidata.bestWebsite(websites("[$veraltet,$beendet,$com]")))
        // no address with scheme: empty
        assertEquals("", FirmaWikidata.bestWebsite(websites("[" + w("ftp://x.example.com") + "]")))
    }

    @Test
    fun oldOrImpossibleDataIsOmitted() {
        fun a(ma: Long?, jahr: Int?, g: Int? = 1975) = FirmaWikidata.Angaben(mitarbeiter = ma, mitarbeiterJahr = jahr, gegruendet = g, sitz = "Malvern")
        // employee count from 2017 is too old, the one from 2024 stays, without a year it stays
        assertNull(FirmaWikidata.usableUrl(a(17_600, 2017), 2026).mitarbeiter)
        assertNull(FirmaWikidata.usableUrl(a(17_600, 2017), 2026).mitarbeiterJahr)
        assertEquals(17_600L, FirmaWikidata.usableUrl(a(17_600, 2024), 2026).mitarbeiter)
        assertEquals(2024, FirmaWikidata.usableUrl(a(17_600, 2024), 2026).mitarbeiterJahr)
        assertEquals(17_600L, FirmaWikidata.usableUrl(a(17_600, null), 2026).mitarbeiter)
        // impossible values
        assertNull(FirmaWikidata.usableUrl(a(0, 2025), 2026).mitarbeiter)
        assertNull(FirmaWikidata.usableUrl(a(9_000_000, 2025), 2026).mitarbeiter)
        assertNull(FirmaWikidata.usableUrl(a(100, 2025, g = 3000), 2026).gegruendet)
        assertNull(FirmaWikidata.usableUrl(a(100, 2025, g = 1200), 2026).gegruendet)
        assertEquals(1975, FirmaWikidata.usableUrl(a(100, 2025), 2026).gegruendet)
        // what is not affected stays
        assertEquals("Malvern", FirmaWikidata.usableUrl(a(17_600, 2017), 2026).sitz)
    }

    // ---------------------------------------------------------------- level below a holder

    private class Netz(val antworten: (String) -> String?) : StrukturNetz {
        var wiki = 0
        override suspend fun sec(url: String): String? = null
        override suspend fun fetchSecUntil(url: String, max: Long, genug: (String) -> Boolean): String? = null
        override suspend fun fetchWikiPage(url: String): String? { wiki++; return antworten(url) }
    }

    private class Speicher : FirmenSpeicher {
        override fun readFrom(name: String): String? = null
        override fun writeOut(name: String, text: String) {}
    }

    private val anteilZehn = ""","qualifiers":{"P1107":[{"datavalue":{"value":{"amount":"+0.1"}}}]}"""
    private val beendetQuali = ""","qualifiers":{"P582":[{}]}"""
    private val sprachQuali = ""","qualifiers":{"P407":[{"datavalue":{"value":{"id":"Q1860"}}}]}"""

    private fun entityClaimJson(id: String, quali: String = "") = """{"mainsnak":{"datavalue":{"value":{"entity-type":"item","id":"$id"}}}$quali}"""

    private val entitaet = """{"entities":{"Q100":{"id":"Q100","claims":{
        "P31":[${entityClaimJson("Q4830453")}],
        "P159":[${entityClaimJson("Q649")}],
        "P127":[${entityClaimJson("Q200", anteilZehn)},${entityClaimJson("Q205")}],
        "P749":[${entityClaimJson("Q201")}],
        "P355":[${entityClaimJson("Q300")},${entityClaimJson("Q301")},${entityClaimJson("Q302", beendetQuali)}],
        "P1830":[${entityClaimJson("Q400")}]
    }}}}"""

    private val suche = """{"search":[{"id":"Q100","label":"Beispiel Fonds"}]}"""

    private val labels = """{"entities":{
        "Q200":{"labels":{"en":{"language":"en","value":"Alpha Holding"}}},
        "Q201":{"labels":{"en":{"language":"en","value":"Parent Organisation"}}},
        "Q205":{"labels":{"en":{"language":"en","value":"Beispiel Fonds AG"}}},
        "Q300":{"labels":{"en":{"language":"en","value":"Tochter Eins"}}},
        "Q301":{"labels":{"en":{"language":"en","value":"Tochter Zwei"}}},
        "Q400":{"labels":{"en":{"language":"en","value":"Beteiligung X"}}}
    }}"""

    private fun answerFor(url: String): String? = when {
        "wbsearchentities" in url -> suche
        "Special:EntityData/Q100" in url -> entitaet
        "props=labels" in url -> labels
        else -> null
    }

    @Test
    fun levelLoadsOwnersHoldingsAndSubsidiaries() = runBlocking {
        val netz = Netz(::answerFor)
        val a = StrukturAbruf(netz, Speicher(), { 0L }, { })
        val e = a.holderLevel("Beispiel Fonds", "", "en")!!
        assertEquals("Q100", e.qid)
        // owner and parent, not the holder itself (Q205 under an almost identical name)
        assertEquals(listOf("Alpha Holding", "Parent Organisation"), e.eigner.map { it.name })
        assertEquals(10.0, e.eigner[0].anteil!!, 1e-9)
        assertNull(e.eigner[1].anteil)
        // ended subsidiaries (end date) do not count
        assertEquals(listOf("Tochter Eins", "Tochter Zwei"), e.toechter.map { it.name })
        assertEquals(listOf("Beteiligung X"), e.haelt.map { it.name })
        assertEquals("Q300", e.toechter[0].qid)
        assertFalse(e.leer)
        // second call: from memory, no fetch
        val abrufe = netz.wiki
        assertNotNull(a.holderLevel("Beispiel Fonds", "", "en"))
        assertEquals(abrufe, netz.wiki)
    }

    @Test
    fun levelWithIdentifierWithoutSearchAndWithoutResponse() = runBlocking {
        val netz = Netz(::answerFor)
        val a = StrukturAbruf(netz, Speicher(), { 0L }, { })
        val e = a.holderLevel("Beispiel Fonds", "Q100", "en")!!
        assertEquals(2, e.toechter.size)
        // only entry and labels, no search
        assertEquals(2, netz.wiki)
        // without network: null, not remembered as empty
        val ohne = StrukturAbruf(Netz { null }, Speicher(), { 0L }, { })
        assertNull(ohne.holderLevel("Beispiel Fonds", "", "en"))
        assertNull(ohne.holderLevel("Beispiel Fonds", "Q999", "en"))
    }

    @Test
    fun textsFitInBothLanguages() {
        val schluessel = app.tryfolio.i18n.StrukturTexte.keyOf(true)
        for (k in listOf("org.ebene.eigner", "org.ebene.haelt", "org.ebene.toechter", "org.ebene.leer", "org.ebene.quelle")) {
            assertTrue(k, k in schluessel)
            assertTrue(k, app.tryfolio.i18n.StrukturTexte.text(true, k).isNotBlank() && app.tryfolio.i18n.StrukturTexte.text(false, k).isNotBlank())
        }
    }
}
