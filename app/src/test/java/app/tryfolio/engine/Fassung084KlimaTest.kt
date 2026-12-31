package app.tryfolio.engine

import app.tryfolio.i18n.Klima084Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [0.84] climate: readers of the sources (shortened real excerpts of 24.11.2026), metrics, signals, effect chains, measurement.
class Fassung084KlimaTest {
    private val nao = """      Jan    Feb    Mar    Apr    May    Jun    Jul    Aug    Sep    Oct    Nov    Dec
1950   0.92   0.40  -0.36   0.73  -0.59  -0.06  -1.26  -0.05   0.25   0.85  -1.26  -1.02
2025  -0.52   1.60   0.30   0.18   0.49   0.70   0.48   0.26  -0.80  -0.96  -0.78  -0.65
2026  -0.36   0.68   2.69   1.39  -0.74   0.10  -0.31  -1.92   0.53   1.19
"""
    private val pdo = """ ERSST PDO Index:
Year  Jan   Feb   Mar   Apr   May   Jun   Jul   Aug   Sep   Oct   Nov   Dec
2025 -1.29 -1.40 -1.12 -1.15 -1.66 -2.64 -4.21 -3.23 -2.31 -2.37 -1.51 -0.96
2026 -1.24 -1.00 -1.42 -1.62 -1.68 -1.72 -2.16 -1.88 -1.52 -2.26 99.99 99.99
"""
    private val sst = """YR MON  NINO1+2   ANOM   NINO3    ANOM   NINO4    ANOM NINO3.4    ANOM
1982   1   24.28   -0.24   25.84    0.17   28.01   -0.21   26.65    0.08
2026   9   25.27    4.69   28.65    3.64   29.62    0.95   29.60    2.84
2026  10   26.12    5.25   29.24    4.16   29.88    1.20   30.01    3.25
"""
    private val atl = """YR MON    NATL    ANOM    SATL    ANOM    TROP    ANOM
2026   9   28.77    0.62   23.67    0.73   28.34    1.14
2026  10   28.98    0.84   24.23    0.93   28.76    1.34
"""
    private val usdm = """MapDate,AreaOfInterest,None,D0,D1,D2,D3,D4,ValidStart,ValidEnd,StatisticFormatID
20261117,CONUS,35.15,64.85,42.03,20.84,8.77,2.42,2026-11-17,2026-11-23,1
20261110,CONUS,33.02,66.98,41.68,21.08,7.92,1.84,2026-11-10,2026-11-16,1
20261117,Total,37.12,62.88,45.05,25.37,8.19,1.09,2026-10-13,2026-10-19,1
"""
    private val pegel = """[
  {"timestamp": "2026-11-04T14:30:00+01:00", "value": 23.0},
  {"timestamp": "2026-11-04T14:45:00+01:00", "value": 25.0},
  {"timestamp": "2026-11-05T00:00:00+01:00", "value": 40.0}
]"""

    private fun dayOf(j: Int, m: Int) = Klima084.dayOf(j, m)

    @Test
    fun tableWithShortLastRowAndMissingValues() {
        val r = Klima084.parsePeerTable(nao, 1L)!!
        // 1950 is before 1970 and is missing, 2025 has twelve values, 2026 ten
        assertEquals(22, r.punkte.size)
        assertEquals(dayOf(2026, 10), r.punkte.last().t)
        assertEquals(1.19, r.punkte.last().wert, 1e-9)
        val p = Klima084.parsePeerTable(pdo, 1L)!!
        assertEquals(22, p.punkte.size)
        assertEquals(-2.26, p.punkte.last().wert, 1e-9)
        assertNull(Klima084.parsePeerTable("nur Kopf", 1L))
    }

    @Test
    fun seaTemperatureColumns() {
        val n = Klima084.parseColumnSeries(sst, 1L, 3)!!
        assertEquals(3, n.punkte.size)
        assertEquals(5.25, n.punkte.last().wert, 1e-9)
        val a = Klima084.parseColumnSeries(atl, 1L, 3)!!
        assertEquals(0.84, a.punkte.last().wert, 1e-9)
        assertNull(Klima084.parseColumnSeries("YR MON", 1L, 3))
    }

