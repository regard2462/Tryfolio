package app.tryfolio.engine

import app.tryfolio.i18n.FinderEtfTexte
import app.tryfolio.market.Catalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Grundmenge "Bestaende eines ETFs" im Aktienfinder: Abbildung der Positionen auf Kuerzel, fehlende Titel, Sortierung nach dem
// Anteil und das Zuruecksetzen ueber den Chip. Reine Rechnung, ohne Oberflaeche und ohne Netz.
class FinderEtfTest {

    private val katalog = listOf(
        Catalog.Stock("PANW", "Palo Alto Networks", "US", "SOFTWARE", emptyList(), "USD"),
        Catalog.Stock("CRWD", "CrowdStrike", "US", "SOFTWARE", emptyList(), "USD"),
        Catalog.Stock("BRK.B", "Berkshire Hathaway", "US", "VERSICHERUNG", emptyList(), "USD"),
    ).associateBy { it.s }

    private fun k(symbol: String, name: String, anteil: Double, isin: String = "") = Komponenten.Komponente(symbol, name, anteil, null, isin)

    @Test
    fun katalogkuerzelWerdenAbgebildetAnteileInProzent() {
        val a = FinderEtf.abbilden(listOf(k("PANW", "Palo Alto", 0.06), k("CRWD", "CrowdStrike", 0.045)), katalog)
        assertEquals(listOf("PANW", "CRWD"), a.aktien.map { it.s })
        assertEquals(6.0, a.anteile.getValue("PANW"), 1e-9)
        assertEquals(4.5, a.anteile.getValue("CRWD"), 1e-9)
        assertEquals(2, a.ausKatalog)
        assertTrue(a.fehlend.isEmpty())
        // Der Katalogeintrag bleibt unveraendert (Land, Branche, Waehrung)
        assertEquals("SOFTWARE", a.aktien[0].i)
        assertEquals("USD", a.aktien[0].w)
    }

    @Test
    fun schreibweiseMitBindestrichTrifftKatalogkuerzelMitPunkt() {
        val a = FinderEtf.abbilden(listOf(k("BRK-B", "Berkshire Hathaway", 0.03)), katalog)
        assertEquals(listOf("BRK.B"), a.aktien.map { it.s })
        assertEquals(1, a.ausKatalog)
    }

    @Test
    fun kuerzelAusserhalbDesKatalogsBekommtLandAusDerIsinUndWaehrung() {
        val a = FinderEtf.abbilden(listOf(k("CHKP", "Check Point Software", 0.02, "IL0010824113")), katalog) { if (it == "CHKP") "USD" else "" }
        val s = a.aktien.single()
        assertEquals("CHKP", s.s)
        assertEquals("IL", s.c)
        assertEquals("USD", s.w)
        assertEquals("", s.i)
        assertEquals(0, a.ausKatalog)
    }

    @Test
    fun positionenOhneKuerzelStehenInFehlendMitAnteilUndWerdenNichtVerschluckt() {
        val liste = listOf(
            k("PANW", "Palo Alto", 0.06),
            k("", "Unbekannte Firma AG", 0.04, "DE000A0TEST1"),
            k("", "Zweite Firma", 0.01, "DE000A0TEST2"),
            k("CRWD", "CrowdStrike", 0.045),
        )
        val a = FinderEtf.abbilden(liste, katalog)
        assertEquals(2, a.aktien.size)
        assertEquals(listOf("Unbekannte Firma AG", "Zweite Firma"), a.fehlend.map { it.name })
        assertEquals(5.0, a.fehlAnteil, 1e-9)
        assertEquals(4, a.gesamt)
        assertEquals("DE000A0TEST1", a.fehlend[0].isin)
    }

    @Test
    fun gattungenMitDemselbenKuerzelZaehlenMitGesamtanteil() {
        val a = FinderEtf.abbilden(listOf(k("CRWD", "CrowdStrike A", 0.02), k("CRWD", "CrowdStrike B", 0.01)), katalog)
        assertEquals(1, a.aktien.size)
        assertEquals(3.0, a.anteile.getValue("CRWD"), 1e-9)
    }

