package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Zuordnung der Firmen bei Finanstilsynet (Daenemark) und Nasdaq Nordic. Die Emittenten stehen in der Reihenfolge der
// Liste von Finanstilsynet vom 14.11.2026 (Auszug), die Namen der Aktien wie bei Yahoo bzw. im Katalog der App.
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

    @Test fun besterEmittentStattErster() {
        assertEquals("DK-4", InsiderEuropa.besteFirma(firmen, "Danske Bank A/S"))
        assertEquals("DK-1", InsiderEuropa.besteFirma(firmen, "Carlsberg A/S"))
        assertEquals("DK-6", InsiderEuropa.besteFirma(firmen, "DSV A/S"))
        assertEquals("DK-8", InsiderEuropa.besteFirma(firmen, "Tryg A/S"))
        assertEquals("DK-11", InsiderEuropa.besteFirma(firmen, "Jyske Bank A/S"))
    }

    @Test fun umbenannteFirmaUndAkzente() {
        // AL Sydbank meldet bei Finanstilsynet weiter unter SYDBANK A/S
        assertEquals("DK-9", InsiderEuropa.besteFirma(firmen, "AL Sydbank A/S"))
        assertEquals("DK-10", InsiderEuropa.besteFirma(firmen, "Orsted A/S"))
        assertEquals("DK-10", InsiderEuropa.besteFirma(firmen, "Ørsted A/S"))
        assertNull(InsiderEuropa.besteFirma(firmen, "Novo Nordisk A/S"))
    }

    @Test fun schwacheTrefferNurOhneBessere() {
        // Ein langes Wort plus Zusatz gilt nicht als gleiche Firma, nur als letzte Wahl
        assertFalse(InsiderEuropa.gleicheFirma("AL Sydbank A/S", "SYDBANK A/S"))
        assertEquals(1, InsiderEuropa.firmaWert("AL Sydbank A/S", "SYDBANK A/S"))
        assertEquals(0, InsiderEuropa.firmaWert("Bank A/S", "Jyske Bank A/S"))
        assertTrue(!InsiderEuropa.gleicheFirma("Danske Bank A/S", "Jyske Bank A/S"))
    }

    private fun meldung(firma: String) = NasdaqNordic.Meldung(0L, firma, "Managers' transactions", "", "https://example.org", emptyList())

    @Test fun nasdaqSuchnameOhneZusaetze() {
        assertEquals("Kesko", NasdaqNordic.suchname("Kesko (B)"))
        assertEquals("Lumo Kodit", NasdaqNordic.suchname("Lumo Kodit (Kojamo)"))
        assertEquals("Ignitis grupe", NasdaqNordic.suchname("AB Ignitis grupe"))
        assertEquals("PRFoods", NasdaqNordic.suchname("AS PRFoods"))
        assertEquals("Company", NasdaqNordic.suchname("Company AB (publ)"))
        assertEquals("Novo Nordisk", NasdaqNordic.suchname("Novo Nordisk A/S"))
    }

    @Test fun nasdaqZuordnung() {
        assertTrue(NasdaqNordic.passt(meldung("Kesko Oyj"), "Kesko (B)"))
        assertTrue(NasdaqNordic.passt(meldung("Lumo Kodit Oyj"), "Lumo Kodit (Kojamo)"))
        assertTrue(NasdaqNordic.passt(meldung("Ignitis grupė"), "AB Ignitis grupe"))
        assertTrue(NasdaqNordic.passt(meldung("Huhtamäki Oyj"), "Huhtamaki"))
        // Fremde Firmen aus derselben Suche bleiben draussen
        assertFalse(NasdaqNordic.passt(meldung("Nokian Tyres plc"), "Elisa"))
        assertFalse(NasdaqNordic.passt(meldung("Endomines Finland Oyj"), "KONE"))
        assertFalse(NasdaqNordic.passt(meldung("Tokmanni Group Oyj"), "Sampo"))
        assertFalse(NasdaqNordic.passt(meldung("Wisa Group Oyj"), "UPM"))
    }
}
