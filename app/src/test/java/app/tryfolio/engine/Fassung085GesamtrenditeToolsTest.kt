package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.market.Strategien
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

// Gesamtrendite (Kurs mit wiederangelegten Dividenden) fuer alle Werkzeuge mit einer Rendite ueber die Zeit: die gemeinsame Funktion
// Gesamtrendite.reihe und je Werkzeug die Rechnung, die auf ihr aufsetzt, gegen dieselbe Rechnung auf dem reinen Kurs.
// Die Reihe hat alle 90 Tage einen Ex-Tag mit 1 % des Vortageskurses (rund 4 % im Jahr); der Kurs faellt dort um 1 %.
class Fassung085GesamtrenditeToolsTest {
    private val tag = 86_400_000L
    private val start = 18_000L * tag + 12 * 3_600_000L

    // Reihe ohne Dividenden: gleichmaessiger Anstieg mit Schwankung
    private fun basis(n: Int, versatz: Double = 0.0): List<Candle> = List(n) { i ->
        val k = 100.0 * exp(0.0003 * i + 0.02 * sin(i / 9.0 + versatz) + 0.01 * sin(i / 3.1))
        Candle(start + i * tag, k, k, k, k)
    }

    // Kurs des Zahlers: wie basis, aber um 1 % tiefer nach jedem Ex-Tag; dazu die Dividenden (Ex-Tag in ms, Betrag je Stueck)
    private class Zahler(val kurs: List<Candle>, val dividenden: List<Pair<Long, Double>>)

    private fun zahler(n: Int): Zahler {
        val b = basis(n)
        val kurs = ArrayList<Candle>()
        val div = ArrayList<Pair<Long, Double>>()
        var abschlag = 1.0
        for (i in 0 until n) {
            if (i > 0 && i % 90 == 45) {
                abschlag *= 0.99
                div += (start + i * tag) to 0.01 * kurs[i - 1].close
            }
            val k = b[i].close * abschlag
            kurs += Candle(b[i].t, k, k, k, k)
        }
        return Zahler(kurs, div)
    }

    private fun gesamt(z: Zahler) = Gesamtrendite.reihe(z.kurs, z.dividenden)
    private fun paare(k: List<Candle>) = k.map { it.t to it.close }
    private fun jahresrendite(k: List<Candle>): Double {
        val jahre = (k.last().t - k.first().t) / (365.25 * tag)
        return (k.last().close / k.first().close).pow(1.0 / jahre) - 1.0
    }

    // ---- gemeinsame Funktion

    @Test
    fun hebelSimulatorUndGemeinsameFunktionRechnenGleich() {
        val z = zahler(400)
        assertEquals(Gesamtrendite.reihe(z.kurs, z.dividenden), HebelSimulator.gesamtrendite(z.kurs, z.dividenden))
        assertEquals(Gesamtrendite.reihe(z.kurs, emptyList()), HebelSimulator.gesamtrendite(z.kurs, emptyList()))
    }

    @Test
    fun ohneDividendenBleibenDieKurseUnveraendert() {
        val k = basis(300)
        assertEquals(k, Gesamtrendite.reihe(k, emptyList()))
        // Unsortierte Kurse und Kurse ohne Wert fallen heraus, die Reihe bleibt sonst, wie sie ist
        val mit = Gesamtrendite.reihe(k.reversed() + Candle(start + 900 * tag, 0.0, 0.0, 0.0, 0.0), emptyList())
        assertEquals(k, mit)
    }

    @Test
    fun einZahlerWirdUeberDieKursrenditeAngehoben() {
        val z = zahler(2300)
        val g = gesamt(z)
        assertEquals(z.kurs.size, g.size)
        // Der Index folgt dem Kurs bis zum ersten Ex-Tag und liegt danach darueber
        assertEquals(z.kurs[10].close, g[10].close, 1e-9)
        assertTrue(g.last().close > z.kurs.last().close * 1.2)
        val mehr = jahresrendite(g) - jahresrendite(z.kurs)
        assertTrue("Unterschied pro Jahr $mehr", mehr in 0.03..0.05)
        // Wieder angelegt: die Reihe der Gesamtrendite ist die ohne Abschlaege (basis) bis auf Rundung
        val b = basis(2300)
        assertEquals(b.last().close / b.first().close, g.last().close / g.first().close, 0.02 * (b.last().close / b.first().close))
    }

    @Test
    fun einFehlerDerQuelleUndFremdeWerteZaehlenNicht() {
        val z = zahler(300)
        val zuGross = z.dividenden + ((start + 100 * tag) to 80.0)
        assertEquals(gesamt(z), Gesamtrendite.reihe(z.kurs, zuGross))
    }

    @Test
    fun nurAktienUndEtfsBrauchenDividenden() {
        assertTrue(Gesamtrendite.traegtDividenden(AssetType.STOCK))
        assertTrue(Gesamtrendite.traegtDividenden(AssetType.ETF))
        listOf(AssetType.CRYPTO, AssetType.INDEX, AssetType.COMMODITY, AssetType.CURRENCY, AssetType.BOND).forEach {
            assertTrue("$it", !Gesamtrendite.traegtDividenden(it))
        }
    }

    // ---- je Werkzeug

    @Test
    fun effizienzgrenzeRechnetMitDividenden() {
        val z = zahler(1500)
        val anderes = listOf(basis(1500, 1.0), basis(1500, 2.0))
        val werte = listOf(1.0, 1.0, 1.0)
        val ohne = Effizienzgrenze.berechnen(werte, listOf(z.kurs) + anderes, start)!!
        val mit = Effizienzgrenze.berechnen(werte, listOf(gesamt(z)) + anderes, start)!!
        assertTrue(mit.einzeln[0].rendite > ohne.einzeln[0].rendite + 0.03)
        assertTrue(mit.depot.rendite > ohne.depot.rendite)
        // Die Werte ohne Dividenden bleiben gleich
        assertEquals(ohne.einzeln[1].rendite, mit.einzeln[1].rendite, 1e-12)
    }

