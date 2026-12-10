package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Punkt
import app.tryfolio.i18n.ChartZusatzTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Gewinnlinie im Kurschart (0.86): Gewinn je Aktie mal KGV, Aussetzen bei Verlust und Luecken, Median des eigenen KGV,
// Wahl im Indikatortext. Alle Zahlen erfunden.
class Fassung0112GewinnlinieTest {

    private val tag0 = 20_000L

    // Gewinn je Aktie (zwoelf Monate) an vier Quartalsenden: 2,00 / 2,20 / 2,40 / 2,60
    private val eps = listOf(Punkt(tag0, 2.0), Punkt(tag0 + 90, 2.2), Punkt(tag0 + 180, 2.4), Punkt(tag0 + 270, 2.6))
    private val daten = Gewinnlinie.Daten(eps, 18.0, null)

    private fun ms(tag: Long) = tag * 86_400_000L + 12 * 3_600_000L

    @Test fun zwischenZweiStichtagenGehtDieLinieGeradlinig() {
        assertEquals(2.0, Gewinnlinie.epsAn(eps, tag0)!!, 1e-12)
        assertEquals(2.1, Gewinnlinie.epsAn(eps, tag0 + 45)!!, 1e-12)
        assertEquals(2.3, Gewinnlinie.epsAn(eps, tag0 + 135)!!, 1e-12)
        assertEquals(2.6, Gewinnlinie.epsAn(eps, tag0 + 270)!!, 1e-12)
    }

    @Test fun vorDemErstenStichtagUndNachDemLetztenNachEinemJahrKeinWert() {
        assertNull(Gewinnlinie.epsAn(eps, tag0 - 1))
        // Nach dem letzten Stichtag bleibt der letzte Wert stehen, solange er nicht zu alt ist
        assertEquals(2.6, Gewinnlinie.epsAn(eps, tag0 + 270 + 100)!!, 1e-12)
        assertNull(Gewinnlinie.epsAn(eps, tag0 + 270 + Gewinnlinie.MAX_LUECKE_TAGE + 1))
        assertNull(Gewinnlinie.epsAn(emptyList(), tag0))
    }

    @Test fun grosseLueckeZwischenStichtagenSetztDieLinieAus() {
        val luecke = listOf(Punkt(tag0, 2.0), Punkt(tag0 + 500, 3.0))
        assertNull(Gewinnlinie.epsAn(luecke, tag0 + 250))
        // Jahreswerte liegen etwa 365 Tage auseinander und verbinden sich
        val jahre = listOf(Punkt(tag0, 2.0), Punkt(tag0 + 365, 3.0))
        assertEquals(2.5, Gewinnlinie.epsAn(jahre, tag0 + 182)!!, 0.01)
    }

    @Test fun negativerGewinnSetztDieLinieDortAus() {
        val verlust = listOf(Punkt(tag0, 1.0), Punkt(tag0 + 90, -0.5), Punkt(tag0 + 180, 1.0), Punkt(tag0 + 270, 1.2))
        assertEquals(1.0, Gewinnlinie.epsAn(verlust, tag0)!!, 1e-12)
        // Zwischen einem positiven und einem negativen Stichtag und auf dem negativen selbst keine Linie
        assertNull(Gewinnlinie.epsAn(verlust, tag0 + 45))
        assertNull(Gewinnlinie.epsAn(verlust, tag0 + 90))
        assertNull(Gewinnlinie.epsAn(verlust, tag0 + 135))
        // Danach geht sie weiter
        assertEquals(1.0, Gewinnlinie.epsAn(verlust, tag0 + 180)!!, 1e-12)
        assertEquals(1.1, Gewinnlinie.epsAn(verlust, tag0 + 225)!!, 1e-12)
        // Null ist auch kein Gewinn
        assertNull(Gewinnlinie.epsAn(listOf(Punkt(tag0, 0.0), Punkt(tag0 + 90, 1.0)), tag0 + 10))
    }

