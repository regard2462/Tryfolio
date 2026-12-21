package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Calculation of the cycles by hand: zigzag rule, phases of the leading indicator, NBER dating, duration, average, classification.
class ZyklenTest {

    private fun seriesOf(vararg w: Double) = w.mapIndexed { i, v -> i to v }

    @Test
    fun absoluteZigzagWithEdgeAndCurrentPhase() {
        // 2 3 4 3,5 3 2,5 2 3 4 5, threshold 1: low at 0 (edge), high at 2 (4), low at 6 (2), then rising
        val w = Zyklen.turningMarks(seriesOf(2.0, 3.0, 4.0, 3.5, 3.0, 2.5, 2.0, 3.0, 4.0, 5.0), 1.0, false)
        assertEquals(listOf(0, 2, 6), w.map { it.monat })
        assertEquals(listOf(false, true, false), w.map { it.hoch })
        assertTrue(w[0].rand)
        assertFalse(w[1].rand)
        val l = Zyklen.runsFromTurns(w, "auf", "ab")
        assertEquals(listOf("auf", "ab", "auf"), l.map { it.art })
        assertEquals(listOf(2, 6, null), l.map { it.bis })
        val a = Zyklen.evaluate(l, 9)!!
        // running since month 6, now month 9: three months. The first rising phase is at the edge and does not count.
        assertEquals(3, a.dauer)
        assertEquals(0, a.n)
        assertNull(a.median)
        assertNull(a.mittel)
    }

    @Test
    fun zigzagDurationAverageAndRanking() {
        // 0 1 2 3 4 3 2 1 2 3 4 5 4 3 2 3 4 5 6, threshold 1
        // Turning points: low 0 (edge), high 4, low 7, high 11, low 14. Rising from 14, now month 18.
        val w = Zyklen.turningMarks(seriesOf(0.0, 1.0, 2.0, 3.0, 4.0, 3.0, 2.0, 1.0, 2.0, 3.0, 4.0, 5.0, 4.0, 3.0, 2.0, 3.0, 4.0, 5.0, 6.0), 1.0, false)
        assertEquals(listOf(0, 4, 7, 11, 14), w.map { it.monat })
        val a = Zyklen.evaluate(Zyklen.runsFromTurns(w, "auf", "ab"), 18)!!
        assertEquals("auf", a.aktuell.art)
        assertEquals(4, a.dauer)
        // completed rising phases without the one at the edge: 7 to 11 = 4 months
        assertEquals(listOf(4), a.dauern)
        assertEquals(4.0, a.median!!, 1e-9)
        assertEquals(4.0, a.mittel!!, 1e-9)
        assertEquals(0, a.kuerzer)
        assertEquals(1, a.gleich)
        assertEquals(1, a.n)
        // Year of the first and last counted phase: months 7 and 11 are in year 0
        assertEquals(0, a.von)
        assertEquals(0, a.bis)
    }

    @Test
    fun relativeZigzag() {
        // 100 110 120 100 90 95 130 with 25 %: high 120 only confirmed at 90 (120 >= 112.5), low 90 confirmed at 130
        val w = Zyklen.turningMarks(seriesOf(100.0, 110.0, 120.0, 100.0, 90.0, 95.0, 130.0), 0.25, true)
        assertEquals(listOf(2, 4), w.map { it.monat })
        assertEquals(listOf(true, false), w.map { it.hoch })
        assertFalse(w[0].rand)
    }

    @Test
    fun zigzagEqualValuesCountInLastMonth() {
        // High of 5 holds three months, then fall: the turning point is the last month of the plateau
        val w = Zyklen.turningMarks(seriesOf(1.0, 3.0, 5.0, 5.0, 5.0, 3.0, 2.0), 2.0, false)
        assertEquals(listOf(0, 4), w.map { it.monat })
        assertTrue(w[0].rand)
        assertTrue(w[1].hoch)
    }

    @Test
    fun tooFewPointsNoTurningPoints() {
        assertTrue(Zyklen.turningMarks(seriesOf(1.0), 1.0, false).isEmpty())
        assertTrue(Zyklen.turningMarks(seriesOf(1.0, 1.5, 1.2), 1.0, false).isEmpty())
    }

    @Test
    fun leadingIndicatorPhasesAndRuns() {
        // 99 100,5 101 100,8 100,2 99,5 99,7 99,9 100,3 -> upswing, upswing, slowdown x2, downswing, recovery x2, upswing
        val l = Zyklen.cliRuns(seriesOf(99.0, 100.5, 101.0, 100.8, 100.2, 99.5, 99.7, 99.9, 100.3))
        assertEquals(listOf("AUFSCHWUNG", "ABSCHWAECHUNG", "ABSCHWUNG", "ERHOLUNG", "AUFSCHWUNG"), l.map { it.art })
        assertEquals(listOf(1, 3, 5, 6, 8), l.map { it.von })
        assertTrue(l.first().rand)
        val a = Zyklen.evaluate(l, 8)!!
        assertEquals(0, a.dauer)
        assertEquals(0, a.n)
        // Further: three months later, upswing since 8 has duration 3 against no completed equal phase
        assertEquals(3, Zyklen.evaluate(l, 11)!!.dauer)
    }

