package app.tryfolio.engine

import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Test

// Version 5.92: filter for the list of US insider transactions. Companies and people are made up.
class Fassung592InsiderFilterTest {
    private fun g(k: String, r: String, kauf: Boolean, d: String, wert: Double, plan: Boolean = false) =
        SecInsider.Geschaeft(a = "$k-$d-$wert", k = k, e = k, p = "Person", r = r, kauf = kauf, d = d, wert = wert, plan = plan)

    private val liste = listOf(
        g("AAA", "S", true, "2026-10-22", 2_000_000.0),
        g("AAA", "A", true, "2026-10-01", 150_000.0),
        g("BBB", "F", false, "2026-09-01", 50_000.0, plan = true),
        g("CCC", "N", false, "2026-05-01", 20_000_000.0),
        g("DDD", "S", true, "2026-10-25", 80_000.0),
    )
    private val branche = mapOf("AAA" to "SOFTWARE", "BBB" to "BANKEN", "DDD" to "SOFTWARE")
    private val land = mapOf("DDD" to "NL")

    private fun f(a: InsiderFilter.Auswahl, cluster: Set<String> = emptySet()) =
        InsiderFilter.filterItems(liste, a, "2026-10-28", { branche[it] }, { land[it] }, cluster).map { it.k + it.wert.toLong() }

    @Test fun directionRoleSize() {
        assertEquals(5, f(InsiderFilter.Auswahl()).size)
        assertEquals(listOf("AAA2000000", "AAA150000", "DDD80000"), f(InsiderFilter.Auswahl(richtung = InsiderFilter.Richtung.KAEUFE)))
        assertEquals(listOf("AAA2000000", "DDD80000"), f(InsiderFilter.Auswahl(rollen = setOf(InsiderTrend.Rolle.SPITZE))))
        assertEquals(listOf("AAA2000000", "CCC20000000"), f(InsiderFilter.Auswahl(mindestens = 1_000_000.0)))
    }

    @Test fun periodIndustryCountryCluster() {
        assertEquals(listOf("AAA2000000", "DDD80000"), f(InsiderFilter.Auswahl(tage = 7)))
        assertEquals(listOf("AAA2000000", "AAA150000", "BBB50000", "DDD80000"), f(InsiderFilter.Auswahl(tage = 90)))
        assertEquals(listOf("AAA2000000", "AAA150000", "DDD80000"), f(InsiderFilter.Auswahl(branche = "SOFTWARE")))
        // Without an entry in the catalog a US ticker counts as US
        assertEquals(listOf("DDD80000"), f(InsiderFilter.Auswahl(land = "NL")))
        assertEquals(4, f(InsiderFilter.Auswahl(land = "US")).size)
        assertEquals(listOf("AAA2000000", "AAA150000"), f(InsiderFilter.Auswahl(nurCluster = true), setOf("AAA")))
        assertEquals(4, f(InsiderFilter.Auswahl(ohnePlan = true)).size)
    }

    @Test fun activeAndMostFrequent() {
        assertEquals(0, InsiderFilter.Auswahl(richtung = InsiderFilter.Richtung.KAEUFE).aktiv)
        assertEquals(3, InsiderFilter.Auswahl(mindestens = 1.0, tage = 7, nurCluster = true).aktiv)
        assertEquals(listOf("SOFTWARE", "BANKEN"), InsiderFilter.mostFrequent(liste) { branche[it] })
    }
}
