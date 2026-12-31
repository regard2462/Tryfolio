package app.tryfolio.engine

import app.tryfolio.i18n.FinderEtfTexte
import app.tryfolio.market.Catalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Base set "holdings of an ETF" in the stock finder: mapping of the positions to tickers, missing titles, sorting by the
// share and resetting via the chip. Pure calculation, without UI and without network.
class FinderEtfTest {

    private val katalog = listOf(
        Catalog.Stock("PANW", "Palo Alto Networks", "US", "SOFTWARE", emptyList(), "USD"),
        Catalog.Stock("CRWD", "CrowdStrike", "US", "SOFTWARE", emptyList(), "USD"),
        Catalog.Stock("BRK.B", "Berkshire Hathaway", "US", "VERSICHERUNG", emptyList(), "USD"),
    ).associateBy { it.s }

    private fun k(symbol: String, name: String, anteil: Double, isin: String = "") = Komponenten.Komponente(symbol, name, anteil, null, isin)

    @Test
    fun catalogTickersAreMappedSharesInPercent() {
        val a = FinderEtf.mapHoldings(listOf(k("PANW", "Palo Alto", 0.06), k("CRWD", "CrowdStrike", 0.045)), katalog)
        assertEquals(listOf("PANW", "CRWD"), a.aktien.map { it.s })
        assertEquals(6.0, a.anteile.getValue("PANW"), 1e-9)
        assertEquals(4.5, a.anteile.getValue("CRWD"), 1e-9)
        assertEquals(2, a.ausKatalog)
        assertTrue(a.fehlend.isEmpty())
        // The catalog entry stays unchanged (country, sector, currency)
        assertEquals("SOFTWARE", a.aktien[0].i)
        assertEquals("USD", a.aktien[0].w)
    }

    @Test
    fun hyphenSpellingMatchesDottedCatalogTicker() {
        val a = FinderEtf.mapHoldings(listOf(k("BRK-B", "Berkshire Hathaway", 0.03)), katalog)
        assertEquals(listOf("BRK.B"), a.aktien.map { it.s })
        assertEquals(1, a.ausKatalog)
    }

    @Test
    fun tickerOutsideCatalogGetsCountryFromIsinAndCurrency() {
        val a = FinderEtf.mapHoldings(listOf(k("CHKP", "Check Point Software", 0.02, "IL0010824113")), katalog) { if (it == "CHKP") "USD" else "" }
        val s = a.aktien.single()
        assertEquals("CHKP", s.s)
        assertEquals("IL", s.c)
        assertEquals("USD", s.w)
        assertEquals("", s.i)
        assertEquals(0, a.ausKatalog)
    }

    @Test
    fun positionsWithoutTickerAreListedAsMissingWithShare() {
        val liste = listOf(
            k("PANW", "Palo Alto", 0.06),
            k("", "Unbekannte Firma AG", 0.04, "DE000A0TEST1"),
            k("", "Zweite Firma", 0.01, "DE000A0TEST2"),
            k("CRWD", "CrowdStrike", 0.045),
        )
        val a = FinderEtf.mapHoldings(liste, katalog)
        assertEquals(2, a.aktien.size)
        assertEquals(listOf("Unbekannte Firma AG", "Zweite Firma"), a.fehlend.map { it.name })
        assertEquals(5.0, a.fehlAnteil, 1e-9)
        assertEquals(4, a.gesamt)
        assertEquals("DE000A0TEST1", a.fehlend[0].isin)
    }

    @Test
    fun classesWithSameTickerCountWithTotalShare() {
        val a = FinderEtf.mapHoldings(listOf(k("CRWD", "CrowdStrike A", 0.02), k("CRWD", "CrowdStrike B", 0.01)), katalog)
        assertEquals(1, a.aktien.size)
        assertEquals(3.0, a.anteile.getValue("CRWD"), 1e-9)
    }

    @Test
    fun zeroSharesAndInvalidValuesAreDropped() {
        val a = FinderEtf.mapHoldings(listOf(k("PANW", "x", 0.0), k("CRWD", "x", Double.NaN), k("", "y", -1.0)), katalog)
        assertTrue(a.aktien.isEmpty())
        assertTrue(a.fehlend.isEmpty())
    }

    @Test
    fun bondListIsNoStockUniverse() {
        val anleihen = listOf(
            k("", "US Treasury Note 4.25% 2030", 0.05), k("", "US Treasury Bond 3.5% 2040", 0.04), k("", "Germany Bund 2.1% 2034", 0.03),
        )
        assertTrue(FinderEtf.isBondsOnly(anleihen))
        assertFalse(FinderEtf.isBondsOnly(listOf(k("PANW", "Palo Alto Networks", 0.06), k("CRWD", "CrowdStrike Holdings", 0.04))))
    }

    @Test
    fun sortingByEtfShareIsDescendingWithoutShareLast() {
        fun d(s: String, anteil: Double?, kgv: Double) = Aktienfinder.Daten(symbol = s, name = s, branche = "SOFTWARE", kgv = kgv, etfAnteil = anteil)
        val erg = Aktienfinder.assess(listOf(d("A", 2.0, 10.0), d("B", 7.5, 30.0), d("C", 4.0, 20.0), d("D", null, 5.0)))
        val nachAnteil = Aktienfinder.filterAndSortChecked(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.EtfAnteil).treffer
        assertEquals(listOf("B", "C", "A", "D"), nachAnteil.map { it.symbol })
        // The score ranks independently of that: descending by total points
        val nachPunkten = Aktienfinder.filterAndSortChecked(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt).treffer
        assertEquals(nachPunkten.sortedByDescending { it.gesamt }.map { it.gesamt }, nachPunkten.map { it.gesamt })
        assertEquals(4, nachPunkten.size)
    }

