package app.tryfolio.engine

import app.tryfolio.i18n.ChartZusatzTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Wellenzaehlung im erweiterten Chart (0.86): Hilfslinien nach Fibonacci-Verhaeltnissen, Regelpruefung, Einrasten, Speichern.
// Alle Zahlen erfunden.
class Fassung0112ElliottWellenTest {

    // Aufwaertsimpuls: Welle 1 von 100 auf 120, Ruecksetzer auf 108, Welle 3 auf 150, Ruecksetzer auf 135, Welle 5 auf 160
    private val impuls = listOf(100.0, 120.0, 108.0, 150.0, 135.0, 160.0)

    private fun kurs(l: List<ElliottWellen.Hilfslinie>, anteil: Double) = l.first { it.anteil == anteil }.kurs

    @Test fun ruecksetzerVonWelle2ZeigtFuenfzigUndEinundsechzigKommaAcht() {
        val l = ElliottWellen.hilfslinien(impuls.take(2))
        assertEquals(2, l.size)
        assertTrue(l.all { it.welle == 2 })
        assertEquals(110.0, kurs(l, 0.5), 1e-9)
        assertEquals(120.0 - 20.0 * 0.618, kurs(l, 0.618), 1e-9)
    }

    @Test fun welle3HatDasEinhunderteinundsechzigKommaAchtFacheVonWelle1AbPunkt2() {
        val l = ElliottWellen.hilfslinien(impuls.take(3))
        assertEquals(1, l.size)
        assertEquals(3, l[0].welle)
        assertEquals(108.0 + 20.0 * 1.618, l[0].kurs, 1e-9)
    }

    @Test fun ruecksetzerVonWelle4ZeigtDreiundzwanzigKommaSechsUndAchtunddreissigKommaZweiVonWelle3() {
        val l = ElliottWellen.hilfslinien(impuls.take(4))
        assertTrue(l.all { it.welle == 4 })
        // Welle 3 ist 42 lang
        assertEquals(150.0 - 42.0 * 0.236, kurs(l, 0.236), 1e-9)
        assertEquals(150.0 - 42.0 * 0.382, kurs(l, 0.382), 1e-9)
    }

    @Test fun welle5HatEinundsechzigKommaAchtUndHundertProzentVonWelle1AbPunkt4() {
        val l = ElliottWellen.hilfslinien(impuls.take(5))
        assertTrue(l.all { it.welle == 5 })
        assertEquals(135.0 + 20.0 * 0.618, kurs(l, 0.618), 1e-9)
        assertEquals(155.0, kurs(l, 1.0), 1e-9)
    }

    @Test fun nurDieLinienZumStandUndNachPunkt5KeineMehr() {
        assertTrue(ElliottWellen.hilfslinien(emptyList()).isEmpty())
        assertTrue(ElliottWellen.hilfslinien(impuls.take(1)).isEmpty())
        assertEquals(listOf(2, 1, 2, 2), (2..5).map { ElliottWellen.hilfslinien(impuls.take(it)).size })
        assertTrue(ElliottWellen.hilfslinien(impuls).isEmpty())
        assertTrue(ElliottWellen.hilfslinien(impuls + 130.0).isEmpty())
    }

    @Test fun abwaertsimpulsRechnetSpiegelbildlich() {
        val ab = impuls.map { 300.0 - it }
        val l = ElliottWellen.hilfslinien(ab.take(2))
        // Welle 1 von 200 auf 180, Ruecksetzer nach oben
        assertEquals(190.0, kurs(l, 0.5), 1e-9)
        assertEquals(180.0 + 20.0 * 0.618, kurs(l, 0.618), 1e-9)
        assertEquals(300.0 - 108.0 - 20.0 * 1.618, kurs(ElliottWellen.hilfslinien(ab.take(3)), 1.618), 1e-9)
    }

    @Test fun einGueltigerImpulVerstoesstGegenKeineRegel() {
        assertTrue(ElliottWellen.pruefen(impuls).isEmpty())
        assertTrue(ElliottWellen.pruefen(impuls.map { 300.0 - it }).isEmpty())
        // Gleichstand ist kein Verstoss: Welle 2 endet genau am Anfang von Welle 1, Welle 4 genau am Ende von Welle 1
        assertTrue(ElliottWellen.pruefen(listOf(100.0, 120.0, 100.0, 150.0, 120.0, 160.0)).isEmpty())
    }

