package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.FinderRueckblickMessung.Monat
import app.tryfolio.engine.FinderRueckblickMessung.Stichtag
import app.tryfolio.engine.FinderRueckblickMessung.Wert
import app.tryfolio.i18n.FinderRisikoTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.sqrt

// Fassung 0.80: Krisen, Schwankung und Streuung im Rueckblick des Aktienfinders, gerechnet mit kuenstlichen Reihen.
class Fassung080FinderRisikoTest {

    private fun t(d: String) = LocalDate.parse(d).toEpochDay()

    private fun tag(i: Int) = LocalDate.of(2012, 1, 31).plusMonths(i.toLong()).let { it.withDayOfMonth(it.lengthOfMonth()) }.toEpochDay()

    // Monate aus den Renditen je Reihe, Stichtage an den Monatsenden ab Januar 2012.
    private fun monate(top: List<Double>, msci: List<Double>, spx: List<Double>, umschlag: Double = 0.2): List<Monat> =
        top.indices.map { Monat(tag(it), top[it], top[it], msci[it], spx[it], 0.0, umschlag) }

    private fun reihe(vararg v: Double): List<Pair<Long, Double>> = v.mapIndexed { i, x -> tag(i) to x }

    // ------------------------------------------------------------ Einbrueche

    @Test fun einbruecheWerdenErkannt() {
        // Erster Einbruch ab 18 % vom Hoch 120, Rueckkehr erst bei 121, zweiter Einbruch bis zum Ende offen
        val r = reihe(100.0, 110.0, 120.0, 105.0, 98.0, 102.0, 119.0, 121.0, 130.0, 125.0, 100.0, 110.0)
        val f = FinderRisiko.einbrueche(r)
        assertEquals(2, f.size)
        assertEquals(Triple(tag(2), tag(4), tag(7)), Triple(f[0].hoch, f[0].tief, f[0].erholt))
        assertEquals(Triple(tag(8), tag(10), null), Triple(f[1].hoch, f[1].tief, f[1].erholt))
    }

    @Test fun kleinereRueckgaengeZaehlenNicht() {
        // 14,9 % vom Hoch reichen nicht, 15,1 % schon
        assertTrue(FinderRisiko.einbrueche(reihe(100.0, 90.0, 85.1, 95.0, 101.0)).isEmpty())
        assertEquals(1, FinderRisiko.einbrueche(reihe(100.0, 90.0, 84.9, 95.0, 101.0)).size)
        assertTrue(FinderRisiko.einbrueche(reihe(100.0)).isEmpty())
    }

    @Test fun zwischenhochBeendetEinbruchNicht() {
        // Erholung auf 110 liegt unter dem Hoch 120, danach tiefer: ein Einbruch mit dem Tief 80
        val f = FinderRisiko.einbrueche(reihe(100.0, 120.0, 95.0, 110.0, 80.0, 125.0))
        assertEquals(1, f.size)
        assertEquals(tag(4), f[0].tief)
        assertEquals(tag(5), f[0].erholt)
    }

    @Test fun phaseVerlustUndErholung() {
        val l = doubleArrayOf(1.0, 1.2, 1.0, 0.9, 1.1, 1.25)
        val p = FinderRisiko.phase(l, 0, 4)
        assertEquals(0.25, p.verlust, 1e-9)
        assertEquals(2, p.erholung)
        // Nie wieder erreicht
        assertNull(FinderRisiko.phase(doubleArrayOf(1.0, 1.2, 0.9, 1.0), 0, 3).erholung)
        // Ohne Rueckgang kein Verlust
        val s = FinderRisiko.phase(doubleArrayOf(1.0, 1.1, 1.2), 0, 2)
        assertEquals(0.0, s.verlust, 0.0)
        assertEquals(0, s.erholung)
    }

    @Test fun krisenMitMonatsenden() {
        val spx = listOf(0.1, 0.1, -0.1, -0.1, -0.1, 0.2, 0.2, 0.2, 0.05, 0.05, 0.05, 0.05)
        val top = listOf(0.1, 0.1, -0.05, -0.05, -0.05, 0.1, 0.1, 0.1, 0.05, 0.05, 0.05, 0.05)
        val msci = List(12) { 0.01 }
        val k = FinderRisiko.krisen(monate(top, msci, spx))
        assertEquals(1, k.size)
        val x = k[0]
        assertEquals(1.0 - 1.1 * 1.1 * 0.9 * 0.9 * 0.9 / (1.1 * 1.1), x.spx!!.verlust, 1e-9)
        assertEquals(2, x.spx!!.erholung)
        assertEquals(1.0 - (1.0 - 0.05).pow(3), x.top20.verlust, 1e-9)
        assertEquals(2, x.top20.erholung)
        // Der MSCI World steigt durchgehend
        assertEquals(0.0, x.msci!!.verlust, 0.0)
        assertEquals(0, x.msci!!.erholung)
        assertEquals(FinderRueckblick.datum(tag(2)), x.hoch)
        assertEquals(FinderRueckblick.datum(tag(5)), x.tief)
    }

