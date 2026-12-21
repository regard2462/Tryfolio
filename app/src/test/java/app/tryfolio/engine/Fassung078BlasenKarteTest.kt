package app.tryfolio.engine

import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.ui.parseBubbleGlossary
import app.tryfolio.ui.bubbleLabelTracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Version 0.78 (L6): card per bubble sign. Traffic light and scale read the same thresholds (Blasen.SCHWELLEN), the
// comparison points come from Blasen.VERGLEICHE or from the series, every sign has German and English text.
class Fassung078BlasenKarteTest {

    private val alle = Blasen.DAFUER + Blasen.DAGEGEN
    private val tagMs = 86_400_000L
    private fun ms(s: String) = LocalDate.parse(s).toEpochDay() * tagMs

    // Traffic light of a measure via its own calculation function, as far as it takes the value directly.
    private fun viaFunction(k: String, v: Double): Ampel? = when (k) {
        Blasen.CAPE -> Blasen.cape(Ersatzquellen.Cape(v, 2026, 10, 50.0, 17.0))?.ampel
        Blasen.MARGIN -> Blasen.margin(Ersatzquellen.Margin(0L, 500.0, v))?.ampel
        Blasen.KGV -> Blasen.priceEarningsOrNull(v)?.ampel
        Blasen.BUFFETT -> Blasen.buffett(v * 300.0, 30e12)?.ampel
        Blasen.TREND -> Blasen.trend(v)?.ampel
        Blasen.IPO -> Blasen.ipo(v)?.ampel
        Blasen.STIMMUNG -> Blasen.moodOf(v)?.ampel
        Blasen.GEWINN -> Blasen.profitOf(v)?.ampel
        Blasen.PRAEMIE -> Blasen.premiumOf(20.0, 5.0 - v)?.ampel
        Blasen.BREITE -> Blasen.breadthOf(v, 0.0)?.ampel
        else -> null
    }

    @Test fun thresholdsAsBefore() {
        // The limits that were in the calculation functions before the change
        assertEquals(Ampel.GRUEN, Blasen.priceEarningsOrNull(19.99)!!.ampel)
        assertEquals(Ampel.GELB, Blasen.priceEarningsOrNull(20.0)!!.ampel)
        assertEquals(Ampel.ROT, Blasen.priceEarningsOrNull(25.0)!!.ampel)
        assertEquals(Ampel.GELB, Blasen.cape(Ersatzquellen.Cape(22.0, 2026, 10, 0.0, 17.0))!!.ampel)
        assertEquals(Ampel.ROT, Blasen.cape(Ersatzquellen.Cape(30.0, 2026, 10, 0.0, 17.0))!!.ampel)
        assertEquals(Ampel.GELB, Blasen.moodOf(75.0)!!.ampel)
        assertEquals(Ampel.ROT, Blasen.moodOf(75.01)!!.ampel)
        assertEquals(Ampel.GELB, Blasen.moodOf(60.0)!!.ampel)
        assertEquals(Ampel.GRUEN, Blasen.profitOf(10.0)!!.ampel)
        assertEquals(Ampel.GELB, Blasen.profitOf(9.99)!!.ampel)
        assertEquals(Ampel.GELB, Blasen.profitOf(3.0)!!.ampel)
        assertEquals(Ampel.ROT, Blasen.profitOf(2.99)!!.ampel)
        assertEquals(Ampel.GRUEN, Blasen.premiumOf(20.0, 3.0)!!.ampel) // 5 - 3 = 2
        assertEquals(Ampel.GELB, Blasen.premiumOf(20.0, 5.0)!!.ampel) // 0
        assertEquals(Ampel.ROT, Blasen.premiumOf(20.0, 5.01)!!.ampel)
        assertEquals(Ampel.ROT, Blasen.buffett(45_000.0, 30e12)!!.ampel) // 150 %
        assertEquals(Ampel.GELB, Blasen.buffett(33_000.0, 30e12)!!.ampel) // 110 %
        assertEquals(Ampel.GRUEN, Blasen.buffett(32_000.0, 30e12)!!.ampel)
        assertEquals(Ampel.ROT, Blasen.mentionIndicator(List(59) { 10 } + List(10) { 100 })!!.ampel)
        val werte = List(40) { 1.0 } + List(10) { 2.0 }
        assertEquals(Ampel.GELB, Blasen.concentrationIndicator(werte)!!.ampel) // 20 of 60 = 33 %
        assertEquals(Ampel.ROT, Blasen.trafficLightOf(Blasen.KONZENTRATION, 35.0))
        assertEquals(Ampel.GELB, Blasen.trafficLightOf(Blasen.KONZENTRATION, 27.0))
    }