    @Test fun welle2UeberDenAnfangHinausIstEinVerstoss() {
        assertEquals(listOf(ElliottWellen.Regel.WELLE2), ElliottWellen.pruefen(listOf(100.0, 120.0, 95.0)))
        // Abwaerts: Welle 2 ueber 200
        assertEquals(listOf(ElliottWellen.Regel.WELLE2), ElliottWellen.pruefen(listOf(200.0, 180.0, 205.0)))
    }

    @Test fun welle4InDenBereichVonWelle1IstEinVerstoss() {
        assertEquals(listOf(ElliottWellen.Regel.WELLE4), ElliottWellen.pruefen(listOf(100.0, 120.0, 108.0, 150.0, 118.0)))
        assertEquals(listOf(ElliottWellen.Regel.WELLE4), ElliottWellen.pruefen(listOf(200.0, 180.0, 192.0, 150.0, 182.0)))
    }

    @Test fun welle3AlsKuerzesteGiltErstMitPunkt5() {
        // Welle 1 30 lang, Welle 3 20, Welle 5 35
        val punkte = listOf(100.0, 130.0, 120.0, 140.0, 135.0, 170.0)
        assertTrue(ElliottWellen.pruefen(punkte.take(5)).isEmpty())
        assertEquals(listOf(ElliottWellen.Regel.WELLE3), ElliottWellen.pruefen(punkte))
        // Gleich lang wie Welle 1 ist nicht die kuerzeste
        assertTrue(ElliottWellen.pruefen(listOf(100.0, 130.0, 120.0, 150.0, 140.0, 170.0)).isEmpty())
    }

    @Test fun mehrereVerstoesseKommenInReihenfolgeDerWellen() {
        assertEquals(
            listOf(ElliottWellen.Regel.WELLE2, ElliottWellen.Regel.WELLE3, ElliottWellen.Regel.WELLE4),
            ElliottWellen.pruefen(listOf(100.0, 130.0, 95.0, 110.0, 120.0, 160.0)),
        )
    }

    @Test fun ohneRichtungOderMitWenigPunktenKeinVerstoss() {
        assertTrue(ElliottWellen.pruefen(listOf(100.0, 100.0, 90.0)).isEmpty())
        assertTrue(ElliottWellen.pruefen(listOf(100.0, 120.0)).isEmpty())
        assertTrue(ElliottWellen.pruefen(listOf(100.0, Double.NaN, 90.0)).isEmpty())
    }

    @Test fun punktRastetAufHochOderTiefDerKerzeEin() {
        assertEquals(110.0, ElliottWellen.einrasten(110.0, 100.0, 104.0, 108.0, false), 0.0)
        assertEquals(100.0, ElliottWellen.einrasten(110.0, 100.0, 104.0, 103.0, false), 0.0)
        // Genau in der Mitte gewinnt das Hoch
        assertEquals(110.0, ElliottWellen.einrasten(110.0, 100.0, 104.0, 105.0, false), 0.0)
        // Linie und Vergleich zeigen nur Schlusskurse
        assertEquals(104.0, ElliottWellen.einrasten(110.0, 100.0, 104.0, 109.0, true), 0.0)
    }

    @Test fun punkteHabenNamenVonNullBisCUndHoechstensNeun() {
        assertEquals(listOf("0", "1", "2", "3", "4", "5", "A", "B", "C"), (0 until ElliottWellen.PUNKTE_MAX).map { ElliottWellen.marke(it) })
        assertEquals("", ElliottWellen.marke(9))
    }

    private fun zaehlung(n: Int) = ElliottWellen.bauen(impuls.plus(listOf(140.0, 150.0, 130.0)).take(n).mapIndexed { i, p -> ZeichenPunkt(1_000L * (i + 1), p) })

    @Test fun zaehlungWirdGespeichertUndGelesen() {
        val z = zaehlung(6)
        assertEquals(ChartZeichnungen.ELLIOTT, z.art)
        assertEquals(6, ElliottWellen.punkte(z).size)
        val text = ChartZeichnungen.schreiben(ChartZeichnungen.setzen(emptyMap(), "XYZ", listOf(z)))
        val zurueck = ChartZeichnungen.lesen(text)["XYZ"].orEmpty()
        assertEquals(listOf(z), zurueck)
        assertEquals(impuls, ElliottWellen.punkte(zurueck[0]).map { it.p })
    }

