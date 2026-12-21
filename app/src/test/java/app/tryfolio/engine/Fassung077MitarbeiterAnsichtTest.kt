package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// [0.77] Employee bars: current value as the last bar, change, change.
class Fassung077MitarbeiterAnsichtTest {

    private fun seriesOf(vararg p: Pair<Int, Long>) = p.map { MitarbeiterReihe.Punkt(it.first, it.second) }

    // For Apple, Wikidata lists 147,000 (2017), 132,000 (2018) and 164,000 (2022); the row above states the newer value from the report
    private val apple = seriesOf(2017 to 147_000L, 2018 to 132_000L, 2022 to 164_000L)

    private fun yearsOf(r: List<MitarbeiterReihe.Punkt>) = r.map { it.jahr }

    @Test fun olderSeriesGetsCurrentValueAsLastBar() {
        val r = MitarbeiterAnsicht.withCurrent(apple, 166_000L, 2025)
        assertEquals(listOf(2017, 2018, 2022, 2025), yearsOf(r))
        assertEquals(166_000L, r.last().anzahl)
    }

    @Test fun sameYearWithDifferentValueTakesCurrent() {
        val r = MitarbeiterAnsicht.withCurrent(apple, 166_000L, 2022)
        assertEquals(3, r.size)
        assertEquals(166_000L, r.last().anzahl)
        assertEquals(2022, r.last().jahr)
    }

    @Test fun newerSeriesOrMissingDataStayUnchanged() {
        assertEquals(yearsOf(apple), yearsOf(MitarbeiterAnsicht.withCurrent(apple, 150_000L, 2020)))
        assertEquals(3, MitarbeiterAnsicht.withCurrent(apple, 166_000L, null).size)
        assertEquals(3, MitarbeiterAnsicht.withCurrent(apple, 0L, 2025).size)
        assertEquals(164_000L, MitarbeiterAnsicht.withCurrent(apple, 150_000L, 2020).last().anzahl)
        assertEquals(164_000L, MitarbeiterAnsicht.withCurrent(apple, 164_000L, 2022).last().anzahl)
    }

    @Test fun changeFromFirstToLastValue() {
        assertEquals(11.56, MitarbeiterAnsicht.changeBetween(apple)!!, 0.01)
        assertEquals(-10.2, MitarbeiterAnsicht.changeBetween(seriesOf(2010 to 1000L, 2020 to 898L))!!, 0.01)
        assertNull(MitarbeiterAnsicht.changeBetween(seriesOf(2020 to 5L)))
        assertNull(MitarbeiterAnsicht.changeBetween(seriesOf(2019 to 0L, 2020 to 5L)))
    }
}
