package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Margin-Backtest: Handrechnungen zu Schwelle, Zinslauf, Nachschuss, Zwangsverkauf und Totalverlust.
class MarginBacktestTest {
    private val tag = 86_400_000L
    private val d0 = 19_000L

    // Punkte (Tag seit Beginn, Korbstand)
    private fun reihe(vararg p: Pair<Int, Double>) = p.map { (d0 + it.first) * tag to it.second }

    // 20 Tage auf 1,0, dann ein Schritt zu (tag, stand)
    private fun flachDann(tagNr: Int, stand: Double, vararg weitere: Pair<Int, Double>) =
        reihe(*((0..19).map { it to 1.0 } + (tagNr to stand) + weitere.toList()).toTypedArray())

    private fun ein(r: List<Pair<Long, Double>>, hebel: Double, deckung: Double, start: Double = 1.0, zins: Double = 0.0, aufschlag: Double = 0.0,
                    zinsreihe: List<Pair<Long, Double>> = emptyList()) =
        MarginBacktest.rechnen(MarginBacktest.Eingabe(r, hebel, deckung, start, zinsreihe, zins, aufschlag))

    @Test
    fun schwelleHebel2Deckung25() {
        // 1 - (2 - 1) / (2 x 0,75) = 1 - 1 / 1,5 = 1/3
        assertEquals(1.0 / 3.0, MarginBacktest.rueckgangBisCall(2.0, 0.25)!!, 1e-12)
        // Hebel 3: 1 - 2 / (3 x 0,75) = 1 - 2 / 2,25 = 1/9
        assertEquals(1.0 / 9.0, MarginBacktest.rueckgangBisCall(3.0, 0.25)!!, 1e-12)
        // Hebel 1,5, Deckung 10 Prozent: 1 - 0,5 / (1,5 x 0,9) = 1 - 0,37037 = 0,62963
        assertEquals(1.0 - 0.5 / 1.35, MarginBacktest.rueckgangBisCall(1.5, 0.10)!!, 1e-12)
    }

    @Test
    fun schwelleRandfaelle() {
        // Ohne Kredit kein Call
        assertNull(MarginBacktest.rueckgangBisCall(1.0, 0.25))
        // Deckung am Start gleich Mindestdeckung (1/L = 50 Prozent): jeder Rueckgang loest aus
        assertEquals(0.0, MarginBacktest.rueckgangBisCall(2.0, 0.5)!!, 1e-12)
        assertFalse(MarginBacktest.startUnterdeckt(2.0, 0.5))
        // Darueber ist das Konto schon am Start unterdeckt: keine Schwelle, keine Rechnung
        assertTrue(MarginBacktest.startUnterdeckt(2.0, 0.6))
        assertNull(MarginBacktest.rueckgangBisCall(2.0, 0.6))
        assertNull(ein(flachDann(21, 0.9), 2.0, 0.6))
        // Ungueltige Eingaben
        assertNull(ein(flachDann(21, 0.9), 0.5, 0.25))
        assertNull(ein(flachDann(21, 0.9), 2.0, 0.0))
    }

    @Test
    fun ersterCallTagGleichErsterTagUnterDerSchwelle() {
        // Korb sinkt um 1 Prozentpunkt je Tag; ohne Zinsen kommt der Call am ersten Tag mit Stand unter 2/3
        val r = reihe(*(0..40).map { it to 1.0 - 0.01 * it }.toTypedArray())
        val e = ein(r, 2.0, 0.25)!!
        val schwelle = MarginBacktest.rueckgangBisCall(2.0, 0.25)!!
        val erster = (0..40).first { 1.0 - (1.0 - 0.01 * it) > schwelle }
        assertEquals(34, erster)
        assertEquals((d0 + 34) * tag, e.ersterCall!!.zeit)
        // Tag davor: Stand 0,67, Deckung (1,34 - 1) / 1,34 = 25,37 Prozent, kein Call
        assertTrue(e.ersterCall!!.verhaeltnis < 0.25)
        assertEquals(0.32 / 1.32, e.ersterCall!!.verhaeltnis, 1e-12)
        // Genau auf der Schwelle (Stand 2/3) ist die Deckung gleich m und kein Call
        val auf = ein(flachDann(21, 2.0 / 3.0), 2.0, 0.25)!!
        assertTrue(auf.calls.isEmpty())
    }

