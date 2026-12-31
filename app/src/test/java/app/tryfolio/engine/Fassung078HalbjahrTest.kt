package app.tryfolio.engine

import app.tryfolio.i18n.HalbjahrTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Half-year rule: winter (November to April) against summer (May to October) and the comparison against staying invested.
class Fassung078HalbjahrTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    // Month end as (year * 12 + month - 1, price)
    private fun endOf(jahr: Int, monat: Int, kurs: Double) = (jahr * 12 + monat - 1) to kurs

    @Test
    fun yearsFromMonthEnds() {
        val enden = listOf(
            endOf(2000, 10, 100.0), endOf(2001, 4, 110.0), endOf(2001, 10, 99.0),
            endOf(2002, 4, 99.0), endOf(2002, 10, 118.8),
            // Without April the year is dropped
            endOf(2003, 10, 120.0),
        )
        val j = Halbjahr.yearsOf(enden)
        assertEquals(2, j.size)
        assertEquals(2000, j[0].jahr)
        assertEquals(10.0, j[0].winter, 1e-9)
        assertEquals(-10.0, j[0].sommer, 1e-9)
        assertEquals(0.0, j[1].winter, 1e-9)
        assertEquals(20.0, j[1].sommer, 1e-9)
        assertTrue(Halbjahr.yearsOf(listOf(endOf(2000, 10, 100.0), endOf(2001, 4, 110.0))).isEmpty())
    }

    @Test
    fun evaluationAndComparison() {
        val j = listOf(Halbjahr.Jahr(2000, 10.0, -10.0), Halbjahr.Jahr(2001, 0.0, 20.0))
        val x = Halbjahr.evaluate("sp500", j)!!
        assertEquals(2000, x.vonJahr)
        assertEquals(2002, x.bisJahr)
        assertEquals(Kursmuster.Wert(5.0, 1, 2), x.winter)
        assertEquals(Kursmuster.Wert(5.0, 1, 2), x.sommer)
        assertEquals(1, x.winterVorn)
        assertEquals(2, x.jahre)
        // Winter only: 1.10 * 1.00 over two years. Throughout: 1.10 * 0.90 * 1.00 * 1.20 = 1.188
        assertEquals(Math.round((Math.sqrt(1.10) - 1) * 10000) / 100.0, x.regelJahr, 1e-9)
        assertEquals(Math.round((Math.sqrt(1.188) - 1) * 10000) / 100.0, x.haltenJahr, 1e-9)
        assertTrue(x.haltenJahr > x.regelJahr)
        assertNull(Halbjahr.evaluate("sp500", emptyList()))
        assertEquals(0.0, Halbjahr.perYear(listOf(10.0), 0), 0.0)
        assertEquals(-100.0, Halbjahr.perYear(listOf(-100.0), 1), 0.0)
        assertEquals(21.0, Halbjahr.perYear(listOf(10.0, 10.0), 1), 1e-9)
    }

    @Test
    fun fromDailySeries() {
        // One close on the last day of each month from October 2000 to November 2002: +1 % every winter month, otherwise flat
        var kurs = 100.0
        val tage = ArrayList<Long>()
        val kurse = ArrayList<Double>()
        var d = LocalDate.of(2000, 10, 31)
        while (d <= LocalDate.of(2002, 11, 30)) {
            if (d != LocalDate.of(2000, 10, 31) && Halbjahr.isInWinter(d.monthValue)) kurs *= 1.01
            tage += d.toEpochDay()
            kurse += kurs
            d = d.plusDays(1).plusMonths(1).withDayOfMonth(1).minusDays(1)
        }
        val x = Halbjahr.calculateIt("dax", tage.toLongArray(), kurse.toDoubleArray())!!
        assertEquals(2000, x.vonJahr)
        assertEquals(2002, x.bisJahr)
        assertEquals(2, x.jahre)
        assertEquals(2, x.winterVorn)
        assertEquals(6.15, x.winter.mittel, 1e-9)
        assertEquals(0.0, x.sommer.mittel, 1e-9)
        assertEquals(x.regelJahr, x.haltenJahr, 1e-9)
        assertTrue(Halbjahr.isInWinter(11) && Halbjahr.isInWinter(1) && Halbjahr.isInWinter(4))
        assertFalse(Halbjahr.isInWinter(5) || Halbjahr.isInWinter(10))
    }

    @Test
    fun bundledFile() {
        val d = Halbjahr.readFrom(asset(Halbjahr.DATEI).readText(Charsets.UTF_8))
        assertNotNull(d)
        val sp = Halbjahr.index(d, "sp500")!!
        val dax = Halbjahr.index(d, "dax")!!
        assertEquals(1928, sp.vonJahr)
        assertEquals(1988, dax.vonJahr)
        for (x in listOf(sp, dax)) {
            assertEquals(x.bisJahr - x.vonJahr, x.jahre)
            assertTrue(x.winterVorn in 0..x.jahre && x.winter.positiv in 0..x.jahre && x.sommer.positiv in 0..x.jahre)
            assertTrue(x.regelJahr > -100 && x.haltenJahr > -100)
        }
        // Matches the state of the seasonal patterns from the same series
        val muster = Kursmuster.readFrom(asset(Kursmuster.DATEI).readText(Charsets.UTF_8))!!
        assertEquals(muster.stand, d!!.stand)
        assertEquals(d, Halbjahr.readFrom(Halbjahr.writeOut(d)))
        assertNull(Halbjahr.readFrom("{}"))
        assertNull(Halbjahr.index(d, "nikkei"))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(HalbjahrTexte.keyOf(true), HalbjahrTexte.keyOf(false))
        for (k in HalbjahrTexte.keyOf(true)) for (de in listOf(true, false)) {
            val t = HalbjahrTexte.text(de, k, listOf("1", "2", "3", "4"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{') || t.contains('–') || t.contains('—') || t.contains('…') || t.contains('?'))
        }
        assertEquals("DAX von November bis April", HalbjahrTexte.text(true, "name", listOf("DAX")))
    }
}