    @Test fun linieIstGewinnMalFestemKgv15() {
        val zeiten = listOf(tag0 - 5, tag0, tag0 + 45, tag0 + 180, tag0 + 270).map { ms(it) }
        val l = Gewinnlinie.linie(daten, Gewinnlinie.Modus.FEST, zeiten)!!
        assertEquals(15.0, l.kgv, 0.0)
        assertEquals(zeiten.size, l.werte.size)
        assertNull(l.werte[0])
        assertEquals(2.0 * 15, l.werte[1]!!, 1e-9)
        assertEquals(2.1 * 15, l.werte[2]!!, 1e-9)
        assertEquals(2.4 * 15, l.werte[3]!!, 1e-9)
        assertEquals(2.6 * 15, l.werte[4]!!, 1e-9)
    }

    @Test fun linieMitEigenemMedianNutztDessenKgv() {
        val l = Gewinnlinie.linie(daten, Gewinnlinie.Modus.MEDIAN, listOf(ms(tag0 + 180)))!!
        assertEquals(18.0, l.kgv, 0.0)
        assertEquals(2.4 * 18.0, l.werte[0]!!, 1e-9)
    }

    @Test fun ohneMedianGibtEsKeineMedianLinie() {
        val ohne = Gewinnlinie.Daten(eps, null, null)
        assertNull(Gewinnlinie.linie(ohne, Gewinnlinie.Modus.MEDIAN, listOf(ms(tag0))))
        assertNotNull(Gewinnlinie.linie(ohne, Gewinnlinie.Modus.FEST, listOf(ms(tag0))))
    }

    @Test fun ohneDatenOderOhneTreffenderKerzeKeineLinie() {
        assertNull(Gewinnlinie.linie(Gewinnlinie.leer(Gewinnlinie.Grund.KEINE_DATEN), Gewinnlinie.Modus.FEST, listOf(ms(tag0))))
        // Alle Kerzen vor dem ersten Stichtag
        assertNull(Gewinnlinie.linie(daten, Gewinnlinie.Modus.FEST, listOf(ms(tag0 - 400), ms(tag0 - 300))))
    }

    @Test fun datenKennenDieGruendeFuerKeineLinie() {
        fun basis(vararg e: Double?) = e.mapIndexed { i, v -> Historie078.Basis(tag0 + 90L * i, v, null, null, null, null, null, null) }
        assertEquals(Gewinnlinie.Grund.KEINE_DATEN, Gewinnlinie.daten(emptyList(), emptyList(), 1.0, 0.9).grund)
        assertEquals(Gewinnlinie.Grund.KEINE_DATEN, Gewinnlinie.daten(basis(null, null), emptyList(), 1.0, 0.9).grund)
        assertEquals(Gewinnlinie.Grund.VERLUST, Gewinnlinie.daten(basis(-1.0, -0.5, 0.0), emptyList(), 1.0, 0.9).grund)
        assertEquals(Gewinnlinie.Grund.WAEHRUNG, Gewinnlinie.daten(basis(1.0, 2.0), emptyList(), null, 0.9).grund)
        assertEquals(Gewinnlinie.Grund.KEINE_DATEN, Gewinnlinie.daten(basis(1.0, 2.0), emptyList(), 1.0, null).grund)
        val gut = Gewinnlinie.daten(basis(1.0, -1.0, 2.0), emptyList(), 1.0, 0.9)
        assertNull(gut.grund)
        assertTrue(gut.verfuegbar)
        assertFalse(Gewinnlinie.leer(Gewinnlinie.Grund.VERLUST).verfuegbar)
        // Negative Werte bleiben in der Reihe, damit die Linie dort aussetzt
        assertEquals(3, gut.eps.size)
    }