    @Test
    fun droughtOnlyConusAndAscending() {
        val d = Klima084.parseUsdm(usdm, 1L)!!
        assertEquals(2, d.punkte.size)
        assertEquals(41.68, d.punkte.first().wert, 1e-9)
        assertEquals(42.03, d.punkte.last().wert, 1e-9)
        assertTrue(d.punkte.first().t < d.punkte.last().t)
        assertNull(Klima084.parseUsdm("a,b\n1,2", 1L))
        assertTrue(Klima084.usdmUrl(LocalDate.of(2026, 11, 24)).contains("enddate=11/24/2026"))
    }

    @Test
    fun gaugeDailyMeanAndStormEmptyList() {
        val p = Klima084.parseWaterLevel(pegel, 1L)!!
        assertEquals(2, p.punkte.size)
        assertEquals(24.0, p.punkte.first().wert, 1e-9)
        assertEquals(40.0, p.punkte.last().wert, 1e-9)
        assertNull(Klima084.parseWaterLevel("kein Json", 1L))
        val leer = Klima084.parseStorms("{\"activeStorms\": []}", 3 * 86_400_000L)!!
        assertEquals(0.0, leer.punkte.single().wert, 1e-9)
        assertEquals(2.0, Klima084.parseStorms("{\"activeStorms\": [{\"id\":\"al01\"},{\"id\":\"ep02\"}]}", 1L)!!.punkte.single().wert, 1e-9)
        assertNull(Klima084.parseStorms("{}", 1L))
    }

    private fun seriesList(): Map<String, Klima084.Reihe> = mapOf(
        "NAO" to Klima084.parsePeerTable(nao, 5 * 86_400_000L)!!,
        "NATL" to Klima084.parseColumnSeries(atl, 5 * 86_400_000L, 3)!!,
        "NINO12" to Klima084.parseColumnSeries(sst, 5 * 86_400_000L, 3)!!,
        "DUERRE" to Klima084.parseUsdm(usdm, 5 * 86_400_000L)!!,
        "KAUB" to Klima084.parseWaterLevel(pegel, 5 * 86_400_000L)!!,
        "STURM" to Klima084.parseStorms("{\"activeStorms\": []}", 5 * 86_400_000L)!!,
    )

    @Test
    fun metricsWithThresholdsAndComparison() {
        val k = Klima084.metricsFor(seriesList()).associateBy { it.schluessel }
        assertEquals(setOf("K_NAO", "K_NATL", "K_NINO12", "K_DUERRE", "K_KAUB", "K_STURM"), k.keys)
        // NAO 1.19 is notable from an absolute value of 1, comparison is the month before
        assertTrue(k.getValue("K_NAO").auffaellig)
        assertEquals(0.53, k.getValue("K_NAO").vorher!!, 1e-9)
        assertEquals(12, k.getValue("K_NAO").posten.size)
        assertEquals("2026-10", k.getValue("K_NAO").zusatz)
        // North Atlantic 0.84 is above the threshold of 0.5
        assertTrue(k.getValue("K_NATL").auffaellig)
        // Niño 1+2 has no threshold
        assertFalse(k.getValue("K_NINO12").auffaellig)
        // drought 42 % is above 40 %, gauge 40 cm below 135 and below 75 (level 2)
        assertTrue(k.getValue("K_DUERRE").auffaellig)
        assertEquals(2, Lagebild.levelOf(k.getValue("K_KAUB")))
        assertEquals(0, Lagebild.levelOf(k.getValue("K_STURM")))
        assertEquals(5L, k.getValue("K_NAO").stand)
    }

