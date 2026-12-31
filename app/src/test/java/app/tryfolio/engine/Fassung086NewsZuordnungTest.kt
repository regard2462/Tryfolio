package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Instrument
import app.tryfolio.engine.BullBear.Thema
import app.tryfolio.market.Wichtig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// 0.86 assignment of news to same-named companies in different countries. Invented companies: Nordlicht, Inc. (USA, dollar,
// ticker NRDL) and Nordlicht AB (Sweden, kronor, ticker NRDL.ST). A news item in kronor belongs only to the Swedish one.
class Fassung086NewsZuordnungTest {

    private val usFirma = NewsZuordnung.isInContext("Nordlicht, Inc.", "NRDL", "", listOf("USD"))!!
    private val seFirma = NewsZuordnung.isInContext("Nordlicht AB (publ)", "NRDL.ST", "SE0000000001", listOf("SEK"))!!
    private val usMehrdeutig = NewsZuordnung.isInContext("Nordlicht, Inc.", "NRDL", "", listOf("USD"), mehrdeutig = true)!!
    private val seMehrdeutig = NewsZuordnung.isInContext("Nordlicht AB (publ)", "NRDL.ST", "SE0000000001", listOf("SEK"), mehrdeutig = true)!!

    private val kronenZiel = "SB1 Markets erhöht das Kursziel für Nordlicht auf 150 Kronen (145) und bekräftigt die Kaufempfehlung"

    @Before @After
    fun cleanUp() = NewsZuordnung.clearAll()

    // ---- currency

    @Test(timeout = 10000)
    fun targetInKronorBelongsToSwedishCompany() {
        assertFalse(NewsZuordnung.fitsTo(kronenZiel, "", usFirma))
        assertTrue(NewsZuordnung.fitsTo(kronenZiel, "", seFirma))
    }

    @Test(timeout = 10000)
    fun targetInDollarsBelongsToUsCompany() {
        assertTrue(NewsZuordnung.fitsTo("Analyst hebt Kursziel für Nordlicht auf 12 Dollar", "", usFirma))
        assertTrue(NewsZuordnung.fitsTo("Nordlicht price target raised to \$12 at Example Securities", "", usFirma))
        assertTrue(NewsZuordnung.fitsTo("Nordlicht price target raised to US\$ 12.50", "", usFirma))
        assertFalse(NewsZuordnung.fitsTo("Analyst hebt Kursziel für Nordlicht auf 12 Dollar", "", seFirma))
    }

    @Test(timeout = 10000)
    fun otherCurrenciesAreDetected() {
        val eur = "Bank hebt Kursziel für Nordlicht auf 10 Euro"
        assertFalse(NewsZuordnung.fitsTo(eur, "", usFirma))
        assertFalse(NewsZuordnung.fitsTo(eur, "", seFirma))
        assertFalse(NewsZuordnung.fitsTo("Nordlicht price target lifted to £5", "", usFirma))
        assertFalse(NewsZuordnung.fitsTo("Nordlicht Kursziel 80 Franken", "", seFirma))
        assertFalse(NewsZuordnung.fitsTo("Nordlicht Kursziel 2000 Yen", "", usFirma))
        assertFalse(NewsZuordnung.fitsTo("Nordlicht price target NOK 150", "", usFirma))
        val ch = NewsZuordnung.isInContext("Beispiel Holding AG", "BSP.SW", "CH0000000002", listOf("CHF"))!!
        assertTrue(NewsZuordnung.fitsTo("Beispiel Kursziel 80 Franken", "", ch))
        assertFalse(NewsZuordnung.fitsTo("Beispiel Kursziel 80 Kronen", "", ch))
        val uk = NewsZuordnung.isInContext("Beispiel Group plc", "BSP.L", "", listOf("GBp"))!!
        assertTrue(NewsZuordnung.fitsTo("Beispiel target price raised to 450 pence", "", uk))
        assertTrue(NewsZuordnung.fitsTo("Beispiel target price raised to £4.50", "", uk))
        val eu = NewsZuordnung.isInContext("Beispiel SE", "BSP.DE", "DE0000000003", listOf("EUR"))!!
        assertTrue(NewsZuordnung.fitsTo("Beispiel: Kursziel 120 Euro", "", eu))
        assertTrue(NewsZuordnung.fitsTo("Beispiel: Kursziel von 120 € bestätigt", "", eu))
    }

    @Test(timeout = 10000)
    fun oneAmountInFittingCurrencySuffices() {
        assertTrue(NewsZuordnung.fitsTo("Nordlicht Kursziel 12 Dollar statt 10 Euro", "", usFirma))
    }

