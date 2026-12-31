package app.tryfolio.engine

import app.tryfolio.engine.GlobusGesamt.Art
import app.tryfolio.engine.GlobusGesamt.Bereich
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [Globe overall picture 0.73] Areas, thresholds, minimum number of areas and ranking with fixed sample data
class GlobusGesamtTest {
    private class Land(
        val code: String, val kopf: Double? = null, val wachstum: Double? = null, val inflation: Double? = null, val schulden: Double? = null,
        val saldo: Double? = null, val arbeitslos: Double? = null, val leistung: Double? = null,
    )

    // Growth stands for 2024 to 2028, everything else for 2026
    private fun sentenceOrRate(vararg laender: Land): Imf.Datensatz {
        val werte = HashMap<String, HashMap<String, Map<Int, Double>>>()
        fun singleOf(kennung: String, code: String, v: Double?) { if (v != null) werte.getOrPut(kennung) { HashMap() }[code] = mapOf(2026 to v) }
        for (l in laender) {
            singleOf(Imf.BIP_KOPF_KKP, l.code, l.kopf)
            l.wachstum?.let { w -> werte.getOrPut(Imf.WACHSTUM) { HashMap() }[l.code] = (2024..2028).associateWith { w } }
            singleOf(Imf.INFLATION, l.code, l.inflation)
            singleOf(Imf.SCHULDEN, l.code, l.schulden)
            singleOf(Imf.HAUSHALT, l.code, l.saldo)
            singleOf(Imf.ARBEITSLOS, l.code, l.arbeitslos)
            singleOf(Imf.LEISTUNG, l.code, l.leistung)
        }
        return Imf.Datensatz(0L, werte, 3)
    }

    private fun pointsOf(l: Land, b: Bereich, zusatz: GlobusGesamt.Zusatz? = null): Double? =
        GlobusGesamt.countryCategories(sentenceOrRate(l), l.code, 2026, zusatz).firstOrNull { it.bereich == b }?.punkte

    private fun safely(konflikt: Int = 0, eu: Int = 0, us: Int = 0, reise: Int = 0) =
        GlobusGesamt.Zusatz(sicherheit = GlobusGesamt.Sicherheit(konflikt, eu, us, reise))

    @Test
    fun nullWithoutNumbers() {
        assertNull(GlobusGesamt.calculateIt(sentenceOrRate(), "DEU", 2026))
        assertNull(GlobusGesamt.calculateIt(sentenceOrRate(Land("DEU")), "DEU", 2026, safely()))
    }

    @Test
    fun prosperityThresholds() {
        assertEquals(0.0, pointsOf(Land("X", kopf = 1500.0), Bereich.WOHLSTAND)!!, 1e-9)
        assertEquals(100.0, pointsOf(Land("X", kopf = 100000.0), Bereich.WOHLSTAND)!!, 1e-9)
        // logarithmic middle
        assertEquals(50.0, pointsOf(Land("X", kopf = Math.sqrt(1500.0 * 100000.0)), Bereich.WOHLSTAND)!!, 1e-6)
        // Mean with life expectancy: 55 years 0, 85 years 100
        val leben = GlobusGesamt.Zusatz(lebenserwartung = 85.0)
        assertEquals(50.0, pointsOf(Land("X", kopf = 1500.0), Bereich.WOHLSTAND, leben)!!, 1e-9)
        assertEquals(0.0, pointsOf(Land("X"), Bereich.WOHLSTAND, GlobusGesamt.Zusatz(lebenserwartung = 55.0))!!, 1e-9)
        assertEquals(50.0, pointsOf(Land("X"), Bereich.WOHLSTAND, GlobusGesamt.Zusatz(lebenserwartung = 70.0))!!, 1e-9)
    }

    private fun growthIncluded(w: Double) = Land("X", wachstum = w, kopf = 4000.0)

