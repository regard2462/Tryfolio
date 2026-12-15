package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

// 0.86 Durchsicht Bewertung und Kennzahlen: Modellurteil an die Spanne gekoppelt, Rechner beim exakten Wachstum,
// Lynch-Typ bei niedrigem Startjahr, Branchen-KGV ohne Urteil, Tilgungsdauer mit dem Cashflow der Kennzahlenseite.
class Fassung0112BewertungDurchsichtTest {

    @Test
    fun kursUeberAllenModellenIstNichtFairBewertet() {
        // Marge -18 % liegt zwischen den Grundschwellen, aber kein Modellwert liegt ueber dem Kurs
        val h = Bewertungsmodelle.herleitung(-18.0, null, seite = 1)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, h.basis)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, h.ergebnis)
        assertEquals(1, h.spanne)
        // Ohne Angabe zur Seite bleibt es bei der Grundschwelle
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.herleitung(-18.0, null).ergebnis)
        // Knapp ueber dem Kurs der Modelle (Marge -5 %) bleibt es Fair bewertet
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.herleitung(-5.0, null, seite = 1).ergebnis)
    }

    @Test
    fun kursUnterAllenModellenBleibtAnWaageUndSchwelleGebunden() {
        // Ein Kaufurteil entsteht nur ueber Grundschwelle und Waage, nicht aus der Lage zur Spanne
        val h = Bewertungsmodelle.herleitung(14.0, null, seite = -1)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, h.ergebnis)
        assertEquals(0, h.spanne)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, Bewertungsmodelle.herleitung(16.0, 100, seite = -1).ergebnis)
    }

    @Test
    fun seiteAusZaehlungDerModelle() {
        assertEquals(1, Bewertungsmodelle.seiteFuer(0, 9))
        assertEquals(-1, Bewertungsmodelle.seiteFuer(9, 9))
        assertEquals(0, Bewertungsmodelle.seiteFuer(4, 9))
        assertEquals(0, Bewertungsmodelle.seiteFuer(null, 9))
    }

    @Test
    fun gesamtUebernimmtDieSeite() {
        val g = Bewertungsmodelle.Gesamt(
            anzahl = 9, ueberKurs = 0, median = 100.0, unten = 90.0, oben = 110.0, streuung = 20.0,
            lage = Bewertungsmodelle.Lage.UEBER_SPANNE, abstandMedian = 18.0, sicherheitsmarge = -18.0,
        )
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, g.einordnung)
    }

    @Test
    fun rechnerStartetBeimKurs() {
        val kgv = 25.0
        val ziel = 20.0
        val w = ReverseDcf.startWachstumExakt(kgv, ziel)!!
        val fair = Bewertungsblick.fairerWert(100.0, kgv, w, ziel)!!
        assertTrue("fair=$fair", abs(fair - 100.0) < 0.01)
        // Mit Dividende: Der Rechner (Analysis.fairValue) liegt beim Start ebenfalls genau beim Kurs
        val wd = ReverseDcf.startWachstumExakt(kgv, ziel, dividendenrendite = 2.0)!!
        val fd = Analysis.fairValue(4.0, 100.0, wd, 10, ziel, 8.0, 2.0)!!
        assertTrue("fair=${fd.fair}", abs(fd.fair - 100.0) < 0.01)
        // Gerundet wich er ab
        val rund = ReverseDcf.startWachstum(kgv, ziel)!!.toDouble()
        val fairRund = Bewertungsblick.fairerWert(100.0, kgv, rund, ziel)!!
        assertTrue(abs(fairRund - 100.0) > abs(fair - 100.0))
    }

    @Test
    fun lynchBeiNiedrigemStartjahr() {
        val umsaetze = listOf(100.0, 104.0, 108.0, 112.0, 116.0)
        val basis = LynchTyp.berechne(LynchTyp.Eingabe(listOf(1.0, 4.0, 4.5, 5.0, 6.0), umsaetze, 0.0, 3.0, false))!!
        assertTrue(basis.basiseffekt)
        assertEquals(LynchTyp.Grund.UMSATZWACHSTUM, basis.grund)
        assertEquals(LynchTyp.Typ.LANGSAM, basis.typ)
        assertTrue((basis.wachstum ?: 0.0) > 50.0)
        // Ohne niedriges Startjahr zaehlt das Gewinnwachstum wie bisher
        val normal = LynchTyp.berechne(LynchTyp.Eingabe(listOf(4.0, 4.2, 4.5, 5.0, 6.0), umsaetze, 0.0, 3.0, false))!!
        assertFalse(normal.basiseffekt)
        assertEquals(LynchTyp.Grund.GEWINNWACHSTUM, normal.grund)
        // Gleichmaessig hohes Wachstum (2, 3, 5, 8,2) ist kein Basiseffekt
        val stetig = LynchTyp.berechne(LynchTyp.Eingabe(listOf(2.0, 3.0, 5.0, 8.2), listOf(30.0, 31.0, 33.0, 34.0), 1.0, 5.0, false))!!
        assertFalse(stetig.basiseffekt)
        assertEquals(LynchTyp.Typ.STETIG, stetig.typ)
        // Schneller Wachser mit starkem Umsatz bleibt schnell
        val stark = LynchTyp.berechne(LynchTyp.Eingabe(listOf(1.0, 4.0, 5.0, 6.0, 8.0), listOf(100.0, 130.0, 170.0, 220.0, 290.0), 0.0, 3.0, false))!!
        assertEquals(LynchTyp.Typ.SCHNELL, stark.typ)
    }

    @Test
    fun brancheKgvOhneUrteil() {
        assertEquals(Damodaran.Ohne.AUSREISSER, Damodaran.ohneUrteil(119.6, "United States"))
        assertEquals(Damodaran.Ohne.LAND, Damodaran.ohneUrteil(26.6, "Germany"))
        assertNull(Damodaran.ohneUrteil(37.5, "United States"))
        assertNull(Damodaran.ohneUrteil(37.5, ""))
    }

    @Test
    fun tilgungsdauerMitCashflowDerKennzahlenseite() {
        // Schulden 130, Kasse 60, freier Cashflow 58 aus den Abschluessen: gut 1,2 Jahre
        val gut = Stabilitaet.berechne(130.0, 60.0, 200.0, 58.0, 100.0).first { it.kennzahl == Stabilitaet.Kennzahl.TILGUNG }
        assertTrue(abs(gut.wert - 70.0 / 58.0) < 1e-9)
        assertEquals(Bewertungsblick.Ampel.GRUEN, gut.ampel)
        // Mit einem abweichenden Cashflow von 3 stuende dort Kritisch
        val schlecht = Stabilitaet.berechne(130.0, 60.0, 200.0, 3.0, 100.0).first { it.kennzahl == Stabilitaet.Kennzahl.TILGUNG }
        assertEquals(Bewertungsblick.Ampel.ROT, schlecht.ampel)
    }
}
