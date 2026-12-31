package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Optionsanalyse.Kontrakt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Trend from highs and lows, chart formations on artificial price series, rolling of a sold put.
class Fassung078TrendFormationenTest {

    // Closing prices straight from support point to support point (candle, price); high and low half a point either side.
    private class Reihe(val h: List<Double>, val l: List<Double>, val c: List<Double>)

    private fun seriesOf(vararg punkte: Pair<Int, Double>): Reihe {
        val c = ArrayList<Double>()
        punkte.toList().zipWithNext { a, b ->
            for (i in a.first until b.first) c += a.second + (b.second - a.second) * (i - a.first) / (b.first - a.first)
        }
        c += punkte.last().second
        return Reihe(c.map { it + 0.5 }, c.map { it - 0.5 }, c)
    }

    private fun mirrored(r: Reihe) = Reihe(r.l.map { 300 - it }, r.h.map { 300 - it }, r.c.map { 300 - it })

    private val aufwaerts = arrayOf(0 to 100.0, 15 to 80.0, 30 to 110.0, 40 to 95.0, 55 to 130.0, 65 to 115.0, 80 to 150.0)

    @Test fun decompositionFindsHighsAndLows() {
        val r = seriesOf(*aufwaerts)
        val z = Markttechnik.splitApart(r.h, r.l, r.c)
        // From the first low on the turning points alternate (before that at most the start of the series counts as a high)
        val p = z.punkte.filter { it.index >= 15 }
        assertEquals(listOf(15, 30, 40, 55, 65), p.map { it.index })
        assertEquals(listOf(false, true, false, true, false), p.map { it.hoch })
        assertEquals(110.5, p[1].wert, 1e-9)
        assertEquals(94.5, p[2].wert, 1e-9)
        assertEquals(80, z.kandidat?.index)
        assertTrue(z.kandidat!!.hoch)
    }

    @Test fun smallFluctuationIsNoPoint() {
        // Pullback of two points with a mean range of just over one point: below the minimum size
        val r = seriesOf(0 to 100.0, 15 to 80.0, 30 to 110.0, 32 to 108.0, 45 to 130.0)
        val z = Markttechnik.splitApart(r.h, r.l, r.c)
        assertEquals(listOf(15), z.punkte.filter { !it.hoch }.map { it.index })
        assertEquals(45, z.kandidat?.index)
    }

    @Test fun uptrendWithBreakLevelAtLastLow() {
        val r = seriesOf(*aufwaerts)
        val la = Markttechnik.situationOf(r.h, r.l, r.c)
        assertEquals(Markttechnik.Zustand.AUF, la.zustand)
        assertEquals(114.5, la.marke!!, 1e-9)
        assertEquals(65, la.markeIndex)
        val s = Markttechnik.suggestedStop(r.h, r.l, r.c)!!
        assertEquals(114.5, s.kurs, 1e-9)
        assertEquals((1 - 114.5 / 150.0) * 100, s.abstandPct, 1e-9)
    }

    @Test fun correctionAboveLastLowKeepsTrendIntact() {
        val r = seriesOf(*aufwaerts, 88 to 130.0)
        val la = Markttechnik.situationOf(r.h, r.l, r.c)
        assertEquals(Markttechnik.Zustand.AUF, la.zustand)
        assertEquals(114.5, la.marke!!, 1e-9)
    }

    @Test fun priceBelowLastLowBreaksUptrend() {
        val r = seriesOf(*aufwaerts, 100 to 105.0)
        val la = Markttechnik.situationOf(r.h, r.l, r.c)
        assertEquals(Markttechnik.Zustand.AUF_GEBROCHEN, la.zustand)
        assertEquals(114.5, la.marke!!, 1e-9)
        assertNull(Markttechnik.suggestedStop(r.h, r.l, r.c))
    }

    @Test fun downtrendAndItsBreakMirrored() {
        val ab = mirrored(seriesOf(*aufwaerts))
        val la = Markttechnik.situationOf(ab.h, ab.l, ab.c)
        assertEquals(Markttechnik.Zustand.AB, la.zustand)
        assertEquals(300 - 114.5, la.marke!!, 1e-9)
        assertNull(Markttechnik.suggestedStop(ab.h, ab.l, ab.c))
        val bruch = mirrored(seriesOf(*aufwaerts, 100 to 105.0))
        assertEquals(Markttechnik.Zustand.AB_GEBROCHEN, Markttechnik.situationOf(bruch.h, bruch.l, bruch.c).zustand)
    }