    @Test
    fun nberDurationsAfterWorldWarTwo() {
        val l = Zyklen.nberRuns(Weisheiten.NBER)
        val a = Zyklen.evaluate(l, Zyklen.monthOf(2026, 12))!!
        assertEquals(Zyklen.EXPANSION, a.aktuell.art)
        // Low in April 2020, now December 2026: 80 months
        assertEquals(80, a.dauer)
        // Expansions from low to next high, by hand: 37 45 39 24 106 36 58 12 92 120 73 128
        assertEquals(listOf(37, 45, 39, 24, 106, 36, 58, 12, 92, 120, 73, 128), a.dauern)
        assertEquals(12, a.n)
        // Sum 770, mean 64.17; sorted 12 24 36 37 39 45 58 73 92 106 120 128, median (45 + 58) / 2
        assertEquals(770.0 / 12.0, a.mittel!!, 1e-9)
        assertEquals(51.5, a.median!!, 1e-9)
        // shorter than 80: 12 24 36 37 39 45 58 73 = 8
        assertEquals(8, a.kuerzer)
        assertEquals(0, a.gleich)
        // Period of the counted expansions: start 1945, last end 2020
        assertEquals(1945, a.von)
        assertEquals(2020, a.bis)
    }

    @Test
    fun nberRecessionDurations() {
        val l = Zyklen.nberRuns(Weisheiten.NBER)
        val fertig = l.filter { it.art == Zyklen.REZESSION && it.bis != null }.map { it.bis!! - it.von }
        // 11 10 8 10 11 16 6 16 8 8 18 2 (high to low, from 1948)
        assertEquals(listOf(11, 10, 8, 10, 11, 16, 6, 16, 8, 8, 18, 2), fertig)
    }

    @Test
    fun nberOngoingRecessionFromFile() {
        // A recession that reaches to the last month in the file is still running (only the high counts). The file names
        // recession months from the month after the high: months 03/2027 to 08/2027 belong to a high in 02/2027.
        val datei = RezessionNyFed.Reihe(
            von = RezessionNyFed.monthOf(1959, 1), p = listOf(1.0), nber = listOf(RezessionNyFed.monthOf(2027, 3) to RezessionNyFed.monthOf(2027, 8)),
            bisNber = RezessionNyFed.monthOf(2027, 8), stand = RezessionNyFed.monthOf(2027, 8),
        )
        val liste = ZyklenKatalog.nberRecessionList(Weisheiten.NBER, datei)
        assertEquals(Weisheiten.NBER.size + 1, liste.size)
        assertEquals(2, liste.last().size)
        val a = Zyklen.evaluate(Zyklen.nberRuns(liste), Zyklen.monthOf(2027, 8))!!
        assertEquals(Zyklen.REZESSION, a.aktuell.art)
        assertEquals(6, a.dauer)
        // The expansion before ran from low 04/2020 to high 02/2027: 82 months
        val e = Zyklen.nberRuns(liste).first { it.art == Zyklen.EXPANSION && it.von == Zyklen.monthOf(2020, 4) }
        assertEquals(82, e.bis!! - e.von)
    }

    @Test
    fun nberFileWithKnownRecessionAddsNothing() {
        // The file knows the months 03/2020 to 04/2020 (high 02/2020, low 04/2020): already in the list
        val datei = RezessionNyFed.Reihe(
            von = RezessionNyFed.monthOf(1959, 1), p = listOf(1.0), nber = listOf(RezessionNyFed.monthOf(2020, 3) to RezessionNyFed.monthOf(2020, 4)),
            bisNber = RezessionNyFed.monthOf(2026, 8), stand = RezessionNyFed.monthOf(2026, 8),
        )
        assertEquals(Weisheiten.NBER.size, ZyklenKatalog.nberRecessionList(Weisheiten.NBER, datei).size)
    }

    @Test
    fun medianEvenAndOdd() {
        assertNull(Zyklen.median(emptyList()))
        assertEquals(5.0, Zyklen.median(listOf(5))!!, 1e-9)
        assertEquals(3.0, Zyklen.median(listOf(1, 3, 9))!!, 1e-9)
        assertEquals(4.0, Zyklen.median(listOf(9, 1, 3, 5))!!, 1e-9)
    }

