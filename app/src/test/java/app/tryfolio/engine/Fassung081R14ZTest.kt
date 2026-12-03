package app.tryfolio.engine

import app.tryfolio.i18n.DatenstandTexte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 14, Umsetzer Z: Absturz bei "Mischung entfernen" (1757), unplausible Kennzahlen aus gemerkten Profilen (1750), Datenstand (1706),
// Kurs-Buchwert der Banken in der Aktienfinder-Zeile (1702), Nummern der Blasen (1754), Datum im Namen (1753).
class Fassung081R14ZTest {

    // ---------------------------------------------------------------- 1757 Liste mit gewaehltem Index

    @Test fun gueltigerIndexBleibtInDerListe() {
        assertEquals(0, Runde14z.gueltigerIndex(2, 0))
        assertEquals(1, Runde14z.gueltigerIndex(2, 2))
        assertEquals(0, Runde14z.gueltigerIndex(-3, 2))
        assertEquals(2, Runde14z.gueltigerIndex(2, 3))
    }

    @Test fun nachEntfernenIstDieErsteMischungAktiv() {
        // Drei Mischungen, die letzte aktiv und entfernt: es bleiben zwei, aktiv ist die erste
        assertEquals(0, Runde14z.nachEntfernen(2))
        assertEquals(0, Runde14z.nachEntfernen(1))
        assertEquals(0, Runde14z.nachEntfernen(0))
    }

    @Test fun altesErgebnisPasstNurZurGleichenZahl() {
        // Nach dem Entfernen gehoeren drei Laeufe noch zum alten Ergebnis, angezeigt werden zwei Mischungen
        assertFalse(Runde14z.ergebnisPasst(3, 2))
        assertFalse(Runde14z.ergebnisPasst(1, 2))
        assertTrue(Runde14z.ergebnisPasst(2, 2))
    }

    @Test fun gemerkteStelleHinterDemEndeZaehltNicht() {
        val xs = listOf(10.0, 20.0, 30.0)
        assertEquals(2, Runde14z.stelle(2, xs.size) { kotlin.math.abs(xs[it] - 19.0) })
        // Stelle 5 gibt es nicht mehr: der Punkt am naechsten zum Kurs 19 ist Index 1
        assertEquals(1, Runde14z.stelle(5, xs.size) { kotlin.math.abs(xs[it] - 19.0) })
        assertEquals(1, Runde14z.stelle(null, xs.size) { kotlin.math.abs(xs[it] - 19.0) })
        assertEquals(0, Runde14z.stelle(3, 0) { 0.0 })
    }

    // ---------------------------------------------------------------- 1754 Nummern

    @Test fun nummernNurFuerBlasenOhnePlatz() {
        val n = Runde14z.nummern(listOf(4, 2, 7, 5), setOf(2, 5))
        assertEquals(mapOf(4 to 1, 7 to 2), n)
        assertTrue(Runde14z.nummern(listOf(1, 2), setOf(1, 2)).isEmpty())
    }

    // ---------------------------------------------------------------- 1753 Datum im Namen

    @Test fun datumBrichtNichtZwischenTagUndMonat() {
        assertEquals("Verkauft · GameStop Put 24,50 $ · 04. Dez.", Runde14z.datumZusammen("Verkauft · GameStop Put 24,50 $ · 04. Dez."))
        assertEquals("Call 16. Juni 28", Runde14z.datumZusammen("Call 16. Juni 28"))
        // Kein Monat dahinter: unveraendert
        assertEquals("1. Quartal", Runde14z.datumZusammen("1. Quartal"))
        assertEquals("Apple Inc.", Runde14z.datumZusammen("Apple Inc."))
    }

    // ---------------------------------------------------------------- 1755 Belege der Handlisten

    @Test fun listenBelegeSindVerstaendlich() {
        val de = Runde14z.listenBeleg("Handliste der Route (IWF PortWatch)", true)!!
        val en = Runde14z.listenBeleg("Handliste der Route (IWF PortWatch)", false)!!
        assertFalse(de.contains("Handliste"))
        assertFalse(en.contains("Handliste"))
        assertFalse(de.contains("—") || de.contains("–") || en.contains("—") || en.contains("–"))
        assertNull(Runde14z.listenBeleg("Chipfertigung und Elektronikexport der Anrainer", true))
        assertTrue(Einflussverzeichnis.istListenbeleg("Handliste der Region (GDELT)"))
        assertTrue(Runde14z.listenBeleg("Handliste der Region (GDELT)", true) != null)
        assertTrue(Runde14z.listenBeleg("Handliste Agrarwerte (NOAA ENSO)", false) != null)
    }

    // ---------------------------------------------------------------- 1750 Plausibilitaet auch fuer gemerkte Profile

    // Michelin laut Sammelabfrage: Gewinn der letzten zwoelf Monate 10,24, erwartet 3,48, Buchwert 83,87, Dividende 4,5
    private fun michelin(epsErwartet: Double = 0.0) = MarketApi.Profile(
        eps = 10.24, trailingPe = 3.15, priceToBook = 0.38, dividendRate = 4.5, dividendYield = 13.9, currentPrice = 32.22, epsErwartet = epsErwartet,
        mehr = MarketApi.MehrKennzahlen(buchwertJeAktie = 83.87, peg = 0.2),
    )

