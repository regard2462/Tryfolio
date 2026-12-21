package app.tryfolio.market

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Order backlog from self-worded excerpts of the companyconcept response (freely invented numbers).
class FirmaAuftragsbestandTest {
    private fun pointOf(ende: String, wert: Long, form: String = "10-Q", filed: String = "2026-01-01", start: String? = null) =
        """{${if (start != null) "\"start\":\"$start\"," else ""}"end":"$ende","val":$wert,"accn":"0000000000-26-000001","form":"$form","filed":"$filed"}"""

    private fun answerFor(vararg p: String, einheit: String = "USD") = """{"cik":1,"taxonomy":"us-gaap","tag":"X","units":{"$einheit":[${p.joinToString(",")}]}}"""

    private val bestand = answerFor(
        pointOf("2025-03-31", 100_000_000_000), pointOf("2025-06-30", 110_000_000_000), pointOf("2025-09-30", 120_000_000_000, "10-K"),
        pointOf("2025-12-31", 130_000_000_000), pointOf("2026-03-31", 150_000_000_000), pointOf("2026-06-30", 160_000_000_000, "10-Q", "2026-08-01"),
        pointOf("2026-06-30", 161_000_000_000, "10-Q/A", "2026-09-01"),
    )
    private val umsatz = answerFor(
        pointOf("2025-09-30", 90_000_000_000, "10-K", "2025-11-01", "2024-10-01"),
        pointOf("2025-12-31", 20_000_000_000, "10-Q", "2026-02-01", "2025-10-01"),
    )

    @Test fun urlWithTenDigits() {
        assertEquals("https://data.sec.gov/api/xbrl/companyconcept/CIK0000789019/us-gaap/RevenueRemainingPerformanceObligation.json", Auftragsbestand.addressFrom("789019", Auftragsbestand.BEGRIFF))
    }

    @Test fun dollarsOnly() {
        assertTrue(Auftragsbestand.seriesOf(answerFor(pointOf("2025-03-31", 5), einheit = "EUR")).isEmpty())
        assertTrue(Auftragsbestand.seriesOf("kein json").isEmpty())
    }

    @Test fun latestFilingPerDateCounts() {
        val s = Auftragsbestand.cumulativeLevels(Auftragsbestand.seriesOf(bestand))
        assertEquals(6, s.size)
        assertEquals(161_000_000_000.0, s.last().wert, 0.0)
    }

    @Test fun studyAnalysis() {
        val e = Auftragsbestand.evaluate(Auftragsbestand.seriesOf(bestand), Auftragsbestand.seriesOf(umsatz), LocalDate.parse("2026-10-01"))
        assertNotNull(e)
        e!!
        assertEquals("2026-06-30", e.aktuell.ende)
        // Previous year: 30.06.2025
        assertEquals(110_000_000_000.0, e.vorjahr!!.wert, 0.0)
        assertEquals(161.0 / 110.0 * 100 - 100, e.aenderung!!, 1e-9)
        // Annual revenue: only the full fiscal year up to 30.09.2025, not the quarter
        assertEquals(90_000_000_000.0, e.umsatz!!, 0.0)
        assertEquals(2025, e.umsatzJahr)
        assertEquals(161.0 / 90.0, e.faktor!!, 1e-9)
        assertEquals(6, e.verlauf.size)
    }

    @Test fun noFactorWithoutRevenue() {
        val e = Auftragsbestand.evaluate(Auftragsbestand.seriesOf(bestand), emptyList(), LocalDate.parse("2026-10-01"))!!
        assertNull(e.faktor)
        assertNull(e.umsatz)
    }

    @Test fun outdatedOrEmptyDataIsDropped() {
        assertNull(Auftragsbestand.evaluate(Auftragsbestand.seriesOf(bestand), emptyList(), LocalDate.parse("2028-06-01")))
        assertNull(Auftragsbestand.evaluate(emptyList(), emptyList(), LocalDate.parse("2026-10-01")))
        assertNull(Auftragsbestand.evaluate(Auftragsbestand.seriesOf(answerFor(pointOf("2026-06-30", 0))), emptyList(), LocalDate.parse("2026-10-01")))
    }

    @Test fun noPreviousYearWithoutStateAboutAYearEarlier() {
        val b = answerFor(pointOf("2026-03-31", 10), pointOf("2026-06-30", 12))
        val e = Auftragsbestand.evaluate(Auftragsbestand.seriesOf(b), emptyList(), LocalDate.parse("2026-10-01"))!!
        assertNull(e.vorjahr)
        assertNull(e.aenderung)
    }
}