    @Test
    fun changesAndAnnualRate() {
        val r = (0..24).map { it to 100.0 + it }
        assertEquals(6.0, Zyklen.changeOf(r, 6)!!, 1e-9)
        assertEquals((124.0 / 118.0 - 1.0) * 100.0, Zyklen.percentChangeOver(r, 6)!!, 1e-9)
        // Annual rate at month 24: 124 versus 112
        assertEquals((124.0 / 112.0 - 1.0) * 100.0, Zyklen.annualizedRate(r, 24)!!, 1e-9)
        assertNull(Zyklen.annualizedRate(r, 5))
        val y = Zyklen.annualSeries(r)
        assertEquals(13, y.size)
        assertEquals(12 to (112.0 / 100.0 - 1.0) * 100.0, y.first())
        assertNull(Zyklen.changeOf(emptyList(), 3))
    }

    @Test
    fun monthlyTakesLastValueOfMonth() {
        val tag = java.time.LocalDate.of(2026, 3, 1).toEpochDay()
        val r = Zyklen.monthlySeries(listOf(tag to 1.0, tag + 10 to 2.0, tag + 40 to 3.0))
        assertEquals(listOf(Zyklen.monthOf(2026, 3) to 2.0, Zyklen.monthOf(2026, 4) to 3.0), r)
    }

    @Test
    fun affectedOwnFirstThenExamples() {
        val k = listOf(
            Zyklen.Wert("NVDA", "NVIDIA", "US", "HALBLEITER"), Zyklen.Wert("MU", "Micron", "US", "HALBLEITER"),
            Zyklen.Wert("AMD", "AMD", "US", "HALBLEITER"), Zyklen.Wert("SAP.DE", "SAP", "DE", "SOFTWARE"),
            Zyklen.Wert("INTC", "Intel", "US", "HALBLEITER"),
        )
        val b = Zyklen.affectedOnes(k, setOf("MU", "SAP.DE"), setOf("HALBLEITER"), listOf("NVDA", "MU", "AMD", "XXXX"))
        assertEquals(listOf("MU"), b.eigene.map { it.symbol })
        // Examples in the order of the list, without own ones and without securities the catalogue does not know
        assertEquals(listOf("NVDA", "AMD"), b.beispiele.map { it.symbol })
        // Without example list all securities of the sector
        val c = Zyklen.affectedOnes(k, emptySet(), setOf("HALBLEITER"), emptyList(), max = 2)
        assertEquals(listOf("NVDA", "MU"), c.beispiele.map { it.symbol })
        // Country
        val d = Zyklen.affectedOnes(k, emptySet(), setOf("SOFTWARE", "HALBLEITER"), emptyList(), land = "DE")
        assertEquals(listOf("SAP.DE"), d.beispiele.map { it.symbol })
    }

    @Test
    fun signsByRuleAndPhase() {
        val d = ZyklenKatalog.cycleDefById("zins")!!
        // Core inflation: annual rate today (month 30 versus 18) 3 %, six months ago (24 versus 12) 4 %: change -1 below 0,
        // in the phase of raising a sign of a switch
        val a = d.anzeichen.first { it.id == "kerninflation" }
        val an = ZyklenKatalog.evaluateSign(a, ZyklenKatalog.Daten(mapOf("PCEPILFE" to listOf(12 to 100.0, 18 to 100.0, 24 to 104.0, 30 to 103.0)), emptyMap()), steigend = true)
        assertEquals(3.0, an.wert!!, 1e-6)
        assertEquals(true, an.deutet)
        // Same rate as six months ago: change 0, neither below nor above zero
        val gleich = ZyklenKatalog.evaluateSign(a, ZyklenKatalog.Daten(mapOf("PCEPILFE" to listOf(12 to 100.0, 18 to 100.0, 24 to 104.0, 30 to 104.0)), emptyMap()), steigend = true)
        assertEquals(false, gleich.deutet)
        // In the phase of lowering only a rising rate points to a switch
        assertEquals(false, ZyklenKatalog.evaluateSign(a, ZyklenKatalog.Daten(mapOf("PCEPILFE" to listOf(12 to 100.0, 18 to 100.0, 24 to 104.0, 30 to 103.0)), emptyMap()), steigend = false).deutet)
        // Yield curve below zero in the rising phase
        val z = d.anzeichen.first { it.id == "zinskurve" }
        assertEquals(true, ZyklenKatalog.evaluateSign(z, ZyklenKatalog.Daten(emptyMap(), mapOf("ZINSKURVE" to -0.2)), true).deutet)
        assertEquals(false, ZyklenKatalog.evaluateSign(z, ZyklenKatalog.Daten(emptyMap(), mapOf("ZINSKURVE" to 0.4)), true).deutet)
        // In the falling phase there is no rule for the yield curve
        assertNull(ZyklenKatalog.evaluateSign(z, ZyklenKatalog.Daten(emptyMap(), mapOf("ZINSKURVE" to -0.2)), false).deutet)
        // No value without data
        assertNull(ZyklenKatalog.evaluateSign(a, ZyklenKatalog.Daten(emptyMap(), emptyMap()), true).wert)
        // Sahm exactly 0.5 meets the rule
        val s = d.anzeichen.first { it.id == "sahm" }
        assertEquals(true, ZyklenKatalog.evaluateSign(s, ZyklenKatalog.Daten(emptyMap(), mapOf("SAHM" to 0.5)), true).deutet)
        assertEquals(false, ZyklenKatalog.evaluateSign(s, ZyklenKatalog.Daten(emptyMap(), mapOf("SAHM" to 0.4)), true).deutet)
    }