    @Test
    fun growthThresholdsAndWindow() {
        assertEquals(0.0, pointsOf(growthIncluded(-2.0), Bereich.WACHSTUM)!!, 1e-9)
        assertEquals(100.0, pointsOf(growthIncluded(7.0), Bereich.WACHSTUM)!!, 1e-9)
        assertEquals(100.0, pointsOf(growthIncluded(20.0), Bereich.WACHSTUM)!!, 1e-9)
        assertEquals(50.0, pointsOf(growthIncluded(2.5), Bereich.WACHSTUM)!!, 1e-9)
        // Mean of the five years from jahr-2 to jahr+2
        val d = Imf.Datensatz(0L, mapOf(Imf.WACHSTUM to mapOf("X" to mapOf(2024 to 7.0, 2025 to 7.0, 2026 to -2.0, 2027 to -2.0, 2028 to 7.0, 2029 to -50.0))), 3)
        assertEquals((7.0 + 7.0 - 2.0 - 2.0 + 7.0) / 5, GlobusGesamt.countryCategories(d, "X", 2026).single().zutaten[0].wert, 1e-9)
        // fewer than three years: no area
        val knapp = Imf.Datensatz(0L, mapOf(Imf.WACHSTUM to mapOf("X" to mapOf(2025 to 3.0, 2026 to 3.0))), 3)
        assertTrue(GlobusGesamt.countryCategories(knapp, "X", 2026).isEmpty())
    }

    @Test
    fun stabilityThresholds() {
        fun st(l: Land) = pointsOf(l, Bereich.STABILITAET)
        // Inflation: distance to 2 %
        assertEquals(100.0, st(Land("X", inflation = 2.0, schulden = 30.0))!!, 1e-9)
        assertEquals(0.0, st(Land("X", inflation = 15.0, schulden = 150.0))!!, 1e-9)
        assertEquals(0.0, st(Land("X", inflation = -11.0, schulden = 150.0))!!, 1e-9)
        assertEquals(50.0, st(Land("X", inflation = 8.5, schulden = 90.0))!!, 1e-9)
        // Debt 30 % to 150 %, budget balance 0 to -8 %
        assertEquals(50.0, st(Land("X", schulden = 90.0, saldo = -4.0))!!, 1e-9)
        // per value
        assertEquals(100.0, st(Land("X", saldo = 0.0, arbeitslos = 3.0))!!, 1e-9)
        assertEquals(0.0, st(Land("X", saldo = -8.0, arbeitslos = 18.0))!!, 1e-9)
        assertEquals(50.0, st(Land("X", leistung = -5.0, arbeitslos = 10.5))!!, 1e-9)
        // only one value: no area
        assertNull(st(Land("X", inflation = 2.0, kopf = 1000.0)))
    }

    @Test
    fun governmentAverageFromThreeIndicators() {
        val l = Land("X", kopf = 10000.0, wachstum = 3.0)
        assertEquals(40.0, pointsOf(l, Bereich.REGIERUNG, GlobusGesamt.Zusatz(wgi = mapOf("PV" to 20.0, "GE" to 40.0, "RL" to 60.0)))!!, 1e-9)
        assertNull(pointsOf(l, Bereich.REGIERUNG, GlobusGesamt.Zusatz(wgi = mapOf("PV" to 20.0, "GE" to 40.0))))
    }

    @Test
    fun safetyDeductions() {
        fun si(z: GlobusGesamt.Zusatz) = pointsOf(Land("X", kopf = 10000.0, wachstum = 3.0), Bereich.SICHERHEIT, z)!!
        assertEquals(100.0, si(safely()), 1e-9)
        assertEquals(40.0, si(safely(konflikt = 2)), 1e-9)
        assertEquals(70.0, si(safely(konflikt = 1)), 1e-9)
        assertEquals(85.0, si(safely(eu = 2)), 1e-9)
        assertEquals(85.0, si(safely(us = 1)), 1e-9)
        assertEquals(70.0, si(safely(reise = 4)), 1e-9)
        assertEquals(85.0, si(safely(reise = 3)), 1e-9)
        assertEquals(95.0, si(safely(reise = 2)), 1e-9)
        assertEquals(100.0, si(safely(reise = 1)), 1e-9)
        // everything together does not fall below 0
        assertEquals(0.0, si(safely(konflikt = 2, eu = 1, us = 1, reise = 4)), 1e-9)
        // without loaded sources the area is missing
        assertNull(pointsOf(Land("X", kopf = 10000.0, wachstum = 3.0), Bereich.SICHERHEIT, GlobusGesamt.extrasOf(null, emptyMap(), null, null, null, null)))
        assertNotNull(pointsOf(Land("X", kopf = 10000.0, wachstum = 3.0), Bereich.SICHERHEIT, GlobusGesamt.extrasOf(null, emptyMap(), 0, 0, 0, null)))
    }

