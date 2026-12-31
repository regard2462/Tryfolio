package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Recession bands: spans from the NBER column of the NY Fed file, fitting to a chart, threshold of ten years,
// reader of the rows from allmonth.xls.
class Fassung078RezessionsbaenderTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }
    private fun ms(s: String) = LocalDate.parse(s).toEpochDay() * 86_400_000L

    // Shortened excerpt of the file in the same form (months 1959-01 to 1961-06)
    private val ausschnitt = """{"stand":"1961-06","von":"1959-01","bisNber":"1961-06",
        |"p":[null,null,null,null,null,null,null,null,null,null,null,null,10.5,9.8,12.0,15.5,20.1,27.8,25.0,22.0,18.0,15.0,12.0,10.0,9.0,8.0,7.5,7.0,6.5,6.0],
        |"nber":[["1960-05","1961-02"]]}""".trimMargin()

    @Test fun parsesExcerpt() {
        val r = RezessionNyFed.readFrom(ausschnitt)
        assertNotNull(r)
        r!!
        assertEquals(RezessionNyFed.monthOf(1959, 1), r.von)
        assertEquals(30, r.p.size)
        assertNull(r.valueFor(RezessionNyFed.monthOf(1959, 12)))
        assertEquals(10.5, r.valueFor(RezessionNyFed.monthOf(1960, 1))!!, 1e-9)
        assertEquals(listOf(RezessionNyFed.monthOf(1960, 5) to RezessionNyFed.monthOf(1961, 2)), r.nber)
        // Span from 1 May 1960 to before 1 March 1961
        val s = Rezessionen.spreadSeries(r).single()
        assertEquals(ms("1960-05-01"), s.von)
        assertEquals(ms("1961-03-01"), s.bis)
        // Broken or empty stays out
        assertNull(RezessionNyFed.readFrom("{}"))
        assertNull(RezessionNyFed.readFrom("""{"stand":"1961-06","von":"1959-01","bisNber":"1961-06","p":[null,null],"nber":[]}"""))
    }

    @Test fun bundledFileListsAllRecessionsSince1960() {
        val r = RezessionNyFed.readFrom(asset(RezessionNyFed.DATEI).readText())
        assertNotNull(r)
        r!!
        assertEquals(RezessionNyFed.monthOf(1959, 1), r.von)
        val texte = r.nber.map { (a, b) -> "%d-%02d..%d-%02d".format(RezessionNyFed.yearFor(a), RezessionNyFed.monthOfYear(a), RezessionNyFed.yearFor(b), RezessionNyFed.monthOfYear(b)) }
        // NBER: start in the month after the peak, end in the month of the trough
        assertEquals(
            listOf(
                "1960-05..1961-02", "1970-01..1970-11", "1973-12..1975-03", "1980-02..1980-07", "1981-08..1982-11",
                "1990-08..1991-03", "2001-04..2001-11", "2008-01..2009-06", "2020-03..2020-04",
            ),
            texte,
        )
        // The probability reaches twelve months beyond the last yield curve
        assertEquals(r.stand + RezessionNyFed.VORLAUF, r.bis)
    }

    @Test fun clippingAndTenYears() {
        val spannen = listOf(Rezessionen.Spanne(ms("2008-01-01"), ms("2009-07-01")), Rezessionen.Spanne(ms("2020-03-01"), ms("2020-05-01")))
        // A chart from 2009-01: the first span begins at the edge
        val im = Rezessionen.spansInRange(ms("2009-01-01"), ms("2026-11-01"), spannen)
        assertEquals(2, im.size)
        assertEquals(ms("2009-01-01"), im[0].von)
        assertEquals(ms("2009-07-01"), im[0].bis)
        // Nothing outside
        assertTrue(Rezessionen.spansInRange(ms("2010-01-01"), ms("2019-12-31"), spannen).isEmpty())
        // Ten years (with some slack for a „10y“ fetch that begins on a trading day), nine not
        assertTrue(Rezessionen.lang(ms("2016-11-14"), ms("2026-11-12")))
        assertFalse(Rezessionen.lang(ms("2017-11-12"), ms("2026-11-12")))
    }

    @Test fun rowsFromAllmonthXls() {
        // As XlsLeser.tabelle delivers them: month end as day since 1970, then 10 y, 3 m, 3 m bond, spread, Rec_prob, NBER_Rec
        fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()
        val nan = Double.NaN
        val zeilen = ArrayList<Pair<Long, DoubleArray>>()
        var d = LocalDate.of(1959, 1, 31)
        for (i in 0 until 30) {
            val nber = if (i in 16..25) 1.0 else 0.0
            val p = if (i < 12) nan else 0.1 + i / 1000.0
            zeilen += dayOf(d.toString()) to doubleArrayOf(4.0, 3.0, 3.1, 0.9, p, nber)
            d = d.plusMonths(1).let { it.withDayOfMonth(it.lengthOfMonth()) }
        }
        // The last months only with a forecast: yield curve and NBER are missing
        for (k in 0 until 3) zeilen[29 - k] = zeilen[29 - k].first to doubleArrayOf(nan, nan, nan, nan, 0.2, nan)
        val r = RezessionNyFed.seriesFromTable(zeilen)
        assertNotNull(r)
        r!!
        assertEquals(RezessionNyFed.monthOf(1959, 1), r.von)
        assertNull(r.valueFor(RezessionNyFed.monthOf(1959, 1)))
        assertEquals(11.2, r.valueFor(RezessionNyFed.monthOf(1960, 1))!!, 1e-9)
        assertEquals(RezessionNyFed.monthOf(1961, 3), r.stand)
        assertEquals(RezessionNyFed.monthOf(1961, 3), r.bisNber)
        assertEquals(listOf(RezessionNyFed.monthOf(1960, 5) to RezessionNyFed.monthOf(1961, 2)), r.nber)
        // A gap in the months makes the table unusable
        assertNull(RezessionNyFed.seriesFromTable(zeilen.filterIndexed { i, _ -> i != 10 }))
        // Newer series wins
        val alt = RezessionNyFed.readFrom(ausschnitt)!!
        assertEquals(alt.stand, RezessionNyFed.newerSeries(alt, r)!!.stand)
        assertEquals(alt.stand, RezessionNyFed.newerSeries(r, alt)!!.stand)
        assertEquals(r.stand, RezessionNyFed.newerSeries(null, r)!!.stand)
    }
}
