package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.77] Employee series from Wikidata: only entries whose stock symbol matches the symbol.
class Fassung077MitarbeiterTest {

    private fun ma(menge: Long, zeit: String) =
        """{"mainsnak":{"datavalue":{"value":{"amount":"+$menge","unit":"1"}}},"qualifiers":{"P585":[{"datavalue":{"value":{"time":"$zeit"}}}]}}"""

    private fun entryFor(kuerzel: String?, vararg punkte: String): String {
        val boerse = if (kuerzel == null) "" else """"P414":[{"mainsnak":{},"qualifiers":{"P249":[{"datavalue":{"value":"$kuerzel"}}]}}],"""
        return """{"claims":{$boerse"P1128":[${punkte.joinToString(",")}]}}"""
    }

    private fun answerFor(vararg e: Pair<String, String>) = """{"entities":{${e.joinToString(",") { "\"${it.first}\":${it.second}" }}}}"""

    @Test fun seriesOfMatchingEntry() {
        val a = answerFor(
            "Q1" to entryFor("AAPL", ma(147000, "+2017-09-30T00:00:00Z"), ma(164000, "+2022-00-00T00:00:00Z"), ma(132000, "+2018-00-00T00:00:00Z")),
        )
        val r = MitarbeiterReihe.readFrom(a, listOf("Q1"), "AAPL")!!
        assertEquals(listOf(2017, 2018, 2022), r.map { it.jahr })
        assertEquals(164000L, r.last().anzahl)
    }

    @Test fun sameNameCompanyWithOtherTickerDoesNotCount() {
        val a = answerFor(
            "Q1" to entryFor("XYZ", ma(10, "+2020-00-00T00:00:00Z"), ma(20, "+2021-00-00T00:00:00Z")),
            "Q2" to entryFor("AAPL", ma(1, "+2019-00-00T00:00:00Z"), ma(2, "+2020-00-00T00:00:00Z")),
        )
        assertEquals(2L, MitarbeiterReihe.readFrom(a, listOf("Q1", "Q2"), "AAPL")!!.last().anzahl)
        assertNull(MitarbeiterReihe.readFrom(a, listOf("Q1"), "AAPL"))
    }

    @Test fun noSeriesWithoutYearOrWithSingleYear() {
        val ohneJahr = """{"mainsnak":{"datavalue":{"value":{"amount":"+5"}}}}"""
        assertNull(MitarbeiterReihe.readFrom(answerFor("Q1" to entryFor("KO", ohneJahr, ma(9, "+2020-00-00T00:00:00Z"))), listOf("Q1"), "KO"))
    }

    @Test fun tickerWithoutVenue() {
        assertTrue("SAP" in MitarbeiterReihe.tickerOf("SAP.DE"))
        assertTrue("BRKB" in MitarbeiterReihe.tickerOf("BRK-B"))
        assertTrue("BRKB" in MitarbeiterReihe.tickerOf("BRK.B"))
        val a = answerFor("Q1" to entryFor("SAP", ma(100, "+2020-00-00T00:00:00Z"), ma(110, "+2021-00-00T00:00:00Z")))
        assertEquals(110L, MitarbeiterReihe.readFrom(a, listOf("Q1"), "SAP.DE")!!.last().anzahl)
    }
}