    @Test
    fun signsOfLeadingIndicator() {
        // 100,0 100,2 100,4 100,3: distance 0.3 below 0.5, monthly change -0.1, three months +0.3: direction contradicts
        val a = ZyklenKatalog.cliSigns(seriesOf(100.0, 100.2, 100.4, 100.3))
        assertEquals(3, a.size)
        assertEquals(0.3, a[0].wert!!, 1e-9)
        assertEquals(true, a[0].deutet)
        assertEquals(-0.1, a[1].wert!!, 1e-9)
        assertEquals(false, a[1].deutet)
        assertEquals(0.3, a[2].wert!!, 1e-9)
        assertEquals(true, a[2].deutet)
    }

    @Test
    fun cycleForOneStock() {
        assertEquals("ruestung", ZyklenKatalog.cycleFor("RHM.DE", "LUFTFAHRT", "Aerospace & Defense").id)
        assertEquals("halbleiter", ZyklenKatalog.cycleFor("NVDA", "HALBLEITER", "Semiconductors").id)
        assertEquals("rohstoffe", ZyklenKatalog.cycleFor("XOM", "OEL_GAS", "Oil & Gas Integrated").id)
        assertEquals("halbleiter", ZyklenKatalog.cycleFor("XYZ", null, "Semiconductor Equipment & Materials").id)
        assertEquals("konjunktur", ZyklenKatalog.cycleFor("XYZ", null, "Airlines").id)
    }

    @Test
    fun catalogIsConsistent() {
        val ids = ZyklenKatalog.ALLE.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (d in ZyklenKatalog.ALLE) {
            // Every named cycle has events that exist
            for (e in d.ereignisse) assertNotNull("${d.id}: $e", ZyklenEreignisse.eventOf(e))
            // Examples without duplicates
            assertEquals(d.beispiele.size, d.beispiele.toSet().size)
        }
        // Events: unique IDs, valid dates
        val ev = ZyklenEreignisse.ALLE
        assertEquals(ev.size, ev.map { it.id }.toSet().size)
        for (e in ev) java.time.LocalDate.of(e.jahr, e.monat, e.tag)
        // The most recent first
        val fuer = ZyklenEreignisse.forItem(listOf("lehman", "ukraine", "volcker"))
        assertEquals(listOf("ukraine", "lehman", "volcker"), fuer.map { it.id })
    }

    @Test
    fun phaseForEvent() {
        val l = listOf(Zyklen.Lauf("a", 10, 20, rand = true), Zyklen.Lauf("b", 20, 30), Zyklen.Lauf("a", 30, null))
        assertNull(ZyklenEreignisse.phaseAtMonth(l, 5))
        assertEquals("a", ZyklenEreignisse.phaseAtMonth(l, 10)!!.art)
        assertEquals("b", ZyklenEreignisse.phaseAtMonth(l, 20)!!.art)
        assertEquals("b", ZyklenEreignisse.phaseAtMonth(l, 29)!!.art)
        assertEquals("a", ZyklenEreignisse.phaseAtMonth(l, 30)!!.art)
        assertEquals("a", ZyklenEreignisse.phaseAtMonth(l, 99)!!.art)
    }

    @Test
    fun yearValuesWithThreshold() {
        // Annual values: 2.0 1.8 2.2 2.5 with threshold 0.3: low 1.8 (year 2021), confirmed at 2.2
        val r = listOf(Zyklen.monthOf(2020, 1) to 2.0, Zyklen.monthOf(2021, 1) to 1.8, Zyklen.monthOf(2022, 1) to 2.2, Zyklen.monthOf(2023, 1) to 2.5)
        val w = Zyklen.turningMarks(r, 0.3, false)
        assertEquals(1, w.size)
        assertEquals(Zyklen.monthOf(2021, 1), w[0].monat)
    }
}
