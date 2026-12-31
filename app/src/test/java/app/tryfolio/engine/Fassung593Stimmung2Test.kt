package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Safe-haven demand (5.93): return of the stock index against government bonds over 20 trading days, made-up prices.
class Fassung593Stimmung2Test {

    private val tag = 86_400_000L

    @Test
    fun stocksFarAhead() {
        // Growth getting stronger: the return over 20 days rises to the end, the difference is as large as never
        var kurs = 100.0
        val aktien = (0 until 200).map { i -> if (i > 0) kurs *= 1.01 + 0.0001 * i; i * tag to kurs }
        val b = Stimmungsbarometer.safeHavenBarometer(aktien, (0 until 200).map { it * tag to 100.0 })!!
        assertTrue(b.wert > 95)
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_GIER, b.stufe)
        assertTrue(b.teile.first().wert > 0)
    }

    @Test
    fun stocksBehind() {
        val b = Stimmungsbarometer.safeHavenBarometer(
            (0 until 200).map { it * tag to (300.0 - it) },
            (0 until 200).map { it * tag to 100.0 },
        )!!
        assertTrue(b.wert < 5)
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_ANGST, b.stufe)
    }

    @Test
    fun evenStanding() {
        // Constant difference of zero: all days count as smaller than or equal to today
        val b = Stimmungsbarometer.safeHavenBarometer(
            (0 until 200).map { it * tag to 100.0 },
            (0 until 200).map { it * tag to 100.0 },
        )!!
        assertEquals(100.0, b.wert, 1e-9)
    }

    @Test
    fun tooFewSharedDays() {
        assertNull(Stimmungsbarometer.safeHavenBarometer(
            (0 until 100).map { it * tag to (100.0 + it) },
            (0 until 100).map { it * tag to 100.0 },
        ))
        // Bonds only every second day, together fewer than 120 days remain
        assertNull(Stimmungsbarometer.safeHavenBarometer(
            (0 until 200).map { it * tag to (100.0 + it) },
            (0 until 200 step 2).map { it * tag to 100.0 },
        ))
    }

    @Test
    fun historyOf() {
        val b = Stimmungsbarometer.safeHavenBarometer(
            (0 until 200).map { it * tag to (100.0 + it) },
            (0 until 200).map { it * tag to 100.0 },
        )!!
        assertTrue(b.verlauf.size <= 250)
        assertTrue(b.verlauf.zipWithNext().all { (a, c) -> a.first < c.first })
    }

    @Test
    fun differenceOver20Days() {
        // Constant 100 up to day 179, then linear to 110 (stocks) and 105 (bonds): difference at the end 5 percentage points
        val aktien = (0 until 200).map { i -> i * tag to if (i < 180) 100.0 else 100.0 + (i - 179) * 0.5 }
        val anleihen = (0 until 200).map { i -> i * tag to if (i < 180) 100.0 else 100.0 + (i - 179) * 0.25 }
        val b = Stimmungsbarometer.safeHavenBarometer(aktien, anleihen)!!
        assertEquals(5.0, b.teile.first().wert, 1e-9)
    }
}
