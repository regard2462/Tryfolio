package app.tryfolio.engine

import app.tryfolio.i18n.FinderZufallTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

// Fassung 0.81, Paket Darstellung: Anteil der Zufallsdepots nach Kosten (Einfuegung zwischen den Stufen), Wischen zwischen
// Zeitraeumen in der Statistik (Zwischenwerte der Kreise, Begrenzung, Ziel beim Loslassen) und Einordnung je Bewertungsmodell.
class Fassung081DarstellungTest {

    // ---- Zufallsdepots: Anteil nach Kosten ----

    private val stufen = listOf(0.0, 0.1, 0.2, 0.3, 0.4) // 0, 25, 50, 75, 100 Prozent

    @Test fun anteilUnterAnDenStufen() {
        assertEquals(0.0, Zufallsdepots.anteilUnter(stufen, 0.0), 1e-12)
        assertEquals(0.25, Zufallsdepots.anteilUnter(stufen, 0.1), 1e-12)
        assertEquals(0.5, Zufallsdepots.anteilUnter(stufen, 0.2), 1e-12)
        assertEquals(0.75, Zufallsdepots.anteilUnter(stufen, 0.3), 1e-12)
        assertEquals(1.0, Zufallsdepots.anteilUnter(stufen, 0.4), 1e-12)
    }

    @Test fun anteilUnterZwischenDenStufenLinear() {
        assertEquals(0.125, Zufallsdepots.anteilUnter(stufen, 0.05), 1e-12)
        assertEquals(0.625, Zufallsdepots.anteilUnter(stufen, 0.25), 1e-12)
        // ungleiche Abstaende: die Stufe 2 ist doppelt so breit
        val ungleich = listOf(0.0, 0.1, 0.3, 0.4, 0.5)
        assertEquals(0.375, Zufallsdepots.anteilUnter(ungleich, 0.2), 1e-12)
    }

    @Test fun anteilUnterAusserhalbUndRandfaelle() {
        assertEquals(0.0, Zufallsdepots.anteilUnter(stufen, -1.0), 0.0)
        assertEquals(1.0, Zufallsdepots.anteilUnter(stufen, 9.0), 0.0)
        assertEquals(0.0, Zufallsdepots.anteilUnter(listOf(0.1), 0.5), 0.0)
        // gleiche Stufenwerte (flache Stelle): kein Teilen durch null, der Anteil steht am oberen Ende der flachen Stelle
        val flach = listOf(0.0, 0.1, 0.1, 0.1, 0.4)
        val a = Zufallsdepots.anteilUnter(flach, 0.1)
        assertTrue(a in 0.0..1.0)
        assertTrue(Zufallsdepots.anteilUnter(flach, 0.2) in 0.75..1.0)
        // monoton steigend im Wert
        var vorher = 0.0
        for (i in 0..100) {
            val x = Zufallsdepots.anteilUnter(stufen, i * 0.005)
            assertTrue(x >= vorher - 1e-12)
            vorher = x
        }
    }

    private fun verteilung(besserAlsNetto: Double? = null, auswahlNetto: Double? = null) = Zufallsdepots.Verteilung(
        1000, 20, 78, 166, 0.13, 0.9, List(21) { 0.05 + it * 0.005 }, auswahlNetto, besserAlsNetto,
    )

    @Test fun nettoAnteilNimmtDasFeldOderDieEinfuegung() {
        // Feld in der Datei: gilt unveraendert
        assertEquals(0.77, verteilung(besserAlsNetto = 0.77, auswahlNetto = 0.12).nettoAnteil()!!, 0.0)
        // Feld fehlt: Einfuegung aus den Stufen (Rendite 0,10 liegt bei Stufe 10 von 20)
        assertEquals(0.5, verteilung().nettoAnteil(0.10)!!, 1e-12)
        assertEquals(0.5, verteilung(auswahlNetto = 0.10).nettoAnteil()!!, 1e-12)
        // weder Feld noch Wert
        assertNull(verteilung().nettoAnteil())
    }