    @Test fun noSequenceNoTrend() {
        // Higher high but lower low
        val r = seriesOf(0 to 100.0, 15 to 80.0, 30 to 110.0, 45 to 70.0, 65 to 120.0)
        assertEquals(Markttechnik.Zustand.KEINER, Markttechnik.situationOf(r.h, r.l, r.c).zustand)
        val kurz = seriesOf(0 to 100.0, 5 to 101.0)
        val la = Markttechnik.situationOf(kurz.h, kurz.l, kurz.c)
        assertEquals(Markttechnik.Zustand.KEINER, la.zustand)
        assertNull(la.marke)
    }

    @Test fun linesForTheChart() {
        val r = seriesOf(*aufwaerts)
        val la = Markttechnik.situationOf(r.h, r.l, r.c)
        val li = Markttechnik.lineSet(la, r.c.size)
        assertEquals(r.c.size, li.verlauf.size)
        assertEquals(110.5, li.punkte[30]!!, 1e-9)
        assertNull(li.punkte[31])
        // Course straight between high (30) and low (40)
        assertEquals((110.5 + 94.5) / 2, li.verlauf[35]!!, 1e-9)
        assertEquals(150.5, li.verlauf[80]!!, 1e-9)
        assertNull(li.marke[64])
        assertEquals(114.5, li.marke[65]!!, 1e-9)
        assertEquals(114.5, li.marke[80]!!, 1e-9)
    }

    @Test fun chartIndicatorTrendYieldsThreeLines() {
        val r = seriesOf(*aufwaerts)
        val kerzen = r.c.indices.map { Candle(it * 86_400_000L, r.c[it], r.h[it], r.l[it], r.c[it]) }
        val i = ChartIndikatoren.Indikator.von("trend")!!
        assertEquals(ChartIndikatoren.Ort.KURS, i.ort)
        val e = ChartIndikatoren.calculateIt(i, kerzen) { it / 86_400_000L }
        assertEquals(3, e.linien.size)
        assertEquals(ChartIndikatoren.Art.PUNKTE, e.linien[1].art)
        assertEquals(114.5, e.linien[2].werte.last()!!, 1e-9)
    }

    // ------------------------------------------------------------ Formations

    private val doppeltop = arrayOf(0 to 100.0, 20 to 80.0, 40 to 120.0, 50 to 108.0, 60 to 120.5, 75 to 95.0)
    private val sks = arrayOf(0 to 100.0, 15 to 70.0, 30 to 100.0, 38 to 88.0, 50 to 112.0, 60 to 88.0, 68 to 100.0, 85 to 70.0)

    @Test fun doubleTopOnlyWithNecklineBreak() {
        val r = seriesOf(*doppeltop)
        val t = Chartformationen.recognize(r.h, r.l, r.c).last()
        assertEquals("doppeltop", t.art)
        assertEquals(-1, t.richtung)
        assertEquals(40, t.von)
        assertEquals(107.5, t.linie, 1e-9)
        // First close below 107.5
        assertEquals(68, t.bis)
        assertTrue(r.c[67] >= 107.5 && r.c[68] < 107.5)
        // Before the break the formation does not exist
        val vorher = seriesOf(0 to 100.0, 20 to 80.0, 40 to 120.0, 50 to 108.0, 60 to 120.5, 66 to 110.3)
        assertTrue(Chartformationen.recognize(vorher.h, vorher.l, vorher.c).none { it.art == "doppeltop" })
    }

    @Test fun doubleTopExpiresWithNewHighOrTooWideGap() {
        // Second high 8 % above the first
        val weit = seriesOf(0 to 100.0, 20 to 80.0, 40 to 120.0, 50 to 108.0, 62 to 130.0, 80 to 95.0)
        assertTrue(Chartformationen.recognize(weit.h, weit.l, weit.c).none { it.art == "doppeltop" })
    }

    @Test fun doubleBottomMirrored() {
        val r = mirrored(seriesOf(*doppeltop))
        val t = Chartformationen.recognize(r.h, r.l, r.c).last()
        assertEquals("doppelboden", t.art)
        assertEquals(1, t.richtung)
        assertEquals(68, t.bis)
        assertEquals(300 - 107.5, t.linie, 1e-9)
    }

