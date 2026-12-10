package app.tryfolio.engine

import app.tryfolio.engine.Entnahmeplan.Einkunft
import app.tryfolio.engine.Entnahmeplan.Folge
import app.tryfolio.engine.Entnahmeplan.NormalParameter
import app.tryfolio.engine.Entnahmeplan.Plan
import app.tryfolio.engine.Entnahmeplan.Regel
import app.tryfolio.engine.Entnahmeplan.Steuer
import app.tryfolio.engine.Entnahmeplan.Verfahren
import app.tryfolio.i18n.EntnahmeTexte
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Ausbau Entnahmeplaner (Wellen 1 bis 3): Zielquote, Flexibel 75/100, Gompertz-Lebensdauer, Strategievergleich,
// Einkuenfte im Ruhestand, Renditeabschlag, Bootstrap/Normalverteilung, Vorabpauschale, Kirchensteuer, Ausgabenrueckgang.
class Fassung084EntnahmeplanTest {

    private val e = Entnahmeplan

    private fun folge(vararg aktien: Double, sicher: Double = 0.0, inflation: Double = 0.0) =
        Folge(aktien, DoubleArray(aktien.size) { sicher }, DoubleArray(aktien.size) { inflation })

    private fun reihe(n: Int, aktien: (Int) -> Double = { 0.05 }, sicher: (Int) -> Double = { 0.01 }, inflation: Double = 0.02) =
        Entnahmeplan.Reihe(
            "TEST",
            IntArray(n) { 1900 + it },
            DoubleArray(n) { aktien(it) },
            DoubleArray(n) { sicher(it) },
            DoubleArray(n) { inflation },
        )

    // ------------------------------------------------------------ Welle 1