    @Test fun verteilungMitKostenRechnetAnteilNettoAusDenEinzelwerten() {
        val monate = List(24) { List(50) { 0.001 * it } }
        val brutto = List(24) { 0.0245 }
        val netto = List(24) { 0.0245 - 0.01 }
        val v = Zufallsdepots.verteilung(monate, brutto, 20, nettoMonate = netto)!!
        assertEquals(1.0245.pow(12) - 1, v.auswahl, 1e-12)
        assertEquals(1.0145.pow(12) - 1, v.auswahlNetto!!, 1e-12)
        // nach Kosten liegen weniger Zufallsdepots darunter
        assertTrue(v.besserAlsNetto!! < v.besserAls)
        // ohne Kosten bleiben die Felder leer
        val ohne = Zufallsdepots.verteilung(monate, brutto, 20)!!
        assertNull(ohne.auswahlNetto)
        assertNull(ohne.besserAlsNetto)
        // ungleiche Laenge der Nettomonate wird ignoriert
        assertNull(Zufallsdepots.verteilung(monate, brutto, 20, nettoMonate = netto.take(5))!!.auswahlNetto)
    }

    @Test fun einfuegungLiegtNahBeimExaktenAnteil() {
        // Exakter Anteil aus den Einzelwerten gegen die Einfuegung aus nur 21 Stufen: wenige Punkte Abweichung
        val monate = List(36) { List(80) { i -> 0.0005 * i } }
        val netto = List(36) { 0.0215 }
        val v = Zufallsdepots.verteilung(monate, List(36) { 0.0225 }, 20, nettoMonate = netto)!!
        val genaehert = Zufallsdepots.anteilUnter(v.quantile, v.auswahlNetto!!)
        assertEquals(v.besserAlsNetto!!, genaehert, 0.06)
    }

    @Test fun mitgelieferteDateiLiestSichUndDerNettoAnteilIstKleinerAlsBrutto() {
        val datei = listOf(File("src/main/assets/indikatoren/finder_rueckblick.json"), File("app/src/main/assets/indikatoren/finder_rueckblick.json")).firstOrNull { it.exists() } ?: return
        val d = FinderRueckblickMessung.lesen(datei.readText())
        assertNotNull(d)
        val z = d!!.zufall
        assertNotNull(z)
        // Die Datei ist von vor 0.81: die neuen Felder fehlen und sind null
        assertNull(z!!.besserAlsNetto)
        val netto = d.strategie!!.top20Netto
        val anteil = z.nettoAnteil(netto)!!
        assertTrue(anteil in 0.0..1.0)
        assertTrue(anteil <= z.besserAls + 1e-9)
        assertTrue(d.von.take(4).toInt() < d.bis.take(4).toInt())
    }

    @Test fun alteDateiOhneNeueFelderBleibtLesbar() {
        val json = """{"stand":"2026-11-12","stichtage":166,"zufall":{"anzahl":1000,"groesse":20,"startwert":78,"monate":166,"auswahl":0.13,"besserAls":0.92,"quantile":[0.05,0.1,0.2]}}"""
        val d = FinderRueckblickMessung.lesen(json)
        assertNotNull(d)
        assertNull(d!!.zufall!!.auswahlNetto)
        assertNull(d.zufall!!.besserAlsNetto)
    }

    @Test fun zufallTexteSindZweisprachigOhneStrichUndAuslassung() {
        assertEquals(FinderZufallTexte.schluessel(true), FinderZufallTexte.schluessel(false))
        for (de in listOf(true, false)) {
            val kern = FinderZufallTexte.text(de, "kern", listOf("85 %", "1.000", "20"))
            assertTrue(kern.contains("85 %") && kern.contains("1.000") && kern.contains("20"))
            assertFalse(kern.contains("{"))
            assertTrue(FinderZufallTexte.text(de, "kopf", listOf("2012", "2025")).contains("2012"))
            // keine Wertung "besser als x Prozent aller Depots" mehr
            assertFalse(FinderZufallTexte.text(de, "kern").lowercase().contains("besser als"))
        }
        assertTrue(FinderZufallTexte.text(true, "kern").contains("Statistisch nicht gesichert"))
    }

