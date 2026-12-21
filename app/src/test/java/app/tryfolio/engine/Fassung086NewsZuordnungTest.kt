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

    private val usFirma = NewsZuordnung.kontext("Nordlicht, Inc.", "NRDL", "", listOf("USD"))!!
    private val seFirma = NewsZuordnung.kontext("Nordlicht AB (publ)", "NRDL.ST", "SE0000000001", listOf("SEK"))!!
    private val usMehrdeutig = NewsZuordnung.kontext("Nordlicht, Inc.", "NRDL", "", listOf("USD"), mehrdeutig = true)!!
    private val seMehrdeutig = NewsZuordnung.kontext("Nordlicht AB (publ)", "NRDL.ST", "SE0000000001", listOf("SEK"), mehrdeutig = true)!!

    private val kronenZiel = "SB1 Markets erhöht das Kursziel für Nordlicht auf 150 Kronen (145) und bekräftigt die Kaufempfehlung"

    @Before @After
    fun aufraeumen() = NewsZuordnung.leeren()

    // ---- currency

    @Test(timeout = 10000)
    fun kurszielInKronenGehoertDerSchwedischenFirma() {
        assertFalse(NewsZuordnung.passt(kronenZiel, "", usFirma))
        assertTrue(NewsZuordnung.passt(kronenZiel, "", seFirma))
    }

    @Test(timeout = 10000)
    fun kurszielInDollarGehoertDerUsFirma() {
        assertTrue(NewsZuordnung.passt("Analyst hebt Kursziel für Nordlicht auf 12 Dollar", "", usFirma))
        assertTrue(NewsZuordnung.passt("Nordlicht price target raised to \$12 at Example Securities", "", usFirma))
        assertTrue(NewsZuordnung.passt("Nordlicht price target raised to US\$ 12.50", "", usFirma))
        assertFalse(NewsZuordnung.passt("Analyst hebt Kursziel für Nordlicht auf 12 Dollar", "", seFirma))
    }

    @Test(timeout = 10000)
    fun andereWaehrungenWerdenErkannt() {
        val eur = "Bank hebt Kursziel für Nordlicht auf 10 Euro"
        assertFalse(NewsZuordnung.passt(eur, "", usFirma))
        assertFalse(NewsZuordnung.passt(eur, "", seFirma))
        assertFalse(NewsZuordnung.passt("Nordlicht price target lifted to £5", "", usFirma))
        assertFalse(NewsZuordnung.passt("Nordlicht Kursziel 80 Franken", "", seFirma))
        assertFalse(NewsZuordnung.passt("Nordlicht Kursziel 2000 Yen", "", usFirma))
        assertFalse(NewsZuordnung.passt("Nordlicht price target NOK 150", "", usFirma))
        val ch = NewsZuordnung.kontext("Beispiel Holding AG", "BSP.SW", "CH0000000002", listOf("CHF"))!!
        assertTrue(NewsZuordnung.passt("Beispiel Kursziel 80 Franken", "", ch))
        assertFalse(NewsZuordnung.passt("Beispiel Kursziel 80 Kronen", "", ch))
        val uk = NewsZuordnung.kontext("Beispiel Group plc", "BSP.L", "", listOf("GBp"))!!
        assertTrue(NewsZuordnung.passt("Beispiel target price raised to 450 pence", "", uk))
        assertTrue(NewsZuordnung.passt("Beispiel target price raised to £4.50", "", uk))
        val eu = NewsZuordnung.kontext("Beispiel SE", "BSP.DE", "DE0000000003", listOf("EUR"))!!
        assertTrue(NewsZuordnung.passt("Beispiel: Kursziel 120 Euro", "", eu))
        assertTrue(NewsZuordnung.passt("Beispiel: Kursziel von 120 € bestätigt", "", eu))
    }

    @Test(timeout = 10000)
    fun einBetragInPassenderWaehrungGenuegt() {
        assertTrue(NewsZuordnung.passt("Nordlicht Kursziel 12 Dollar statt 10 Euro", "", usFirma))
    }

    @Test(timeout = 10000)
    fun betragOhneKursbezugOderOhneBekanntesLandBleibt() {
        // an order in kronor says nothing about which company is meant
        assertTrue(NewsZuordnung.passt("Nordlicht erhält Auftrag über 500 Mio. Kronen", "", usFirma))
        // without a known country (no suffix, no ISIN, no legal form) nothing is checked
        val unbekannt = NewsZuordnung.kontext("Nordlicht", "NRDL", "", listOf("USD"))!!
        assertTrue(unbekannt.laender.isEmpty())
        assertTrue(NewsZuordnung.passt(kronenZiel, "", unbekannt))
    }

    @Test(timeout = 10000)
    fun betraegeWerdenRichtigGelesen() {
        val krone = setOf("SEK", "NOK", "DKK", "CZK", "ISK")
        assertEquals(listOf(krone), NewsZuordnung.betraege("auf 150 Kronen (145)"))
        assertEquals(listOf(setOf("SEK")), NewsZuordnung.betraege("SEK 1,5 Mrd. Umsatz"))
        assertEquals(listOf(setOf("SEK")), NewsZuordnung.betraege("Umsatz 25 Mio. SEK"))
        assertEquals(listOf(setOf("EUR")), NewsZuordnung.betraege("deal worth 5 million euros"))
        assertEquals(listOf(krone), NewsZuordnung.betraege("Ziel 145 kr"))
        assertEquals(listOf(setOf("GBP")), NewsZuordnung.betraege("target 450 pence"))
        assertEquals(listOf(setOf("USD", "CAD", "AUD", "NZD", "HKD", "SGD")), NewsZuordnung.betraege("raises to \$12"))
        assertEquals(listOf(setOf("CAD")), NewsZuordnung.betraege("raises to C\$12"))
        assertTrue(NewsZuordnung.betraege("Nordlicht won 10 contracts and 5 m units").isEmpty())
        assertTrue(NewsZuordnung.betraege("Quartal 3 mit 12 Prozent Wachstum").isEmpty())
    }

    // ---- legal form

    @Test(timeout = 10000)
    fun rechtsformHinterDemNamenEntscheidet() {
        assertFalse(NewsZuordnung.passt("Nordlicht AB sells property portfolio", "", usFirma))
        assertTrue(NewsZuordnung.passt("Nordlicht AB sells property portfolio", "", seFirma))
        assertTrue(NewsZuordnung.passt("Nordlicht, Inc. wins federal contract", "", usFirma))
        assertFalse(NewsZuordnung.passt("Nordlicht, Inc. wins federal contract", "", seFirma))
        assertFalse(NewsZuordnung.passt("Nordlicht ASA raises guidance", "", seFirma))
        // the word "as" after the name is not a legal form
        assertTrue(NewsZuordnung.passt("Nordlicht as a supplier gains share", "", usFirma))
        // both forms in the title: the matching one is enough
        assertTrue(NewsZuordnung.passt("Nordlicht Inc. and Nordlicht AB announce talks", "", usFirma))
    }

    @Test(timeout = 10000)
    fun rechtsformBeiNamenOhneLandKeineSperre() {
        val unbekannt = NewsZuordnung.kontext("Nordlicht", "NRDL", "", listOf("USD"))!!
        assertTrue(NewsZuordnung.passt("Nordlicht AB sells property portfolio", "", unbekannt))
    }

    @Test(timeout = 10000)
    fun eindeutigesMerkmalSchlaegtDieWaehrung() {
        assertTrue(NewsZuordnung.passt("Nordlicht (NASDAQ: NRDL) Kursziel 150 Kronen", "", usFirma))
        assertTrue(NewsZuordnung.passt("Nordlicht, Inc. Kursziel 150 Kronen", "", usFirma))
    }

    // ---- Ambiguous names

    @Test(timeout = 10000)
    fun mehrdeutigerNameBrauchtEinMerkmal() {
        // from the name search without amount and without feature: discarded
        assertFalse(NewsZuordnung.passt("Nordlicht erhält neuen Großauftrag", "", usMehrdeutig, ausSuche = true))
        assertFalse(NewsZuordnung.passt("Nordlicht erhält neuen Großauftrag", "", seMehrdeutig, ausSuche = true))
        // with ticker, legal form or amount in the matching currency: accepted
        assertTrue(NewsZuordnung.passt("Nordlicht (NASDAQ: NRDL) erhält neuen Großauftrag", "", usMehrdeutig, ausSuche = true))
        assertTrue(NewsZuordnung.passt("Nordlicht, Inc. erhält neuen Großauftrag", "", usMehrdeutig, ausSuche = true))
        assertTrue(NewsZuordnung.passt("Nordlicht erhält Auftrag über 500 Mio. Kronen", "", seMehrdeutig, ausSuche = true))
        assertFalse(NewsZuordnung.passt("Nordlicht erhält Auftrag über 500 Mio. Kronen", "", usMehrdeutig, ausSuche = true))
        // news of the security's identifier (Yahoo) and unique names stay
        assertTrue(NewsZuordnung.passt("Nordlicht erhält neuen Großauftrag", "", usMehrdeutig, ausSuche = false))
        assertTrue(NewsZuordnung.passt("Nordlicht erhält neuen Großauftrag", "", usFirma, ausSuche = true))
    }

    @Test(timeout = 10000)
    fun mehrdeutigkeitAusKatalogUndSuche() {
        val katalog = listOf(
            Instrument("NRDL.ST", "Nordlicht AB (publ)", AssetType.STOCK, "SEK", "SE0000000001"),
            Instrument("SAP.DE", "SAP", AssetType.STOCK, "EUR", "DE0007164600"),
        )
        assertTrue(NewsZuordnung.mehrdeutig("Nordlicht, Inc.", "NRDL", "", katalog))
        // the same company on another exchange (same ISIN) is not ambiguous
        assertFalse(NewsZuordnung.mehrdeutig("Nordlicht AB (publ)", "NRDL.F", "SE0000000001", katalog))
        assertFalse(NewsZuordnung.mehrdeutig("SAP", "SAP", "US8030542042", katalog.take(1)))
        // remembered search hit: company of the same name in another country
        assertTrue(NewsZuordnung.andereFirma("Nordlicht, Inc.", "NRDL", "Nordlicht AB (publ)", "NRDL.ST"))
        assertFalse(NewsZuordnung.andereFirma("Nordlicht, Inc.", "NRDL", "Nordlicht Inc", "NRDL.NE"))
        NewsZuordnung.mehrdeutigMerken(app.tryfolio.market.Gleichwerte.stamm("Beispiel Holding, Inc."))
        assertTrue(NewsZuordnung.mehrdeutig("Beispiel Holding, Inc.", "BSPL", "", emptyList()))
    }

    // ---- Scale

    private fun waageThemen(titel: String, k: NewsZuordnung.Kontext) =
        BullBear.auswerten(
            BullBear.Fakten(stamm = k.stamm, zuordnung = k), listOf(BullBear.Schlagzeile(titel, 0L, "x")), System.currentTimeMillis(),
        ).mapNotNull { it.thema }

    @Test(timeout = 10000)
    fun waageZaehltDieMeldungDerAnderenFirmaNicht() {
        assertFalse(Thema.AUFSTUFUNG in waageThemen(kronenZiel, usFirma))
        assertTrue(Thema.AUFSTUFUNG in waageThemen(kronenZiel, seFirma))
        // without assignment it stays as before
        assertTrue(Thema.AUFSTUFUNG in BullBear.auswerten(BullBear.Fakten(stamm = usFirma.stamm), listOf(BullBear.Schlagzeile(kronenZiel, 0L, "x")), System.currentTimeMillis()).mapNotNull { it.thema })
    }

    // ---- name terms (important marking, portfolio list, notifications)

    @Test(timeout = 10000)
    fun namensbegriffeOrdnenNachLandZu() {
        NewsZuordnung.registrieren("Nordlicht", usFirma)
        assertFalse(Wichtig.trifft("Nordlicht AB hebt die Prognose", "Nordlicht"))
        assertTrue(Wichtig.trifft("Nordlicht, Inc. hebt die Prognose", "Nordlicht"))
        assertFalse(Wichtig.trifft(kronenZiel, "Nordlicht"))
        // if the Swedish company is also in the portfolio, its news count too
        NewsZuordnung.registrieren("Nordlicht", seFirma)
        assertTrue(Wichtig.trifft("Nordlicht AB hebt die Prognose", "Nordlicht"))
        assertTrue(Wichtig.trifft(kronenZiel, "Nordlicht"))
        // terms without entry stay unchanged
        assertTrue(Wichtig.trifft("Beispielwerk hebt die Prognose", "Beispielwerk"))
    }

    // ---- name comparison of the listings

    @Test(timeout = 10000)
    fun incGegenAuslaendischeFormIstGesperrt() {
        assertTrue(app.tryfolio.market.Gleichwerte.incSperre("Nordlicht, Inc.", "Nordlicht AB (publ)"))
        assertTrue(app.tryfolio.market.Gleichwerte.incSperre("NORDLICHT AB", "Nordlicht, Inc."))
        assertFalse(app.tryfolio.market.Gleichwerte.namenGleich("Nordlicht, Inc.", "Nordlicht AB (publ)"))
        assertFalse(app.tryfolio.market.Gleichwerte.incSperre("Nordlicht, Inc.", "Nordlicht"))
        assertFalse(app.tryfolio.market.Gleichwerte.incSperre("Nordlicht AB", "Nordlicht AB (publ)"))
    }
}