    @Test fun trafficLightAndScaleWithSameThresholds() {
        for (k in alle) {
            val s = Blasen.SCHWELLEN[k]
            assertNotNull("Schwellen fehlen: $k", s)
            val (lo, hi) = Blasen.scaleFor(k, (s!!.von + s.bis) / 2)
            val zonen = Blasen.indicatorZones(k, lo, hi)
            assertEquals(3, zonen.size)
            // The zones adjoin each other at the thresholds
            val grenzen = zonen.zipWithNext().map { (a, b) -> assertEquals(a.bis, b.von, 1e-12); a.bis }.toSet()
            assertEquals(setOf(s.gelb, s.rot), grenzen)
            // For values across the scale (not exactly on a limit) the zone shows the same colour as the traffic light
            var v = lo + 0.0137
            while (v < hi) {
                if (abs(v - s.gelb) > 1e-6 && abs(v - s.rot) > 1e-6) {
                    val zone = zonen.first { v >= it.von && v < it.bis || (it === zonen.last() && v >= it.von) }
                    assertEquals("$k bei $v", Blasen.trafficLightOf(k, v), zone.ampel)
                    viaFunction(k, v)?.let { assertEquals("$k Funktion bei $v", zone.ampel, it) }
                }
                v += (hi - lo) / 97
            }
        }
    }

    @Test fun scaleCoversValueAndPoints() {
        val (lo, hi) = Blasen.scaleFor(Blasen.CAPE, 61.0, listOf(2.0))
        assertTrue(lo < 2.0 && hi > 61.0)
        val (lo2, hi2) = Blasen.scaleFor(Blasen.STIMMUNG, 50.0)
        assertEquals(0.0, lo2, 1e-9)
        assertEquals(100.0, hi2, 1e-9)
        // Without thresholds (future sign): a range around the value, no zones
        val (lo3, hi3) = Blasen.scaleFor("neu", 5.0)
        assertTrue(lo3 < 5.0 && hi3 > 5.0)
        assertTrue(Blasen.indicatorZones("neu", lo3, hi3).isEmpty())
        assertEquals(Ampel.GRUEN, Blasen.trafficLightOf("neu", 1e9))
    }

    @Test fun textOfEverySignGermanAndEnglish() {
        for (k in alle) for (s in listOf(De, En)) {
            assertTrue("Kern $k", s.blkCore(k).isNotBlank())
            assertTrue("Warum $k", s.blkWhy(k).isNotBlank())
            assertTrue("Schwaeche $k", s.blkWeakness(k).isNotBlank())
            assertFalse("Name $k", (s.ersBlName(k) ?: s.blName(k)) == k)
            for (t in listOf(s.blkCore(k), s.blkWhy(k), s.blkWeakness(k))) {
                assertFalse("Gedankenstrich in $t", t.contains(" – ") || t.contains(" — "))
                assertFalse("Frage in $t", t.contains("?"))
            }
        }
        // Future signs without text: empty, no crash
        assertEquals("", De.blkCore("neu"))
        assertEquals("", En.blkWeakness("neu"))
        assertNull(De.blkTerm("neu"))
        assertEquals("Richtwerte der App: Gelb ab 22, Rot ab 30", De.blkThresholds("22", "30", faellt = false, rotUeber = false))
        assertEquals("Richtwerte der App: Gelb ab 60, Rot über 75", De.blkThresholds("60", "75", faellt = false, rotUeber = true))
        assertEquals("Rules of thumb of the app: Yellow below 2 pts, red below 0 pts", En.blkThresholds("2 pts", "0 pts", faellt = true, rotUeber = false))
    }

    @Test fun termsAreInGlossary() {
        val assets = listOf("src/main/assets", "../app/src/main/assets").map { File(it) }.first { File(it, "finanzwissen").isDirectory }
        val de = parseBubbleGlossary(File(assets, "finanzwissen/data/glossar.json").readText())
        val en = parseBubbleGlossary(File(assets, "finanzwissen/data/en/glossar.json").readText())
        assertTrue(de.size > 500 && en.size > 500)
        for (k in alle) {
            De.blkTerm(k)?.let { assertTrue("Glossar de: $it", de[it]?.isNotBlank() == true) }
            En.blkTerm(k)?.let { assertTrue("Glossar en: $it", en[it]?.isNotBlank() == true) }
            assertEquals("Begriff in beiden Sprachen oder in keiner: $k", De.blkTerm(k) == null, En.blkTerm(k) == null)
        }
        // References in the text become plain text
        val m = parseBubbleGlossary("""[{"begriff":"A","text":"Siehe [[KGV]] und [[Shiller-CAPE|CAPE]], **fett**."}]""")
        assertEquals("Siehe KGV und CAPE, fett.", m["A"])
        assertTrue(parseBubbleGlossary("kein json").isEmpty())
    }