    @Test(timeout = 10000)
    fun amountWithoutPriceContextOrKnownCountryStays() {
        // an order in kronor says nothing about which company is meant
        assertTrue(NewsZuordnung.fitsTo("Nordlicht erhält Auftrag über 500 Mio. Kronen", "", usFirma))
        // without a known country (no suffix, no ISIN, no legal form) nothing is checked
        val unbekannt = NewsZuordnung.isInContext("Nordlicht", "NRDL", "", listOf("USD"))!!
        assertTrue(unbekannt.laender.isEmpty())
        assertTrue(NewsZuordnung.fitsTo(kronenZiel, "", unbekannt))
    }

    @Test(timeout = 10000)
    fun amountsAreParsedCorrectly() {
        val krone = setOf("SEK", "NOK", "DKK", "CZK", "ISK")
        assertEquals(listOf(krone), NewsZuordnung.amountsOf("auf 150 Kronen (145)"))
        assertEquals(listOf(setOf("SEK")), NewsZuordnung.amountsOf("SEK 1,5 Mrd. Umsatz"))
        assertEquals(listOf(setOf("SEK")), NewsZuordnung.amountsOf("Umsatz 25 Mio. SEK"))
        assertEquals(listOf(setOf("EUR")), NewsZuordnung.amountsOf("deal worth 5 million euros"))
        assertEquals(listOf(krone), NewsZuordnung.amountsOf("Ziel 145 kr"))
        assertEquals(listOf(setOf("GBP")), NewsZuordnung.amountsOf("target 450 pence"))
        assertEquals(listOf(setOf("USD", "CAD", "AUD", "NZD", "HKD", "SGD")), NewsZuordnung.amountsOf("raises to \$12"))
        assertEquals(listOf(setOf("CAD")), NewsZuordnung.amountsOf("raises to C\$12"))
        assertTrue(NewsZuordnung.amountsOf("Nordlicht won 10 contracts and 5 m units").isEmpty())
        assertTrue(NewsZuordnung.amountsOf("Quartal 3 mit 12 Prozent Wachstum").isEmpty())
    }

    // ---- legal form

    @Test(timeout = 10000)
    fun legalFormAfterNameDecides() {
        assertFalse(NewsZuordnung.fitsTo("Nordlicht AB sells property portfolio", "", usFirma))
        assertTrue(NewsZuordnung.fitsTo("Nordlicht AB sells property portfolio", "", seFirma))
        assertTrue(NewsZuordnung.fitsTo("Nordlicht, Inc. wins federal contract", "", usFirma))
        assertFalse(NewsZuordnung.fitsTo("Nordlicht, Inc. wins federal contract", "", seFirma))
        assertFalse(NewsZuordnung.fitsTo("Nordlicht ASA raises guidance", "", seFirma))
        // the word "as" after the name is not a legal form
        assertTrue(NewsZuordnung.fitsTo("Nordlicht as a supplier gains share", "", usFirma))
        // both forms in the title: the matching one is enough
        assertTrue(NewsZuordnung.fitsTo("Nordlicht Inc. and Nordlicht AB announce talks", "", usFirma))
    }

    @Test(timeout = 10000)
    fun legalFormWithoutCountryNoBlock() {
        val unbekannt = NewsZuordnung.isInContext("Nordlicht", "NRDL", "", listOf("USD"))!!
        assertTrue(NewsZuordnung.fitsTo("Nordlicht AB sells property portfolio", "", unbekannt))
    }

    @Test(timeout = 10000)
    fun unambiguousMarkerBeatsCurrency() {
        assertTrue(NewsZuordnung.fitsTo("Nordlicht (NASDAQ: NRDL) Kursziel 150 Kronen", "", usFirma))
        assertTrue(NewsZuordnung.fitsTo("Nordlicht, Inc. Kursziel 150 Kronen", "", usFirma))
    }

    // ---- Ambiguous names

    @Test(timeout = 10000)
    fun ambiguousNameNeedsAMarker() {
        // from the name search without amount and without feature: discarded
        assertFalse(NewsZuordnung.fitsTo("Nordlicht erhält neuen Großauftrag", "", usMehrdeutig, ausSuche = true))
        assertFalse(NewsZuordnung.fitsTo("Nordlicht erhält neuen Großauftrag", "", seMehrdeutig, ausSuche = true))
        // with ticker, legal form or amount in the matching currency: accepted
        assertTrue(NewsZuordnung.fitsTo("Nordlicht (NASDAQ: NRDL) erhält neuen Großauftrag", "", usMehrdeutig, ausSuche = true))
        assertTrue(NewsZuordnung.fitsTo("Nordlicht, Inc. erhält neuen Großauftrag", "", usMehrdeutig, ausSuche = true))
        assertTrue(NewsZuordnung.fitsTo("Nordlicht erhält Auftrag über 500 Mio. Kronen", "", seMehrdeutig, ausSuche = true))
        assertFalse(NewsZuordnung.fitsTo("Nordlicht erhält Auftrag über 500 Mio. Kronen", "", usMehrdeutig, ausSuche = true))
        // news of the security's identifier (Yahoo) and unique names stay
        assertTrue(NewsZuordnung.fitsTo("Nordlicht erhält neuen Großauftrag", "", usMehrdeutig, ausSuche = false))
        assertTrue(NewsZuordnung.fitsTo("Nordlicht erhält neuen Großauftrag", "", usFirma, ausSuche = true))
    }