    @Test fun waehlbareZielquoteIstMonoton() {
        val r = reihe(90, aktien = { if (it % 9 == 0) -0.35 else 0.08 })
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.8, 0.002)
        val entnahmen = Entnahmeplan.ZIELQUOTEN.map { q -> e.hoechsteEntnahme(r, p, q)!! }
        // Hoehere Zielquote verlangt niedrigere oder gleiche Entnahme
        for (i in 0 until entnahmen.size - 1) {
            assertTrue("Quote ${Entnahmeplan.ZIELQUOTEN[i]} vs ${Entnahmeplan.ZIELQUOTEN[i + 1]}", entnahmen[i] >= entnahmen[i + 1] - 1e-6)
        }
        assertTrue(entnahmen.first() > entnahmen.last())
        // Zielvermoegen steigt mit der Zielquote
        val z70 = e.zielvermoegen(r, p, 0.70)!!
        val z95 = e.zielvermoegen(r, p, 0.95)!!
        assertTrue(z95 >= z70)
        // Freiheit uebernimmt die gewaehlte Zielquote
        val f80 = e.freiheit(r, 50_000.0, 50_000.0, 1_500.0, p, anteil = 0.80)!!
        val f95 = e.freiheit(r, 50_000.0, 50_000.0, 1_500.0, p, anteil = 0.95)!!
        assertTrue(f95.ziel >= f80.ziel)
    }

    @Test fun endvermoegenPerzentileUndStarrGegenFlexibel() {
        val r = reihe(90, aktien = { if (it % 8 == 0) -0.30 else 0.07 })
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.7, 0.002)
        val erg = e.historisch(r, p)!!
        assertTrue(erg.p25[30] <= erg.p50[30] + 1e-9)
        assertTrue(erg.p50[30] <= erg.p75[30] + 1e-9)
        // Flexibel (75 bis 100 %) erlaubt mindestens so viel Anfangsentnahme wie starr
        val sf = e.starrGegenFlexibel(r, p, 0.90)!!
        assertTrue(sf.flexibel >= sf.starr)
        assertTrue(sf.unterschiedAnteil >= 0.0)
        assertTrue(sf.flexibelMin <= sf.flexibel + 1e-6)
        assertTrue(sf.flexibelMin >= 0.0)
    }

    // ------------------------------------------------------------ Welle 2

    @Test fun lebensdauerGompertzKalibriertAufDestatisE65() {
        assertEquals(Lebensdauer.E65_MAENNER, Lebensdauer.restLebenserwartung(65, Lebensdauer.Geschlecht.MAENNER), 0.05)
        assertEquals(Lebensdauer.E65_FRAUEN, Lebensdauer.restLebenserwartung(65, Lebensdauer.Geschlecht.FRAUEN), 0.05)
        assertEquals(Lebensdauer.E65_GEMISCHT, Lebensdauer.restLebenserwartung(65, Lebensdauer.Geschlecht.GEMISCHT), 0.05)
        // Frauen haben hoehere Ueberlebenswahrscheinlichkeit als Maenner
        val sMann = Lebensdauer.ueberleben(65, 90, Lebensdauer.Geschlecht.MAENNER)
        val sFrau = Lebensdauer.ueberleben(65, 90, Lebensdauer.Geschlecht.FRAUEN)
        assertTrue(sMann in 0.05..0.50)
        assertTrue(sFrau > sMann)
        // Monoton fallend mit Zielalter
        assertEquals(1.0, Lebensdauer.ueberleben(65, 65, Lebensdauer.Geschlecht.GEMISCHT), 1e-12)
        assertTrue(Lebensdauer.ueberleben(65, 80, Lebensdauer.Geschlecht.GEMISCHT) > Lebensdauer.ueberleben(65, 95, Lebensdauer.Geschlecht.GEMISCHT))
        // Summe der jaehrlichen Sterbewahrscheinlichkeiten + Ueberleben am Ende = 1
        val n = 30
        val summeTod = (0 until n).sumOf { Lebensdauer.sterbewahrscheinlichkeitImJahr(65, it, Lebensdauer.Geschlecht.GEMISCHT) }
        val ueberlebt = Lebensdauer.ueberleben(65, 65 + n, Lebensdauer.Geschlecht.GEMISCHT)
        assertEquals(1.0, summeTod + ueberlebt, 1e-9)
    }

    @Test fun sterbegewichteteQuoteUndReichtJeJahr() {
        val r = reihe(80, aktien = { if (it == 20) -0.5 else 0.0 }, sicher = { 0.0 }, inflation = 0.0)
        val erg = e.historisch(r, Plan(100.0, 5.0, 25, 1.0, 0.0))!!
        assertEquals(25, erg.reichtJeJahr.size)
        for (k in 0 until 24) {
            assertTrue(erg.reichtJeJahr[k] >= erg.reichtJeJahr[k + 1] - 1e-12)
        }
        assertEquals(erg.anteil, erg.reichtJeJahr.last(), 1e-12)
        val gew = Lebensdauer.sterbegewichteteQuote(erg.reichtJeJahr, 65, Lebensdauer.Geschlecht.GEMISCHT)
        assertTrue(gew >= erg.anteil - 1e-9)
        assertTrue(gew <= 1.0)
        // Randfaelle
        assertEquals(1.0, Lebensdauer.sterbegewichteteQuote(DoubleArray(30) { 1.0 }, 65, Lebensdauer.Geschlecht.MAENNER), 1e-9)
        assertEquals(0.0, Lebensdauer.sterbegewichteteQuote(DoubleArray(30) { 0.0 }, 65, Lebensdauer.Geschlecht.FRAUEN), 1e-9)
        assertEquals(0.0, Lebensdauer.sterbegewichteteQuote(DoubleArray(0), 65, Lebensdauer.Geschlecht.GEMISCHT), 0.0)
    }

    @Test fun strategieVergleichLiefertAlleFuenfRegeln() {
        val r = reihe(90, aktien = { if (it % 10 == 0) -0.25 else 0.07 })
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.7, 0.002, zins = e.mittlereRendite(r, 0.7, 0.002))
        val v = e.strategieVergleich(r, p, 0.90)
        assertEquals(listOf("FEST", "PROZENT", "LEITPLANKEN", "RESTLAUFZEIT", "FLEXIBEL"), v.map { it.kennung })
        v.forEach { ein ->
            assertTrue(ein.kennung, ein.hoechsteEntnahme > 0.0)
            assertTrue(ein.kennung, ein.niedrigsteEntnahme >= 0.0)
            assertTrue(ein.kennung, ein.restMitte >= 0.0)
        }
    }

    @Test fun einkuenfteImRuhestandEntlastenDepot() {
        // 100 Euro Vermoegen, 10 Euro Bedarf, 0 % Rendite, 15 Jahre: ohne Rente leer im 10. Jahr
        val f = folge(*DoubleArray(15), inflation = 0.05)
        val ohne = e.lauf(Plan(100.0, 10.0, 15, 1.0, 0.0, startAlter = 65), f)
        assertEquals(10, ohne.leerIm)
        // Mit 5 Euro Rente ab Alter 65 (inflationsangepasst): nur 5 Euro aus Depot -> reicht volle 15 Jahre (Rest 25)
        val mitRente = e.lauf(
            Plan(100.0, 10.0, 15, 1.0, 0.0, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 5.0, 65, true))),
            f,
        )
        assertNull(mitRente.leerIm)
        assertEquals(25.0, mitRente.vermoegen[15], 1e-6)
        assertEquals(10.0, mitRente.entnahmen[0], 1e-6)
        // Spaeterer Beginn (ab Alter 70): erst ab Jahr 5 wirksam -> weniger Endvermoegen als ab 65
        val spaet = e.lauf(
            Plan(100.0, 10.0, 15, 1.0, 0.0, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 5.0, 70, true))),
            f,
        )
        assertTrue(spaet.vermoegen[15] < mitRente.vermoegen[15])
        // Ohne Inflationsanpassung bei 5 % Inflation: reale Rente schrumpft, Endvermoegen ist kleiner
        val nominal = e.lauf(
            Plan(100.0, 10.0, 15, 1.0, 0.0, startAlter = 65, einkuenfte = listOf(Einkunft("Miete", 5.0, 65, false))),
            f,
        )
        assertTrue(nominal.vermoegen[15] < mitRente.vermoegen[15])
    }

    // [RM-27] Prozentregel mit Rente: die Quote gilt nur fuer das Depot, die Rente kommt obendrauf
    @Test fun prozentregelQuoteGiltNurFuerDasDepot() {
        val f = folge(0.0, 0.0)
        // 100 Euro, 10 Bedarf, 4 Rente ab Start: Depotquote 6 %. Vorher wurde die Gesamtausgabe skaliert (10, 9,4 gesamt; Depot 6, 5,4).
        val l = e.lauf(Plan(100.0, 10.0, 2, 1.0, 0.0, Regel.PROZENT, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 4.0, 65, true))), f)
        assertArrayEquals(doubleArrayOf(10.0, 9.64), l.entnahmen, 1e-9)
        assertArrayEquals(doubleArrayOf(100.0, 94.0, 88.36), l.vermoegen, 1e-9)
        // Rente erst ab Alter 66: im ersten Jahr 10 aus dem Depot (Quote 10 %), danach 9 aus dem Depot und 4 Rente obendrauf
        val spaet = e.lauf(Plan(100.0, 10.0, 2, 1.0, 0.0, Regel.PROZENT, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 4.0, 66, true))), f)
        assertArrayEquals(doubleArrayOf(10.0, 13.0), spaet.entnahmen, 1e-9)
        assertArrayEquals(doubleArrayOf(100.0, 90.0, 81.0), spaet.vermoegen, 1e-9)
        // Rente ueber dem Bedarf: Depot bleibt unberuehrt
        val viel = e.lauf(Plan(100.0, 10.0, 2, 1.0, 0.0, Regel.PROZENT, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 12.0, 65, true))), f)
        assertArrayEquals(doubleArrayOf(100.0, 100.0, 100.0), viel.vermoegen, 1e-9)
        assertArrayEquals(doubleArrayOf(12.0, 12.0), viel.entnahmen, 1e-9)
    }

    @Test fun renditeAbschlagSenktWachstumUndHoechsteEntnahme() {
        val f = folge(0.08, 0.08, 0.08, 0.08, 0.08)
        val ohne = e.lauf(Plan(100.0, 5.0, 5, 1.0, 0.0), f)
        val mit = e.lauf(Plan(100.0, 5.0, 5, 1.0, 0.0, renditeAbschlag = 0.02), f)
        assertTrue(mit.vermoegen[5] < ohne.vermoegen[5])
        val r = reihe(80, aktien = { 0.06 })
        assertTrue(e.mittlereRendite(r, 1.0, 0.0, 0.02) < e.mittlereRendite(r, 1.0, 0.0, 0.0))
        assertTrue(
            e.hoechsteEntnahme(r, Plan(100.0, 4.0, 30, 1.0, 0.0, renditeAbschlag = 0.02), 0.95)!! <
                e.hoechsteEntnahme(r, Plan(100.0, 4.0, 30, 1.0, 0.0), 0.95)!!,
        )
    }

    // ------------------------------------------------------------ Welle 3

    @Test fun bootstrapUndNormalverteilungOhneFremddaten() {
        val r = reihe(90, aktien = { if (it % 7 == 0) -0.25 else 0.08 })
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.7, 0.002)
        // Bootstrap fuer alle Blocklaengen 1, 5, 10 deterministisch
        for (block in Entnahmeplan.BOOTSTRAP_BLOECKE) {
            val a = e.bootstrap(r, p, verlaeufe = 200, block = block)!!
            val b = e.bootstrap(r, p, verlaeufe = 200, block = block)!!
            assertEquals(200, a.faelle)
            assertEquals(a.reicht, b.reicht)
            assertEquals(30, a.reichtJeJahr.size)
        }
        // Normalverteilung laeuft komplett ohne historische Reihe
        val param = NormalParameter(aktienRendite = 0.055, aktienStreuung = 0.16, sicherRendite = 0.01, sicherStreuung = 0.06, korrelation = 0.1)
        val n1 = e.normalverteilung(p, param, verlaeufe = 300)!!
        val n2 = e.normalverteilung(p, param, verlaeufe = 300)!!
        assertEquals(300, n1.faelle)
        assertEquals(n1.reicht, n2.reicht)
        assertTrue(n1.anteil in 0.0..1.0)
        // Parameter aus Reihe schaetzen
        val geschaetzt = e.normalParameterAusReihe(r)
        assertTrue(geschaetzt.aktienStreuung > 0.0)
        // Verfahren im Vergleich
        val vv = e.verfahrenVergleich(r, p, block = 5, normalParam = param, verlaeufe = 200)
        assertNotNull(vv.historisch)
        assertNotNull(vv.bootstrap)
        assertNotNull(vv.normalverteilung)
        // Ohne Reihe bleibt Normalverteilung verfuegbar
        val vvOhne = e.verfahrenVergleich(null, p, normalParam = param, verlaeufe = 200)
        assertNull(vvOhne.historisch)
        assertNull(vvOhne.bootstrap)
        assertNotNull(vvOhne.normalverteilung)
    }

    @Test fun kirchensteuerUndVorabpauschale() {
        val st0 = Steuer(0.26375, 0.30, 1_000.0, 0.50, kirchensteuer = 0.0)
        val st8 = st0.copy(kirchensteuer = 0.08)
        val st9 = st0.copy(kirchensteuer = 0.09)
        assertEquals(0.26375, st0.gesamtSatz, 1e-9)
        assertEquals(0.278186, st8.gesamtSatz, 1e-4)
        assertEquals(0.279951, st9.gesamtSatz, 1e-4)
        assertTrue(st9.gesamtSatz > st8.gesamtSatz && st8.gesamtSatz > st0.gesamtSatz)

        val f = folge(0.08, 0.08, 0.08, 0.08, 0.08, inflation = 0.02)
        val l0 = e.lauf(Plan(500_000.0, 20_000.0, 5, 1.0, 0.0, steuer = st0), f)
        val l9 = e.lauf(Plan(500_000.0, 20_000.0, 5, 1.0, 0.0, steuer = st9), f)
        assertTrue(l9.steuern > l0.steuern)

        // Vorabpauschale bei positivem Basiszins und Gewinn: hoehere laufende Steuer als ohne
        val stVorab = Steuer(0.26375, 0.30, 0.0, 0.0, vorabpauschale = true, basiszins = 0.032)
        val stOhneVorab = stVorab.copy(vorabpauschale = false)
        val lVorab = e.lauf(Plan(500_000.0, 0.0, 5, 1.0, 0.0, steuer = stVorab), f)
        val lOhneVorab = e.lauf(Plan(500_000.0, 0.0, 5, 1.0, 0.0, steuer = stOhneVorab), f)
        assertEquals(0.0, lOhneVorab.steuern, 1e-9)
        assertTrue(lVorab.steuern > 0.0)
        assertTrue(lVorab.vermoegen[5] < lOhneVorab.vermoegen[5])

        // Im Verlustjahr faellt keine Vorabpauschale an
        val lVerlust = e.lauf(Plan(500_000.0, 0.0, 3, 1.0, 0.0, steuer = stVorab), folge(-0.10, -0.10, -0.10, inflation = 0.0))
        assertEquals(0.0, lVerlust.steuern, 1e-9)
    }

    @Test fun ausgabenRueckgangImAlter() {
        val f = folge(*DoubleArray(10))
        val p = Plan(200.0, 10.0, 10, 1.0, 0.0, ausgabenRueckgang = 0.02)
        val l = e.lauf(p, f)
        assertEquals(10.0, l.entnahmen[0], 1e-9)
        assertEquals(10.0 * 0.98.pow(5), l.entnahmen[5], 1e-9)
        assertEquals(10.0 * 0.98.pow(9), l.entnahmen[9], 1e-9)
        val ohne = e.lauf(p.copy(ausgabenRueckgang = 0.0), f)
        assertTrue(l.vermoegen[10] > ohne.vermoegen[10])
    }

    @Test fun neueTexteVollstaendigUndRegelkonform() {
        assertEquals(EntnahmeTexte.schluessel(true), EntnahmeTexte.schluessel(false))
        assertTrue(EntnahmeTexte.text(true, "hinweis.grenzen").contains("Keine Anlageberatung"))
        assertTrue(EntnahmeTexte.text(false, "hinweis.grenzen").contains("Not investment advice"))
        Verfahren.entries.forEach { v ->
            assertTrue(EntnahmeTexte.text(true, "verfahren." + v.name).isNotBlank())
            assertTrue(EntnahmeTexte.text(false, "verfahren." + v.name).isNotBlank())
        }
        Lebensdauer.Geschlecht.entries.forEach { g ->
            assertTrue(EntnahmeTexte.text(true, "alter." + g.name).isNotBlank())
            assertTrue(EntnahmeTexte.text(false, "alter." + g.name).isNotBlank())
        }
        for (deutsch in listOf(true, false)) {
            EntnahmeTexte.schluessel(deutsch).forEach { schluessel ->
                val txt = EntnahmeTexte.text(deutsch, schluessel)
                assertFalse(schluessel, txt.contains('—') || txt.contains('–') || txt.contains('…') || txt.contains(';') || txt.contains("..."))
            }
        }
    }
}