    @Test
    fun risikobeitragUndStreuungRechnenMitDividenden() {
        val z = zahler(1500)
        val ohne = Risikobeitrag.renditen(listOf(z.kurs, basis(1500, 1.0)), start)!!
        val mit = Risikobeitrag.renditen(listOf(gesamt(z), basis(1500, 1.0)), start)!!
        // Wochenrenditen des Zahlers im Mittel hoeher (rund 4 % im Jahr), die des anderen Werts gleich
        assertTrue((mit[0].average() - ohne[0].average()) * 52 in 0.03..0.05)
        assertEquals(ohne[1].average(), mit[1].average(), 1e-15)
        assertNotNull(Risikobeitrag.berechnen(listOf(1.0, 1.0), listOf(gesamt(z), basis(1500, 1.0)), start))
        // Rendite-Risiko-Streudiagramm
        val rrOhne = RisikoDiagramme.renditeRisiko(paare(z.kurs), start)!!
        val rrMit = RisikoDiagramme.renditeRisiko(paare(gesamt(z)), start)!!
        assertTrue(rrMit.rendite - rrOhne.rendite in 0.03..0.05)
    }

    @Test
    fun gleichlaufUndBetaFolgenDerGesamtrendite() {
        val z = zahler(1500)
        val markt = basis(1500)
        // Ohne die Abschlaege am Ex-Tag laeuft der Zahler dem Markt gleich: der Gleichlauf steigt
        val ohne = PortfolioTools.correlation(z.kurs, markt, start)!!
        val mit = PortfolioTools.correlation(gesamt(z), markt, start)!!
        assertTrue("$mit gegen $ohne", mit > ohne)
        assertEquals(1.0, PortfolioTools.beta(gesamt(z), markt, start)!!, 0.02)
    }

    @Test
    fun faktorenRechnenMonatsrenditenMitDividenden() {
        val z = zahler(1500)
        val jetzt = z.kurs.last().t + 40 * tag
        val ohne = Faktorzerlegung.monatsrenditen(paare(z.kurs), null, jetzt)
        val mit = Faktorzerlegung.monatsrenditen(paare(gesamt(z)), null, jetzt)
        assertEquals(ohne.keys, mit.keys)
        val summeOhne = ohne.values.sumOf { Math.log(1 + it) }
        val summeMit = mit.values.sumOf { Math.log(1 + it) }
        assertTrue(summeMit > summeOhne + 0.1)
    }

    @Test
    fun crashTestFensterEnthaeltDieDividenden() {
        val z = zahler(400)
        val von = z.kurs[100].t
        val bis = z.kurs[300].t
        val kurs = PortfolioTools.windowReturn(z.kurs, von, bis)!!
        val gesamt = PortfolioTools.windowReturn(gesamt(z), von, bis)!!
        // Zwei Ex-Tage im Fenster (Tag 135 und 225 und 315 liegen bei 45, 135, 225, 315): 135 und 225
        assertTrue("$gesamt gegen $kurs", gesamt - kurs in 0.015..0.03)
    }

    @Test
    fun risikoUndRueckgaengeRechnenMitDividenden() {
        val z = zahler(1500)
        // Rendite und Risiko eines Werts (Aktienkennzahlen), fuenf Jahre
        val ohne = Aktienkennzahlen.berechnen(z.kurs)!!
        val mit = Aktienkennzahlen.berechnen(gesamt(z))!!
        assertTrue(mit.rendite1!! > ohne.rendite1!! + 0.03)
        assertTrue(mit.maxRueckgang >= ohne.maxRueckgang)
        // Karte Rendite und Risiko (Analysis.risk) und Kennzahlen-Vergleich (Risikokennzahlen)
        val r0 = Analysis.risk(z.kurs, start)!!
        val r1 = Analysis.risk(gesamt(z), start)!!
        assertTrue(r1.maxDrawdown >= r0.maxDrawdown)
        val k0 = Risikokennzahlen.berechne(z.kurs.map { it.close })!!
        val k1 = Risikokennzahlen.berechne(gesamt(z).map { it.close })!!
        assertTrue(k1.maxRueckgang >= k0.maxRueckgang)
    }

    @Test
    fun musterdepotsRechnenMitAusschuettungen() {
        val z = zahler(2300)
        val jetzt = z.kurs.last().t
        val anteile = listOf("A" to 1.0)
        val ohne = Strategien.kennzahlen(mapOf("A" to z.kurs), anteile, jetzt)!!
        val mit = Strategien.kennzahlen(mapOf("A" to gesamt(z)), anteile, jetzt)!!
        assertTrue(mit.renditePa - ohne.renditePa in 0.03..0.05)
        // Ein ETF ohne Ausschuettung bleibt gleich
        val b = basis(2300)
        assertEquals(
            Strategien.kennzahlen(mapOf("A" to b), anteile, jetzt)!!.renditePa,
            Strategien.kennzahlen(mapOf("A" to Gesamtrendite.reihe(b, emptyList())), anteile, jetzt)!!.renditePa, 1e-12,
        )
    }

    @Test
    fun ohneDividendendatenWirdMitKursenGerechnet() {
        val k = basis(500)
        val g = Gesamtrendite.reihe(k, emptyList())
        assertEquals(k, g)
        assertNotNull(Aktienkennzahlen.berechnen(g))
        assertEquals(emptyList<Candle>(), Gesamtrendite.reihe(emptyList(), listOf(start to 1.0)))
    }
}
