package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Matching of the companies at Finanstilsynet (Denmark) and Nasdaq Nordic. The issuers are in the order of
// Finanstilsynet's list of 14.11.2026 (excerpt), the names of the stocks as at Yahoo or in the app's catalogue.
class Fassung080NordicZuordnungTest {
    private val firmen = listOf(
        "DK-1" to "CARLSBERG A/S",
        "DK-2" to "CARLSBERG BREWERIES A/S",
        "DK-3" to "DANSKE ANDELSKASSERS BANK A/S",
        "DK-4" to "DANSKE BANK A/S",
        "DK-5" to "DSV Miljø Group A/S",
        "DK-6" to "DSV A/S",
        "DK-7" to "TRYG FORSIKRING A/S",
        "DK-8" to "TRYG A/S",
        "DK-9" to "SYDBANK A/S",
        "DK-10" to "Ørsted A/S",
        "DK-11" to "JYSKE BANK A/S",
    )

    @Test fun bestIssuerInsteadOfFirst() {
        assertEquals("DK-4", InsiderEuropa.bestCompanyMatch(firmen, "Danske Bank A/S"))
        assertEquals("DK-1", InsiderEuropa.bestCompanyMatch(firmen, "Carlsberg A/S"))
        assertEquals("DK-6", InsiderEuropa.bestCompanyMatch(firmen, "DSV A/S"))
        assertEquals("DK-8", InsiderEuropa.bestCompanyMatch(firmen, "Tryg A/S"))
        assertEquals("DK-11", InsiderEuropa.bestCompanyMatch(firmen, "Jyske Bank A/S"))
    }

    @Test fun renamedCompanyAndAccents() {
        // AL Sydbank still reports to Finanstilsynet under SYDBANK A/S
        assertEquals("DK-9", InsiderEuropa.bestCompanyMatch(firmen, "AL Sydbank A/S"))
        assertEquals("DK-10", InsiderEuropa.bestCompanyMatch(firmen, "Orsted A/S"))
        assertEquals("DK-10", InsiderEuropa.bestCompanyMatch(firmen, "Ørsted A/S"))
        assertNull(InsiderEuropa.bestCompanyMatch(firmen, "Novo Nordisk A/S"))
    }

    @Test fun weakHitsOnlyWithoutBetterOnes() {
        // A long word plus suffix does not count as the same company, only as a last resort
        assertFalse(InsiderEuropa.isSameCompany("AL Sydbank A/S", "SYDBANK A/S"))
        assertEquals(1, InsiderEuropa.companyMatchScore("AL Sydbank A/S", "SYDBANK A/S"))
        assertEquals(0, InsiderEuropa.companyMatchScore("Bank A/S", "Jyske Bank A/S"))
        assertTrue(!InsiderEuropa.isSameCompany("Danske Bank A/S", "Jyske Bank A/S"))
    }

    private fun messageOf(firma: String) = NasdaqNordic.Meldung(0L, firma, "Managers' transactions", "", "https://example.org", emptyList())

    @Test fun nasdaqSearchNameWithoutAdditions() {
        assertEquals("Kesko", NasdaqNordic.searchName("Kesko (B)"))
        assertEquals("Lumo Kodit", NasdaqNordic.searchName("Lumo Kodit (Kojamo)"))
        assertEquals("Ignitis grupe", NasdaqNordic.searchName("AB Ignitis grupe"))
        assertEquals("PRFoods", NasdaqNordic.searchName("AS PRFoods"))
        assertEquals("Company", NasdaqNordic.searchName("Company AB (publ)"))
        assertEquals("Novo Nordisk", NasdaqNordic.searchName("Novo Nordisk A/S"))
    }

    @Test fun nasdaqMapping() {
        assertTrue(NasdaqNordic.fitsTo(messageOf("Kesko Oyj"), "Kesko (B)"))
        assertTrue(NasdaqNordic.fitsTo(messageOf("Lumo Kodit Oyj"), "Lumo Kodit (Kojamo)"))
        assertTrue(NasdaqNordic.fitsTo(messageOf("Ignitis grupė"), "AB Ignitis grupe"))
        assertTrue(NasdaqNordic.fitsTo(messageOf("Huhtamäki Oyj"), "Huhtamaki"))
        // Foreign companies from the same search stay out
        assertFalse(NasdaqNordic.fitsTo(messageOf("Nokian Tyres plc"), "Elisa"))
        assertFalse(NasdaqNordic.fitsTo(messageOf("Endomines Finland Oyj"), "KONE"))
        assertFalse(NasdaqNordic.fitsTo(messageOf("Tokmanni Group Oyj"), "Sampo"))
        assertFalse(NasdaqNordic.fitsTo(messageOf("Wisa Group Oyj"), "UPM"))
    }
}