    @Test fun headAndShouldersAndInverse() {
        val r = seriesOf(*sks)
        val t = Chartformationen.recognize(r.h, r.l, r.c).last()
        assertEquals("sks", t.art)
        assertEquals(-1, t.richtung)
        assertEquals(30, t.von)
        assertEquals(87.5, t.linie, 1e-9)
        assertTrue(r.c[t.bis] < 87.5 && r.c[t.bis - 1] >= 87.5)
        val u = mirrored(r)
        val tu = Chartformationen.recognize(u.h, u.l, u.c).last()
        assertEquals("sks_umgekehrt", tu.art)
        assertEquals(1, tu.richtung)
        assertEquals(t.bis, tu.bis)
        // Head not above the shoulders: no head and shoulders
        val flach = seriesOf(0 to 100.0, 15 to 70.0, 30 to 100.0, 38 to 88.0, 50 to 100.5, 60 to 88.0, 68 to 100.0, 85 to 70.0)
        assertTrue(Chartformationen.recognize(flach.h, flach.l, flach.c).none { it.art == "sks" })
    }

    @Test fun symmetricalTriangleWithUpwardBreakout() {
        val r = seriesOf(0 to 100.0, 15 to 70.0, 30 to 110.0, 40 to 84.0, 50 to 106.0, 58 to 90.0, 70 to 112.0)
        val t = Chartformationen.recognize(r.h, r.l, r.c).last()
        assertEquals("dreieck_sym", t.art)
        assertEquals(1, t.richtung)
        assertEquals(30, t.von)
        assertTrue(t.bis in 59..70)
        assertTrue(r.c[t.bis] > t.linie && r.c[t.bis - 1] <= 110.5 - 0.2 * (t.bis - 1 - 30))
    }

    @Test fun ascendingAndDescendingTriangle() {
        // Highs level at 110, lows rising; breakout upwards
        val auf = seriesOf(0 to 100.0, 15 to 70.0, 30 to 110.0, 40 to 84.0, 50 to 110.0, 58 to 94.0, 70 to 118.0)
        val t = Chartformationen.recognize(auf.h, auf.l, auf.c).last()
        assertEquals("dreieck_auf", t.art)
        assertEquals(1, t.richtung)
        val ab = mirrored(auf)
        val u = Chartformationen.recognize(ab.h, ab.l, ab.c).last()
        assertEquals("dreieck_ab", u.art)
        assertEquals(-1, u.richtung)
    }

    @Test fun straightRiseWithoutPattern() {
        val r = seriesOf(0 to 100.0, 120 to 220.0)
        assertTrue(Chartformationen.recognize(r.h, r.l, r.c).isEmpty())
    }

    @Test fun interpretationOnlyShortlyAfterBreakout() {
        val r = seriesOf(*doppeltop)
        val tage = r.c.indices.map { 20_000L + it }
        val d = Chartformationen.patternReading(tage, r.h, r.l, r.c)!!
        assertEquals("formation", d.art)
        assertEquals("doppeltop", d.lage)
        assertEquals(-1, d.stufe)
        assertEquals(7.0, d.wert, 1e-9)
        assertEquals(20_068L, d.kreuzTag)
        assertEquals(Indikatoren.Tendenz.NEGATIV, Indikatoren.tendencyOf(d))
        // Eleven trading days after the breakout it is no longer named
        val spaeter = seriesOf(*doppeltop, 79 to 94.0)
        assertNull(Chartformationen.patternReading(spaeter.c.indices.map { 20_000L + it }, spaeter.h, spaeter.l, spaeter.c))
    }

    // ------------------------------------------------------------ Rolling

    private val jetzt = 20_833L * 86_400L
    private fun dayOf(n: Int) = jetzt / 86_400L * 86_400L + n * 86_400L
    private fun put(strike: Double, tage: Int, geld: Double, brief: Double) = Kontrakt(false, strike, dayOf(tage), (geld + brief) / 2, geld, brief, 10, 100, 0.4)
    private fun call(strike: Double, tage: Int, geld: Double) = Kontrakt(true, strike, dayOf(tage), geld, geld, geld + 0.1, 10, 100, 0.4)

