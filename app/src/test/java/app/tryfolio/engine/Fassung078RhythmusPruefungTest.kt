package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// 16-week rhythm (0.78): rank of weeks 13 to 15, verdict over both halves and the position today.
class Fassung078RhythmusPruefungTest {
    // Weekly closes from the anchor: one price on Friday per week; aenderung(stelle, nummer) as a factor
    private fun seriesOf(wochen: Int, aenderung: (Int, Long) -> Double): List<Pair<Long, Double>> {
        var kurs = 100.0
        val aus = ArrayList<Pair<Long, Double>>()
        for (n in 0 until wochen.toLong()) {
            val tag = Rhythmus16.ANKER + n * 7 + 4
            kurs *= aenderung(Rhythmus16.weekOf(tag), n)
            aus += tag to kurs
        }
        return aus
    }

    @Test fun rankOfTheWindow() {
        val flach = MutableList(16) { 1.0 }
        assertEquals(1, Rhythmus16.rankOf(flach))
        val stark = flach.toMutableList().also { it[12] = 1.2; it[13] = 1.2; it[14] = 1.2 }
        assertEquals(1, Rhythmus16.rankOf(stark))
        // Weeks 3 to 5 are stronger: the windows from 1 to 5 contain at least one of them and lie before 13 to 15
        val anders = flach.toMutableList().also { it[2] = 1.3; it[3] = 1.3; it[4] = 1.3 }
        assertEquals(6, Rhythmus16.rankOf(anders))
    }

    @Test fun supportedOnlyWhenBothHalvesAgree() {
        val heute = Rhythmus16.ANKER + 2200L * 7
        // In every round weeks 13 to 15 rise, nothing else
        val immer = Rhythmus16.verify(seriesOf(2200) { s, _ -> if (s in 13..15) 1.01 else 1.0 }, heute)!!
        assertEquals(Rhythmus16.Urteil.BELEGT, immer.urteil)
        assertEquals(1, immer.rang)
        // Only in the first half: after that weeks 5 to 7 rise
        val halb = Rhythmus16.verify(seriesOf(2200) { s, n -> if (n < 1100) (if (s in 13..15) 1.01 else 1.0) else (if (s in 5..7) 1.01 else 1.0) }, heute)!!
        assertEquals(Rhythmus16.Urteil.NICHT_BELEGT, halb.urteil)
        assertEquals(1, halb.rangFrueh)
        // Series too short
        assertNull(Rhythmus16.verify(seriesOf(300) { _, _ -> 1.0 }, Rhythmus16.ANKER + 300L * 7))
    }

    @Test fun startOfWeeks13To15() {
        // Week 1: weeks 13 to 15 begin twelve weeks later
        assertEquals(Rhythmus16.ANKER + 12 * 7, Rhythmus16.goodWeeksStart(Rhythmus16.ANKER + 2))
        // In the middle of week 14: the current section began on the Monday of week 13
        assertEquals(Rhythmus16.ANKER + 12 * 7, Rhythmus16.goodWeeksStart(Rhythmus16.ANKER + 13 * 7 + 3))
        // Week 16: the next section lies in the following cycle
        assertEquals(Rhythmus16.ANKER + 28 * 7, Rhythmus16.goodWeeksStart(Rhythmus16.ANKER + 15 * 7))
    }

    // Rule in the strategy test: buy at the first open of week 13, sell at the first of week 16
    @Test fun ruleInTheStrategyTest() {
        val tage = (0L until 16 * 7 * 12).filter { it % 7 < 5 }
        val kerzen = tage.map { app.tryfolio.data.Candle((Rhythmus16.ANKER + it) * 86_400_000L + 7 * 3_600_000L, 100.0, 100.0, 100.0, 100.0) }
        val d = StrategieLabor.Daten(kerzen)
        val regel = StrategieLabor.REGELN.single { it.art == StrategieLabor.Art.RHYTHMUS }
        val z = StrategieLabor.targetOf(d, regel)
        for (i in 1 until kerzen.size) assertEquals("Tag ${tage[i]}", Rhythmus16.weekOf(Rhythmus16.ANKER + tage[i]) in Rhythmus16.INVESTIERT, z[i - 1])
        val e = StrategieLabor.simulate(d, z, 0, kerzen.size, StrategieLabor.Kosten(0.0, 0.0))!!
        assertEquals(12, e.trades)
        assertEquals(3.0 / 16, e.imMarkt, 1e-9)
    }
}