    @Test
    fun nullAnteileUndUngueltigeWerteFallenWeg() {
        val a = FinderEtf.abbilden(listOf(k("PANW", "x", 0.0), k("CRWD", "x", Double.NaN), k("", "y", -1.0)), katalog)
        assertTrue(a.aktien.isEmpty())
        assertTrue(a.fehlend.isEmpty())
    }

    @Test
    fun anleihenListeIstKeineAktienGrundmenge() {
        val anleihen = listOf(
            k("", "US Treasury Note 4.25% 2030", 0.05), k("", "US Treasury Bond 3.5% 2040", 0.04), k("", "Germany Bund 2.1% 2034", 0.03),
        )
        assertTrue(FinderEtf.nurAnleihen(anleihen))
        assertFalse(FinderEtf.nurAnleihen(listOf(k("PANW", "Palo Alto Networks", 0.06), k("CRWD", "CrowdStrike Holdings", 0.04))))
    }

    @Test
    fun sortierungNachAnteilImEtfOrdnetAbsteigendUndOhneAnteilAmEnde() {
        fun d(s: String, anteil: Double?, kgv: Double) = Aktienfinder.Daten(symbol = s, name = s, branche = "SOFTWARE", kgv = kgv, etfAnteil = anteil)
        val erg = Aktienfinder.bewerten(listOf(d("A", 2.0, 10.0), d("B", 7.5, 30.0), d("C", 4.0, 20.0), d("D", null, 5.0)))
        val nachAnteil = Aktienfinder.auswahlGeprueft(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.EtfAnteil).treffer
        assertEquals(listOf("B", "C", "A", "D"), nachAnteil.map { it.symbol })
        // Die Punktzahl ordnet unabhaengig davon: absteigend nach Gesamtpunkten
        val nachPunkten = Aktienfinder.auswahlGeprueft(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt).treffer
        assertEquals(nachPunkten.sortedByDescending { it.gesamt }.map { it.gesamt }, nachPunkten.map { it.gesamt })
        assertEquals(4, nachPunkten.size)
    }

    @Test
    fun filterGiltAufDerEtfGrundmengeWieAufDemKatalog() {
        fun d(s: String, branche: String, anteil: Double) = Aktienfinder.Daten(symbol = s, name = s, branche = branche, kgv = 12.0, etfAnteil = anteil)
        val erg = Aktienfinder.bewerten(listOf(d("A", "SOFTWARE", 5.0), d("B", "BANKEN", 3.0)))
        val nurSoftware = Aktienfinder.auswahlGeprueft(erg, Aktienfinder.Filter(branche = "SOFTWARE"), Aktienfinder.Sortierung.EtfAnteil).treffer
        assertEquals(listOf("A"), nurSoftware.map { it.symbol })
    }

    @Test
    fun chipEntfernenSetztDenMarktDavorWiederEin() {
        val e = FinderEtf.waehlen("SCHWEIZ", null, "CIBR", "First Trust Cybersecurity")
        assertEquals("CIBR", e.symbol)
        assertEquals("SCHWEIZ", e.vorher)
        assertEquals("SCHWEIZ", FinderEtf.zuruecksetzen(e))
        // Wechsel von einem ETF zum anderen behaelt den Markt vor dem ersten
        val zweiter = FinderEtf.waehlen(FinderEtf.code("CIBR"), e, "HACK", "")
        assertEquals("SCHWEIZ", zweiter.vorher)
        assertEquals("HACK", zweiter.name)
        assertEquals("SCHWEIZ", FinderEtf.zuruecksetzen(zweiter))
        // Ohne bekannten Markt oder mit einer ETF-Kennung als Vorgabe geht es zu "ALLE"
        assertEquals("ALLE", FinderEtf.zuruecksetzen(FinderEtf.Etf("X", "X", FinderEtf.code("Y"))))
        assertEquals("ALLE", FinderEtf.waehlen("", null, "X", "X").vorher)
    }