    @Test fun alteZeichnungenOhnePunkteBleibenLesbar() {
        val alt = """{"XYZ":[{"art":"linie","t1":1000,"p1":10.0,"t2":2000,"p2":12.0}]}"""
        val z = ChartZeichnungen.lesen(alt)["XYZ"]!![0]
        assertTrue(z.punkte.isEmpty())
        assertEquals(12.0, z.p2, 0.0)
    }

    @Test fun ungueltigeZaehlungenFallenBeimSpeichernWeg() {
        // Ein einzelner Punkt ist noch keine Zeichnung, zehn Punkte gibt es nicht
        val einer = Zeichnung(ChartZeichnungen.ELLIOTT, 1_000L, 100.0)
        val zehn = Zeichnung(ChartZeichnungen.ELLIOTT, 1_000L, 100.0, punkte = (1..9).map { ZeichenPunkt(1_000L + it, 100.0 + it) })
        val schlecht = zaehlung(3).copy(punkte = listOf(ZeichenPunkt(2_000L, Double.NaN)))
        assertTrue(ChartZeichnungen.setzen(emptyMap(), "X", listOf(einer, zehn, schlecht)).isEmpty())
        assertEquals(1, ChartZeichnungen.setzen(emptyMap(), "X", listOf(einer, zaehlung(2)))["X"]!!.size)
    }

    @Test fun letzterPunktLaesstSichZuruecknehmen() {
        val drei = zaehlung(3)
        val zwei = ElliottWellen.ohneLetzten(drei)!!
        assertEquals(2, ElliottWellen.punkte(zwei).size)
        assertEquals(ElliottWellen.punkte(drei).take(2), ElliottWellen.punkte(zwei))
        assertNull(ElliottWellen.ohneLetzten(zwei))
    }

    @Test fun imVergleichStehenAllePunkteAufDerProzentachse() {
        val z = zaehlung(3)
        val p = ChartVergleich.inProzent(listOf(z), 100.0)[0]
        listOf(0.0, 20.0, 8.0).zip(ElliottWellen.punkte(p).map { it.p }).forEach { (soll, ist) -> assertEquals(soll, ist, 1e-9) }
        assertEquals(ElliottWellen.punkte(z).map { it.t }, ElliottWellen.punkte(p).map { it.t })
    }

    @Test fun abstandIstDerAbstandZumLinienzug() {
        val z = ElliottWellen.bauen(listOf(ZeichenPunkt(0L, 0.0), ZeichenPunkt(100L, 100.0), ZeichenPunkt(200L, 0.0)))
        val x = { t: Long -> t.toFloat() }
        val y = { p: Double -> p.toFloat() }
        // Auf dem Gipfel und 10 darueber
        assertEquals(0f, ZeichenGeometrie.abstand(z, x, y, 100f, 100f), 1e-4f)
        assertEquals(10f, ZeichenGeometrie.abstand(z, x, y, 100f, 110f), 1e-4f)
        // Neben der ersten Strecke: Abstand zur Geraden y = x
        assertEquals(10f / Math.sqrt(2.0).toFloat(), ZeichenGeometrie.abstand(z, x, y, 50f, 60f), 1e-3f)
        assertEquals(0, ZeichenGeometrie.treffer(listOf(z), x, y, 150f, 52f, 5f))
        assertEquals(-1, ZeichenGeometrie.treffer(listOf(z), x, y, 150f, 80f, 5f))
    }

    @Test fun texteStehenInBeidenSprachenMitHinweis() {
        assertEquals(ChartZusatzTexte.schluessel(true), ChartZusatzTexte.schluessel(false))
        assertEquals("Eigene Deutung, kein Signal. Studien finden keine belastbare Vorhersagekraft.", ChartZusatzTexte.text(true, "ew.hinweis"))
        assertEquals("Your own reading, not a signal. Studies find no reliable predictive power.", ChartZusatzTexte.text(false, "ew.hinweis"))
        assertEquals("Tippe Punkt 3 an", ChartZusatzTexte.text(true, "ew.punkt", "3"))
        for (de in listOf(true, false)) for (k in ChartZusatzTexte.schluessel(de)) {
            val t = ChartZusatzTexte.text(de, k, "x")
            assertTrue(k, t.isNotBlank() && !t.contains('—') && !t.contains(';'))
        }
    }
}