    @Test
    fun filterAppliesToEtfUniverseLikeCatalog() {
        fun d(s: String, branche: String, anteil: Double) = Aktienfinder.Daten(symbol = s, name = s, branche = branche, kgv = 12.0, etfAnteil = anteil)
        val erg = Aktienfinder.assess(listOf(d("A", "SOFTWARE", 5.0), d("B", "BANKEN", 3.0)))
        val nurSoftware = Aktienfinder.filterAndSortChecked(erg, Aktienfinder.Filter(branche = "SOFTWARE"), Aktienfinder.Sortierung.EtfAnteil).treffer
        assertEquals(listOf("A"), nurSoftware.map { it.symbol })
    }

    @Test
    fun removingChipRestoresPreviousMarket() {
        val e = FinderEtf.pickFrom("SCHWEIZ", null, "CIBR", "First Trust Cybersecurity")
        assertEquals("CIBR", e.symbol)
        assertEquals("SCHWEIZ", e.vorher)
        assertEquals("SCHWEIZ", FinderEtf.resetState(e))
        // Switching from one ETF to another keeps the market before the first
        val zweiter = FinderEtf.pickFrom(FinderEtf.code("CIBR"), e, "HACK", "")
        assertEquals("SCHWEIZ", zweiter.vorher)
        assertEquals("HACK", zweiter.name)
        assertEquals("SCHWEIZ", FinderEtf.resetState(zweiter))
        // Without a known market or with an ETF ID as default it goes to "ALLE"
        assertEquals("ALLE", FinderEtf.resetState(FinderEtf.Etf("X", "X", FinderEtf.code("Y"))))
        assertEquals("ALLE", FinderEtf.pickFrom("", null, "X", "X").vorher)
    }

    @Test
    fun universeId() {
        assertEquals("ETF:CIBR", FinderEtf.code(" CIBR "))
        assertTrue(FinderEtf.isEtf("ETF:CIBR"))
        assertFalse(FinderEtf.isEtf("ETF:"))
        assertFalse(FinderEtf.isEtf("SP500"))
        assertFalse(FinderEtf.isEtf(null))
        assertEquals("CIBR", FinderEtf.symbolFromCode("ETF:CIBR"))
        assertNull(FinderEtf.symbolFromCode("DAX"))
    }

    @Test
    fun textsInBothLanguagesWithEqualKeys() {
        assertEquals(FinderEtfTexte.keyOf(true), FinderEtfTexte.keyOf(false))
        assertEquals("Bestände im Aktienfinder sortieren", FinderEtfTexte.text(true, "eintritt"))
        assertEquals("Sort holdings in stock finder", FinderEtfTexte.text(false, "eintritt"))
        assertEquals("ETF: CIBR", FinderEtfTexte.text(true, "chip", "CIBR"))
    }

    @Test
    fun uppercaseNamesGetCarefulCasing() {
        assertEquals("Science Applications International", FinderEtf.displayNameOf("SCIENCE APPLICATIONS INTERNATIONAL"))
        assertEquals("Open Text", FinderEtf.displayNameOf("OPEN TEXT"))
        assertEquals("Apple Inc", FinderEtf.displayNameOf("APPLE INC"))
        assertEquals("Shell PLC", FinderEtf.displayNameOf("SHELL PLC"))
        assertEquals("Siemens AG", FinderEtf.displayNameOf("SIEMENS AG"))
        assertEquals("Equinor ASA", FinderEtf.displayNameOf("EQUINOR ASA"))
        assertEquals("Koninklijke Ahold Delhaize NV", FinderEtf.displayNameOf("KONINKLIJKE AHOLD DELHAIZE NV"))
        assertEquals("Banco Santander SA", FinderEtf.displayNameOf("BANCO SANTANDER SA"))
        assertEquals("Bank of America Corp", FinderEtf.displayNameOf("BANK OF AMERICA CORP"))
        assertEquals("Apple Inc.", FinderEtf.displayNameOf("APPLE INC."))
        assertEquals("IBM", FinderEtf.displayNameOf("IBM"))
        assertEquals("AT&T Inc", FinderEtf.displayNameOf("AT&T INC"))
        assertEquals("Coca-Cola Co", FinderEtf.displayNameOf("COCA-COLA CO"))
        assertEquals("Mcdonald's Corp", FinderEtf.displayNameOf("MCDONALD'S CORP"))
        assertEquals("3M Co", FinderEtf.displayNameOf("3M CO"))
        // A name with lower-case letters stays as it is (Yahoo, catalog)
        assertEquals("Open Text Corporation", FinderEtf.displayNameOf("Open Text Corporation"))
        assertEquals("", FinderEtf.displayNameOf("  "))
    }

    @Test
    fun mappingRewritesNamesOutsideCatalog() {
        val a = FinderEtf.mapHoldings(
            listOf(k("OTEX", "OPEN TEXT CORP", 0.02, "CA6837151068"), k("", "SCIENCE APPLICATIONS INTERNATIONAL", 0.01, "US8086251076")),
            katalog,
        )
        assertEquals("Open Text Corp", a.aktien.single().n)
        assertEquals("Science Applications International", a.fehlend.single().name)
        // Yahoo name takes precedence: if it is already in mixed case in the position, it stays
        assertEquals("OpenText Corp", FinderEtf.mapHoldings(listOf(k("OTEX", "OpenText Corp", 0.02)), katalog).aktien.single().n)
    }
}