    @Test fun gemerktesProfilMitErwartungAusDemKursWirdBereinigt() {
        val p = ProfilPlausibel.bereinigt(michelin(), erwartetKurs = 3.48)
        assertEquals(0.0, p.trailingPe, 0.0)
        assertEquals(0.0, p.eps, 0.0)
        assertEquals(0.0, p.priceToBook, 0.0)
        assertEquals(0.0, p.mehr.buchwertJeAktie, 0.0)
        assertEquals(0.0, p.mehr.peg, 0.0)
        // Die Dividende liegt ueber dem erwarteten Gewinn: weg
        assertEquals(0.0, p.dividendRate, 0.0)
        assertEquals(0.0, p.dividendYield, 0.0)
        assertEquals(3.48, p.epsErwartet, 1e-9)
    }

    @Test fun erwartungImProfilReichtAuchOhneKurs() {
        val p = ProfilPlausibel.bereinigt(michelin(epsErwartet = 2.76))
        assertEquals(0.0, p.trailingPe, 0.0)
        // Zweiter Durchgang aendert nichts mehr
        assertEquals(p, ProfilPlausibel.bereinigt(p))
    }

    @Test fun erwartungAusErwartetemKgvUndKurs() {
        val p = ProfilPlausibel.bereinigt(michelin().copy(forwardPe = 9.0))
        assertEquals(0.0, p.trailingPe, 0.0)
    }

    @Test fun ohneErwartungOderMitPlausiblenZahlenBleibtDasProfil() {
        val ohne = michelin()
        assertSame(ohne, ProfilPlausibel.bereinigt(ohne))
        val normal = MarketApi.Profile(eps = 6.0, trailingPe = 25.0, priceToBook = 30.0, epsErwartet = 6.8, currentPrice = 150.0)
        assertSame(normal, ProfilPlausibel.bereinigt(normal, erwartetKurs = 6.8))
        // Gewinn nur leicht ueber der Erwartung und KGV 4: nicht unplausibel
        val knapp = MarketApi.Profile(eps = 5.0, trailingPe = 4.0, epsErwartet = 4.0)
        assertSame(knapp, ProfilPlausibel.bereinigt(knapp))
    }

    @Test fun erwartetEpsNimmtDieErsteBrauchbareQuelle() {
        assertEquals(2.0, Runde14z.erwartetEps(null, 0.0, 2.0, 3.0)!!, 0.0)
        assertEquals(5.0, Runde14z.erwartetEps(null, kurs = 50.0, kgvErwartet = 10.0)!!, 1e-9)
        assertNull(Runde14z.erwartetEps(null, 0.0))
    }

    // ---------------------------------------------------------------- 1706 Datenstand

    // ---------------------------------------------------------------- 1702 Kurs-Buchwert der Banken

    private fun bank(symbol: String, kgv: Double, kbv: Double, branche: String = "Banks - Regional") = Aktienfinder.Daten(
        symbol, symbol, land = "IN", branche = branche, kgv = kgv, kbv = kbv, eigenkapitalRendite = 11.0, marge = 26.0, gewinn = 5.0, gewinnErwartet = 6.0,
    )

    @Test fun bankZeileNenntDasKurswertBuchwertVerhaeltnis() {
        // Sechs Banken derselben Branche mit dem Mittel 1,86: das KBV der Zielbank liegt genau auf dem Mittel und ist kein starker Grund
        val feld = (1..5).map { bank("B$it", 15.0, 1.86) }
        val ziel = Aktienfinder.Daten(
            "HDB", "HDFC", land = "IN", branche = "Banks - Regional", kgv = 6.0, kbv = 1.86, eigenkapitalRendite = 30.0, marge = 40.0,
            gewinn = 5.0, gewinnErwartet = 9.0, kgvErwartet = 5.0,
        )
        val e = Aktienfinder.bewerten(feld + ziel).first { it.symbol == "HDB" }
        val kbv = e.gruende.firstOrNull { it.kennzahl == Aktienfinder.Kennzahl.KBV }
        assertTrue("KBV fehlt unter den Gruenden: " + e.gruende.map { it.kennzahl }, kbv != null)
        assertEquals(1.86, kbv!!.wert, 1e-9)
        assertTrue(e.gruende.size <= 3)
    }

    @Test fun keineBankBekommtKeinenKbvZwang() {
        val feld = (1..5).map { bank("S$it", 15.0, 1.86, "Software - Application") }
        val ziel = Aktienfinder.Daten(
            "SW", "Software", branche = "Software - Application", kgv = 6.0, kbv = 1.86, eigenkapitalRendite = 30.0, marge = 40.0,
            gewinn = 5.0, gewinnErwartet = 9.0, kgvErwartet = 5.0,
        )
        val e = Aktienfinder.bewerten(feld + ziel).first { it.symbol == "SW" }
        assertFalse(e.gruende.any { it.kennzahl == Aktienfinder.Kennzahl.KBV })
        assertTrue(Runde14z.kbvImmerNennen("Banks - Regional", false))
        assertTrue(Runde14z.kbvImmerNennen("Insurance - Life", false))
        assertFalse(Runde14z.kbvImmerNennen("Banks - Regional", true))
        assertFalse(Runde14z.kbvImmerNennen("Software - Application", false))
    }
}