    @Test fun krisenAusTageskursen() {
        // Hoch und Tief stammen aus den Tageskursen, Punkte nach dem letzten Monat zaehlen nicht
        val m = monate(List(12) { 0.0 }, List(12) { 0.0 }, listOf(0.0, 0.0, 0.1, -0.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))
        val tag = listOf(
            t("2012-01-31") to 100.0, t("2012-03-15") to 120.0, t("2012-05-10") to 95.0, t("2012-08-01") to 125.0,
            t("2030-01-01") to 10.0,
        )
        val k = FinderRisiko.krisen(m, tag)
        assertEquals(1, k.size)
        assertEquals("2012-03-15", k[0].hoch)
        assertEquals("2012-05-10", k[0].tief)
        // Ohne Einbruch (Reihe flach) keine Krise
        assertTrue(FinderRisiko.krisen(monate(List(12) { 0.0 }, List(12) { 0.0 }, List(12) { 0.01 })).isEmpty())
    }

    // ------------------------------------------------------------ Richtung

    @Test fun abwaertsUndAufwaertsanteil() {
        val spx = List(12) { if (it % 2 == 0) -0.02 else 0.04 }
        val top = List(12) { if (it % 2 == 0) -0.03 else 0.05 }
        val msci = List(12) { if (it % 2 == 0) -0.01 else 0.03 }
        val r = FinderRisiko.richtung(monate(top, msci, spx))!!
        assertEquals(6, r.monateAb)
        assertEquals(6, r.monateAuf)
        assertEquals(-0.03, r.top20.ab, 1e-12)
        assertEquals(0.04, r.spx.auf, 1e-12)
        assertEquals(1.5, r.abAnteil(r.top20)!!, 1e-9)
        assertEquals(0.5, r.abAnteil(r.msci)!!, 1e-9)
        assertEquals(1.25, r.aufAnteil(r.top20)!!, 1e-9)
        assertEquals(0.75, r.aufAnteil(r.msci)!!, 1e-9)
        assertEquals(1.0, r.abAnteil(r.spx)!!, 1e-9)
        // Zu kurz oder ohne fallende Monate
        assertNull(FinderRisiko.richtung(monate(top.take(6), msci.take(6), spx.take(6))))
        assertNull(FinderRisiko.richtung(monate(List(12) { 0.01 }, List(12) { 0.01 }, List(12) { 0.01 })))
    }

    // ------------------------------------------------------------ Schwankung

    @Test fun schwankungUndRueckgang() {
        val r = List(12) { if (it % 2 == 0) 0.1 else -0.1 }
        val k = FinderRisiko.kennzahl(r)
        assertEquals(sqrt(0.12 / 11) * sqrt(12.0), k.schwankung, 1e-9)
        // Die Stande fallen mit jedem Paar um 1 %, der tiefste liegt am Ende, das Hoch ist 1,1
        assertEquals(1.0 - 0.99.pow(6) / 1.1, k.rueckgang, 1e-9)
        assertEquals(0.99.pow(6) - 1.0, k.schlecht12, 1e-9)
        assertEquals(0.99.pow(6) - 1.0, k.rendite, 1e-9)
        assertEquals(k.rendite / k.schwankung, k.jeSchwankung, 1e-9)
        // Gleichmaessiger Anstieg: keine Schwankung, kein Rueckgang
        val s = FinderRisiko.kennzahl(List(12) { 0.01 })
        assertEquals(0.0, s.schwankung, 1e-12)
        assertEquals(0.0, s.rueckgang, 0.0)
        assertEquals(1.01.pow(12) - 1.0, s.schlecht12, 1e-9)
        assertEquals(0.0, s.jeSchwankung, 0.0)
    }