    // ---- Statistik: Wischen zwischen Zeitraeumen ----

    private fun knoten(vararg p: Pair<String, Double>) = p.map { Statistics.Node(it.first, it.second) }

    @Test fun versetztAnDenEndenUndInDerMitte() {
        val a = Statistics.Bubble(Statistics.Node("A", 100.0), 0.0, 0.0, 1.0)
        val b = Statistics.Bubble(Statistics.Node("A", 50.0), 2.0, 4.0, 0.5)
        assertEquals(1.0, Statistics.versetzt(a, b, 0.0)!!.r, 1e-12)
        assertEquals(0.5, Statistics.versetzt(a, b, 1.0)!!.r, 1e-12)
        val m = Statistics.versetzt(a, b, 0.5)!!
        assertEquals(0.75, m.r, 1e-12)
        assertEquals(1.0, m.x, 1e-12)
        assertEquals(2.0, m.y, 1e-12)
        // Anteilig zur Strecke: ein Viertel des Wegs
        assertEquals(0.875, Statistics.versetzt(a, b, 0.25)!!.r, 1e-12)
    }

    @Test fun kategorienNurInEinemMonatWachsenAusNullOderSchrumpfenAufNull() {
        val da = Statistics.Bubble(Statistics.Node("NEU", 10.0), 1.0, 1.0, 0.8)
        // nur im Nachbarn: waechst aus null an seinem Platz
        assertEquals(0.0, Statistics.versetzt(null, da, 0.0)!!.r, 1e-12)
        assertEquals(0.4, Statistics.versetzt(null, da, 0.5)!!.r, 1e-12)
        assertEquals(0.8, Statistics.versetzt(null, da, 1.0)!!.r, 1e-12)
        assertEquals(1.0, Statistics.versetzt(null, da, 0.5)!!.x, 1e-12)
        // nur im gezeigten Monat: schrumpft auf null
        assertEquals(0.8, Statistics.versetzt(da, null, 0.0)!!.r, 1e-12)
        assertEquals(0.4, Statistics.versetzt(da, null, 0.5)!!.r, 1e-12)
        assertEquals(0.0, Statistics.versetzt(da, null, 1.0)!!.r, 1e-12)
        // in keinem: nichts
        assertNull(Statistics.versetzt(null, null, 0.5))
        // Fortschritt ausserhalb von 0 bis 1 (Feder) laesst nie einen negativen Radius zu
        assertEquals(0.0, Statistics.versetzt(da, null, 1.3)!!.r, 0.0)
        assertEquals(0.8, Statistics.versetzt(null, da, 1.3)!!.r, 1e-12)
    }

    @Test fun versatzGanzeStreckeEntsprichtDerPackungDesNachbarn() {
        val jetzt = Statistics.pack(knoten("A" to 100.0, "B" to 50.0, "C" to 20.0))
        val nachbar = Statistics.pack(knoten("A" to 80.0, "C" to 60.0, "D" to 10.0), reihenfolge = jetzt.map { it.node.id })
        val ids = (jetzt.map { it.node.id } + nachbar.map { it.node.id }).toSet()
        for (id in ids) {
            val bas = jetzt.firstOrNull { it.node.id == id }
            val zie = nachbar.firstOrNull { it.node.id == id }
            val ende = Statistics.versetzt(bas, zie, 1.0)!!
            assertEquals(zie?.r ?: 0.0, ende.r, 1e-12)
            val anfang = Statistics.versetzt(bas, zie, 0.0)!!
            assertEquals(bas?.r ?: 0.0, anfang.r, 1e-12)
        }
    }

