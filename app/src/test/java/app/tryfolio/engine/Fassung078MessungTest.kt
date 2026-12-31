package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Measured strengths and statements „in N von M“ (in N of M): recession probability of the New York Fed against the slumps of the
// S&P 500 and against the recessions, as an input of the overall outlook; credit growth against financial crises.
class Fassung078MessungTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }
    private fun text(name: String) = asset(name).readText(Charsets.UTF_8)
    private fun m(j: Int, mo: Int) = RezessionNyFed.monthOf(j, mo)
    private fun dayOf(j: Int, mo: Int, t: Int) = LocalDate.of(j, mo, t).toEpochDay().toInt()

    // Series from 2000-01 at 10 %, first twelve months without a value; above 30 % seen in 2002-03..2002-05 (rows 2003-03..2003-05)
    private fun seriesOf(): RezessionNyFed.Reihe {
        val von = m(2000, 1)
        val p = MutableList<Double?>(m(2009, 12) - von + 1) { 10.0 }
        for (i in 0 until 12) p[i] = null
        for (k in m(2003, 3)..m(2003, 5)) p[k - von] = 45.0
        return RezessionNyFed.Reihe(von, p, listOf(m(2003, 1) to m(2003, 6), m(2006, 1) to m(2006, 3)), m(2008, 12), m(2008, 12))
    }

    @Test fun shownInTheWindow() {
        val r = seriesOf()
        // Window before 2003-01: seen 2002-01..2002-12, within it 2002-03..2002-05 above 30
        assertEquals(true, NyFedMessung.didSignal(r, m(2003, 1), 30.0))
        // Window before 2002-03: seen 2001-03..2002-02, not yet
        assertEquals(false, NyFedMessung.didSignal(r, m(2002, 3), 30.0))
        // First month with a warning in the window is 2002-04, last 2003-05
        assertEquals(true, NyFedMessung.didSignal(r, m(2002, 4), 30.0))
        assertEquals(true, NyFedMessung.didSignal(r, m(2003, 5), 30.0))
        assertEquals(false, NyFedMessung.didSignal(r, m(2003, 6), 30.0))
        // Exactly on the threshold does not count
        assertEquals(false, NyFedMessung.didSignal(r, m(2003, 1), 45.0))
        // Values missing before 1999-06
        assertNull(NyFedMessung.didSignal(r, m(1999, 6), 30.0))
    }

    @Test fun baseRateAndHits() {
        val r = seriesOf()
        // Seen from 2000-01 to 2008-12; full windows have the months 2001-01 to 2009-01 (97), 14 of them with a warning
        assertEquals(14.0 / 97, NyFedMessung.baseRate(r, 30.0)!!, 1e-12)
        val e = NyFedMessung.marketDrawdowns(r, listOf(dayOf(2002, 12, 15), dayOf(2006, 7, 3), dayOf(1999, 3, 1)), 30.0)!!
        assertEquals(1, e.treffer)
        assertEquals(2, e.von)
        assertEquals(2002, e.abJahr)
        assertEquals(14.0 / 97, e.grund, 1e-12)
        val n = NyFedMessung.measureRecessions(r, 30.0)!!
        assertEquals(1, n.treffer)
        assertEquals(2, n.von)
        assertNull(NyFedMessung.marketDrawdowns(r, listOf(dayOf(1999, 3, 1)), 30.0))
    }

    @Test fun situationFromTheValue() {
        assertEquals(Tendenz.Richtung.BEARISH, NyFedMessung.situationOf(30.1).richtung)
        assertEquals(Tendenz.Richtung.NEUTRAL, NyFedMessung.situationOf(30.0).richtung)
        assertEquals(Tendenz.Richtung.NEUTRAL, NyFedMessung.situationOf(2.0).richtung)
        assertEquals(Tendenz.AKTIEN, NyFedMessung.situationOf(50.0).ziel)
    }

    @Test fun levelFromMeasurement() {
        // below five cases no measurement, below ten at most level 2
        assertNull(AusblickStaerke.strengthFromMeasurement(4, 4, 0.1))
        assertEquals(AusblickStaerke.Staerke(2, true), AusblickStaerke.strengthFromMeasurement(9, 9, 0.1))
        assertEquals(AusblickStaerke.Staerke(4, true), AusblickStaerke.strengthFromMeasurement(10, 10, 0.1))
        assertEquals(AusblickStaerke.Staerke(0, true), AusblickStaerke.strengthFromMeasurement(3, 10, 0.3))
        assertEquals(AusblickStaerke.Staerke(0, true), AusblickStaerke.strengthFromMeasurement(2, 10, 0.3))
        assertEquals(AusblickStaerke.Staerke(1, true), AusblickStaerke.strengthFromMeasurement(33, 100, 0.3))
        assertEquals(AusblickStaerke.Staerke(2, true), AusblickStaerke.strengthFromMeasurement(4, 10, 0.3))
        assertEquals(AusblickStaerke.Staerke(3, true), AusblickStaerke.strengthFromMeasurement(5, 10, 0.3))
    }

    // ------------------------------------------------------------ bundled files

    private val nyFed: RezessionNyFed.Reihe by lazy { RezessionNyFed.readFrom(text(RezessionNyFed.DATEI))!! }
    private val warn: WarnRueckblick.Datei by lazy { WarnRueckblick.readFrom(text("indikatoren/warnzeichen_rueckblick.json"))!! }

    @Test fun nyFedAgainstSp500Crashes() {
        val hochs = NyFedMessung.runningHighs(warn)
        // Twelve slumps of 20 % or more since 1928, ten of them with values of the series before
        assertEquals(12, hochs.size)
        val e = NyFedMessung.marketDrawdowns(nyFed, hochs)!!
        assertEquals(30.0, e.schwelle, 0.0)
        assertEquals(10, e.von)
        assertEquals(4, e.treffer)
        assertEquals(1961, e.abJahr)
        assertEquals(0.30, e.grund, 0.01)
        // Recounted: highs before which the value seen was above 30 % in the twelve months before
        val treffer = hochs.count { h ->
            val d = LocalDate.ofEpochDay(h.toLong())
            val k = m(d.year, d.monthValue)
            val w = (k - 12 until k).map { nyFed.valueFor(it + 12) }
            w.none { it == null } && w.any { it!! > 30.0 }
        }
        assertEquals(4, treffer)
    }

    @Test fun nyFedAgainstRecessions() {
        val n = NyFedMessung.measureRecessions(nyFed)!!
        assertEquals(9, n.von)
        assertEquals(8, n.treffer)
        // the same count as the display's track record
        val b = RezessionNyFed.balanceOf(nyFed)!!
        assertEquals(b.treffer, n.treffer)
        assertEquals(b.von, n.von)
    }

    @Test fun strengthMeasuredInOutlook() {
        // 4 of 10 against a base rate of 30 %: lead 10 points, level 2
        assertEquals(AusblickStaerke.Staerke(2, true), AusblickStaerke.strengthForSignal(NyFedMessung.SCHLUESSEL, null, warn, nyFed))
        // Without a series or without a review the level stays set
        val gesetzt = AusblickStaerke.strengthForSignal(NyFedMessung.SCHLUESSEL, null, warn, null)
        assertEquals(false, gesetzt.gemessen)
        assertEquals(false, AusblickStaerke.strengthForSignal(NyFedMessung.SCHLUESSEL, null, null, nyFed).gemessen)
        // The weight in the overall outlook corresponds to the measured level
        assertEquals(2, gesetzt.stufe)
        // Other signals stay as they were
        assertEquals(false, AusblickStaerke.strengthForSignal("rezession", null, warn, nyFed).gemessen)
    }

    @Test fun inputInOverallOutlook() {
        val q = Ausblickgesamt.quelle(NyFedMessung.SCHLUESSEL)
        assertEquals(setOf(Ausblickgesamt.Horizont.MITTEL), q.horizonte)
        assertEquals("fruehsignale", Ausblickgesamt.sectionOf(NyFedMessung.SCHLUESSEL))
        assertEquals(Ausblickgesamt.quelle("rezession").gruppe, q.gruppe)
        assertNotNull(q.gruppe)
        fun b(k: String, r: Tendenz.Richtung) = Ausblickgesamt.Beitrag(k, k, Tendenz.AKTIEN, r)
        // Bets and yield curve count as one unit; alone the yield curve carries its own weight
        val beide = Ausblickgesamt.groupUnits(listOf(b("rezession", Tendenz.Richtung.BULLISH), b(NyFedMessung.SCHLUESSEL, Tendenz.Richtung.BEARISH)))
        assertEquals(1, beide.size)
        assertEquals(2, beide[0].mitglieder)
        assertEquals(1.2, beide[0].gewicht, 1e-9)
        assertEquals((1.2 - 0.6) / 1.8, beide[0].wert, 1e-9)
        val allein = Ausblickgesamt.groupUnits(listOf(b(NyFedMessung.SCHLUESSEL, Tendenz.Richtung.BEARISH)))
        assertEquals(0.6, allein[0].gewicht, 1e-9)
        assertEquals(Tendenz.Richtung.BEARISH, allein[0].richtung)
        // Today's value of the file
        val (_, p) = RezessionNyFed.currentOne(nyFed)!!
        assertEquals(if (p > 30.0) Tendenz.Richtung.BEARISH else Tendenz.Richtung.NEUTRAL, NyFedMessung.situationOf(p).richtung)
    }

    // ------------------------------------------------------------ Credit growth

    private fun countryOf(a3: String, von: Int, kredit: List<Double?>, krisen: List<Int>) =
        HistorieJst.Land(a3, von, emptyMap(), kredit, krisen)

    @Test fun creditExample() {
        // Country A: credit rises by 25 points from 2000 to 2005, then flat; crisis 2008
        val a = countryOf("AAA", 2000, listOf(50.0, 55.0, 60.0, 65.0, 70.0, 75.0, 75.0, 75.0, 75.0, 75.0, 75.0, null, 80.0, 80.0, 80.0, 80.0), listOf(2008))
        assertEquals(25.0, KreditMessung.creditRise(a, 2005)!!, 1e-9)
        assertEquals(20.0, KreditMessung.creditRise(a, 2006)!!, 1e-9)
        assertEquals(15.0, KreditMessung.creditRise(a, 2007)!!, 1e-9)
        assertNull(KreditMessung.creditRise(a, 2004))
        assertNull(KreditMessung.creditRise(a, 2011))
        assertNull(KreditMessung.creditRise(a, 2016))
        val d = HistorieJst.Datei("2026-11-12", 2015, mapOf("AAA" to a), emptyList(), "")
        val b = KreditMessung.balanceOf(d)!!
        // 2005 to 2010 are counted (2011 and 2016 without a value, from 2011 follow-up years up to 2015 are missing)
        assertEquals(6, b.alle)
        assertEquals(2005, b.von)
        assertEquals(2010, b.bis)
        // Rise of 20 points or more: 2005 and 2006, both with the 2008 crisis in the five years after
        assertEquals(2, b.faelle)
        assertEquals(2, b.mitKrise)
        // Across all years: 2005, 2006, 2007 see 2008 in the following years, 2008 to 2010 do not (the crisis year itself does not count)
        assertEquals(3, b.alleMitKrise)
        assertEquals(1.0, b.quote, 1e-9)
        assertEquals(0.5, b.grund, 1e-9)
        assertEquals(1, b.laender)
    }

    @Test fun creditFromTheTable() {
        val d = JstTestdaten.datei
        val b = KreditMessung.balanceOf(d)!!
        assertEquals(18, b.laender)
        assertTrue(b.faelle > 100 && b.mitKrise in 1..b.faelle)
        assertTrue(b.bis <= d.ende - KreditMessung.JAHRE)
        // Recounted
        var faelle = 0
        var mit = 0
        for (l in d.laender.values) for (i in 5 until l.kredit.size) {
            val jahr = l.von + i
            if (jahr + 5 > d.ende) continue
            val x = l.kredit[i] ?: continue
            val y = l.kredit[i - 5] ?: continue
            if (x - y >= 20.0) { faelle++; if ((1..5).any { (jahr + it) in l.krisen }) mit++ }
        }
        assertEquals(faelle, b.faelle)
        assertEquals(mit, b.mitKrise)
    }
}