    @Test fun gewinnWirdInDieWaehrungDerKerzenUmgerechnet() {
        // Bericht in Pfund, Kurs in Pence: Faktor 0,01 (Kurs in Berichtswaehrung je Kurs in Handelswaehrung), Euro je Penny 0,0117
        val basen = listOf(Historie078.Basis(tag0, 2.0, null, null, null, null, null, null))
        val d = Gewinnlinie.daten(basen, emptyList(), Historie078.waehrungsFaktor("GBp", "GBP"), 0.0117)
        // 2 Pfund = 200 Pence = 2,34 Euro
        assertEquals(2.34, d.eps[0].wert, 1e-9)
        val dollar = Gewinnlinie.daten(basen, emptyList(), Historie078.waehrungsFaktor("USD", "USD"), 0.9)
        assertEquals(1.8, dollar.eps[0].wert, 1e-9)
    }

    @Test fun medianDesEigenenKgvAusDenStichtagen() {
        // Gewinn 2,00 je Stichtag und Kurse, die KGV 10 bis 20 ergeben: der Median liegt bei 15
        val kgvs = listOf(10.0, 12.0, 14.0, 16.0, 18.0, 20.0)
        val basen = kgvs.indices.map { Historie078.Basis(tag0 + 90L * it, 2.0, null, null, null, null, null, null) }
        val kurse = kgvs.mapIndexed { i, k -> (tag0 + 90L * i) * 86_400_000L to k * 2.0 }.map { (t, p) -> Candle(t, p, p, p, p) }
        assertEquals(15.0, Gewinnlinie.medianKgv(basen, kurse, 1.0)!!, 1e-9)
        // Zu wenige Stichtage
        assertNull(Gewinnlinie.medianKgv(basen.take(3), kurse, 1.0))
        assertNull(Gewinnlinie.medianKgv(basen, emptyList(), 1.0))
        // Ein Verlustquartal zaehlt nicht mit: es bleiben fuenf Stichtage, zu wenige
        val mitVerlust = basen.mapIndexed { i, b -> if (i == 0) Historie078.Basis(b.tag, -1.0, null, null, null, null, null, null) else b }
        assertNull(Gewinnlinie.medianKgv(mitVerlust, kurse, 1.0))
    }

    @Test fun wahlSteckImIndikatortextOhneDieIndikatorenZuStoeren() {
        assertNull(Gewinnlinie.modus(listOf("sma50", "volumen")))
        assertEquals(Gewinnlinie.Modus.FEST, Gewinnlinie.modus(listOf("sma50", "gewinn15")))
        assertEquals(Gewinnlinie.Modus.MEDIAN, Gewinnlinie.modus(listOf("gewinnmedian", "gewinn15")))
        assertEquals("volumen,sma50,gewinn15", Gewinnlinie.mitModus("volumen,sma50", Gewinnlinie.Modus.FEST))
        assertEquals("volumen,gewinnmedian", Gewinnlinie.mitModus("volumen,gewinn15", Gewinnlinie.Modus.MEDIAN))
        assertEquals("volumen", Gewinnlinie.mitModus("volumen,gewinnmedian", null))
        assertEquals("gewinn15", Gewinnlinie.mitModus("", Gewinnlinie.Modus.FEST))
        assertEquals("", Gewinnlinie.mitModus("", null))
        assertEquals(listOf("volumen", "rsi"), Gewinnlinie.ohneGewinnlinie("volumen, gewinn15 ,rsi"))
        // Die Indikatoren lesen die Wahl nicht als Indikator
        assertNull(ChartIndikatoren.Indikator.von("gewinn15"))
        assertNull(ChartIndikatoren.Indikator.von("gewinnmedian"))
    }

    @Test fun texteMitKgvStehenInBeidenSprachen() {
        assertEquals(ChartZusatzTexte.schluessel(true), ChartZusatzTexte.schluessel(false))
        assertEquals("Gewinnlinie (KGV 15)", ChartZusatzTexte.text(true, "gl.legende", "15"))
        assertEquals("Earnings line (P/E 15)", ChartZusatzTexte.text(false, "gl.legende", "15"))
        assertEquals("Gewinnlinie (KGV 18,3, Median)", ChartZusatzTexte.text(true, "gl.legendeMedian", "18,3"))
        assertEquals("Earnings line (P/E 18.3, median)", ChartZusatzTexte.text(false, "gl.legendeMedian", "18.3"))
    }
}
