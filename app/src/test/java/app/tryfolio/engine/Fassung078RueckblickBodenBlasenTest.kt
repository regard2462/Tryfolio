package app.tryfolio.engine

import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.engine.WarnRueckblick.Reihe
import app.tryfolio.i18n.MarktzeichenTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Review for bottom signs and bubble detector: large bottoms from the daily series, values of the signs at low and
// high, phases and false alarms, classification with the thresholds from Boden and Blasen, the bundled file.
class Fassung078RueckblickBodenBlasenTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    // Support points (position, price), evenly in between
    private fun pricesOf(vararg punkte: Pair<Int, Double>): DoubleArray = DoubleArray(punkte.last().first + 1) { i ->
        val b = punkte.indexOfFirst { it.first >= i }
        if (b == 0) punkte[0].second else {
            val (i0, k0) = punkte[b - 1]
            val (i1, k1) = punkte[b]
            k0 + (k1 - k0) * (i - i0) / (i1 - i0)
        }
    }

    @Test fun majorBottomNeedsDrawdownAndRecovery() {
        // 100 -> 200, -30 % to 140, +25 % to 175 (too little), -50 % from the high to 100, +60 % to 160
        val k = pricesOf(0 to 100.0, 100 to 200.0, 200 to 140.0, 300 to 175.0, 400 to 100.0, 500 to 160.0, 600 to 160.0)
        val w = ZeichenRueckblick.findTurnpoints(k)
        assertEquals(1, w.boeden.size)
        assertEquals(100, w.boeden[0].hoch)
        assertEquals(400, w.boeden[0].tief)
        assertNull(w.offenAb)
        // Decline below 20 %: no bottom
        assertTrue(ZeichenRueckblick.findTurnpoints(pricesOf(0 to 100.0, 100 to 81.0, 200 to 200.0)).boeden.isEmpty())
        // Low without recovery by half: open from the high on
        val offen = ZeichenRueckblick.findTurnpoints(pricesOf(0 to 100.0, 50 to 200.0, 100 to 150.0, 150 to 180.0))
        assertTrue(offen.boeden.isEmpty())
        assertEquals(50, offen.offenAb)
        assertEquals(20.0, ZeichenRueckblick.RUECKGANG_AB, 0.0)
        assertEquals(50.0, ZeichenRueckblick.ERHOLUNG_AB, 0.0)
    }

    @Test fun twelveMonthsLater() {
        val tage = LongArray(800) { 1000L + it }
        val k = pricesOf(0 to 100.0, 365 to 150.0, 799 to 150.0)
        assertEquals(50.0, ZeichenRueckblick.returnAfter(tage, k, 0)!!, 1e-9)
        // Series ends before the year is over
        assertNull(ZeichenRueckblick.returnAfter(tage, k, 500))
    }

    @Test fun phasesAlsoBefore1970() {
        // Days before 1970 are negative
        val tage = LongArray(1000) { -20_000L + it }
        val erfuellt = BooleanArray(1000) { it in 10..20 || it in 100..110 || it in 600..650 }
        val p = ZeichenRueckblick.phasesOf(tage, erfuellt)
        // A pause of 80 days still counts together, one of 490 days separates
        assertEquals(2, p.size)
        assertEquals(-19_990L, p[0][0]); assertEquals(-19_890L, p[0][1])
        assertEquals(-19_400L, p[1][0]); assertEquals(-19_350L, p[1][1])
    }

    @Test fun falseAlarmsAndOpenPhases() {
        val tage = LongArray(3000) { -5000L + it }
        // Phases: 100..150 (bottom at 200 nearby), 1000..1050 (no bottom), 2900..2950 (end of the series: open)
        val zustand = IntArray(3000) { i -> if (i < 50) 0 else if (i in 100..150 || i in 1000..1050 || i in 2900..2950) 2 else 1 }
        val a = ZeichenRueckblick.alarmFor("x", tage, zustand, listOf(tage[200], tage[2000], tage[20]), null)!!
        assertEquals(3, a.phasen)
        assertEquals(1, a.mitBoden)
        assertEquals(1, a.fehlalarme)
        assertEquals(1, a.offen)
        // Bottoms with data: position 200 and 2000 (position 20 lies before the first value), met at none
        assertEquals(2, a.boeden)
        assertEquals(0, a.erfuellt)
        assertEquals(tage[50].toInt(), a.ab)
        assertEquals(153.0 / 2950, a.zeit, 0.001)
        // Phase in the current decline without a confirmed low stays open
        val b = ZeichenRueckblick.alarmFor("x", tage, IntArray(3000) { i -> if (i in 1000..1050) 2 else 1 }, emptyList(), tage[900])!!
        assertEquals(0, b.fehlalarme)
        assertEquals(1, b.offen)
        assertNull(ZeichenRueckblick.alarmFor("x", tage, IntArray(3000), emptyList(), null))
    }

    @Test fun classificationWithAppThresholds() {
        fun w(id: String, v: Double, z: Double? = null) = ZeichenRueckblick.Wert(id, v, z)
        // Bottom signs: the same limits as Boden.kt
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(w(Boden.KGV, Boden.KGV_ERFUELLT - 0.01)))
        assertEquals(Boden.Lage.NAHE, ZeichenRueckblick.situationOf(w(Boden.KGV, Boden.KGV_ERFUELLT)))
        assertEquals(Boden.Lage.FERN, ZeichenRueckblick.situationOf(w(Boden.KGV, Boden.KGV_NAHE)))
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(w(Boden.PRAEMIE, Boden.PRAEMIE_ERFUELLT)))
        assertEquals(Boden.Lage.NAHE, ZeichenRueckblick.situationOf(w(Boden.PRAEMIE, Boden.PRAEMIE_NAHE)))
        assertEquals(Boden.Lage.FERN, ZeichenRueckblick.situationOf(w(Boden.PRAEMIE, Boden.PRAEMIE_NAHE - 0.01)))
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(w(Boden.RUECKGANG, Boden.JAHR_ERFUELLT)))
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(w(Boden.RUECKGANG, -5.0, Boden.ZWEI_JAHRE_ERFUELLT)))
        assertEquals(Boden.Lage.NAHE, ZeichenRueckblick.situationOf(w(Boden.RUECKGANG, Boden.RUECKGANG_NAHE)))
        assertEquals(Boden.Lage.FERN, ZeichenRueckblick.situationOf(w(Boden.RUECKGANG, -19.9, -19.9)))
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(w(Boden.SCHWANKUNG, Boden.VIX_ERFUELLT)))
        assertEquals(Boden.Lage.NAHE, ZeichenRueckblick.situationOf(w(Boden.SCHWANKUNG, Boden.VIX_NAHE)))
        assertNull(ZeichenRueckblick.situationOf(w("unbekannt", 1.0)))
        for (k in Boden.ALLE) assertNotNull(k, ZeichenRueckblick.situationOf(w(k, 1.0)))
        // Measures of the detector: traffic light from Blasen.SCHWELLEN, for every measure with a series
        for (k in ZeichenRueckblick.BLASEN_MIT_REIHE) {
            val s = Blasen.SCHWELLEN.getValue(k)
            val rot = if (s.richtung == Blasen.Richtung.FAELLT) s.rot - 0.01 else s.rot + 0.01
            val gruen = if (s.richtung == Blasen.Richtung.FAELLT) s.gelb + 0.01 else s.gelb - 0.01
            assertEquals(k, Ampel.ROT, ZeichenRueckblick.trafficLightOf(w(k, rot)))
            assertEquals(k, Blasen.trafficLightOf(k, rot), ZeichenRueckblick.trafficLightOf(w(k, rot)))
            assertEquals(k, Ampel.GRUEN, ZeichenRueckblick.trafficLightOf(w(k, gruen)))
            // Red in the year before counts, and only then the traffic light comes from there
            assertEquals(k, Ampel.ROT, ZeichenRueckblick.trafficLightOf(w(k, gruen, rot)))
            assertTrue(k, ZeichenRueckblick.warnsOnlyBefore(w(k, gruen, rot)))
            assertFalse(k, ZeichenRueckblick.warnsOnlyBefore(w(k, rot, rot)))
            assertFalse(k, ZeichenRueckblick.warnsOnlyBefore(w(k, rot)))
        }
        // Every measure of the detector is listed either with or without a series
        assertEquals((Blasen.DAFUER + Blasen.DAGEGEN).toSet(), (ZeichenRueckblick.BLASEN_MIT_REIHE + ZeichenRueckblick.BLASEN_OHNE_REIHE).toSet())
        assertTrue(ZeichenRueckblick.BLASEN_MIT_REIHE.intersect(ZeichenRueckblick.BLASEN_OHNE_REIHE.toSet()).isEmpty())
        val hoch = ZeichenRueckblick.Hoch(0, 1, 30.0, listOf(w(Blasen.CAPE, 31.0), w(Blasen.KGV, 15.0), w(Blasen.TREND, 2.0, 16.0)))
        assertEquals(2 to 3, ZeichenRueckblick.tallyOf(hoch))
        assertEquals(ZeichenRueckblick.BLASEN_MIT_REIHE - setOf(Blasen.CAPE, Blasen.KGV, Blasen.TREND), ZeichenRueckblick.seriesWithoutData(hoch))
        val tief = ZeichenRueckblick.Tief(0, 1, 30.0, null, listOf(w(Boden.KGV, 8.0), w(Boden.PRAEMIE, 1.0), w(Boden.RUECKGANG, -35.0)))
        assertEquals(2 to 3, ZeichenRueckblick.tallyOf(tief))
        assertEquals(listOf(Boden.SCHWANKUNG), ZeichenRueckblick.seriesWithoutData(tief))
    }

    @Test fun calculationFromSeries() {
        // 100 -> 200 in 300 days, -50 % in 300 days, +60 % in 300 days, then flat; earnings 10, interest 4 %, no VIX
        val n = 1500
        val tage = LongArray(n) { 10_957L + it }
        val k = pricesOf(0 to 100.0, 300 to 200.0, 600 to 100.0, 900 to 160.0, n - 1 to 160.0)
        val monate = LongArray(60) { 10_900L + it * 30 }
        val q = WarnRueckblick.Quellen(
            mapOf(
                WarnRueckblick.R_SP to Reihe(tage, k),
                WarnRueckblick.R_GEWINN to Reihe(monate, DoubleArray(60) { 10.0 }, 0, 200),
                WarnRueckblick.R_ZINS10 to Reihe(tage, DoubleArray(n) { 4.0 }),
            ),
        )
        val d = ZeichenRueckblick.calculateIt(tage, k, q, "2004-02-08")
        assertEquals(1, d.boeden.size)
        val b = d.boeden[0]
        assertEquals(tage[300].toInt(), b.hoch)
        assertEquals(tage[600].toInt(), b.tief)
        assertEquals(50.0, b.rueckgang, 1e-9)
        assertEquals(60.0, b.danach!!, 1e-9)
        // P/E 100 / 10 = 10: near (met only below 10); yield gap 10 - 4 = 6: met; decline against the price
        // 365 days before (178.33): -43.93 %, met; the VIX is missing
        assertEquals(listOf(Boden.KGV, Boden.PRAEMIE, Boden.RUECKGANG), b.werte.map { it.id })
        assertEquals(10.0, b.werte[0].wert, 1e-9)
        assertEquals(6.0, b.werte[1].wert, 1e-9)
        assertEquals(-43.93, b.werte[2].wert, 1e-9)
        assertEquals(Boden.Lage.NAHE, ZeichenRueckblick.situationOf(b.werte[0]))
        assertEquals(2 to 3, ZeichenRueckblick.tallyOf(b))
        assertEquals(listOf(Boden.SCHWANKUNG), ZeichenRueckblick.seriesWithoutData(b))
        // High before the slump: P/E 20 (yellow), stocks against bonds 5 - 4 = 1 (yellow), distance to the 200-day line
        assertEquals(1, d.blasen.size)
        val h = d.blasen[0]
        assertEquals(tage[300].toInt(), h.hoch)
        assertEquals(tage[600].toInt(), h.tief)
        assertEquals(20.0, h.werte.first { it.id == Blasen.KGV }.wert, 1e-9)
        assertEquals(1.0, h.werte.first { it.id == Blasen.PRAEMIE }.wert, 1e-9)
        assertEquals(Ampel.GELB, ZeichenRueckblick.trafficLightOf(h.werte.first { it.id == Blasen.KGV }))
        // Mean of the 200 closes up to the high: 200 - 99.5 / 3
        assertEquals(WarnRueckblick.roundValue((200 / (200 - 99.5 / 3) - 1) * 100, 2), h.werte.first { it.id == Blasen.TREND }.wert, 1e-9)
        assertTrue(Blasen.CAPE !in h.werte.map { it.id })
        // The count carries the thresholds it was computed with; only with them does it apply
        assertEquals(ZeichenRueckblick.bottomThresholds(), d.schwellen)
        assertTrue(ZeichenRueckblick.alarme(d).isNotEmpty())
        assertTrue(ZeichenRueckblick.alarme(d.copy(schwellen = d.schwellen.map { it + 1 })).isEmpty())
        val ruecken = ZeichenRueckblick.alarme(d).first { it.id == Boden.RUECKGANG }
        assertEquals(1, ruecken.phasen)
        assertEquals(1, ruecken.mitBoden)
        assertEquals(0, ruecken.fehlalarme)
        assertEquals(1 to 1, ruecken.erfuellt to ruecken.boeden)
        // Reading and writing
        assertEquals(d, ZeichenRueckblick.readFrom(ZeichenRueckblick.writeOut(d)))
    }

    @Test fun capeAsMonthlyValue() {
        // Monthly values 30 and 33 on the first day of their month: the value applies for the whole month, the price of the day does not change it
        val tage = LongArray(80) { 20_000L + it }
        val q = WarnRueckblick.Quellen(
            mapOf(
                WarnRueckblick.R_SP to Reihe(tage, DoubleArray(80) { 110.0 }),
                WarnRueckblick.R_CAPE to Reihe(longArrayOf(20_000L, 20_031L), doubleArrayOf(30.0, 33.0), WarnRueckblick.VERZUG_CAPE, 70),
            ),
        )
        assertNull(ZeichenRueckblick.cape(q, 19_999L))
        assertEquals(30.0, ZeichenRueckblick.cape(q, 20_005L)!!, 1e-9)
        assertEquals(30.0, ZeichenRueckblick.cape(q, 20_030L)!!, 1e-9)
        assertEquals(33.0, ZeichenRueckblick.cape(q, 20_031L)!!, 1e-9)
        assertEquals(33.0, ZeichenRueckblick.bubbleValuesAt(q, 20_050L).getValue(Blasen.CAPE), 1e-9)
    }

    @Test fun bundledFile() {
        val f = asset(ZeichenRueckblick.DATEI)
        assertTrue(f.length() < 300_000)
        val d = ZeichenRueckblick.readFrom(f.readText(Charsets.UTF_8))
        assertNotNull(d)
        d!!
        fun yearFor(t: Int) = LocalDate.ofEpochDay(t.toLong()).year
        // Thresholds of the count are those from Boden.kt
        assertEquals(ZeichenRueckblick.bottomThresholds(), d.schwellen)
        assertEquals(Boden.ALLE + ZeichenRueckblick.VIELE, ZeichenRueckblick.alarme(d).map { it.id })
        for (a in ZeichenRueckblick.alarme(d)) {
            assertEquals(a.id, a.phasen, a.mitBoden + a.fehlalarme + a.offen)
            assertTrue(a.id, a.erfuellt <= a.boeden && a.boeden <= d.boeden.size && a.zeit in 0.0..1.0)
        }
        // The large bottoms come from the series
        val tiefs = d.boeden.map { yearFor(it.tief) }
        for (j in listOf(1932, 1942, 1974, 1982, 1987, 2002, 2009, 2020, 2022)) assertTrue("Boden $j", j in tiefs)
        assertEquals(d.boeden.sortedBy { it.tief }, d.boeden)
        for (b in d.boeden) {
            assertTrue(b.rueckgang >= ZeichenRueckblick.RUECKGANG_AB && b.hoch < b.tief)
            assertTrue((b.danach ?: 1.0) > 0)
            assertTrue(b.werte.all { ZeichenRueckblick.situationOf(it) != null && it.id in Boden.ALLE })
            // VIX only since 1990
            assertEquals(yearFor(b.tief) >= 1990, b.werte.any { it.id == Boden.SCHWANKUNG })
            assertTrue(b.werte.any { it.id == Boden.RUECKGANG })
        }
        // Known states: 1974 and 1982 single-digit P/E, 2009 high VIX and slump
        fun marketBottom(j: Int) = d.boeden.first { yearFor(it.tief) == j }
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(marketBottom(1974).werte.first { it.id == Boden.KGV }))
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(marketBottom(1982).werte.first { it.id == Boden.KGV }))
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(marketBottom(2009).werte.first { it.id == Boden.SCHWANKUNG }))
        assertEquals(Boden.Lage.ERFUELLT, ZeichenRueckblick.situationOf(marketBottom(2009).werte.first { it.id == Boden.RUECKGANG }))
        assertEquals(LocalDate.of(2009, 3, 9), LocalDate.ofEpochDay(marketBottom(2009).tief.toLong()))
        // Highs before slumps
        val hochs = d.blasen.map { yearFor(it.hoch) }
        for (j in listOf(1929, 1973, 1987, 2000, 2007, 2022)) assertTrue("Hoch $j", j in hochs)
        for (h in d.blasen) {
            assertTrue(h.rueckgang >= WarnRueckblick.EINBRUCH && h.hoch < h.tief)
            assertTrue(h.werte.all { it.id in ZeichenRueckblick.BLASEN_MIT_REIHE })
            assertTrue(h.werte.any { it.id == Blasen.TREND })
            val (rot, mit) = ZeichenRueckblick.tallyOf(h)
            assertTrue(rot <= mit && mit == h.werte.size)
        }
        fun highOf(j: Int) = d.blasen.first { yearFor(it.hoch) == j }
        assertEquals(Ampel.ROT, ZeichenRueckblick.trafficLightOf(highOf(2000).werte.first { it.id == Blasen.CAPE }))
        assertEquals(Ampel.ROT, ZeichenRueckblick.trafficLightOf(highOf(1929).werte.first { it.id == Blasen.CAPE }))
        // In 1929 there was neither a flow of funds account nor the ETFs
        assertTrue(ZeichenRueckblick.seriesWithoutData(highOf(1929)).containsAll(listOf(Blasen.BUFFETT, Blasen.MARGIN, Blasen.BREITE, Blasen.IPO)))
        assertEquals(d, ZeichenRueckblick.readFrom(ZeichenRueckblick.writeOut(d)))
        assertNull(ZeichenRueckblick.readFrom("{}"))
        // Entries of the maintained file
        assertTrue(Datenbuendel.SCHEMA.containsKey(ZeichenRueckblick.DATEI))
        assertTrue(ZeichenRueckblick.DATEI in Alter.listedFiles())
        assertTrue(app.tryfolio.market.Daten.PRUEFER.containsKey(ZeichenRueckblick.DATEI))
        assertTrue(asset("../../../../tools/daten/dateien.json").readText().contains("\"" + ZeichenRueckblick.DATEI + "\""))
    }

    @Test fun textsInBothLanguages() {
        val schluessel = listOf(
            "zr.von", "zr.keine", "zr.b.kern", "zr.b.satz", "zr.b.fall", "zr.b.danach", "zr.b.phasen", "zr.b.fehl", "zr.b.treffer", "zr.b.liste",
            "zr.b.info", "zr.h.kern", "zr.h.satz", "zr.h.fall", "zr.h.davor", "zr.h.ohne", "zr.h.info",
            "zr.name.1929", "zr.name.1973", "zr.name.1987", "zr.name.2000", "zr.name.2007", "zr.name.2020", "zr.name.2022",
        )
        for (k in schluessel) for (deutsch in listOf(true, false)) {
            val t = MarktzeichenTexte.text(deutsch, k, listOf("A", "B", "C", "D"))
            assertTrue("$k $deutsch", t.isNotBlank())
            assertFalse("$k Platzhalter", t.contains("{"))
            assertFalse("$k Strich", t.contains("–") || t.contains("—"))
            assertFalse(k, t.contains("Burggraben", ignoreCase = true) || t.contains("moat", ignoreCase = true))
        }
        assertEquals("Letzter Boden: Oktober 2022", MarktzeichenTexte.text(true, "zr.b.kern", listOf("Oktober 2022")))
        assertEquals("2 von 4 Zeichen erfüllt, 16 Böden seit 1932", MarktzeichenTexte.text(true, "zr.b.satz", listOf("2", "4", "16", "1932")))
        // Highs without their own name: empty
        assertEquals("", MarktzeichenTexte.text(true, "zr.name.1961", emptyList()))
    }
}