    @Test
    fun margenCallNachVierzigProzentRueckgang() {
        // Startkapital 10.000, Hebel 2, m = 25 Prozent: Vermoegen 20.000, Kredit 10.000. Nach minus 40 Prozent: Vermoegen 12.000,
        // Eigenkapital 2.000, Deckung 16,67 Prozent. Nachschuss 0,25 x 12.000 - 2.000 = 1.000, Zwangsverkauf 12.000 - 2.000 / 0,25 = 4.000.
        val e = ein(flachDann(21, 0.6, 22 to 0.6), 2.0, 0.25, start = 10_000.0)!!
        assertEquals(1, e.calls.size)
        val c = e.ersterCall!!
        assertEquals((d0 + 21) * tag, c.zeit)
        assertEquals(12_000.0, c.vermoegen, 1e-6)
        assertEquals(10_000.0, c.kredit, 1e-6)
        assertEquals(2_000.0, c.eigen, 1e-6)
        assertEquals(1.0 / 6.0, c.verhaeltnis, 1e-12)
        assertEquals(1_000.0, c.ausgleich, 1e-6)
        assertEquals(4_000.0, c.verkauf, 1e-6)
        assertEquals(-0.4, c.korbSeitStart, 1e-12)
        assertFalse(c.totalverlust)
        // Verkauf ist das 1/m-Fache des Nachschusses
        assertEquals(c.ausgleich / 0.25, c.verkauf, 1e-9)
        // Danach 8.000 Vermoegen, 6.000 Kredit, 2.000 Eigenkapital: Deckung genau 25 Prozent, am Folgetag kein neuer Call
        assertEquals(2_000.0, e.endwert, 1e-6)
        assertEquals(4_000.0, e.verkauftGesamt, 1e-6)
        assertEquals(-0.8, e.rendite, 1e-12)
        // Nachschuss tilgt den Kredit: (2.000 + 1.000) / 12.000 = 25 Prozent
        assertEquals(0.25, (c.eigen + c.ausgleich) / c.vermoegen, 1e-12)
        // Verkauf: 2.000 / (12.000 - 4.000) = 25 Prozent
        assertEquals(0.25, c.eigen / (c.vermoegen - c.verkauf), 1e-12)
    }

    @Test
    fun zinslaufHandgerechnet() {
        // Stand bleibt 1,0, Abstand 10 Tage, Zins 3,6 Prozent: je Schritt 3,6 % x 10 / 360 = 0,1 Prozent auf den Kredit.
        // 20 Schritte: Kredit 1,001 hoch 20, Eigenkapital 2 - 1,001^20.
        val r = reihe(*(0..20).map { it * 10 to 1.0 }.toTypedArray())
        val e = ein(r, 2.0, 0.25, zins = 3.6)!!
        val kredit = 1.001.pow(20)
        assertEquals(2.0 - kredit, e.endwert, 1e-12)
        assertEquals(kredit - 1.0, e.zinsenGesamt, 1e-12)
        assertTrue(e.calls.isEmpty())
        // Aufschlag 0,4 Prozent zusaetzlich: 4,0 Prozent, je Schritt 0,11111 Prozent
        val m = ein(r, 2.0, 0.25, zins = 3.6, aufschlag = 0.4)!!
        assertEquals(2.0 - (1.0 + 0.04 * 10 / 360).pow(20), m.endwert, 1e-12)
        // Hebel 1: kein Kredit, kein Zins
        val ohne = ein(r, 1.0, 0.25, zins = 3.6)!!
        assertEquals(1.0, ohne.endwert, 1e-12)
        assertEquals(0.0, ohne.zinsenGesamt, 0.0)
    }

    @Test
    fun zinsReiheWirdTagesgenauGelesen() {
        // Zins 0 bis Tag 19, danach 4 Prozent: der Schritt von Tag 19 nach Tag 379 (360 Tage) bringt genau 4 Prozent auf den Kredit
        val zr = listOf((d0) to 0.0, (d0 + 19) to 4.0)
        // Stand 0,70: Kredit 1,04, Vermoegen 1,40, Eigenkapital 0,36, Deckung 25,71 Prozent, kein Call
        val a = ein(flachDann(379, 0.70), 2.0, 0.25, zinsreihe = zr)!!
        assertTrue(a.calls.isEmpty())
        assertEquals(0.36, a.endwert, 1e-12)
        // Schwelle mit Zins: 1,04 / (2 x 0,75) = 0,69333
        assertEquals(1.04 / 1.5, MarginBacktest.callSchwelle(2.0, 0.25, 1.04), 1e-12)
        // Stand 0,69: Vermoegen 1,38, Eigenkapital 0,34, Deckung 24,64 Prozent: Call. Nachschuss 0,25 x 1,38 - 0,34 = 0,005, Verkauf 0,02
        val b = ein(flachDann(379, 0.69), 2.0, 0.25, zinsreihe = zr)!!
        val c = b.ersterCall!!
        assertEquals(1.04, c.kredit, 1e-12)
        assertEquals(0.005, c.ausgleich, 1e-12)
        assertEquals(0.02, c.verkauf, 1e-12)
        // Ohne Zins waere bei 0,69 noch kein Call: 0,69 liegt ueber 2/3
        assertTrue(ein(flachDann(379, 0.69), 2.0, 0.25)!!.calls.isEmpty())
    }

