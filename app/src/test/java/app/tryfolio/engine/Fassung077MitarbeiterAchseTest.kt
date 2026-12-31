package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.77] Employee bars on a true year axis: slots, last 15 years, year numbers without touching.
class Fassung077MitarbeiterAchseTest {

    private fun seriesOf(vararg jahre: Int) = jahre.map { MitarbeiterReihe.Punkt(it, 1000L) }

    private val apple = seriesOf(2015, 2016, 2017, 2018, 2020, 2021, 2022, 2026)

    @Test fun oneSlotPerYearWithGaps() {
        assertEquals(12, MitarbeiterAnsicht.indexPlacements(apple))
        assertEquals(0, MitarbeiterAnsicht.placeFor(apple, 2015))
        assertEquals(5, MitarbeiterAnsicht.placeFor(apple, 2020))
        assertEquals(11, MitarbeiterAnsicht.placeFor(apple, 2026))
    }

    @Test fun onlyLastFifteenYears() {
        val lang = seriesOf(*(2000..2026 step 2).toList().toIntArray())
        val r = MitarbeiterAnsicht.lastOne(lang)
        assertEquals(2012, r.first().jahr)
        assertEquals(2026, r.last().jahr)
        assertEquals(15, MitarbeiterAnsicht.indexPlacements(seriesOf(2012, 2026)))
        assertEquals(apple.map { it.jahr }, MitarbeiterAnsicht.lastOne(apple).map { it.jahr })
        assertEquals(listOf(2026), MitarbeiterAnsicht.lastOne(seriesOf(2011, 2026)).map { it.jahr })
    }

    @Test fun firstAndLastAlwaysIncluded() {
        for (plaetze in 2..15) for (breite in listOf(10f, 21f, 40f)) {
            val m = MitarbeiterAnsicht.marksOf(plaetze, breite, 26f)
            assertEquals(0, m.first())
            assertEquals(plaetze - 1, m.last())
        }
    }

    @Test fun everyYearWhenWideEnough() {
        assertEquals((0 until 12).toList(), MitarbeiterAnsicht.marksOf(12, 40f, 26f))
    }

    @Test fun narrowHasEvenSpacingWithoutTouching() {
        // 15 slots of 21 units each, number 26 wide: at least every second slot
        val m = MitarbeiterAnsicht.marksOf(15, 21f, 26f)
        assertEquals(listOf(0, 2, 4, 6, 8, 10, 12, 14), m)
        assertTrue(m.zipWithNext().all { (a, b) -> (b - a) * 21f >= 26f })
    }
}
