package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Wikidata responses (excerpts in the format of wbsearchentities and wbgetentities) for the company sheet.
class FirmaWikidataTest {
    private val suche = """{"searchinfo":{"search":"Lukoil"},"search":[{"id":"Q99","label":"Lukoil Person"},{"id":"Q329002","label":"Lukoil","description":"Russian oil company"}],"success":1}"""

    private fun parseClaim(prop: String, wert: String, quali: String = "") =
        """"$prop":[{"mainsnak":{"snaktype":"value","property":"$prop","datavalue":{"value":$wert,"type":"x"}},"type":"statement"$quali}]"""

    private val eintraege = """{"entities":{
      "Q99":{"id":"Q99","claims":{${parseClaim("P31", """{"entity-type":"item","id":"Q5"}""")}}},
      "Q329002":{"id":"Q329002","claims":{
        ${parseClaim("P31", """{"entity-type":"item","id":"Q4830453"}""")},
        "P1128":[
          {"mainsnak":{"datavalue":{"value":{"amount":"+100000","unit":"1"}}},"qualifiers":{"P585":[{"datavalue":{"value":{"time":"+2019-01-01T00:00:00Z"}}}]}},
          {"mainsnak":{"datavalue":{"value":{"amount":"+104000","unit":"1"}}},"qualifiers":{"P585":[{"datavalue":{"value":{"time":"+2022-01-01T00:00:00Z"}}}]}}
        ],
        ${parseClaim("P571", """{"time":"+1991-11-25T00:00:00Z","precision":11}""")},
        ${parseClaim("P159", """{"entity-type":"item","id":"Q649"}""")},
        ${parseClaim("P856", "\"https://lukoil.com\"")}
      }}}}"""

    @Test
    fun hitsInOrder() {
        assertEquals(listOf("Q99", "Q329002"), FirmaWikidata.matchFor(suche))
        assertTrue(FirmaWikidata.matchFor("kein json").isEmpty())
    }

    @Test
    fun firstCompanySkipsHumansAndTakesLatestValue() {
        val r = FirmaWikidata.firstCompanyMatch(eintraege, listOf("Q99", "Q329002"))
        assertNotNull(r)
        assertEquals("Q329002", r!!.kennung)
        assertEquals(104000L, r.mitarbeiter)
        assertEquals(2022, r.jahr)
        assertEquals(1991, r.gegruendet)
        assertEquals("Q649", r.sitz)
        assertEquals("https://lukoil.com", r.website)
        assertNull(FirmaWikidata.firstCompanyMatch(eintraege, listOf("Q99")))
    }

    @Test
    fun labelsInLanguageOrEnglish() {
        val l = """{"entities":{"Q649":{"id":"Q649","labels":{"en":{"language":"en","value":"Moscow"},"de":{"language":"de","value":"Moskau"}}},"Q1":{"id":"Q1","labels":{"en":{"language":"en","value":"Universe"}}}}}"""
        assertEquals(mapOf("Q649" to "Moskau", "Q1" to "Universe"), FirmaWikidata.placeLabels(l, "de"))
        val r = FirmaWikidata.firstCompanyMatch(eintraege, listOf("Q329002"))!!
        val a = FirmaWikidata.joinTogether(r, FirmaWikidata.placeLabels(l, "de"))
        assertEquals("Moskau", a.sitz)
        assertTrue(!a.leer)
    }

    @Test
    fun fullPathWithResponsesAndOutage() = runBlocking {
        val beschriftung = """{"entities":{"Q649":{"id":"Q649","labels":{"de":{"language":"de","value":"Moskau"}}}}}"""
        // The statements come individually (wbgetclaims), never as a full entry
        fun singleOf(url: String): String {
            val id = url.substringAfter("entity=").substringBefore('&')
            val prop = url.substringAfter("property=").substringBefore('&')
            val claims = Json.parseToJsonElement(eintraege).jsonObject["entities"]!!.jsonObject[id]?.jsonObject?.get("claims")?.jsonObject
            val teil = claims?.get(prop)
            return if (teil == null) """{"claims":{}}""" else "{\"claims\":{\"$prop\":$teil}}"
        }
        val a = FirmaWikidata.loadFrom("Lukoil", "de", { it }) { url ->
            when {
                "wbsearchentities" in url -> suche
                "props=labels" in url -> beschriftung
                "wbgetclaims" in url -> singleOf(url)
                else -> null
            }
        }
        assertEquals("Moskau", a!!.sitz)
        assertEquals(104000L, a.mitarbeiter)
        // Without network it is a failure, not an empty result
        val fehl = runCatching { FirmaWikidata.loadFrom("Lukoil", "de", { it }) { null } }
        assertTrue(fehl.isFailure)
        // Hit without company details: nothing
        assertNull(FirmaWikidata.loadFrom("X", "de", { it }) { url -> if ("wbsearchentities" in url) """{"search":[]}""" else null })
    }
}