    @Test
    fun kennungDerGrundmenge() {
        assertEquals("ETF:CIBR", FinderEtf.code(" CIBR "))
        assertTrue(FinderEtf.istEtf("ETF:CIBR"))
        assertFalse(FinderEtf.istEtf("ETF:"))
        assertFalse(FinderEtf.istEtf("SP500"))
        assertFalse(FinderEtf.istEtf(null))
        assertEquals("CIBR", FinderEtf.symbolVon("ETF:CIBR"))
        assertNull(FinderEtf.symbolVon("DAX"))
    }

    @Test
    fun textenInBeidenSprachenMitGleichenSchluesseln() {
        assertEquals(FinderEtfTexte.schluessel(true), FinderEtfTexte.schluessel(false))
        assertEquals("Bestände im Aktienfinder sortieren", FinderEtfTexte.text(true, "eintritt"))
        assertEquals("Sort holdings in stock finder", FinderEtfTexte.text(false, "eintritt"))
        assertEquals("ETF: CIBR", FinderEtfTexte.text(true, "chip", "CIBR"))
    }

    @Test
    fun grossbuchstabenNamenBekommenBehutsameSchreibweise() {
        assertEquals("Science Applications International", FinderEtf.anzeigeName("SCIENCE APPLICATIONS INTERNATIONAL"))
        assertEquals("Open Text", FinderEtf.anzeigeName("OPEN TEXT"))
        assertEquals("Apple Inc", FinderEtf.anzeigeName("APPLE INC"))
        assertEquals("Shell PLC", FinderEtf.anzeigeName("SHELL PLC"))
        assertEquals("Siemens AG", FinderEtf.anzeigeName("SIEMENS AG"))
        assertEquals("Equinor ASA", FinderEtf.anzeigeName("EQUINOR ASA"))
        assertEquals("Koninklijke Ahold Delhaize NV", FinderEtf.anzeigeName("KONINKLIJKE AHOLD DELHAIZE NV"))
        assertEquals("Banco Santander SA", FinderEtf.anzeigeName("BANCO SANTANDER SA"))
        assertEquals("Bank of America Corp", FinderEtf.anzeigeName("BANK OF AMERICA CORP"))
        assertEquals("Apple Inc.", FinderEtf.anzeigeName("APPLE INC."))
        assertEquals("IBM", FinderEtf.anzeigeName("IBM"))
        assertEquals("AT&T Inc", FinderEtf.anzeigeName("AT&T INC"))
        assertEquals("Coca-Cola Co", FinderEtf.anzeigeName("COCA-COLA CO"))
        assertEquals("Mcdonald's Corp", FinderEtf.anzeigeName("MCDONALD'S CORP"))
        assertEquals("3M Co", FinderEtf.anzeigeName("3M CO"))
        // Ein Name mit Kleinbuchstaben bleibt, wie er ist (Yahoo, Katalog)
        assertEquals("Open Text Corporation", FinderEtf.anzeigeName("Open Text Corporation"))
        assertEquals("", FinderEtf.anzeigeName("  "))
    }

    @Test
    fun abbildenSchreibtNamenAusserhalbDesKatalogsUm() {
        val a = FinderEtf.abbilden(
            listOf(k("OTEX", "OPEN TEXT CORP", 0.02, "CA6837151068"), k("", "SCIENCE APPLICATIONS INTERNATIONAL", 0.01, "US8086251076")),
            katalog,
        )
        assertEquals("Open Text Corp", a.aktien.single().n)
        assertEquals("Science Applications International", a.fehlend.single().name)
        // Yahoo-Name geht vor: steht er schon in Mischschreibweise in der Position, bleibt er
        assertEquals("OpenText Corp", FinderEtf.abbilden(listOf(k("OTEX", "OpenText Corp", 0.02)), katalog).aktien.single().n)
    }
}
