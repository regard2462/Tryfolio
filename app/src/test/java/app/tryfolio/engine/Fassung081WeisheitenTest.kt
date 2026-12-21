package app.tryfolio.engine

import app.tryfolio.engine.Weisheiten.Urteil
import app.tryfolio.i18n.WeisheitenTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// stock market sayings: calculations on artificial series, reader of the file, texts in both languages.
class Fassung081WeisheitenTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private fun daysOf(n: Int, von: LocalDate = LocalDate.of(2000, 1, 3)): LongArray = LongArray(n) { von.toEpochDay() + it }

    @Test
    fun firstFromAndForward() {
        val t = longArrayOf(10, 11, 15, 20)
        assertEquals(0, Weisheiten.firstIndexFrom(t, 5))
        assertEquals(2, Weisheiten.firstIndexFrom(t, 12))
        assertEquals(4, Weisheiten.firstIndexFrom(t, 21))
        val k = doubleArrayOf(100.0, 110.0, 120.0, 150.0)
        assertEquals(20.0, Weisheiten.forwardReturn(t, k, 0, 5)!!, 1e-9)
        assertNull(Weisheiten.forwardReturn(t, k, 2, 10))
    }

    @Test
    fun peaksAndDrawdown() {
        val k = doubleArrayOf(100.0, 120.0, 90.0, 130.0, 65.0)
        assertEquals(listOf(100.0, 120.0, 120.0, 130.0, 130.0), Weisheiten.topDailyMovers(k).toList())
        assertEquals(-50.0, Weisheiten.largestDrawdown(k), 1e-9)
    }

    @Test
    fun bullAndBearByTwentyPercentRule() {
        // rise to 200, fall confirmed at 159 (below 160), further to 120, rise confirmed at 146 (above 144), then high 160
        val k = doubleArrayOf(100.0, 150.0, 200.0, 170.0, 159.0, 140.0, 120.0, 130.0, 146.0, 150.0, 160.0)
        val p = Weisheiten.phasesOf(k)
        assertEquals(1, p.baissen.size)
        val b = p.baissen[0]
        assertEquals(2, b.hoch)
        assertEquals(4, b.bestaetigt)
        assertEquals(6, b.tief)
        assertEquals(8, b.wende)
        assertEquals(1, p.haussen.size)
        assertEquals(0, p.haussen[0].start)
        assertEquals(2, p.haussen[0].hoch)
    }

    @Test
    fun verdictFromStandardErrors() {
        assertEquals(Urteil.STIMMT, Weisheiten.verdictFromT(2.0))
        assertEquals(Urteil.HAENGT_AB, Weisheiten.verdictFromT(1.5))
        assertEquals(Urteil.STIMMT_NICHT, Weisheiten.verdictFromT(0.5))
        assertEquals(Urteil.STIMMT_NICHT, Weisheiten.verdictFromT(-3.0))
        // single mean against fixed value: mean 2, spread 1, n 4, distance 1 standard error at comparison 1.5
        val werte = listOf(1.0, 2.0, 2.0, 3.0)
        assertEquals(Math.sqrt(2.0 / 3.0), Weisheiten.deviationFromEstimate(werte), 1e-9)
        assertEquals((2.0 - 1.5) / (Weisheiten.deviationFromEstimate(werte) / 2.0), Weisheiten.tStatisticOneSample(werte, 1.5), 1e-9)
        assertEquals(0.0, Weisheiten.tStatisticOneSample(listOf(1.0), 0.0), 0.0)
        assertTrue(Weisheiten.tStatisticTwoSample(listOf(10.0, 11.0, 12.0), listOf(1.0, 2.0, 3.0)) > 2.0)
    }

    @Test
    fun trendRuleOnRisingAndFallingSeries() {
        val n = 800
        val steigt = DoubleArray(n) { 100.0 * Math.pow(1.001, it.toDouble()) }
        val l = Weisheiten.trend(daysOf(n), steigt)!!
        // always invested from the first signal: one switch, return like holding
        assertEquals(l.halten, l.rendite, 0.5)
        assertEquals(0.0, l.rueckgang, 1e-9)
        val faellt = DoubleArray(n) { 100.0 * Math.pow(0.999, it.toDouble()) }
        val f = Weisheiten.trend(daysOf(n), faellt)!!
        // never above the line: never invested, nothing lost
        assertEquals(0.0, f.rendite, 1e-9)
        assertEquals(0.0, f.rueckgang, 1e-9)
        assertTrue(f.haltenRueckgang < -20.0)
        assertNull(Weisheiten.trend(daysOf(100), DoubleArray(100) { 100.0 }))
    }

    @Test
    fun stopSellsAfterTenPercentAndRebuysAfterRise() {
        // 100 -> 120 -> 107 (stop, more than 10 % below 120) -> 90 -> 100 (re-entry above 99) -> 110
        val teile = doubleArrayOf(100.0, 120.0, 107.0, 90.0, 100.0, 110.0)
        val k = DoubleArray(600) { teile[minOf(it / 100, teile.size - 1)] }
        val l = Weisheiten.suggestedStop(daysOf(600), k)!!
        // invested from 100 to 107 (factor 1.07), then out until 100, then to 110 (factor 1.10)
        val faktor = 1.07 * 1.10
        val jahre = 599 / 365.25
        assertEquals((Math.pow(faktor, 1.0 / jahre) - 1.0) * 100.0, l.rendite, 1e-6)
        assertEquals(2.0 / jahre, l.wechsel, 1e-9)
        assertTrue(l.haltenRueckgang <= -24.0)
        assertTrue(l.rueckgang > l.haltenRueckgang)
    }

    @Test
    fun verdictOfRule() {
        fun runOnce(r: Double, d: Double, h: Double, hd: Double) = Weisheiten.Lauf(r, d, 1.0, h, hd, 2000)
        assertEquals(Urteil.STIMMT, Weisheiten.verdictByRule(runOnce(7.0, -50.0, 6.0, -80.0)))
        assertEquals(Urteil.HAENGT_AB, Weisheiten.verdictByRule(runOnce(6.0, -50.0, 6.5, -80.0)))
        assertEquals(Urteil.STIMMT_NICHT, Weisheiten.verdictByRule(runOnce(5.0, -75.0, 6.5, -80.0)))
    }

    @Test
    fun costsByNumberOfSwitches() {
        assertEquals(6.0, Weisheiten.afterCosts(6.0, 0.25, 0), 1e-9)
        assertEquals(((1.06 * Math.pow(0.9975, 12.0)) - 1.0) * 100.0, Weisheiten.afterCosts(6.0, 0.25, 12), 1e-9)
        assertTrue(Weisheiten.afterCosts(6.0, 0.25, 12) < 3.2)
    }

    @Test
    fun diversificationResult() {
        assertEquals(Urteil.STIMMT, Weisheiten.verdictOnDiversification(6.5, -60.0, 5.0, -40.0))
        assertEquals(Urteil.HAENGT_AB, Weisheiten.verdictOnDiversification(6.5, -60.0, 3.0, -40.0))
        assertEquals(Urteil.STIMMT_NICHT, Weisheiten.verdictOnDiversification(6.5, -60.0, 6.0, -62.0))
    }

    @Test
    fun diversificationFromAnnualSeries() {
        // stocks fluctuate strongly, bonds hardly: 60/40 has the smaller drawdown
        val aktien = LangeReihen.Jahre(1900, listOf(0.30, -0.40, 0.25, 0.20, -0.30, 0.35, 0.10, 0.15, -0.10, 0.20))
        val anleihen = LangeReihen.Jahre(1900, List(10) { 0.03 })
        val karte = Weisheiten.diversificationCard(mapOf(LangeReihen.Anlage.AKTIEN_USA to aktien, LangeReihen.Anlage.ANLEIHEN to anleihen))
        assertNotNull(karte)
        assertEquals("DIVERS", karte!!.id)
        assertEquals(6, karte.z.size)
        assertEquals(6, karte.f.split(",").size)
        // z: return and drawdown of the stocks, then of the mix
        assertTrue(karte.z[3] > karte.z[1])
        assertEquals(1900, karte.von)
        assertEquals(1909, karte.bis)
        assertNull(Weisheiten.diversificationCard(mapOf(LangeReihen.Anlage.AKTIEN_USA to aktien)))
    }

    // series with waves and trend, long enough for all cards
    private fun artificialSeries(): Pair<LongArray, DoubleArray> {
        val von = LocalDate.of(1927, 12, 30)
        val tage = ArrayList<Long>()
        val kurs = ArrayList<Double>()
        var d = von
        var p = 100.0
        var i = 0
        while (d.isBefore(LocalDate.of(2026, 11, 10))) {
            if (d.dayOfWeek.value <= 5) {
                tage.add(d.toEpochDay())
                kurs.add(p)
                // waves with periods of about four years, plus a slight rise
                p *= 1.0 + 0.0004 + 0.012 * Math.sin(i / 37.0) * Math.cos(i / 411.0)
                i++
            }
            d = d.plusDays(1)
        }
        return tage.toLongArray() to kurs.toDoubleArray()
    }

    @Test
    fun cardFromArtificialSeries() {
        val (t, k) = artificialSeries()
        val karten = Weisheiten.calculateIt(t, k)
        // every card except diversification, order as in the groups
        assertTrue(karten.size >= 15)
        assertEquals(karten.map { it.id }, Weisheiten.IDS.filter { id -> karten.any { it.id == id } })
        assertTrue(karten.none { it.id == "DIVERS" })
        karten.forEach { c ->
            assertEquals(c.id, c.z.size, if (c.f.isEmpty()) 0 else c.f.split(",").size)
            assertTrue(c.id, c.z.all { it.isFinite() })
            // calculation cards and untestable cards have no period
            assertTrue(c.id, c.von == 0 && c.bis == 0 || c.von in 1927..2026 && c.bis in c.von..2027)
            if (c.art == Weisheiten.Art.KEINE) assertTrue(c.balken.isEmpty())
            else if (c.art == Weisheiten.Art.PUNKTE) assertTrue(c.reihe.isNotEmpty()) else assertTrue(c.balken.isNotEmpty())
        }
        // shares in percent
        karten.firstOrNull { it.id == "ZEITHEILT" }?.let { z -> assertTrue(z.z.all { it in 0.0..100.0 }) }
        // writing and reading give the same cards
        val datei = Weisheiten.Datei(Weisheiten.stateOf(t, k), karten)
        assertEquals("2026-10", datei.stand)
        assertEquals(datei, Weisheiten.readFrom(Weisheiten.writeOut(datei)))
    }

    @Test
    fun tooShortSeriesGivesNoCards() {
        assertTrue(Weisheiten.calculateIt(daysOf(500), DoubleArray(500) { 100.0 + it }).isEmpty())
    }

    @Test
    fun parserRejectsUnsuitableFiles() {
        assertNull(Weisheiten.readFrom("kein json"))
        assertNull(Weisheiten.readFrom("""{"stand":"2026-10","karten":[]}"""))
        // unknown card
        assertNull(Weisheiten.readFrom("""{"stand":"2026-10","karten":[{"id":"X","urteil":"STIMMT","art":"RENDITE","z":[1.0],"f":"n0","balken":[{"k":"b0","w":1.0}]}]}"""))
        // metrics and formats of different length
        assertNull(Weisheiten.readFrom("""{"stand":"2026-10","karten":[{"id":"SANTA","urteil":"STIMMT","art":"RENDITE","z":[1.0,2.0],"f":"n0","balken":[{"k":"b0","w":1.0}]}]}"""))
        // chart without bars
        assertNull(Weisheiten.readFrom("""{"stand":"2026-10","karten":[{"id":"SANTA","urteil":"STIMMT","art":"RENDITE","z":[1.0],"f":"n0"}]}"""))
        assertNotNull(Weisheiten.readFrom("""{"stand":"2026-10","karten":[{"id":"SANTA","urteil":"STIMMT","art":"RENDITE","z":[1.0],"f":"n0","balken":[{"k":"b0","w":1.0}]}]}"""))
    }

    @Test
    fun bundledFileIsReadableAndComplete() {
        val d = Weisheiten.readFrom(asset(Weisheiten.DATEI).readText(Charsets.UTF_8))
        assertNotNull(d)
        // all cards except diversification (the app computes it)
        assertEquals(Weisheiten.IDS.filter { it !in Weisheiten.LAUFZEIT_IDS }, d!!.karten.map { it.id })
        assertTrue(d.stand.matches(Regex("\\d{4}-\\d{2}")))
    }

    @Test
    fun helpersOfRulesOfThumb() {
        assertEquals(100.0, Weisheiten.requiredRecoveryGain(50.0), 1e-9)
        assertEquals(300.0, Weisheiten.requiredRecoveryGain(75.0), 1e-9)
        assertEquals(5.0, Weisheiten.median(listOf(9.0, 1.0, 5.0)), 0.0)
        assertEquals(2.5, Weisheiten.median(listOf(1.0, 2.0, 3.0, 4.0)), 0.0)
        // streak of at least one loss in one trial: the loss probability itself
        assertEquals(0.5, Weisheiten.streakProbability(1, 0.5, 1), 1e-12)
        // two trials, streak of two: only loss, loss
        assertEquals(0.25, Weisheiten.streakProbability(2, 0.5, 2), 1e-12)
        val a = listOf(10.0, 11.0, 12.0, 13.0)
        val b = listOf(1.0, 2.0, 3.0, 4.0)
        assertEquals(Weisheiten.tStatisticTwoSample(a, b) / 2.0, Weisheiten.tStatisticOverlapAdjusted(a, b, 4), 1e-12)
    }

    @Test
    fun profitTakingOnRisingSeries() {
        val n = 1200
        val steigt = DoubleArray(n) { 100.0 * Math.pow(1.001, it.toDouble()) }
        val l = Weisheiten.profitTakingCard(daysOf(n), steigt)!!
        // the year is permanently above 25 %: after every pause a new exit follows, the rule yields less than holding
        assertTrue(l.rendite < l.halten)
        assertTrue(l.wechsel > 0.0)
        assertNull(Weisheiten.profitTakingCard(daysOf(100), DoubleArray(100) { 100.0 }))
    }

    @Test
    fun holdingTermCardsFromAnnualSeries() {
        val aktien = LangeReihen.Jahre(1900, List(80) { if (it % 7 == 3) -0.25 else 0.12 })
        val anleihen = LangeReihen.Jahre(1900, List(80) { 0.02 })
        val karten = Weisheiten.durationOf(mapOf(LangeReihen.Anlage.AKTIEN_USA to aktien, LangeReihen.Anlage.ANLEIHEN to anleihen), null)
        val ids = karten.map { it.id }
        assertTrue(ids.containsAll(listOf("DIVERS", "FALTER", "F6040", "FREBAL")))
        assertFalse("F4PROZENT" in ids)
        val platzhalter = Regex("\\{(\\d+)}")
        for (k in karten) {
            assertEquals(k.id, k.z.size, k.f.split(",").size)
            assertTrue(k.id, k.z.all { it.isFinite() })
            for (deutsch in listOf(true, false)) for (key in listOf("spruch", "herkunft", "kern", "satz", "grenze", "grundlage") + k.balken.map { it.k }) {
                val t = WeisheitenTexte.text(deutsch, k.id + "." + key)
                for (m in platzhalter.findAll(t)) assertTrue("${k.id}.$key", m.groupValues[1].toInt() < k.z.size.coerceAtLeast(2))
            }
        }
    }

    @Test
    fun uncheckableCardsHaveNoNumbers() {
        val d = Weisheiten.readFrom(asset(Weisheiten.DATEI).readText(Charsets.UTF_8))!!
        for (id in Weisheiten.OFFEN_IDS) {
            val k = d.karten.first { it.id == id }
            assertEquals(Urteil.OFFEN, k.urteil)
            assertEquals(Weisheiten.Art.KEINE, k.art)
            assertTrue(k.z.isEmpty() && k.balken.isEmpty())
        }
        assertNotNull(Weisheiten.readFrom("""{"stand":"2026-10","karten":[{"id":"PEG","urteil":"OFFEN","art":"KEINE","z":[],"f":""}]}"""))
    }

    @Test
    fun textsForEveryCardInBothLanguages() {
        assertEquals(WeisheitenTexte.keyOf(true), WeisheitenTexte.keyOf(false))
        for (deutsch in listOf(true, false)) {
            val s = WeisheitenTexte.keyOf(deutsch)
            for (id in Weisheiten.IDS) for (k in listOf("spruch", "herkunft", "kern", "satz")) assertTrue("$id.$k", "$id.$k" in s)
            for (g in Weisheiten.Gruppe.entries) assertTrue("gruppe.${g.name}", "gruppe.${g.name}" in s)
            for (u in Urteil.entries) assertTrue(WeisheitenTexte.text(deutsch, "urteil." + u.name).isNotBlank())
            for (key in s) {
                val t = WeisheitenTexte.text(deutsch, key)
                assertTrue(key, t.isNotBlank())
                // no dashes, semicolons, questions or emojis
                assertFalse(key, t.contains('—') || t.contains('–') || t.contains(';') || t.contains('?'))
            }
        }
    }

    @Test
    fun textPlaceholdersHaveMetrics() {
        val d = Weisheiten.readFrom(asset(Weisheiten.DATEI).readText(Charsets.UTF_8))!!
        val platzhalter = Regex("\\{(\\d+)}")
        for (k in d.karten) for (deutsch in listOf(true, false)) {
            val labels = k.balken.map { it.k }
            for (key in listOf("spruch", "herkunft", "kern", "satz", "satz2", "grenze") + labels) {
                val t = WeisheitenTexte.text(deutsch, k.id + "." + key)
                for (m in platzhalter.findAll(t)) assertTrue("${k.id}.$key {${m.groupValues[1]}}", m.groupValues[1].toInt() < k.z.size)
            }
            for (l in labels) assertTrue("${k.id}.$l", WeisheitenTexte.text(deutsch, k.id + "." + l).isNotBlank())
        }
    }
}
