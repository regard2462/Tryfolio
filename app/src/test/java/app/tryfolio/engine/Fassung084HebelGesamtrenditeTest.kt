package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.HebelGrenzeTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

// Hebel-Simulator mit Gesamtrendite (Dividenden), Handelswaehrung gegen Anzeigewaehrung und Zins je Handelswaehrung.
// Referenz: die Rechnung des Pruefers (sim.py): je Tag Faktor 1 + Hebel x Rendite - Finanzierung - Kosten, danach mal Wechselkurs.
class Fassung084HebelGesamtrenditeTest {
    private val h = HebelSimulator
    private val tag = 86_400_000L
    private val tagNr = 19_000L
    private val start = tagNr * tag
    // Kerzen tragen die Eroeffnungszeit des Tages
    private val oeffnung = 14 * 3_600_000L + 30 * 60_000L

    private fun kerzen(kurse: List<Double>) = kurse.mapIndexed { i, k -> Candle(start + i * tag + oeffnung, k, k, k, k) }
    private fun paare(k: List<Candle>) = k.map { it.t to it.close }
    private fun ohneAlles(zins: Double = 0.0, fx: List<Pair<Long, Double>> = emptyList()) =
        HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsFest = zins, umrechnung = fx)

    // Wechselkurs je Kalendertag der Reihe
    private fun fxTage(werte: List<Double>) = werte.mapIndexed { i, w -> (tagNr + i) to w }

    // Referenz nach sim.py (lauf): Endwert ab 1 in der Anzeigewaehrung
    private fun referenz(px: List<Double>, fx: List<Double>, hebel: Double, zins: Double, aufschlag: Double, kosten: Double): Double {
        var v = 1.0
        for (i in 1 until px.size) {
            val r = px[i] / px[i - 1] - 1.0
            val f = ((hebel - 1.0) * zins + max(hebel - 1.0, 0.0) * aufschlag) / 100.0 / 360.0
            val c = kosten / 100.0 / 365.0
            val fa = 1.0 + hebel * r - f - c
            if (v > 0.0 && fa <= 0.0) v = 0.0 else if (v > 0.0) v *= fa
        }
        return v * fx.last() / fx.first()
    }

    // ---- Gesamtrendite

    @Test
    fun dividendeWirdAmExTagWiederangelegt() {
        val k = kerzen(List(10) { 100.0 })
        // Ex-Tag am sechsten Tag, 2 je Stueck bei Kurs 100
        val tr = h.gesamtrendite(k, listOf(k[5].t to 2.0))
        assertEquals(10, tr.size)
        assertEquals(100.0, tr[4].close, 1e-12)
        assertEquals(102.0, tr[5].close, 1e-12)
        assertEquals(102.0, tr[9].close, 1e-12)
        assertEquals(k[7].t, tr[7].t)
    }

    @Test
    fun zweiDividendenWachsenZusammen() {
        val k = kerzen(listOf(100.0, 100.0, 50.0, 50.0, 50.0))
        val tr = h.gesamtrendite(k, listOf(k[1].t to 1.0, k[3].t to 1.0))
        // Tag 1: (100 + 1) / 100; Tag 2: Kurs halbiert; Tag 3: (50 + 1) / 50
        assertEquals(100.0 * 1.01 * 0.5 * 1.02, tr[3].close * 1.0, 1e-9)
        assertEquals(tr[3].close, tr[4].close, 1e-12)
    }

    @Test
    fun ohneDividendeFehlerhafteOderZuSpaete() {
        val k = kerzen(List(6) { 100.0 })
        // Ohne Dividenden bleiben die Kerzen
        assertEquals(k, h.gesamtrendite(k, emptyList()))
        // Am ersten Tag gibt es keinen Vortag, nach der letzten Kerze zaehlt nichts, ueber der Haelfte des Kurses ist ein Fehler der Quelle
        val tr = h.gesamtrendite(k, listOf(k[0].t to 3.0, k[5].t + 5 * tag to 3.0, k[3].t to 60.0, k[2].t to Double.NaN, k[2].t to -1.0))
        assertTrue(tr.all { it.close == 100.0 })
        // Der Ex-Tag darf um einige Stunden von der Kerze abweichen
        val versetzt = h.gesamtrendite(k, listOf(k[2].t - 3_600_000L to 1.0))
        assertEquals(101.0, versetzt[2].close, 1e-12)
        // Kurse ohne Wert fallen heraus
        assertEquals(6, h.gesamtrendite(k + Candle(start + 20 * tag, 0.0, 0.0, 0.0, 0.0), emptyList()).size)
    }

    @Test
    fun hebelAufGesamtrendite() {
        // Kurs unveraendert, am zehnten Tag 1 % Dividende: ohne Hebel +1 %, mit Hebel 2 +2 %
        val k = kerzen(List(31) { 100.0 })
        val tr = paare(h.gesamtrendite(k, listOf(k[10].t to 1.0)))
        val e = h.rechnen(tr, 2.0, ohneAlles())!!
        assertEquals(1.01, e.endOhne, 1e-12)
        assertEquals(1.02, e.endMit, 1e-12)
        // Ohne Dividende bliebe es bei 1
        val kurs = h.rechnen(paare(k), 2.0, ohneAlles())!!
        assertEquals(1.0, kurs.endOhne, 1e-12)
        assertEquals(1.0, kurs.endMit, 1e-12)
    }

    // ---- Wechselkurs

    @Test
    fun ohneUmrechnungAendertSichNichts() {
        val k = paare(kerzen((0 until 200).map { 100.0 * (1 + 0.004 * sin(it * 0.5) + 0.001 * it) }))
        val a = h.rechnen(k, 2.0, ohneAlles(2.0))!!
        val b = h.rechnen(k, 2.0, ohneAlles(2.0, fx = emptyList()))!!
        assertEquals(a.endMit, b.endMit, 0.0)
        // Ein gleichbleibender Kurs der Umrechnung ebenso
        val konstant = h.rechnen(k, 2.0, ohneAlles(2.0, fx = fxTage(List(200) { 1.08 })))!!
        assertEquals(a.endMit, konstant.endMit, 1e-12)
        assertEquals(a.endOhne, konstant.endOhne, 1e-12)
        assertEquals(a.rueckgangMit, konstant.rueckgangMit, 1e-12)
    }

    @Test
    fun wertverlaufMitTageskurs() {
        // Kurs 100, am ersten Tag 110, danach unveraendert; die Umrechnung steigt am Ende auf 1,2
        val kurse = listOf(100.0, 110.0) + List(29) { 110.0 }
        val fx = fxTage(List(21) { 1.0 } + List(10) { 1.2 })
        val e = h.rechnen(paare(kerzen(kurse)), 2.0, ohneAlles(fx = fx))!!
        // Produkt in der Handelswaehrung: 1 + 2 x 10 % = 1,2; dann mal 1,2. Ohne Hebel 1,1 mal 1,2.
        assertEquals(1.2 * 1.2, e.endMit, 1e-12)
        assertEquals(1.1 * 1.2, e.endOhne, 1e-12)
        // Der Verlauf kennt den Tageskurs: am Tag davor galt noch 1,0
        assertEquals(1.2, e.mit[20], 1e-12)
        assertEquals(1.0, e.mit[0], 0.0)
        // Gleiche Behandlung: Hebel 1 ohne Kosten ist der Verlauf ohne Hebel
        val eins = h.rechnen(paare(kerzen(kurse)), 1.0, ohneAlles(fx = fx))!!
        assertEquals(eins.endOhne, eins.endMit, 1e-12)
    }

    @Test
    fun fallenderWechselkursZaehltImRueckgang() {
        // Kurs unveraendert, die Umrechnung faellt vom elften Tag an um 20 %: beide Verlaeufe verlieren 20 % ab dem Hoch
        val fx = fxTage(List(11) { 1.0 } + List(20) { 0.8 })
        val e = h.rechnen(paare(kerzen(List(31) { 100.0 })), 2.0, ohneAlles(fx = fx))!!
        assertEquals(0.8, e.endMit, 1e-12)
        assertEquals(0.8, e.endOhne, 1e-12)
        assertEquals(0.2, e.rueckgangMit, 1e-12)
        assertEquals(0.2, e.rueckgangOhne, 1e-12)
        assertTrue(e.renditeMit < 0 && e.endMit < 1.0)
        // Totalverlust des Produkts bleibt null, egal wie der Wechselkurs steht
        val tot = h.rechnen(paare(kerzen(List(15) { 100.0 } + listOf(50.0) + List(15) { 60.0 })), 2.0, ohneAlles(fx = fxTage(List(31) { 1.0 + it * 0.1 })))!!
        assertEquals(0.0, tot.endMit, 0.0)
        assertEquals(start + 15 * tag + oeffnung, tot.totalverlustAm)
        // Schlimmster Tag gilt in der Handelswaehrung des Produkts
        assertEquals(0.5, tot.schlimmsterTag, 1e-12)
    }

    @Test
    fun umrechnungsreiheAusEuroKursen() {
        // Handel Dollar (1,25 je Euro, dann 1,00), Anzeige Euro: Ein Dollar ist 0,8 Euro, dann 1 Euro
        val usd = listOf(100L to 1.25, 110L to 1.0)
        val reihe = h.umrechnungsreihe(usd, null)
        assertEquals(listOf(100L to 0.8, 110L to 1.0), reihe)
        // Handel Euro, Anzeige Dollar: ein Euro ist 1,25 Dollar
        assertEquals(listOf(100L to 1.25, 110L to 1.0), h.umrechnungsreihe(null, usd))
        // Handel Dollar, Anzeige Franken (0,5 je Euro, spaeter 0,4): Kreuzkurs aus beiden Reihen, vorgefuellt
        val chf = listOf(105L to 0.5)
        val kreuz = h.umrechnungsreihe(usd, chf).toMap()
        assertEquals(setOf(100L, 105L, 110L), kreuz.keys)
        assertEquals(0.5 / 1.25, kreuz[105L]!!, 1e-12)
        assertEquals(0.5 / 1.0, kreuz[110L]!!, 1e-12)
        // Vor dem Beginn der Reihe gilt ihr erster Wert
        assertEquals(0.5 / 1.25, kreuz[100L]!!, 1e-12)
        assertTrue(h.umrechnungsreihe(null, null).isEmpty())
        // Annahmen.fxAm: letzter Wert bis zum Tag, davor der erste
        val a = HebelSimulator.Annahmen(umrechnung = reihe)
        assertEquals(0.8, a.fxAm(50), 0.0)
        assertEquals(0.8, a.fxAm(109), 0.0)
        assertEquals(1.0, a.fxAm(5_000), 0.0)
        assertEquals(1.0, HebelSimulator.Annahmen().fxAm(7), 0.0)
    }

    // ---- Zins der Handelswaehrung

    @Test
    fun zinsJeHandelswaehrungGehtInDieFinanzierungEin() {
        val flach = paare(kerzen(List(31) { 50.0 }))
        // Dollar-Produkt mit 3,6 % gegen Franken-Produkt mit 0,36 %: je Tag 3,6 % / 360 auf das Geliehene
        val dollar = h.rechnen(flach, 2.0, HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 3.6)))!!
        val franken = h.rechnen(flach, 2.0, HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 0.36)))!!
        assertEquals((1 - 0.0001).pow(30), dollar.endMit, 1e-12)
        assertEquals((1 - 0.00001).pow(30), franken.endMit, 1e-12)
        assertEquals(3.6, dollar.zinsMittel, 1e-12)
        // Krisen: Wo der Index einspringt, gilt sein Zins (Dollar), sonst der des Werts
        val index = (0 until 40).map { i -> Candle(PortfolioTools.CRASHES.first { it.key == "COVID" }.from - 5 * tag + i * tag, 100.0, 100.0, 100.0, 100.0) }
        val a = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 0.0))
        val aIndex = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 3.6))
        val covid = HebelSimulator.krisen(emptyList(), index, 2.0, a, aIndex).first { it.schluessel == "COVID" }
        assertTrue(covid.aus)
        assertTrue(covid.ergebnis.endMit < 1.0)
        assertEquals(3.6, covid.ergebnis.zinsMittel, 1e-12)
        // Ohne eigenen Zins fuer den Index gilt wie bisher der des Werts
        val gleich = HebelSimulator.krisen(emptyList(), index, 2.0, aIndex).first { it.schluessel == "COVID" }
        assertEquals(covid.ergebnis.endMit, gleich.ergebnis.endMit, 1e-12)
    }

    @Test
    fun krisenImWertMitEigenemZins() {
        val covid = PortfolioTools.CRASHES.first { it.key == "COVID" }
        val tage = (0 until 60).map { i -> Candle(covid.from - 10 * tag + i * tag, 100.0, 100.0, 100.0, 100.0) }
        val a = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 0.0))
        val aIndex = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 3.6))
        // Der Wert deckt das Fenster ab: eigene Reihe, Zins des Werts, kein Ausweichen auf den Index
        val k = HebelSimulator.krisen(tage, tage, 2.0, a, aIndex).first { it.schluessel == "COVID" }
        assertFalse(k.aus)
        assertEquals(0.0, k.ergebnis.zinsMittel, 1e-12)
        assertEquals(1.0, k.ergebnis.endMit, 1e-12)
    }

    // ---- Zusammen gegen die Referenz

    @Test
    fun gesamtrechnungGegenReferenz() {
        val n = 400
        val px = ArrayList<Double>()
        var kurs = 50.0
        for (i in 0 until n) { px += kurs; kurs *= 1.0 + 0.012 * sin(i * 0.7) + 0.0015 }
        val k = kerzen(px)
        // Dividende alle 60 Tage
        val div = (60 until n step 60).map { k[it].t to 0.4 }
        val tr = h.gesamtrendite(k, div)
        // Unabhaengig nachgerechnet: (Kurs + Dividende) / Vortag
        val erwartet = ArrayList<Double>()
        erwartet += px[0]
        for (i in 1 until n) erwartet += erwartet.last() * (px[i] + (if (i % 60 == 0) 0.4 else 0.0)) / px[i - 1]
        for (i in 0 until n) assertEquals("Tag $i", erwartet[i], tr[i].close, 1e-9 * erwartet[i])
        val fx = (0 until n).map { 1.0 / (1.05 + 0.1 * sin(it / 40.0)) }
        val zins = 2.4
        for (hebel in listOf(0.5, 1.0, 2.0, 3.0, 4.0)) {
            val e = h.rechnen(paare(tr), hebel, HebelSimulator.Annahmen(0.5, 0.75, listOf(0L to zins), umrechnung = fxTage(fx)))!!
            val soll = referenz(erwartet, fx, hebel, zins, 0.5, 0.75)
            assertEquals("Hebel $hebel", soll, e.endMit, 1e-9)
            assertEquals("ohne, Hebel $hebel", erwartet.last() / erwartet.first() * fx.last() / fx.first(), e.endOhne, 1e-9)
        }
        // Die Kurve ist dieselbe Rechnung, auch mit Umrechnung
        val a = HebelSimulator.Annahmen(0.5, 0.75, listOf(0L to zins), umrechnung = fxTage(fx))
        h.kurve(paare(tr), a).forEach { (hebel, r) -> assertEquals("Kurve $hebel", h.rechnen(paare(tr), hebel, a)!!.renditeMit, r, 1e-12) }
    }

    @Test
    fun zerlegungGehtMitUmrechnungAuf() {
        val px = (0 until 500).map { 100.0 * (1 + 0.004 * sin(it * 0.3) + 0.0012 * it) }
        val fx = fxTage((0 until 500).map { 0.9 + 0.1 * sin(it / 90.0) })
        val a = HebelSimulator.Annahmen(0.5, 0.75, listOf(0L to 3.0), umrechnung = fx)
        for (hebel in h.HEBEL) {
            val e = h.rechnen(paare(kerzen(px)), hebel, a)!!
            val z = e.zerlegung
            assertEquals(hebel * e.renditeOhne, z.naiv, 1e-12)
            assertEquals(z.tatsaechlich, z.naiv - z.pfad - z.finanzierung - z.kosten, 1e-9)
            assertEquals(e.renditeMit, z.tatsaechlich, 0.0)
        }
        // Hebel 1 ohne Aufschlag und Kosten: nichts geht ab, auch nicht durch den Wechselkurs
        val eins = h.rechnen(paare(kerzen(px)), 1.0, HebelSimulator.Annahmen(0.0, 0.0, listOf(0L to 3.0), umrechnung = fx))!!.zerlegung
        assertEquals(0.0, eins.pfad, 1e-12)
        assertEquals(0.0, eins.finanzierung, 1e-12)
        assertEquals(0.0, eins.kosten, 1e-12)
    }

    // ---- Texte

    @Test
    fun konstruktionStehtInBeidenSprachen() {
        assertEquals("Täglich neu gehebelt, mit Dividenden, Zins der Handelswährung, in € umgerechnet", HebelGrenzeTexte.text(true, "h.konstruktion.fx", listOf("€")))
        assertEquals("Reset daily, with dividends, interest of the trading currency, converted to €", HebelGrenzeTexte.text(false, "h.konstruktion.fx", listOf("€")))
        assertTrue(HebelGrenzeTexte.text(true, "h.konstruktion").endsWith("Handelswährung"))
        assertTrue(HebelGrenzeTexte.text(true, "h.konstruktion.ohneFx").contains("ohne Wechselkurs"))
        assertTrue(HebelGrenzeTexte.text(true, "h.hinweis").contains("Gesamtrendite"))
        assertTrue(HebelGrenzeTexte.text(false, "h.hinweis").contains("total return"))
        assertTrue(HebelGrenzeTexte.text(true, "h.hinweis").contains("Wechselkurs des jeweiligen Tages"))
        assertEquals("Hebel × Rendite (geometrisch)", HebelGrenzeTexte.text(true, "h.z.naiv"))
        assertEquals("Leverage × return (geometric)", HebelGrenzeTexte.text(false, "h.z.naiv"))
        assertTrue(HebelGrenzeTexte.text(true, "h.quelle.ezbkurs").startsWith("EZB") && HebelGrenzeTexte.text(false, "h.quelle.ezbkurs").startsWith("ECB"))
        assertTrue(HebelGrenzeTexte.schluessel(true).none { it == "h.annahmen.unter" })
        // Fussnote der Krisen: Der Satz zum Index kommt nur, wenn er gebraucht wird
        val ohne = HebelGrenzeTexte.text(true, "h.krisen.note", listOf("1.000 €", ""))
        val mit = HebelGrenzeTexte.text(true, "h.krisen.note", listOf("1.000 €", HebelGrenzeTexte.text(true, "h.krisen.noteIndex")))
        assertFalse(ohne.contains("noch nicht notiert"))
        assertTrue(mit.contains("noch nicht notiert"))
        assertTrue(ohne.contains("für alle Werte dieselben Zeiträume"))
        assertFalse(ohne.contains("Fed"))
        assertNull(Regex("\\{\\d}").find(ohne))
        val enOhne = HebelGrenzeTexte.text(false, "h.krisen.note", listOf("€1,000", ""))
        assertFalse(enOhne.contains("not yet listed"))
        assertTrue(enOhne.contains("the same periods for every holding"))
    }

    @Test
    fun ezbKursQuelle() {
        val q = h.ezbKurs("USD")
        assertEquals("ezb-kurs-USD", q.schluessel)
        assertTrue(q.adresse(1999).startsWith("https://data-api.ecb.europa.eu/") && q.adresse(1999).contains("D.USD.EUR.SP00.A") && q.adresse(1999).contains("startPeriod=1999-01-01"))
        assertTrue(HebelGrenzeTexte.text(true, q.text).isNotBlank() && HebelGrenzeTexte.text(false, q.text).isNotBlank())
        assertTrue(q.seite.startsWith("https://"))
        // Die EZB-Antwort (Kopf mit TIME_PERIOD und OBS_VALUE) laesst sich wie die Zinsreihen kuerzen und lesen
        val csv = "KEY,FREQ,CURRENCY,CURRENCY_DENOM,EXR_TYPE,EXR_SUFFIX,TIME_PERIOD,OBS_VALUE\nEXR.D.USD.EUR.SP00.A,D,USD,EUR,SP00,A,1999-01-04,1.1789\nEXR.D.USD.EUR.SP00.A,D,USD,EUR,SP00,A,1999-01-05,1.179\n"
        val r = h.zinsLesen(q.kuerzen(csv)!!)
        assertEquals(listOf(java.time.LocalDate.of(1999, 1, 4).toEpochDay() to 1.1789, java.time.LocalDate.of(1999, 1, 5).toEpochDay() to 1.179), r)
    }
}
