package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Bear markets: declines of 20 % or more with start, depth, duration to the low and to recovery, from the events of the
// warning sign review; the bundled file for the S&P 500 since 1928.
class Fassung078BaerenTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private fun fileOf(tage: LongArray, kurs: DoubleArray) = WarnRueckblick.Datei(
        "2026-01-01", "2026-01-01", 0.0, emptyList(), emptyList(),
        listOf(WarnRueckblick.IndexErgebnis("sp500", tage.first().toInt(), tage.last().toInt(), WarnRueckblick.eventList(tage, kurs), emptyList(), emptyList())),
    )

    @Test fun onlyDrawdownsFromTwentyPercent() {
        // High 100 on day 0, low 70 on day 60 (-30 %), recovered on day 200; high 120 on day 300, low 105 on day 330
        // (-12.5 %, does not count), recovered on day 360; high 130 on day 400, low 91 on day 500 (-30 %), not yet recovered
        val punkte = listOf(0L to 100.0, 60L to 70.0, 200L to 100.0, 300L to 120.0, 330L to 105.0, 360L to 120.0, 400L to 130.0, 500L to 91.0, 520L to 100.0)
        val b = Baerenmaerkte.aus(fileOf(punkte.map { it.first }.toLongArray(), punkte.map { it.second }.toDoubleArray()), "sp500")!!
        assertEquals(2, b.liste.size)
        assertEquals(Baerenmaerkte.Baer(0, 30.0, 60, 200), b.liste[0].copy(tiefe = Math.round(b.liste[0].tiefe).toDouble()))
        assertEquals(400, b.liste[1].hoch)
        assertEquals(100, b.liste[1].bisTief)
        assertNull(b.liste[1].bisErholt)
        assertEquals(30.0, b.mittelTiefe, 1e-9)
        assertEquals(80, b.mittelBisTief)
        // Mean recovery only from completed declines
        assertEquals(200, b.mittelBisErholt)
        assertNull(Baerenmaerkte.aus(null, "sp500"))
        assertNull(Baerenmaerkte.aus(fileOf(longArrayOf(0, 10), doubleArrayOf(100.0, 95.0)), "sp500"))
        assertEquals(2, Baerenmaerkte.monthsOf(61))
        assertEquals(1, Baerenmaerkte.monthsOf(5))
    }

    @Test fun bundledFileSince1928() {
        val d = WarnRueckblick.readFrom(asset("indikatoren/warnzeichen_rueckblick.json").readText())
        val b = Baerenmaerkte.aus(d, "sp500")!!
        assertEquals(1928, b.vonJahr)
        assertTrue(b.liste.size >= 12)
        assertTrue(b.liste.all { it.tiefe >= Baerenmaerkte.AB && it.bisTief > 0 && (it.bisErholt == null || it.bisErholt!! > it.bisTief) })
        assertTrue(b.liste.zipWithNext().all { (x, y) -> y.hoch > x.hoch })
        // The decline from September 1929: more than 80 %, recovery only after over 20 years
        val erster = b.liste.first()
        assertEquals(LocalDate.of(1929, 9, 16), LocalDate.ofEpochDay(erster.hoch.toLong()))
        assertTrue(erster.tiefe > 80)
        assertTrue(erster.bisErholt!! > 20 * 365)
        assertEquals(b.liste.map { it.tiefe }.average(), b.mittelTiefe, 1e-9)
    }
}