    private val kette = listOf(
        put(100.0, 12, 4.8, 5.0),
        put(100.0, 30, 6.0, 6.2), put(95.0, 30, 3.5, 3.7),
        put(100.0, 47, 6.9, 7.1), put(95.0, 47, 4.6, 4.8), put(90.0, 47, 2.9, 3.1), put(105.0, 47, 9.8, 10.0),
        put(100.0, 75, 8.2, 8.5), put(95.0, 75, 5.9, 6.1), put(90.0, 75, 5.0, 5.2), put(85.0, 75, 2.6, 2.8),
        put(100.0, 110, 9.5, 9.9),
        call(100.0, 40, 2.1), call(105.0, 40, 1.0), call(95.0, 40, 4.2), call(100.0, 75, 3.4),
    )

    @Test fun pressureLevels() {
        assertEquals(RollHelfer.Druck.KEINER, RollHelfer.assignmentPressure(110.0, 100.0))
        assertEquals(RollHelfer.Druck.NAHE, RollHelfer.assignmentPressure(103.0, 100.0))
        assertEquals(RollHelfer.Druck.NAHE, RollHelfer.assignmentPressure(100.0, 100.0))
        assertEquals(RollHelfer.Druck.IM_GELD, RollHelfer.assignmentPressure(99.99, 100.0))
        assertEquals(RollHelfer.Druck.KEINER, RollHelfer.assignmentPressure(0.0, 100.0))
    }

    @Test fun noSuggestionWithoutPressure() {
        assertNull(RollHelfer.calculateIt(110.0, 100.0, dayOf(12) / 86_400L, kette, jetzt))
    }

    @Test fun rollingToSameAndLowerStrike() {
        val e = RollHelfer.calculateIt(97.0, 100.0, dayOf(12) / 86_400L, kette, jetzt)!!
        assertEquals(RollHelfer.Druck.IM_GELD, e.druck)
        // Buyback at the ask price of the sold put
        assertEquals(5.0, e.rueckkauf, 1e-9)
        // Only terms of 45 to 90 days, the nearest and the furthest expiry each; no higher strike
        assertEquals(listOf(47, 47, 75, 75), e.vorschlaege.map { it.tage })
        assertEquals(listOf(100.0, 95.0, 100.0, 90.0), e.vorschlaege.map { it.kontrakt.strike })
        assertEquals(listOf(false, true, false, true), e.vorschlaege.map { it.tiefer })
        // Same strike: 6.9 - 5.0 credit
        assertEquals(1.9, e.vorschlaege[0].netto, 1e-9)
        assertEquals(6.9, e.vorschlaege[0].praemie, 1e-9)
        // 47 days: below 100 none yields a credit, so the next one below with a cost
        assertEquals(-0.4, e.vorschlaege[1].netto, 1e-9)
        // 75 days: 90 is the lowest strike without cost (5.0 - 5.0), 85 would cost
        assertEquals(0.0, e.vorschlaege[3].netto, 1e-9)
        // After assignment: call from the put's strike on, term close to 45 days
        assertEquals(100.0, e.call!!.strike, 1e-9)
        assertEquals(dayOf(40), e.call!!.verfall)
    }

    @Test fun nearStrikeWithoutCallNote() {
        val e = RollHelfer.calculateIt(102.0, 100.0, dayOf(12) / 86_400L, kette, jetzt)!!
        assertEquals(RollHelfer.Druck.NAHE, e.druck)
        assertNull(e.call)
        assertFalse(e.vorschlaege.isEmpty())
    }

    @Test fun buybackFallbackWhenContractIsMissingInChain() {
        val ohne = kette.drop(1)
        assertNull(RollHelfer.calculateIt(97.0, 100.0, dayOf(12) / 86_400L, ohne, jetzt))
        val e = RollHelfer.calculateIt(97.0, 100.0, dayOf(12) / 86_400L, ohne, jetzt, 5.5)!!
        assertEquals(5.5, e.rueckkauf, 1e-9)
        assertEquals(6.9 - 5.5, e.vorschlaege[0].netto, 1e-9)
        assertNotNull(e.call)
    }

    @Test fun onlyExpiriesLaterThanTheSoldPut() {
        // Sold put still has 47 days to run: it is only rolled to the expiry after that
        val e = RollHelfer.calculateIt(97.0, 100.0, dayOf(47) / 86_400L, kette, jetzt)!!
        assertEquals(7.1, e.rueckkauf, 1e-9)
        assertTrue(e.vorschlaege.all { it.tage == 75 })
    }
}