    @Test fun schlechtesteZwoelfMonateImVerlauf() {
        // Erstes Fenster +10 %, zweites Fenster (mit dem Einbruch im 13. Monat) -20 %
        val r = listOf(0.1) + List(11) { 0.0 } + listOf(-0.2)
        assertEquals(-0.2, FinderRisiko.kennzahl(r).schlecht12, 1e-9)
        // Unter zwoelf Monaten gibt es kein Fenster
        assertEquals(0.0, FinderRisiko.kennzahl(listOf(-0.5, 0.1)).schlecht12, 0.0)
        assertNull(FinderRisiko.schwankung(monate(List(11) { 0.0 }, List(11) { 0.0 }, List(11) { 0.0 })))
        assertEquals(12, FinderRisiko.schwankung(monate(List(12) { 0.0 }, List(12) { 0.0 }, List(12) { 0.0 }))!!.monate)
    }

    // ------------------------------------------------------------ Streuung

    private val gewichte = mapOf(Bereich.TREND to 1.0)

    // Ein Stichtag: die ersten 20 Werte haben viele Punkte, die uebrigen wenige. Je Wert (Symbol, Branche).
    private fun stichtag(i: Int, top: List<Pair<String, String>>, rest: List<Pair<String, String>>): Stichtag {
        val werte = top.map { (s, b) -> Wert(s, mapOf(Bereich.TREND to 90.0), mapOf(1 to 0.01), branche = b) } +
            rest.map { (s, b) -> Wert(s, mapOf(Bereich.TREND to 10.0), mapOf(1 to 0.01), branche = b) }
        return Stichtag(tag(i), werte, mapOf(1 to 0.01), mapOf(1 to 0.01), werte.size)
    }

    private fun symbole(p: String, von: Int, bis: Int) = (von..bis).map { "$p$it" }

    private fun streuungsStichtage(): List<Stichtag> {
        val f = (1..5).map { "f$it" to "D" }
        // Stichtag 1: s1..s20, 10 A, 5 B, 5 C
        val t1 = symbole("s", 1, 20).mapIndexed { i, s -> s to (if (i < 10) "A" else if (i < 15) "B" else "C") }
        // Stichtag 2: s6..s20 und n1..n5 (5 neue), 12 A, 8 B
        val t2 = (symbole("s", 6, 20) + symbole("n", 1, 5)).mapIndexed { i, s -> s to (if (i < 12) "A" else "B") }
        // Stichtag 3: s11..s20 und m1..m10 (10 neue), 10 B, 5 A, 5 C
        val t3 = (symbole("s", 11, 20) + symbole("m", 1, 10)).mapIndexed { i, s -> s to (if (i < 10) "B" else if (i < 15) "A" else "C") }
        return listOf(stichtag(0, t1, f), stichtag(1, t2, f), stichtag(2, t3, f))
    }

    @Test fun branchenAnteilUndAustausch() {
        val st = streuungsStichtage()
        val m = FinderRueckblickMessung.monate(st, gewichte)
        assertEquals(3, m.size)
        val s = FinderRisiko.streuung(st, gewichte, m)!!
        assertEquals(3, s.stichtage)
        assertEquals((3 + 2 + 3) / 3.0, s.branchen, 1e-9)
        assertEquals((0.5 + 0.6 + 0.5) / 3, s.anteil, 1e-9)
        assertEquals(0.6, s.anteilMax, 1e-9)
        assertEquals("A", s.vorn)
        assertEquals(2.0 / 3, s.vornAnteil, 1e-9)
        // Alle bewerteten Werte (mit den fuenf Werten der Branche D)
        assertEquals((4 + 3 + 4) / 3.0, s.spxBranchen, 1e-9)
        assertEquals((0.4 + 0.48 + 0.4) / 3, s.spxAnteil, 1e-9)
        assertEquals(0.48, s.spxAnteilMax, 1e-9)
        assertEquals("A", s.spxVorn)
        // Austausch ohne den ersten Monat: 5 von 20 und 10 von 20 neu
        assertEquals((0.25 + 0.5) / 2, s.austausch, 1e-9)
        assertEquals(1.0, s.bekannt, 1e-9)
    }

    @Test fun unbekannteBranchenZaehlenNicht() {
        assertFalse(FinderRisiko.bekannt(""))
        assertFalse(FinderRisiko.bekannt("?ABC"))
        assertTrue(FinderRisiko.bekannt("SOFTWARE"))
        // Nur vier Werte mit Branche: der Stichtag zaehlt nicht, ohne weitere gibt es keine Streuung
        val top = symbole("s", 1, 20).mapIndexed { i, s -> s to (if (i < 4) "A" else "?$s") }
        val st = listOf(stichtag(0, top, emptyList()))
        assertNull(FinderRisiko.streuung(st, gewichte, FinderRueckblickMessung.monate(st, gewichte)))
        // Mit fuenf bekannten schon, und der Anteil der bekannten steht in der Datei
        val top5 = symbole("s", 1, 20).mapIndexed { i, s -> s to (if (i < 5) "A" else "?$s") }
        val st5 = listOf(stichtag(0, top5, emptyList()))
        val s = FinderRisiko.streuung(st5, gewichte, FinderRueckblickMessung.monate(st5, gewichte))!!
        assertEquals(0.25, s.bekannt, 1e-9)
        assertEquals(1.0, s.branchen, 1e-9)
        assertEquals(1.0, s.anteil, 1e-9)
    }