    @Test
    fun totalverlustBeiTagesSprung() {
        // Hebel 3, m = 5 Prozent: Vermoegen 3, Kredit 2. Stand 0,6: Vermoegen 1,8 liegt unter dem Kredit, Eigenkapital minus 0,2
        val e = ein(flachDann(21, 0.6, 22 to 0.5), 3.0, 0.05)!!
        assertEquals((d0 + 21) * tag, e.totalverlustAm)
        val c = e.ersterCall!!
        assertTrue(c.totalverlust)
        assertEquals(0.2, c.fehlbetrag, 1e-12)
        assertEquals(0.0, e.endwert, 0.0)
        assertEquals(-1.0, e.rendite, 1e-12)
        assertEquals(-1.0, e.cagr ?: -1.0, 1e-12)
        assertEquals(-1.0, e.rueckgang, 1e-12)
        assertEquals(1, e.calls.size)
    }

    @Test
    fun zweiterCallNachDemVerkauf() {
        // Nach dem Verkauf liegt die Deckung genau auf m, jeder weitere Rueckgang loest erneut aus. Hebel 2, m = 25 Prozent, Stand 0,6:
        // Vermoegen 1,2, Kredit 1,0, Eigenkapital 0,2, Verkauf 0,4 (Vermoegen 0,8, Kredit 0,6). Dann minus 10 Prozent auf 0,54:
        // Vermoegen 0,72, Eigenkapital 0,12, Deckung 16,67 Prozent, Verkauf 0,72 - 0,12 / 0,25 = 0,24
        val e = ein(flachDann(21, 0.6, 22 to 0.54), 2.0, 0.25)!!
        assertEquals(2, e.calls.size)
        assertEquals(0.24, e.calls[1].verkauf, 1e-12)
        assertEquals(0.12, e.endwert, 1e-12)
        assertEquals(0.64, e.verkauftGesamt, 1e-12)
    }

    @Test
    fun ohneKreditGiltDerKorbSelbst() {
        val e = ein(flachDann(21, 0.8, 22 to 1.0), 1.0, 0.25, start = 100.0)!!
        assertTrue(e.calls.isEmpty())
        assertEquals(100.0, e.endwert, 1e-9)
        assertEquals(-0.2, e.rueckgang, 1e-12)
        assertEquals(1.0, e.tiefsteDeckung, 0.0)
        assertNull(e.schwelle)
    }

    @Test
    fun kennzahlen() {
        // Ohne Kredit: Stand 1,21 nach 730 Tagen, Jahre 730 / 365,25
        val r = reihe(*((0..19).map { it to 1.0 } + (730 to 1.21)).toTypedArray())
        val e = ein(r, 1.0, 0.25)!!
        assertEquals(0.21, e.rendite, 1e-12)
        assertEquals(1.21.pow(365.25 / 730.0) - 1.0, e.cagr!!, 1e-12)
        // Mit Hebel 2 und Zins 0: Eigenkapital 1 + 2 x 0,21 = 1,42
        val m = ein(r, 2.0, 0.25)!!
        assertEquals(0.42, m.rendite, 1e-12)
        // Unter einem Jahr keine Jahresrendite
        assertNull(ein(flachDann(100, 1.1), 2.0, 0.25)!!.cagr)
        // Sharpe stimmt mit der Risiko-Rechnung auf demselben Eigenkapitalverlauf ueberein
        val welle = reihe(*(0..400).map { it to 1.0 + 0.02 * kotlin.math.sin(it / 7.0) + 0.0005 * it }.toTypedArray())
        val w = ein(welle, 2.0, 0.25, zins = 2.0)!!
        val direkt = Risiko.kennzahlen(w.zeiten.indices.map { w.zeiten[it] to w.eigenkapital[it] }, 0.02)!!.sharpe
        assertNotNull(w.sharpe)
        assertEquals(direkt!!, w.sharpe!!, 1e-12)
    }

    @Test
    fun zuKurzeReiheGibtNull() {
        assertNull(ein(reihe(0 to 1.0, 1 to 0.9), 2.0, 0.25))
    }
}