    @Test
    fun statementContainsClimateMetricsAndTableAndCachesThem() {
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt = 6 * 86_400_000L, klima = seriesList()))
        val klima = a.single { it.thema == Lagebild.Thema.KLIMA }
        assertTrue(klima.kennzahlen.any { it.schluessel == "K_KAUB" })
        assertEquals(6, klima.tabellen.single { it.schluessel == "KLIMA_WERTE" }.zeilen.size)
        // climate indicators never report changes against the remembered state (monthly values fluctuate constantly)
        val alt = Lagebild.Gemerkt(1L, Lagebild.rememberIt(a).mapValues { it.value + 5.0 })
        assertTrue(Lagebild.changesOf(alt, a).none { it.schluessel.startsWith("K_") })
        // without climate series the card stays without climate off
        assertTrue(Lagebild.statementsOf(Lagebild.Eingabe(jetzt = 6L)).none { it.thema == Lagebild.Thema.KLIMA })
    }

    @Test
    fun signalsOnlyInTheirSeason() {
        val k = Klima084.metricsFor(seriesList())
        // November: NAO 1.19 positive in winter, gauge low, North Atlantic warm in hurricane season, US drought outside the season
        val nov = Klima084.activeChains(k, 0, 11)
        assertEquals(listOf("NAO_POS", "ATL_WARM", "KAUB_NIEDRIG"), nov)
        // July: not winter, hurricane season running, US drought in the growing season, ENSO La Nina possible
        val jul = Klima084.activeChains(k, -1, 7)
        assertEquals(listOf("ENSO_NINA", "ATL_WARM", "DUERRE_US", "KAUB_NIEDRIG"), jul)
        // January: ENSO El Nino, but neither hurricane season nor growing season
        assertEquals(listOf("ENSO_NINO", "NAO_POS", "KAUB_NIEDRIG"), Klima084.activeChains(k, 1, 1))
        assertTrue(Klima084.activeChains(emptyList(), 0, 7).isEmpty())
    }

    @Test
    fun eventsByMinimumDuration() {
        // months 100 to 105 above 0.5, then interruption, then two months above 0.5 (too short)
        val index = (100..105).map { it to 1.0 } + listOf(106 to 0.0) + listOf(107 to 0.8, 108 to 0.9) + listOf(110 to 1.0, 111 to 1.0, 112 to 1.0, 113 to 1.0, 114 to 1.0)
        assertEquals(listOf(100, 110), Klima084.eventList(index, 1, 0.5, 5))
        assertTrue(Klima084.eventList(index, -1, 0.5, 5).isEmpty())
        val nina = (10..14).map { it to -0.7 }
        assertEquals(listOf(10), Klima084.eventList(nina, -1, 0.5, 5))
    }

    @Test
    fun measurementAgainstBaselineAndVerdict() {
        // price rises 1 % every month, but after events by 30 % in twelve months
        val enden = (0..60).map { m -> m to 100.0 * Math.pow(1.01, m.toDouble()) }.toMutableList()
        for (s in listOf(10, 20, 30, 40, 50)) {
            // the price jumps in the month following the start
            val i = enden.indexOfFirst { it.first == s + 1 }
            for (j in i until enden.size) enden[j] = enden[j].first to enden[j].second * 1.3
        }
        val m = Klima084.measureUp(listOf(10, 20), enden, 12)!!
        assertEquals(2, m.n)
        assertTrue(m.mittel > m.basis)
        assertEquals(Klima084.Urteil.ZU_WENIG, Klima084.verdictOf(m, 1))
        // enough events, all positive, above the base: confirmed for rising, contradicts for falling
        val gross = Klima084.Messung(6, 12.0, 11.0, 2.0, 25.0, 6, 3.0, 12, 2000)
        assertEquals(Klima084.Urteil.BESTAETIGT, Klima084.verdictOf(gross, 1))
        assertEquals(Klima084.Urteil.WIDERSPRICHT, Klima084.verdictOf(gross, -1))
        assertEquals(Klima084.Urteil.UNKLAR, Klima084.verdictOf(gross, 0))
        // above the base but only half positive: ambiguous
        assertEquals(Klima084.Urteil.UNKLAR, Klima084.verdictOf(Klima084.Messung(6, 5.0, 1.0, -20.0, 25.0, 3, 1.0, 12, 2000), 1))
        assertNull(Klima084.measureUp(listOf(1), emptyList(), 12))
        assertEquals(Klima084.Urteil.ZU_WENIG, Klima084.verdictOf(null, 1))
    }

    @Test
    fun ensoSeasonsBelongToMiddleMonth() {
        val m = Klima084.ensoMonths(listOf(Enso.Punkt("DJF", 2026, 0.4), Enso.Punkt("NDJ", 2026, 1.0), Enso.Punkt("XXX", 2026, 9.0)))
        assertEquals(listOf(2026 * 12 + 0, 2026 * 12 + 11), m.map { it.first })
    }

    @Test
    fun causalChains() {
        val markt = Klima084Texte.keyOf(true)
        for (k in Klima084.KETTEN) {
            assertTrue("Markt ${k.markt}", "m.${k.markt}" in markt)
            assertTrue("Verzug ${k.verzug}", "v.${k.verzug}" in markt)
            assertTrue("Signal ${k.signal}", "s.${k.signal}" in markt && k.signal in Klima084.SIGNALE)
            assertNotNull("Beleg ${k.quelle}", Klima084.BELEGE[k.quelle])
            // without own evidence the chain is at most weak
            if (k.quelle == "ohne") assertEquals(Klima084.Evidenz.SCHWACH, k.evidenz)
            // a chain with a price series exists only for ENSO, DUERRE_US or with an own symbol from the research
            assertTrue(k.richtung in -1..1)
        }
        // every signal has chains, ENSO takes over the commodities of the previous effect list without duplication
        for (s in Klima084.SIGNALE) assertTrue(s, Klima084.causalChains(s).isNotEmpty())
        val nino = Klima084.causalChains("ENSO_NINO").map { it.markt }
        assertTrue(Enso.WIRKUNG_NINO.all { it.schluessel in nino })
        assertEquals(nino.size, nino.distinct().size)
        // soy in El Nino: the studies contradict each other, the direction is mixed
        assertEquals(0, Klima084.causalChains("ENSO_NINO").single { it.markt == "soja" }.richtung)
        assertEquals(Klima084.Evidenz.UMSTRITTEN, Klima084.causalChains("ENSO_NINO").single { it.markt == "kakao" }.evidenz)
    }

    @Test
    fun textsAgreeInBothLanguages() {
        assertEquals(Klima084Texte.keyOf(true), Klima084Texte.keyOf(false))
        for (de in listOf(true, false)) {
            val alle = Klima084Texte.keyOf(de)
            // every metric has a name and explanation, every effect path a signal
            for (a in Klima084.ARTEN) {
                assertTrue(a.kennzahl, "n." + a.kennzahl in alle && "e." + a.kennzahl in alle)
            }
            for (key in alle) {
                val t = Klima084Texte.text(de, key)
                assertTrue(key, t.isNotBlank())
                assertFalse("Gedankenstrich in $key", t.contains('—') || t.contains('–'))
                assertFalse("Semikolon in $key", t.contains(';'))
            }
            // placeholders are the same in both languages
        }
        for (key in Klima084Texte.keyOf(true)) {
            val p = { s: String -> Regex("\\{\\d\\}").findAll(s).map { it.value }.toSet() }
            assertEquals(key, p(Klima084Texte.text(true, key)), p(Klima084Texte.text(false, key)))
        }
    }

    @Test
    fun sourcesHaveEntries() {
        assertEquals(8, Klima084.QUELLEN.size)
        assertEquals(Klima084.QUELLEN.size, Klima084.QUELLEN.map { it.schluessel }.toSet().size)
        for (q in Klima084.QUELLEN) assertTrue(q.adresse(LocalDate.of(2026, 11, 24)).startsWith("https://"))
        assertEquals(Klima084.ARTEN.map { it.schluessel }.toSet(), Klima084.QUELLEN.map { it.schluessel }.toSet())
    }
}
