package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Norway: reader of the full list of the Short Sale Register (Finanstilsynet). The examples are excerpts of the real response
// of 26.11.2026 (latest event first), without names of persons.
class LeerpositionenNorwegenTest {

    private val heute = LocalDate.parse("2026-11-26")

    private val probe = """
[
  {"isin":"NO0013036814","issuerName":"BRUTON LIMITED","events":[
    {"date":"2026-11-02","shortPercent":1.73,"shares":1073838,"activePositions":[
      {"date":"2026-11-02","shortPercent":0.5,"shares":313601,"positionHolder":"Trium Capital LLP"},
      {"date":"2026-11-02","shortPercent":1.23,"shares":760237,"positionHolder":"CMDC AS"}]},
    {"date":"2026-10-30","shortPercent":0.75,"shares":461500,"activePositions":[{"date":"2026-10-30","shortPercent":0.75,"shares":461500,"positionHolder":"CMDC AS"}]},
    {"date":"2026-10-29","shortPercent":0.6,"shares":371500,"activePositions":[{"date":"2026-10-29","shortPercent":0.6,"shares":371500,"positionHolder":"CMDC AS"}]},
    {"date":"2026-10-28","shortPercent":0.0,"shares":0,"activePositions":[]},
    {"date":"2026-10-26","shortPercent":0.75,"shares":461500,"activePositions":[{"date":"2026-10-26","shortPercent":0.75,"shares":461500,"positionHolder":"CMDC AS"}]},
    {"date":"2026-10-23","shortPercent":0.7,"shares":434730,"activePositions":[{"date":"2026-10-23","shortPercent":0.7,"shares":434730,"positionHolder":"CMDC AS"}]}]},
  {"isin":"BMG9156K1018","issuerName":"2020 BULKERS","events":[
    {"date":"2026-10-01","shortPercent":0.0,"shares":0,"activePositions":[]},
    {"date":"2026-09-30","shortPercent":1.8,"shares":413635,"activePositions":[{"date":"2026-09-30","shortPercent":1.8,"shares":413635,"positionHolder":"GSA CAPITAL PARTNERS LLP"}]},
    {"date":"2026-09-24","shortPercent":1.09,"shares":249963,"activePositions":[{"date":"2026-09-24","shortPercent":1.09,"shares":249963,"positionHolder":"GSA CAPITAL PARTNERS LLP"}]}]},
  {"isin":"NO0010215684","issuerName":"AKASTOR","events":[
    {"date":"2026-11-19","shortPercent":0.0,"shares":0,"activePositions":[]},
    {"date":"2026-11-13","shortPercent":0.53,"shares":1459043,"activePositions":[{"date":"2026-11-13","shortPercent":0.53,"shares":1459043,"positionHolder":"CITADEL SECURITIES (EUROPE) LIMITED"}]}]}
]"""

    @Test fun positionsAreOfLatestEventLargestFirst() {
        val t = Leerpositionen.parseNorwayShorts(probe, heute).getValue("NO0013036814")
        assertEquals("BRUTON LIMITED", t.e)
        assertEquals(listOf("CMDC AS", "Trium Capital LLP"), t.positionen.map { it.h })
        assertEquals(1.23, t.positionen[0].r, 1e-9)
        assertEquals("2026-11-02", t.positionen[0].d)
        assertEquals(1.73, t.summe, 1e-9)
    }

    @Test fun historyOnWeeklyGridOfOtherLists() {
        val t = Leerpositionen.parseNorwayShorts(probe, heute).getValue("NO0013036814")
        assertEquals(Leerpositionen.WOCHEN + 1, t.verlauf.size)
        assertEquals("2026-11-26", t.verlauf.last().t)
        assertEquals("2026-11-19", t.verlauf[t.verlauf.size - 2].t)
        // The sum applies from one filing to the next
        fun totalOf(tag: String) = t.verlauf.first { it.t == tag }.s
        assertEquals(0.0, totalOf("2026-10-22"), 1e-9)
        assertEquals(0.6, totalOf("2026-10-29"), 1e-9)
        assertEquals(1.73, totalOf("2026-11-05"), 1e-9)
        assertEquals(1.73, totalOf("2026-11-26"), 1e-9)
    }

    @Test fun closedStockHasNoPositionsButHistory() {
        val t = Leerpositionen.parseNorwayShorts(probe, heute).getValue("BMG9156K1018")
        assertTrue(t.positionen.isEmpty())
        assertEquals(0.0, t.summe, 1e-9)
        assertEquals(1.09, t.verlauf.first { it.t == "2026-09-24" }.s, 1e-9)
        assertEquals(0.0, t.verlauf.first { it.t == "2026-10-01" }.s, 1e-9)
    }

    @Test fun stockWithoutSumOnGridDayIsMissing() {
        // Akastor: 0.53 percent only from 13. to 19.11., no weekday of the grid lies in between
        assertFalse("NO0010215684" in Leerpositionen.parseNorwayShorts(probe, heute))
    }

    @Test fun unreadableGivesEmptyMap() {
        assertTrue(Leerpositionen.parseNorwayShorts("", heute).isEmpty())
        assertTrue(Leerpositionen.parseNorwayShorts("<html>403</html>", heute).isEmpty())
        assertTrue(Leerpositionen.parseNorwayShorts("{}", heute).isEmpty())
        assertTrue(Leerpositionen.parseNorwayShorts("""[{"isin":"X","events":[]},{"issuerName":"A"},5]""", heute).isEmpty())
    }

    @Test fun eventsInAnyOrderAndWithoutHolderName() {
        val s = """[{"isin":"NO0000000001","issuerName":"X","events":[
            {"date":"2026-11-10","shortPercent":0.5,"activePositions":[{"date":"2026-11-10","shortPercent":0.5,"positionHolder":"  "}]},
            {"date":"2026-11-24","shortPercent":0.9,"activePositions":[{"date":"2026-11-24","shortPercent":0.9,"positionHolder":"A"}]}]}]"""
        val t = Leerpositionen.parseNorwayShorts(s, heute).getValue("NO0000000001")
        assertEquals(listOf("A"), t.positionen.map { it.h })
        assertEquals(0.9, t.verlauf.last().s, 1e-9)
    }

    @Test fun norwayIsAListWithNorwegianIsin() {
        assertTrue("NO" in Leerpositionen.LAENDER)
        assertEquals("NO", Leerpositionen.countryForIsin("NO0010215684"))
        assertNull(Leerpositionen.countryForIsin("US0378331005"))
        assertTrue(Leerpositionen.NO_AKTUELL.startsWith("https://ssr.finanstilsynet.no/"))
    }
}