    @Test(timeout = 10000)
    fun ambiguityFromCatalogAndSearch() {
        val katalog = listOf(
            Instrument("NRDL.ST", "Nordlicht AB (publ)", AssetType.STOCK, "SEK", "SE0000000001"),
            Instrument("SAP.DE", "SAP", AssetType.STOCK, "EUR", "DE0007164600"),
        )
        assertTrue(NewsZuordnung.isAmbiguousName("Nordlicht, Inc.", "NRDL", "", katalog))
        // the same company on another exchange (same ISIN) is not ambiguous
        assertFalse(NewsZuordnung.isAmbiguousName("Nordlicht AB (publ)", "NRDL.F", "SE0000000001", katalog))
        assertFalse(NewsZuordnung.isAmbiguousName("SAP", "SAP", "US8030542042", katalog.take(1)))
        // remembered search hit: company of the same name in another country
        assertTrue(NewsZuordnung.isDifferentCompany("Nordlicht, Inc.", "NRDL", "Nordlicht AB (publ)", "NRDL.ST"))
        assertFalse(NewsZuordnung.isDifferentCompany("Nordlicht, Inc.", "NRDL", "Nordlicht Inc", "NRDL.NE"))
        NewsZuordnung.cacheAmbiguous(app.tryfolio.market.Gleichwerte.stemOf("Beispiel Holding, Inc."))
        assertTrue(NewsZuordnung.isAmbiguousName("Beispiel Holding, Inc.", "BSPL", "", emptyList()))
    }

    // ---- Scale

    private fun balanceTopics(titel: String, k: NewsZuordnung.Kontext) =
        BullBear.evaluate(
            BullBear.Fakten(stamm = k.stamm, zuordnung = k), listOf(BullBear.Schlagzeile(titel, 0L, "x")), System.currentTimeMillis(),
        ).mapNotNull { it.thema }

    @Test(timeout = 10000)
    fun balanceDoesNotCountOtherCompanysNews() {
        assertFalse(Thema.AUFSTUFUNG in balanceTopics(kronenZiel, usFirma))
        assertTrue(Thema.AUFSTUFUNG in balanceTopics(kronenZiel, seFirma))
        // without assignment it stays as before
        assertTrue(Thema.AUFSTUFUNG in BullBear.evaluate(BullBear.Fakten(stamm = usFirma.stamm), listOf(BullBear.Schlagzeile(kronenZiel, 0L, "x")), System.currentTimeMillis()).mapNotNull { it.thema })
    }

    // ---- name terms (important marking, portfolio list, notifications)

    @Test(timeout = 10000)
    fun nameTermsAssignByCountry() {
        NewsZuordnung.registerTerm("Nordlicht", usFirma)
        assertFalse(Wichtig.isWordMatch("Nordlicht AB hebt die Prognose", "Nordlicht"))
        assertTrue(Wichtig.isWordMatch("Nordlicht, Inc. hebt die Prognose", "Nordlicht"))
        assertFalse(Wichtig.isWordMatch(kronenZiel, "Nordlicht"))
        // if the Swedish company is also in the portfolio, its news count too
        NewsZuordnung.registerTerm("Nordlicht", seFirma)
        assertTrue(Wichtig.isWordMatch("Nordlicht AB hebt die Prognose", "Nordlicht"))
        assertTrue(Wichtig.isWordMatch(kronenZiel, "Nordlicht"))
        // terms without entry stay unchanged
        assertTrue(Wichtig.isWordMatch("Beispielwerk hebt die Prognose", "Beispielwerk"))
    }

    // ---- name comparison of the listings

    @Test(timeout = 10000)
    fun incAgainstForeignFormIsBlocked() {
        assertTrue(app.tryfolio.market.Gleichwerte.incConflict("Nordlicht, Inc.", "Nordlicht AB (publ)"))
        assertTrue(app.tryfolio.market.Gleichwerte.incConflict("NORDLICHT AB", "Nordlicht, Inc."))
        assertFalse(app.tryfolio.market.Gleichwerte.namesMatch("Nordlicht, Inc.", "Nordlicht AB (publ)"))
        assertFalse(app.tryfolio.market.Gleichwerte.incConflict("Nordlicht, Inc.", "Nordlicht"))
        assertFalse(app.tryfolio.market.Gleichwerte.incConflict("Nordlicht AB", "Nordlicht AB (publ)"))
    }
}