    // ------------------------------------------------------------ Datei

    @Test fun berechnenBraucht12Monate() {
        val kurz = monate(List(11) { 0.0 }, List(11) { 0.0 }, List(11) { 0.0 })
        assertNull(FinderRisiko.berechnen(emptyList(), gewichte, kurz))
        val lang = monate(List(12) { 0.01 }, List(12) { 0.01 }, List(12) { if (it % 2 == 0) -0.02 else 0.04 })
        val b = FinderRisiko.berechnen(emptyList(), gewichte, lang)!!
        assertNotNull(b.schwankung)
        assertNotNull(b.richtung)
        // Ohne Stichtage keine Streuung
        assertNull(b.streuung)
        assertFalse(b.leer)
    }

    @Test fun leserFuerAlteUndNeueDateien() {
        // Aeltere Datei ohne Block
        val alt = FinderRueckblickMessung.lesen("""{"stand":"2026-01-01","von":"2012-01-31","bis":"2025-01-31","stichtage":3}""")!!
        assertNull(alt.risiko)
        assertEquals(3, alt.stichtage)
        // Block mit fehlenden Feldern bekommt Vorgaben
        val teil = FinderRueckblickMessung.lesen("""{"stichtage":3,"risiko":{"krisen":[{"hoch":"2020-02-19"}]}}""")!!
        assertEquals(1, teil.risiko!!.krisen.size)
        assertEquals("2020-02-19", teil.risiko!!.krisen[0].hoch)
        assertEquals(0.0, teil.risiko!!.krisen[0].top20.verlust, 0.0)
        assertNull(teil.risiko!!.krisen[0].top20.erholung)
        assertNull(teil.risiko!!.schwankung)
        // Unbekannte Felder stoeren nicht, Schreiben und Lesen ergibt dasselbe
        val spx = List(12) { if (it % 2 == 0) -0.02 else 0.04 }
        val block = FinderRisiko.berechnen(emptyList(), gewichte, monate(List(12) { 0.01 }, List(12) { 0.01 }, spx))!!
        val neu = FinderRueckblickMessung.Datei(stand = "2026-11-14", stichtage = 12, risiko = block)
        val zurueck = FinderRueckblickMessung.lesen(FinderRueckblickMessung.schreiben(neu))!!
        assertEquals(block, zurueck.risiko)
        // Datei ohne Risiko schreibt null und bleibt lesbar
        assertNull(FinderRueckblickMessung.lesen(FinderRueckblickMessung.schreiben(FinderRueckblickMessung.Datei(stichtage = 5)))!!.risiko)
    }

    @Test fun mitgelieferteDateiBleibtLesbar() {
        val datei = listOf("src/main/assets/indikatoren/finder_rueckblick.json", "../app/src/main/assets/indikatoren/finder_rueckblick.json")
            .map { java.io.File(it) }.first { it.exists() }
        val d = FinderRueckblickMessung.lesen(datei.readText(Charsets.UTF_8))!!
        assertTrue(d.stichtage > 0)
        // Hat die Datei den Block, sind die Werte stimmig
        d.risiko?.let { r ->
            // Die Werte der Indizes stehen nicht in der Datei, die App rechnet sie aus den Kursreihen
            r.krisen.forEach { k -> assertTrue(k.hoch < k.tief); assertTrue(k.top20.verlust > 0); assertNull(k.spx); assertNull(k.msci) }
            r.schwankung?.let { s -> assertTrue(s.spx.schwankung > 0 && s.top20.schwankung > 0) }
            r.streuung?.let { s -> assertTrue(s.branchen >= 1 && s.anteil in 0.0..1.0 && s.austausch in 0.0..1.0) }
        }
    }

    // ------------------------------------------------------------ Texte

    @Test fun texteInBeidenSprachen() {
        assertEquals(FinderRisikoTexte.schluessel(true), FinderRisikoTexte.schluessel(false))
        for (k in FinderRisikoTexte.schluessel(true)) for (d in listOf(true, false)) {
            val text = FinderRisikoTexte.text(d, k, listOf("1", "2", "3", "4"))
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", "…", ";", "▲", "▼").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
    }
}
