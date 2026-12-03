package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [29.11. RM-4, RM-5, RM-6, RM-29, RM-35] Alle Sollwerte von Hand (Python) nachgerechnet.
class Fassung2911RechenmodelleCTest {

    private fun jahr(ende: String, netto: Double, ebit: Double? = null, umsatz: Double? = null, steuer: Double? = null) = Qualitaet.Jahr(
        ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, aktien = 100.0, ebit = ebit, umsatz = umsatz, steuersatz = steuer,
    )

    // Marge 10 %, Umsatz 1000, Steuer 20 %: nachhaltiger Gewinn 80
    private fun epvJahre() = (2021..2023).map { jahr("$it-12-31", 100.0, ebit = 100.0, umsatz = 1000.0, steuer = 0.2) }

    private fun eingabe(j: List<Qualitaet.Jahr>, risikofrei: Double = 2.0, beta: Double? = null) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = 200.0,
        schulden = 100.0, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0,
        beta = beta, risikofrei = risikofrei, anleihezins = 3.0, lynch = null,
    )

    // ------------------------------------------------------------ RM-4
    @Test fun ertragswertMitWacc() {
        // Zins 2 %, Beta 1: Eigenkapitalkosten 7 %, Fremdkapital 3,5 % nach Steuern 2,8 %; Boersenwert 10 000, Schulden 100:
        // WACC (10 000 mal 7 + 100 mal 3,5 mal 0,8) / 10 100 = 6,958416 %. Ertragswert 80 / 0,06958416 plus 200 minus 100 gleich 1249,687 je 100 Aktien
        val e = Bewertungsmodelle.ertragswert(eingabe(epvJahre()))
        assertEquals(12.496870, e.wertJeAktie!!, 1e-4)
        assertEquals(6.958416, e.annahmen.first { it.art == Bewertungsmodelle.Art.KAPITALKOSTEN }.wert, 1e-5)
        // Zins 4 %, Beta 1,4: Eigenkapitalkosten 11 %, WACC 10,934653 %, Ertragswert 8,316190
        assertEquals(8.316190, Bewertungsmodelle.ertragswert(eingabe(epvJahre(), risikofrei = 4.0, beta = 1.4)).wertJeAktie!!, 1e-4)
        // ohne Angabe der Kapitalkosten bleiben es 8 %: (80 / 0,08 plus 100) / 100 = 11
        assertEquals(11.0, Ertragswert.berechne(epvJahre(), 200.0, 100.0, 100.0)!!.jeAktie, 1e-9)
        assertEquals(Ertragswert.KAPITALKOSTEN, Ertragswert.berechne(epvJahre(), 200.0, 100.0, 100.0)!!.kapitalkosten, 1e-9)
        // 10 % Kapitalkosten: (80 / 0,10 plus 100) / 100 = 9
        assertEquals(9.0, Ertragswert.berechne(epvJahre(), 200.0, 100.0, 100.0, 10.0)!!.jeAktie, 1e-9)
        // unbrauchbare Kapitalkosten fallen auf 8 % zurueck
        assertEquals(11.0, Ertragswert.berechne(epvJahre(), 200.0, 100.0, 100.0, Double.NaN)!!.jeAktie, 1e-9)
    }

    // ------------------------------------------------------------ RM-5
    @Test fun reverseDcfMitDividenden() {
        // ohne Dividende wie bisher: KGV 15 gleich Ziel-KGV 15 und Rendite 8 verlangt genau 8 % Wachstum
        assertEquals(8.0, ReverseDcf.wachstum(15.0, 8.0, 15.0)!!.wachstum, 1e-9)
        // 3 % Dividendenrendite bei KGV 15 sind 45 % Ausschuettung; das noetige Wachstum sinkt auf 4,8544 %
        assertEquals(0.45, ReverseDcf.ausschuettung(15.0, 3.0), 1e-12)
        val mit = ReverseDcf.wachstum(15.0, 8.0, 15.0, dividendenrendite = 3.0)!!
        assertEquals(4.8544, mit.wachstum, 1e-3)
        // Gegenprobe: mit diesem Wachstum und 45 % Ausschuettung ist der Wert heute gleich dem KGV
        assertEquals(15.0, ReverseDcf.wertHeute(mit.wachstum, 10, 15.0, 8.0, 0.45), 1e-6)
        // KGV 30, Ziel 15, 2 % Dividende (60 % Ausschuettung): 12,4481 % statt 15,7515 % ohne
        assertEquals(12.4481, ReverseDcf.wachstum(30.0, 8.0, 15.0, dividendenrendite = 2.0)!!.wachstum, 1e-3)
        assertEquals(15.7515, ReverseDcf.wachstum(30.0, 8.0, 15.0)!!.wachstum, 1e-3)
        // die Ausschuettung ist auf 100 % begrenzt (20 % Rendite bei KGV 10), ohne Rendite null
        assertEquals(1.0, ReverseDcf.ausschuettung(10.0, 20.0), 1e-12)
        assertEquals(0.0, ReverseDcf.ausschuettung(10.0, 0.0), 1e-12)
        assertEquals(0.0, ReverseDcf.ausschuettung(10.0, Double.NaN), 1e-12)
        // fairer Wert: 5 % Wachstum, KGV 15, 3 % Dividende (45 % Ausschuettung): 100 mal Wert heute 15,1841 durch 15 gleich 101,2275
        assertEquals(101.2275, Bewertungsblick.fairerWert(100.0, 15.0, 5.0, 15.0, 3.0)!!, 1e-3)
        // beim eingepreisten Wachstum liegt der faire Wert genau beim Kurs
        assertEquals(150.0, Bewertungsblick.fairerWert(150.0, 15.0, mit.wachstum, 15.0, 3.0)!!, 1e-6)
    }

    // ------------------------------------------------------------ RM-6
    @Test fun bankKapitalkostenAusBeta() {
        // ohne Beta 10 %: (14 - 2) / (10 - 2) = 1,5
        val ohne = Bewertungsblick.bankBewertung(1.2, 14.0)!!
        assertEquals(1.5, ohne.angemessen!!, 1e-12)
        assertEquals(10.0, ohne.kapitalkosten, 1e-12)
        // Beta 1,0: Kosten 3 plus 5 gleich 8 %, angemessen (14 - 2) / 6 = 2,0
        val eins = Bewertungsblick.bankBewertung(1.2, 14.0, 1.0)!!
        assertEquals(8.0, eins.kapitalkosten, 1e-12)
        assertEquals(2.0, eins.angemessen!!, 1e-12)
        // Beta 1,6: 3 plus 8 gleich 11 %, angemessen 12 / 9 = 1,3333
        assertEquals(11.0, Bewertungsblick.bankBewertung(1.2, 14.0, 1.6)!!.kapitalkosten, 1e-12)
        assertEquals(1.3333, Bewertungsblick.bankBewertung(1.2, 14.0, 1.6)!!.angemessen!!, 1e-3)
        // Beta 0,6 liegt unter der Grenze: 8 % statt 6 %
        assertEquals(8.0, Bewertungsblick.bankKapitalkosten(0.6), 1e-12)
        // Beta ueber 1,6 zaehlt als 1,6: 3 plus 8 gleich 11 %
        assertEquals(11.0, Bewertungsblick.bankKapitalkosten(5.0), 1e-12)
        assertEquals(10.0, Bewertungsblick.bankKapitalkosten(null), 1e-12)
        assertEquals(10.0, Bewertungsblick.bankKapitalkosten(0.0), 1e-12)
    }

    // ------------------------------------------------------------ RM-29
    @Test fun waageSatzNurBeiVerschobenerSchwelle() {
        val k = Bewertungsmodelle.KAUFEN_AB
        val v = Bewertungsmodelle.VERKAUFEN_UNTER
        val kaufen = Bewertungsmodelle.Einstufung.KAUFEN
        val verkaufen = Bewertungsmodelle.Einstufung.VERKAUFEN
        val halten = Bewertungsmodelle.Einstufung.HALTEN
        // positive Waage senkt nur die Kaufen-Schwelle: bei Verkaufen kein Satz, bei Kaufen und Halten schon
        assertTrue(Bewertungsmodelle.genannteSchwelleVerschoben(k - 5.0, v, kaufen))
        assertFalse(Bewertungsmodelle.genannteSchwelleVerschoben(k - 5.0, v, verkaufen))
        assertTrue(Bewertungsmodelle.genannteSchwelleVerschoben(k - 5.0, v, halten))
        // negative Waage hebt beide Schwellen
        assertTrue(Bewertungsmodelle.genannteSchwelleVerschoben(k + 10.0, v + 10.0, verkaufen))
        // nichts verschoben: nie ein Satz
        for (e in listOf(kaufen, halten, verkaufen)) assertFalse(Bewertungsmodelle.genannteSchwelleVerschoben(k, v, e))
        // Schub unter 0,05 Punkten zaehlt nicht
        assertFalse(Bewertungsmodelle.genannteSchwelleVerschoben(k - 0.04, v, kaufen))
    }

    // ------------------------------------------------------------ RM-35
    @Test fun grahamFormelNurNebenwert() {
        assertFalse(Bewertungsmodelle.Modell.GRAHAM_FORMEL.gesamt)
        val j = listOf(jahr("2021-12-31", 100.0), jahr("2022-12-31", 110.0), jahr("2023-12-31", 121.0))
        val alle = Bewertungsmodelle.alle(eingabe(j))
        val graham = alle.first { it.modell == Bewertungsmodelle.Modell.GRAHAM_FORMEL }
        // gerechnet wird sie weiter: 5 mal (8,5 plus 2 mal 10) mal 4,4 durch 4 = 156,75
        assertEquals(156.75, graham.wertJeAktie!!, 1e-9)
        // in die Spanne und den Median geht sie nicht ein
        val werte = Bewertungsmodelle.werte(alle)
        assertNotNull(werte)
        assertTrue(werte.none { Math.abs(it - 156.75) < 1e-9 })
    }

    // ------------------------------------------------------------ RM-32
    @Test fun gordonNenntDieForwardDividende() {
        // Dividende 100 mal 3 % = 3, Kosten 7 %, Wachstum 4 %: Wert 3 mal 1,04 / 0,03 = 104, die Zeile nennt 3,12 als Dividende des naechsten Jahres
        val j = listOf(jahr("2021-12-31", 100.0), jahr("2022-12-31", 110.0), jahr("2023-12-31", 121.0))
        val e = eingabe(j).let {
            Bewertungsmodelle.Eingabe(
                gattung = it.gattung, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = null, schulden = null, ekRendite = 10.0,
                buchwertJeAktie = null, dividendenrendite = 3.0, ausschuettung = 50.0, dividendenrendite5J = 2.5, beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
            )
        }
        val g = Bewertungsmodelle.gordon(e)
        assertEquals(104.0, g.wertJeAktie!!, 1e-9)
        assertEquals(3.12, g.annahmen.first { it.art == Bewertungsmodelle.Art.DIVIDENDE_FORWARD }.wert, 1e-9)
        assertEquals(3.0, g.annahmen.first { it.art == Bewertungsmodelle.Art.DIVIDENDE_JE_AKTIE }.wert, 1e-9)
    }
}