    @Test fun comparisonPointsWithoutAndWithSeries() {
        // Without a series: the historical values, points without a value are missing
        val ohne = Blasen.comparisonPoints(Blasen.CAPE)
        assertEquals(listOf(Blasen.SCHNITT, "1929", "1999"), ohne.map { it.marke })
        assertEquals(44.2, ohne.last().wert, 1e-9)
        assertTrue(ohne.none { it.ausReihe })
        assertTrue(Blasen.comparisonPoints(Blasen.MARGIN).isEmpty())
        assertTrue(Blasen.comparisonPoints(Blasen.STIMMUNG).isEmpty())
        assertEquals(listOf(Blasen.SCHNITT, "2000"), Blasen.comparisonPoints(Blasen.BUFFETT).map { it.marke })

        // With a series: months 1925 to 2026, peaks in September 1929, December 1999 and November 2021
        val reihe = ArrayList<Pair<Long, Double>>()
        for (j in 1925..2026) for (m in 1..12) {
            val d = LocalDate.of(j, m, 1)
            val w = when (d.toString()) { "1929-09-01" -> 32.56; "1999-12-01" -> 44.2; "2021-11-01" -> 38.58; else -> 15.0 + (j % 7) }
            reihe += d.toEpochDay() * tagMs to w
        }
        val mit = Blasen.comparisonPoints(Blasen.CAPE, reihe)
        assertEquals(listOf(Blasen.SCHNITT, "1929", "1999", "2021"), mit.map { it.marke })
        assertTrue(mit.all { it.ausReihe })
        assertEquals(32.56, mit[1].wert, 1e-9)
        assertEquals(38.58, mit[3].wert, 1e-9)
        assertEquals(reihe.sumOf { it.second } / reihe.size, mit[0].wert, 1e-9)

        // Margin: growth per quarter from the Fed series, high in the year 2000 from the history
        val q = listOf(
            "1998-01-01" to 140_000.0, "1998-04-01" to 150_000.0, "1998-07-01" to 145_000.0, "1998-10-01" to 150_000.0,
            "1999-01-01" to 175_000.0, "1999-04-01" to 190_000.0, "1999-07-01" to 200_000.0, "1999-10-01" to 230_000.0,
            "2000-01-01" to 280_000.0, "2000-04-01" to 260_000.0, "2000-07-01" to 250_000.0, "2000-10-01" to 210_000.0,
        ).map { LocalDate.parse(it.first).toEpochDay() to it.second }
        val mg = Ersatzquellen.margin(q)!!
        assertEquals((210_000.0 / 230_000 - 1) * 100, mg.wachstum, 1e-9)
        assertEquals(8, mg.verlauf.size)
        assertEquals(LocalDate.parse("1999-01-01").toEpochDay(), mg.verlauf.first().first)
        val punkte = Blasen.comparisonPoints(Blasen.MARGIN, mg.verlauf.map { it.first * tagMs to it.second })
        assertEquals("2000", punkte.single().marke)
        assertEquals((280_000.0 / 175_000 - 1) * 100, punkte.single().wert, 1e-9)
    }

    @Test fun capeSeriesFromShillerData() {
        val zeilen = HashMap<Int, Map<Int, Double>>()
        var z = 8
        for (j in 2000..2026) for (m in 1..12) {
            if (j == 2026 && m > 10) break
            zeilen[z++] = mapOf(0 to j + m / 100.0, 12 to 20.0 + z * 0.01)
        }
        val c = Ersatzquellen.capeFromSheets(listOf(zeilen))!!
        assertEquals(zeilen.size, c.reihe.size)
        assertEquals(LocalDate.of(2000, 1, 1).toEpochDay(), c.reihe.first().first)
        assertEquals(LocalDate.of(2026, 10, 1).toEpochDay(), c.reihe.last().first)
        assertEquals(c.wert, c.reihe.last().second, 1e-12)
        assertTrue(c.reihe.zipWithNext().all { (a, b) -> b.first > a.first })
    }

    @Test fun strongestUnchanged() {
        // Order of the red ones by distance to the threshold as before the change
        val l = listOf(
            Blasen.Indikator(Blasen.CAPE, 39.0, Ampel.ROT), Blasen.Indikator(Blasen.KGV, 26.0, Ampel.ROT),
            Blasen.Indikator(Blasen.GEWINN, 1.0, Ampel.ROT), Blasen.Indikator(Blasen.PRAEMIE, -1.0, Ampel.ROT),
            Blasen.Indikator(Blasen.TREND, 9.0, Ampel.GELB),
        )
        // CAPE 1.3; GEWINN 1.2; PRAEMIE 1.5; KGV 1.04
        assertEquals(listOf(Blasen.PRAEMIE, Blasen.CAPE, Blasen.GEWINN, Blasen.KGV, Blasen.TREND), Blasen.strongestIndicators(l, 5).map { it.schluessel })
    }

    @Test fun labelsWithoutOverlap() {
        // Two thresholds close together, one point in between: the second and third slide into their own rows
        val spuren = bubbleLabelTracks(listOf(0f to 30f, 32f to 60f, 20f to 40f, 100f to 120f), 3, 6f)
        assertEquals(listOf(0, 1, 2, 0), spuren)
        // No more room: null (only in the list)
        assertNull(bubbleLabelTracks(listOf(0f to 50f, 0f to 50f, 0f to 50f), 2, 0f)[2])
    }

    private fun abs(x: Double) = kotlin.math.abs(x)
}
