package app.tryfolio.engine

import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.engine.WarnRueckblick.Reihe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Reviews: warning phases before 1970 (negative days), Shiller P/E as the source's monthly value, Buffett indicator with the
// Wilshire 5000 as in the app and before that with the appended flow of funds account, the two bundled files.
class Fassung078RueckblickWarnphasenTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private fun yearFor(t: Int) = LocalDate.ofEpochDay(t.toLong()).year

    // ------------------------------------------------------------ Warning phases and negative days

    // State 1, at the named positions 3 (warning)
    private fun zustand(n: Int, vararg warn: IntRange) = IntArray(n) { i -> if (warn.any { i in it }) 3 else 1 }

    @Test fun warningPhasesBefore1970Count() {
        // All days before 1970. Two warning phases; the first is followed by a slump, the second is not.
        val tage = LongArray(3000) { -15_000L + it }
        val z = zustand(3000, 400..450, 1500..1550)
        val einbruch = WarnRueckblick.Ereignis(20, tage[500].toInt(), tage[600].toInt(), 30.0)
        val b = WarnRueckblick.balanceOf("x", tage, z, 3, listOf(einbruch))
        assertEquals(2, b.phasen)
        assertEquals(1, b.phasenTreffer)
        assertEquals(1, b.fehlalarme)
        assertEquals(0, b.offen)
        assertEquals(listOf(tage[400], tage[450], tage[1500], tage[1550]).map { it.toInt() }, b.phasenListe)
        assertEquals(1 to 1, b.auswertbar to b.treffer)
        assertEquals(-15_000, b.ab)
    }

    @Test fun warningPhaseAcross1970() {
        // Days -200 to 199, warning from day -100 to 100: one phase, not cut at the turn of the year 1970
        val tage = LongArray(400) { -200L + it }
        val b = WarnRueckblick.balanceOf("x", tage, zustand(400, 100..300), 3, emptyList())
        assertEquals(listOf(-100, 100), b.phasenListe)
        // Phases that begin or end exactly on day -1, 0 or 1
        val p = WarnRueckblick.phasesOf(longArrayOf(-400, -1, 0, 1, 400), booleanArrayOf(true, true, true, true, true), 183)
        assertEquals(listOf(listOf(-400L, -400L), listOf(-1L, 1L), listOf(400L, 400L)), p.map { it.toList() })
    }

    @Test fun calculationIndependentOfDaySign() {
        // The same series once entirely before, once across and once after 1970: same numbers, only shifted
        val n = 4000
        val kurs = DoubleArray(n) { 100.0 + 40.0 * kotlin.math.sin(it / 150.0) + it * 0.01 }
        val z = IntArray(n) { i -> if (i < 50) 0 else if ((i / 90) % 4 == 0) 3 else 1 }
        fun runOnce(start: Long): List<Any?> {
            val tage = LongArray(n) { start + it }
            val ev = WarnRueckblick.eventList(tage, kurs)
            val b = WarnRueckblick.balanceOf("x", tage, z, 3, ev)
            val a = ZeichenRueckblick.alarmFor("x", tage, IntArray(n) { if (z[it] == 3) 2 else z[it] }, ev.map { it.tief.toLong() }, null)!!
            val w = ZeichenRueckblick.findTurnpoints(kurs)
            return listOf(
                ev.map { listOf(it.stufe, it.hoch - start, it.tief - start, it.tiefe, it.erholt?.let { e -> e - start }) },
                b.ab - start, b.auswertbar, b.treffer, b.auswertbar10, b.treffer10, b.phasen, b.phasenTreffer, b.fehlalarme, b.offen,
                b.vorlaufMittel, b.zeitAnteil, b.phasenListe.map { it - start },
                a.ab - start, a.phasen, a.mitBoden, a.fehlalarme, a.offen, a.boeden, a.erfuellt, a.zeit,
                w.boeden.map { it.hoch to it.tief }, ZeichenRueckblick.returnAfter(tage, kurs, 10),
            )
        }
        val nach = runOnce(10_000L)
        assertTrue((nach[6] as Int) > 3)
        assertEquals(nach, runOnce(-20_000L))
        assertEquals(nach, runOnce(-2_000L))
        // Price patterns and bear markets compute with calendar dates or distances: years before 1970 count like all others
        val tage = LongArray(n) { -20_000L + it }
        val m = Kursmuster.calculateIt("x", tage, kurs, true)!!
        assertEquals(LocalDate.ofEpochDay(-20_000L).year + 1, m.vonJahr)
        assertEquals(m.bisJahr - m.vonJahr + 1, m.zyklus.sumOf { it.anzahl })
    }

    // ------------------------------------------------------------ Shiller P/E

    @Test fun capeIsTheSourceMonthlyValue() {
        // Monthly values as in the source (September 1929 and the months around the high in March 2000)
        fun dayOf(j: Int, m: Int, t: Int = 1) = LocalDate.of(j, m, t).toEpochDay()
        val monate = listOf(dayOf(1929, 8) to 31.48, dayOf(1929, 9) to 32.564, dayOf(1999, 12) to 44.198, dayOf(2000, 1) to 43.773, dayOf(2000, 2) to 42.186, dayOf(2000, 3) to 43.221)
        val cape = Reihe(monate.map { it.first }.toLongArray(), monate.map { it.second }.toDoubleArray(), WarnRueckblick.VERZUG_CAPE, 70)
        // The daily price is far above the monthly mean: the value remains that of the source
        val sp = Reihe(longArrayOf(dayOf(1929, 9, 16), dayOf(2000, 3, 24)), doubleArrayOf(31.86, 1527.46))
        val q = WarnRueckblick.Quellen(mapOf(WarnRueckblick.R_CAPE to cape, WarnRueckblick.R_SP to sp))
        assertEquals(32.564, ZeichenRueckblick.cape(q, dayOf(1929, 9, 16))!!, 1e-9)
        assertEquals(43.221, ZeichenRueckblick.cape(q, dayOf(2000, 3, 24))!!, 1e-9)
        assertEquals(44.198, ZeichenRueckblick.cape(q, dayOf(1999, 12, 31))!!, 1e-9)
        // The month is still missing: the month before applies, but not longer than CAPE_ALTER days
        assertEquals(43.221, ZeichenRueckblick.cape(q, dayOf(2000, 4, 20))!!, 1e-9)
        assertNull(ZeichenRueckblick.cape(q, dayOf(2000, 6, 15)))
        assertNull(ZeichenRueckblick.cape(q, dayOf(1929, 7, 31)))
    }

    @Test fun capeInTheFile() {
        val d = ZeichenRueckblick.readFrom(asset(ZeichenRueckblick.DATEI).readText(Charsets.UTF_8))!!
        fun cape(j: Int) = d.blasen.first { yearFor(it.hoch) == j }.werte.first { it.id == Blasen.CAPE }
        // September 1929: 32.6. March 2000: 43.2, maximum in the year before 44.2 (December 1999)
        assertEquals(32.56, cape(1929).wert, 0.005)
        assertEquals(43.22, cape(2000).wert, 0.005)
        assertEquals(44.2, cape(2000).zusatz!!, 0.005)
        assertEquals(Ampel.ROT, ZeichenRueckblick.trafficLightOf(cape(1929)))
        assertEquals(Ampel.ROT, ZeichenRueckblick.trafficLightOf(cape(2000)))
        // The marks of the bubble detector name the same monthly values
        assertEquals(44.2, Blasen.VERGLEICHE.getValue(Blasen.CAPE).first { it.vonJahr == 1999 }.wert!!, 0.05)
    }

    // ------------------------------------------------------------ Buffett indicator

    private val t0 = 10_000L

    @Test fun buffettWithWilshireAsInTheApp() {
        // Wilshire 14,000 points, GDP 10 trillion dollars (in millions): 140 % like Blasen.buffett in the app
        val bip = Reihe(longArrayOf(t0), doubleArrayOf(1.0e7), WarnRueckblick.VERZUG_BIP, 120)
        val wilshire = Reihe(LongArray(60) { t0 + 40 + it }, DoubleArray(60) { 14_000.0 })
        // The flow of funds account would be lower; with a Wilshire value it does not count
        val z1 = Reihe(longArrayOf(t0 - 80), doubleArrayOf(1.2e7), WarnRueckblick.VERZUG_Z1, 120)
        val sp = Reihe(LongArray(200) { t0 - 100 + it }, DoubleArray(200) { 1000.0 })
        val q = WarnRueckblick.Quellen(
            mapOf(WarnRueckblick.R_BIP to bip, WarnRueckblick.R_WILSHIRE to wilshire, WarnRueckblick.R_AKTIEN_WERT to z1, WarnRueckblick.R_SP to sp),
        )
        val (wert, b) = WarnRueckblick.buffettValues(q, t0 + 50)!!
        assertEquals(Blasen.buffett(14_000.0, 1.0e13)!!.wert, Blasen.buffett(wert, b)!!.wert, 1e-9)
        assertEquals(140.0, ZeichenRueckblick.bubbleValuesAt(q, t0 + 50).getValue(Blasen.BUFFETT), 1e-9)
        // Before the start of the Wilshire series: flow of funds account, 12 trillion divided by 10 trillion
        assertEquals(120.0, ZeichenRueckblick.bubbleValuesAt(q, t0 + 35).getValue(Blasen.BUFFETT), 1e-9)
        // Without GDP no value
        assertNull(WarnRueckblick.buffettValues(WarnRueckblick.Quellen(mapOf(WarnRueckblick.R_WILSHIRE to wilshire)), t0 + 50))
    }

    @Test fun flowOfFundsSplicedOntoWilshire() {
        // 16 quarters of flow of funds account (millions of dollars); the Wilshire begins in the fifth quarter and is 10 % higher
        // in the first eight common quarters, 50 % after that
        val z1 = Reihe(LongArray(16) { t0 + it * 91L }, DoubleArray(16) { 1.0e6 * (it + 1) }, WarnRueckblick.VERZUG_Z1, 120)
        val ab = t0 + 4 * 91L - 30
        val wilshire = Reihe(LongArray(1200) { ab + it }, DoubleArray(1200) { i ->
            val quartal = ((ab + i - t0 + 45) / 91).toInt()
            1000.0 * (quartal + 1) * (if (quartal < 12) 1.1 else 1.5)
        })
        assertEquals(1.1, WarnRueckblick.spliceFactor(z1, wilshire)!!, 1e-9)
        val a = WarnRueckblick.splicedSeries(z1, wilshire)
        assertEquals(1.1e6, a.werte[0], 1e-3)
        assertEquals(z1.tage.toList(), a.tage.toList())
        assertEquals(z1.verzug to z1.maxAlter, a.verzug to a.maxAlter)
        // Too few common quarters or no Wilshire: series unchanged
        val kurz = Reihe(LongArray(200) { ab + it }, DoubleArray(200) { 5000.0 })
        assertNull(WarnRueckblick.spliceFactor(z1, kurz))
        assertSame(z1, WarnRueckblick.splicedSeries(z1, kurz))
        assertSame(z1, WarnRueckblick.splicedSeries(z1, null))
        assertEquals(8, WarnRueckblick.ANSCHLUSS_QUARTALE)
    }

    @Test fun buffettInTheFile() {
        val d = ZeichenRueckblick.readFrom(asset(ZeichenRueckblick.DATEI).readText(Charsets.UTF_8))!!
        fun buffett(j: Int) = d.blasen.first { yearFor(it.hoch) == j }.werte.first { it.id == Blasen.BUFFETT }
        // March 2000 with the Wilshire 5000: just below the red threshold of the app (red there means: higher than 2000)
        assertTrue(buffett(2000).wert in 145.0..150.0)
        assertEquals(150.0, Blasen.SCHWELLEN.getValue(Blasen.BUFFETT).rot, 0.0)
        assertEquals(Ampel.GELB, ZeichenRueckblick.trafficLightOf(buffett(2000)))
        assertEquals(Ampel.ROT, ZeichenRueckblick.trafficLightOf(buffett(2020)))
        assertEquals(Ampel.ROT, ZeichenRueckblick.trafficLightOf(buffett(2022)))
        // Before 1989 from the appended flow of funds account
        assertEquals(Ampel.GRUEN, ZeichenRueckblick.trafficLightOf(buffett(1987)))
        assertTrue(buffett(1987).wert in 60.0..80.0)
    }

    // ------------------------------------------------------------ Warning signs file

    @Test fun warningSignFileWithPhasesBefore1970() {
        val d = WarnRueckblick.readFrom(asset("indikatoren/warnzeichen_rueckblick.json").readText(Charsets.UTF_8))
        assertNotNull(d)
        val sp = d!!.indizes.first { it.id == "sp500" }
        assertTrue(sp.von < 0)
        for (ix in d.indizes) for (b in ix.zeichen) {
            assertEquals("${ix.id} ${b.id}", b.phasen, b.phasenTreffer + b.fehlalarme + b.offen)
            assertEquals("${ix.id} ${b.id}", b.phasen * 2, b.phasenListe.size)
            assertEquals("${ix.id} ${b.id}", b.phasenListe.sorted(), b.phasenListe)
        }
        // Signs with data before 1970 also carry warning phases from that time
        for (id in listOf(WarnRueckblick.TREND, WarnRueckblick.HITZE, WarnRueckblick.SAHM, WarnRueckblick.CAPE, WarnRueckblick.KGV)) {
            val b = sp.zeichen.first { it.id == id }
            assertTrue(id, b.ab < 0 && b.phasenListe.first() < 0)
        }
        // The downturn of 1929 was in a warning phase of the trend
        val trend = sp.zeichen.first { it.id == WarnRueckblick.TREND }
        assertTrue(trend.phasenListe.chunked(2).any { yearFor(it[0]) <= 1930 && yearFor(it[1]) >= 1930 })
    }
}