    @Test
    fun totalIsWeightedMissingAreasCountAtMostSeventy() {
        val d = sentenceOrRate(Land("X", kopf = 100000.0, wachstum = 7.0, schulden = 30.0, saldo = 0.0))
        // Prosperity 100, growth 100, stability 25 (war in the country caps, 0.90), security 40; governance missing: mean of the others 64
        val e = GlobusGesamt.calculateIt(d, "X", 2026, safely(konflikt = 2))!!
        assertEquals(4, e.bereiche.size)
        assertEquals((25 * 100 + 10 * 100 + 20 * 25 + 20 * 40 + 25 * 64) / 100.0, e.punkte, 1e-9)
        // With a mean below 70 the mean itself applies: as converted to the available areas
        val schwach = GlobusGesamt.calculateIt(sentenceOrRate(Land("X", kopf = 1500.0, wachstum = -2.0, schulden = 150.0, saldo = -8.0)), "X", 2026, safely(konflikt = 2))!!
        assertEquals(800.0 / 75, schwach.punkte, 1e-9)
        // all five areas: weighted mean without filling
        val wgi = GlobusGesamt.Zusatz(lebenserwartung = 85.0, wgi = mapOf("PV" to 80.0, "GE" to 80.0, "RL" to 80.0), sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0))
        val voll = GlobusGesamt.calculateIt(sentenceOrRate(Land("X", kopf = 100000.0, wachstum = 7.0, schulden = 30.0, saldo = 0.0)), "X", 2026, wgi)!!
        assertEquals(5, voll.bereiche.size)
        assertEquals((25 * 100 + 10 * 100 + 20 * 100 + 25 * 80 + 20 * 100) / 100.0, voll.punkte, 1e-9)
        // only growth and security: two areas, no points
        assertNull(GlobusGesamt.calculateIt(sentenceOrRate(Land("X", wachstum = 5.0)), "X", 2026, safely()))
        // only governance and security: no area of the first three, no points
        val ohneErste = GlobusGesamt.Zusatz(wgi = mapOf("PV" to 50.0, "GE" to 50.0, "RL" to 50.0), sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0))
        assertNull(GlobusGesamt.calculateIt(sentenceOrRate(Land("X")), "X", 2026, ohneErste))
        // with exactly three areas at most 70 points, even with all top values
        val spitze = GlobusGesamt.Zusatz(lebenserwartung = 85.0, wgi = mapOf("PV" to 100.0, "GE" to 100.0, "RL" to 100.0), sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0))
        assertEquals(70.0, GlobusGesamt.calculateIt(sentenceOrRate(Land("X")), "X", 2026, spitze)!!.punkte, 1e-9)
        // Prosperity (only life expectancy), governance and security suffice: countries entirely without IMF figures
        val leben = GlobusGesamt.Zusatz(lebenserwartung = 72.0, wgi = mapOf("PV" to 5.0, "GE" to 5.0, "RL" to 5.0), sicherheit = GlobusGesamt.Sicherheit(2, 1, 1, 4))
        assertNotNull(GlobusGesamt.calculateIt(sentenceOrRate(Land("X")), "X", 2026, leben))
    }

    @Test
    fun countryWithoutGovernmentMetricsStaysAtMostAverage() {
        // same country with and without governance: without it never more points than with 70 for the missing area
        val l = Land("X", kopf = 100000.0, wachstum = 7.0, schulden = 30.0, saldo = 0.0)
        val ohne = GlobusGesamt.calculateIt(sentenceOrRate(l), "X", 2026, safely())!!.punkte
        val mit70 = GlobusGesamt.calculateIt(sentenceOrRate(l), "X", 2026, GlobusGesamt.Zusatz(wgi = mapOf("PV" to 70.0, "GE" to 70.0, "RL" to 70.0), sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0)))!!.punkte
        assertEquals(mit70, ohne, 1e-9)
    }

    @Test
    fun ingredientsForDisplay() {
        val d = sentenceOrRate(Land("X", kopf = 30000.0, wachstum = 3.0, inflation = 3.1, schulden = 82.0, saldo = -3.4, arbeitslos = 5.0, leistung = 1.0))
        val e = GlobusGesamt.calculateIt(d, "X", 2026, GlobusGesamt.Zusatz(lebenserwartung = 80.0, wgi = mapOf("PV" to 60.0, "GE" to 70.0, "RL" to 80.0), sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0)))!!
        assertEquals(listOf(Art.BIP_KOPF, Art.LEBENSERWARTUNG), e.rangeOf(Bereich.WOHLSTAND)!!.zutaten.map { it.art })
        assertEquals(listOf(Art.INFLATION, Art.SCHULDEN, Art.HAUSHALT, Art.ARBEITSLOS, Art.LEISTUNG), e.rangeOf(Bereich.STABILITAET)!!.zutaten.map { it.art })
        assertEquals(82.0, e.rangeOf(Bereich.STABILITAET)!!.zutaten[1].wert, 1e-9)
        assertEquals(listOf(Art.KEINE_ABZUEGE), e.rangeOf(Bereich.SICHERHEIT)!!.zutaten.map { it.art })
        assertEquals(2024, e.rangeOf(Bereich.WACHSTUM)!!.zutaten[0].von)
        assertEquals(2028, e.rangeOf(Bereich.WACHSTUM)!!.zutaten[0].bis)
    }

    // Fixed sample data (rounded orders of magnitude of real countries): the ranking must be plausible
    private val beispiele = listOf(
        Land("CHE", kopf = 85000.0, wachstum = 1.6, inflation = 0.5, schulden = 38.0, saldo = 0.2, arbeitslos = 4.3, leistung = 7.0),
        Land("NOR", kopf = 95000.0, wachstum = 1.5, inflation = 2.5, schulden = 40.0, saldo = 12.0, arbeitslos = 4.0, leistung = 14.0),
        Land("DEU", kopf = 68000.0, wachstum = 1.0, inflation = 2.0, schulden = 64.0, saldo = -2.5, arbeitslos = 3.5, leistung = 5.0),
        Land("USA", kopf = 85000.0, wachstum = 2.0, inflation = 3.0, schulden = 125.0, saldo = -7.0, arbeitslos = 4.2, leistung = -4.0),
        Land("JPN", kopf = 55000.0, wachstum = 0.8, inflation = 2.0, schulden = 230.0, saldo = -3.0, arbeitslos = 2.5, leistung = 4.0),
        Land("IND", kopf = 11500.0, wachstum = 6.5, inflation = 4.0, schulden = 80.0, saldo = -7.0, arbeitslos = 4.5, leistung = -1.0),
        Land("BRA", kopf = 21000.0, wachstum = 2.0, inflation = 4.5, schulden = 90.0, saldo = -7.5, arbeitslos = 6.0, leistung = -2.5),
        Land("TUR", kopf = 41000.0, wachstum = 3.2, inflation = 30.0, schulden = 25.0, saldo = -4.0, arbeitslos = 8.5, leistung = -2.0),
        Land("ARG", kopf = 29000.0, wachstum = 3.5, inflation = 25.0, schulden = 80.0, saldo = 0.0, arbeitslos = 7.0, leistung = 0.0),
        Land("RUS", kopf = 38000.0, wachstum = 1.0, inflation = 8.0, schulden = 20.0, saldo = -2.6, arbeitslos = 2.5, leistung = 2.0),
        Land("UKR", kopf = 18000.0, wachstum = 3.0, inflation = 10.0, schulden = 100.0, saldo = -18.0, arbeitslos = 15.0, leistung = -5.0),
        Land("IRN", kopf = 17000.0, wachstum = 0.5, inflation = 40.0, schulden = 30.0, saldo = -4.0, arbeitslos = 8.0, leistung = 2.0),
        Land("SDN", kopf = 3500.0, wachstum = 2.6, inflation = 100.0, schulden = 200.0, saldo = -4.0, arbeitslos = 20.0, leistung = -8.0),
        Land("YEM", kopf = 2500.0, wachstum = 1.0, inflation = 30.0, schulden = 60.0, saldo = -5.0, leistung = -6.0),
        Land("NGA", kopf = 6500.0, wachstum = 3.2, inflation = 20.0, schulden = 55.0, saldo = -4.5, arbeitslos = 4.0, leistung = 1.0),
        Land("ZAF", kopf = 16000.0, wachstum = 1.5, inflation = 3.5, schulden = 78.0, saldo = -5.0, arbeitslos = 32.0, leistung = -1.0),
        Land("POL", kopf = 53000.0, wachstum = 3.0, inflation = 3.5, schulden = 60.0, saldo = -6.0, arbeitslos = 3.0, leistung = 0.0),
        Land("GRC", kopf = 42000.0, wachstum = 2.0, inflation = 2.5, schulden = 140.0, saldo = -1.0, arbeitslos = 9.0, leistung = -5.0),
    )

    private val zusaetze = mapOf(
        "CHE" to GlobusGesamt.Zusatz(84.0, wgi(85, 95, 94, 96, 95, 95), GlobusGesamt.Sicherheit(0, 0, 0, 1)),
        "NOR" to GlobusGesamt.Zusatz(83.5, wgi(90, 90, 95, 98, 95, 98), GlobusGesamt.Sicherheit(0, 0, 0, 1)),
        "DEU" to GlobusGesamt.Zusatz(81.0, wgi(70, 88, 90, 90, 90, 90), GlobusGesamt.Sicherheit(0, 0, 0, 2)),
        "USA" to GlobusGesamt.Zusatz(79.0, wgi(50, 80, 85, 80, 80, 70), GlobusGesamt.Sicherheit(0, 0, 0, 1)),
        "JPN" to GlobusGesamt.Zusatz(84.5, wgi(85, 90, 90, 90, 90, 80), GlobusGesamt.Sicherheit(0, 0, 0, 1)),
        "IND" to GlobusGesamt.Zusatz(72.0, wgi(20, 60, 50, 55, 45, 55), GlobusGesamt.Sicherheit(1, 0, 0, 2)),
        "BRA" to GlobusGesamt.Zusatz(76.0, wgi(30, 35, 45, 40, 30, 60), GlobusGesamt.Sicherheit(0, 0, 0, 2)),
        "TUR" to GlobusGesamt.Zusatz(78.0, wgi(20, 55, 45, 40, 30, 25), GlobusGesamt.Sicherheit(1, 0, 0, 3)),
        "ARG" to GlobusGesamt.Zusatz(77.0, wgi(50, 40, 40, 45, 50, 65), GlobusGesamt.Sicherheit(0, 0, 0, 1)),
        "RUS" to GlobusGesamt.Zusatz(73.0, wgi(10, 55, 20, 20, 15, 15), GlobusGesamt.Sicherheit(2, 1, 1, 4)),
        "UKR" to GlobusGesamt.Zusatz(73.0, wgi(10, 30, 30, 30, 25, 50), GlobusGesamt.Sicherheit(2, 0, 1, 4)),
        "IRN" to GlobusGesamt.Zusatz(77.0, wgi(10, 35, 10, 20, 15, 10), GlobusGesamt.Sicherheit(2, 1, 1, 4)),
        "SDN" to GlobusGesamt.Zusatz(66.0, wgi(1, 2, 2, 2, 2, 5), GlobusGesamt.Sicherheit(2, 1, 1, 4)),
        "YEM" to GlobusGesamt.Zusatz(64.0, wgi(1, 1, 1, 1, 1, 5), GlobusGesamt.Sicherheit(2, 1, 1, 4)),
        "NGA" to GlobusGesamt.Zusatz(54.0, wgi(10, 20, 20, 25, 20, 40), GlobusGesamt.Sicherheit(2, 0, 1, 3)),
        "ZAF" to GlobusGesamt.Zusatz(66.0, wgi(30, 55, 55, 55, 55, 70), GlobusGesamt.Sicherheit(0, 0, 0, 2)),
        "POL" to GlobusGesamt.Zusatz(78.0, wgi(70, 70, 80, 60, 65, 70), GlobusGesamt.Sicherheit(0, 0, 0, 1)),
        "GRC" to GlobusGesamt.Zusatz(81.5, wgi(55, 60, 65, 60, 55, 75), GlobusGesamt.Sicherheit(0, 0, 0, 2)),
    )

    private fun wgi(vararg v: Int): Map<String, Double> = Laenderrisiken.WGI.zip(v.toList()).associate { (k, x) -> k to x.toDouble() }

    @Test
    fun rankingIsPlausible() {
        val d = sentenceOrRate(*beispiele.toTypedArray())
        val rang = GlobusGesamt.rankingOf(d, GlobusGesamt.countriesOf(d), 2026, zusaetze)
        val reihe = rang.map { it.code }
        val p = rang.associate { it.code to it.wert }
        assertEquals(beispiele.size, rang.size)
        fun beforeThat(a: String, b: String) = assertTrue("$a ($${p[a]}) vor $b (${p[b]})", reihe.indexOf(a) < reihe.indexOf(b))
        // stable rich states under the rule of law at the top
        for (reich in listOf("CHE", "NOR", "DEU")) for (mittel in listOf("USA", "BRA", "TUR", "ARG", "IND", "NGA", "ZAF")) beforeThat(reich, mittel)
        assertTrue(reihe.take(3).toSet() == setOf("CHE", "NOR", "DEU") || reihe.take(4).containsAll(listOf("CHE", "NOR")))
        // Midfield ahead of the emerging markets
        for (mittel in listOf("USA", "JPN", "POL", "GRC")) for (krise in listOf("TUR", "RUS", "NGA")) beforeThat(mittel, krise)
        beforeThat("BRA", "TUR")
        // War and crisis countries at the bottom
        for (krieg in listOf("UKR", "IRN", "SDN", "YEM")) for (ok in listOf("CHE", "DEU", "USA", "JPN", "IND", "BRA", "TUR", "ARG", "POL")) beforeThat(ok, krieg)
        // [0.90] War caps the stability at 25 for all; RUS and UKR are close together, hence only the groups
        beforeThat("RUS", "IRN"); beforeThat("IRN", "SDN"); beforeThat("UKR", "SDN")
        assertTrue(reihe.takeLast(4).toSet() == setOf("UKR", "IRN", "SDN", "YEM") || reihe.takeLast(5).containsAll(listOf("SDN", "YEM")))
        // wide distribution
        assertTrue(rang.first().wert > 80.0)
        assertTrue(rang.last().wert < 30.0)
        assertTrue(rang.first().wert - rang.last().wert > 50.0)
        // Place
        assertEquals(1, GlobusGesamt.placeFor(rang, reihe.first()))
        assertEquals(rang.size, GlobusGesamt.placeFor(rang, reihe.last()))
        assertNull(GlobusGesamt.placeFor(rang, "XXX"))
    }

    @Test
    fun rankingCountsEveryCountryOnceExcludingWorld() {
        val d = Imf.Datensatz(0L, mapOf(Imf.WACHSTUM to mapOf("DEU" to (2024..2028).associateWith { 1.0 }, Imf.WELT to (2024..2028).associateWith { 3.0 }), Imf.BIP_KOPF_KKP to mapOf("DEU" to mapOf(2026 to 60000.0))), 3)
        assertEquals(setOf("DEU"), GlobusGesamt.countriesOf(d))
        val r = GlobusGesamt.rankingOf(d, listOf("DEU", "DEU", "FRA"), 2026, mapOf("DEU" to safely(), "FRA" to safely()))
        assertEquals(listOf("DEU"), r.map { it.code })
    }

    // Conflicts from the bundled dataset: USA and Great Britain are not attributed the Yemen entry
    @Test
    fun conflictsOnlyInCountryOrOnAttack() {
        val f = listOf("src/main/assets/globus", "../app/src/main/assets/globus").map { File(it) }.first { it.exists() }
        val karte = GlobusLesen.readFrom(File(f, "laender.json").readText())!!
        val s = Konflikte.readFrom(File(f, "konflikte.json").readText())!!
        fun countOf(a3: String) = Konflikte.conflictsInCountry(s, karte.landByA3(a3)!!).size
        assertEquals(1, Konflikte.forItem(s, karte.landByA3("USA")!!).size)
        assertEquals(0, countOf("USA"))
        assertEquals(0, countOf("GBR"))
        // Yemen, Russia, Ukraine, Israel and Iran remain affected, with the most severe level
        for (a3 in listOf("YEM", "RUS", "UKR", "ISR", "IRN", "SDN")) assertTrue(a3, countOf(a3) > 0)
        assertEquals(Konflikte.forItem(s, karte.landByA3("YEM")!!).size, countOf("YEM"))
        assertEquals(2, Konflikte.conflictsInCountry(s, karte.landByA3("RUS")!!).maxOf { it.stufe })
    }

    // Ranking only states: 193 UN members plus Taiwan, Kosovo, Palestine and the Vatican, all present on the map
    @Test(timeout = 20_000)
    fun statesCountAndAreOnTheMap() {
        assertEquals(197, GlobusGesamt.STAATEN.size)
        val f = listOf("src/main/assets/globus/laender.json", "../app/src/main/assets/globus/laender.json").map { File(it) }.first { it.exists() }
        val karte = GlobusLesen.readFrom(f.readText())!!
        for (a3 in GlobusGesamt.STAATEN) assertNotNull(a3, karte.landByA3(a3))
        for (a3 in listOf("BMU", "CYM", "MAC", "HKG", "PRI", "GRL")) assertTrue(a3, !GlobusGesamt.isSovereignState(a3))
        for (a3 in listOf("DEU", "TWN", "KOS", "UVK", "WBG", "VAT")) assertTrue(a3, GlobusGesamt.isSovereignState(a3))
        val rang = listOf("DEU", "BMU", "MAC", "TWN").map { GlobusEbenen.Rang(it, 50.0) }
        assertEquals(listOf("DEU", "TWN"), GlobusGesamt.onlyStates(rang).map { it.code })
    }
}