    @Test fun begrenzungOhneNachbarnUndAnDenAnschlaegen() {
        assertEquals(0.4, Statistics.begrenzt(0.4, true, true), 0.0)
        assertEquals(-0.4, Statistics.begrenzt(-0.4, true, true), 0.0)
        // kein naechster Zeitraum: nach vorn bleibt der Versatz bei null
        assertEquals(0.0, Statistics.begrenzt(0.4, true, false), 0.0)
        assertEquals(-0.4, Statistics.begrenzt(-0.4, true, false), 0.0)
        // kein vorheriger: nach hinten null
        assertEquals(0.0, Statistics.begrenzt(-0.4, false, true), 0.0)
        // nie ueber eine ganze Breite hinaus
        assertEquals(1.0, Statistics.begrenzt(1.7, true, true), 0.0)
        assertEquals(-1.0, Statistics.begrenzt(-1.7, true, true), 0.0)
        assertEquals(0.0, Statistics.begrenzt(0.0, true, true), 0.0)
    }

    @Test fun zielBeimLoslassen() {
        // kurzer Weg ohne Schwung: zurueck
        assertEquals(0, Statistics.wischZiel(0.1, 0.0, true, true))
        assertEquals(0, Statistics.wischZiel(-0.2, 0.0, true, true))
        // Drittel des Wegs: Wechsel
        assertEquals(1, Statistics.wischZiel(0.31, 0.0, true, true))
        assertEquals(-1, Statistics.wischZiel(-0.31, 0.0, true, true))
        // kurzer Weg, aber schneller Wisch in Richtung: Wechsel
        assertEquals(1, Statistics.wischZiel(0.1, 3.0, true, true))
        assertEquals(-1, Statistics.wischZiel(-0.1, -3.0, true, true))
        // weiter Weg, aber der Finger wirft zurueck: zurueck
        assertEquals(0, Statistics.wischZiel(0.4, -3.0, true, true))
        // ohne Nachbarn nie ein Wechsel
        assertEquals(0, Statistics.wischZiel(0.9, 0.0, true, false))
        assertEquals(0, Statistics.wischZiel(-0.9, 0.0, false, true))
        // Ergebnis passt zu Statistics.wechsel an den Raendern
        assertEquals(0, Statistics.wechsel(0, Statistics.wischZiel(-0.9, 0.0, false, true), 5))
    }

    // ---- Bewertungsmodelle: Einordnung je Modell ----

    @Test fun margeUndEinordnungJeModell() {
        // Wert 200, Kurs 100: Kurs liegt 50 Prozent unter dem Wert
        assertEquals(50.0, Bewertungsmodelle.margeJeModell(200.0, 100.0)!!, 1e-12)
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 200.0, 100.0))
        // Wert 100, Kurs 100: Marge 0, fair
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 100.0, 100.0))
        // Wert 80, Kurs 100: Marge -25 liegt auf der Grenze, fair; knapp darunter ueberbewertet (symmetrisch zu +25)
        assertEquals(-25.0, Bewertungsmodelle.margeJeModell(80.0, 100.0)!!, 1e-12)
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.EPV, 80.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.EPV, 79.0, 100.0))
        // Nahe an den Schwellen: ab 25 Prozent unterbewertet, bis minus 25 fair
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 134.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 132.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 91.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 88.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 75.0, 100.0))
        // ohne Kurs und mit Wert bis null
        assertNull(Bewertungsmodelle.margeJeModell(100.0, null))
        assertNull(Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 100.0, 0.0))
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.DCF, 0.0, 100.0))
    }

    @Test fun netNetIstEineUntergrenzeUndKeinUrteil() {
        assertFalse(Bewertungsmodelle.Modell.NETNET.gesamt)
        assertNull(Bewertungsmodelle.ordnungJeModell(Bewertungsmodelle.Modell.NETNET, 4.0, 313.0))
    }
}
