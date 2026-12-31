package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

// 07.12.2026: EIA inventories against the five-year average of the same calendar week (ISO week), also across the turn of the year and
// in years with 53 weeks.
class Fassung0712LagerWocheTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()
    private fun w(jahr: Int, nr: Int) = Fruehindikatoren.Woche(jahr, nr)

    // Friday series as at the EIA: value per week from (week year, number)
    private fun fridays(von: String, bis: String, wert: (Fruehindikatoren.Woche) -> Double?): List<Pair<Long, Double>> {
        var d = LocalDate.parse(von).with(DayOfWeek.FRIDAY)
        val ende = LocalDate.parse(bis)
        val aus = ArrayList<Pair<Long, Double>>()
        while (!d.isAfter(ende)) {
            val t = d.toEpochDay()
            wert(Fruehindikatoren.weekOf(t))?.let { aus += t to it }
            d = d.plusWeeks(1)
        }
        return aus
    }

    private fun urlEncoded(x: Fruehindikatoren.Woche) = (x.jahr - 2000) * 100.0 + x.nummer

    @Test fun weekAcrossNewYear() {
        assertEquals(w(2020, 53), Fruehindikatoren.weekOf(dayOf("2021-01-01")))
        assertEquals(w(2025, 1), Fruehindikatoren.weekOf(dayOf("2024-12-30")))
        assertEquals(w(2026, 53), Fruehindikatoren.weekOf(dayOf("2027-01-01")))
        assertEquals(w(2026, 49), Fruehindikatoren.weekOf(dayOf("2026-12-04")))
        assertEquals(w(2024, 52), Fruehindikatoren.weekOf(dayOf("2024-12-27")))
        assertEquals(w(2025, 1), Fruehindikatoren.weekOf(dayOf("2025-01-03")))
    }

    @Test fun fiftyThirdWeek() {
        // Week years with 53 weeks: 2015, 2020, 2026; the others have 52
        assertEquals(53, Fruehindikatoren.weeksInYear(2015))
        assertEquals(53, Fruehindikatoren.weeksInYear(2020))
        assertEquals(53, Fruehindikatoren.weeksInYear(2026))
        for (j in listOf(2016, 2017, 2018, 2019, 2021, 2022, 2023, 2024, 2025)) assertEquals("Jahr $j", 52, Fruehindikatoren.weeksInYear(j))
        // Week 53 against years without week 53: their week 52; against years with week 53: week 53
        assertEquals(w(2025, 52), Fruehindikatoren.previousYearWeek(w(2026, 53), 1))
        assertEquals(w(2021, 52), Fruehindikatoren.previousYearWeek(w(2026, 53), 5))
        assertEquals(w(2020, 53), Fruehindikatoren.previousYearWeek(w(2026, 53), 6))
        assertEquals(w(2025, 52), Fruehindikatoren.previousYearWeek(w(2026, 52), 1))
        assertEquals(w(2021, 1), Fruehindikatoren.previousYearWeek(w(2026, 1), 5))
    }

    @Test fun bandAtYearEndWeek53() {
        // 2027-01-01 is in week 53 of 2026; 2021 to 2025 have none, there week 52 counts
        val r = fridays("2014-01-01", "2027-01-01") { urlEncoded(it) }
        assertEquals(dayOf("2027-01-01"), r.last().first)
        val b = Fruehindikatoren.weeklyBand(r)!!
        assertEquals(5, b.jahre)
        assertEquals(2152.0, b.min, 1e-9)
        assertEquals(2552.0, b.max, 1e-9)
        assertEquals(2352.0, b.schnitt, 1e-9)
        val s = Fruehindikatoren.storageOf(Fruehindikatoren.ROHOEL, r, nachWoche = true)!!
        assertEquals((2653.0 / 2352.0 - 1) * 100, s.abweichung!!, 1e-9)
        assertEquals(Fruehindikatoren.Lage.DARUEBER, s.lage)
    }

    @Test fun bandAfterNewYearWeek1() {
        // 2025-01-03 is week 1 of 2025; compared are week 1 of 2024 to 2020 (2020-01-03 belongs to week 1 of 2020)
        val r = fridays("2014-01-01", "2025-01-03") { urlEncoded(it) }
        val b = Fruehindikatoren.weeklyBand(r)!!
        assertEquals(listOf(2024, 2023, 2022, 2021, 2020).map { (it - 2000) * 100.0 + 1 }.average(), b.schnitt, 1e-9)
        assertEquals(2001.0, b.min, 1e-9)
        assertEquals(2401.0, b.max, 1e-9)
    }

    @Test fun bandWithGapAndTooFewYears() {
        // If a week is missing in a previous year, the year does not count; four years are enough, two are not
        val r = fridays("2014-01-01", "2026-12-04") { x -> if (x.nummer == 49 && x.jahr == 2024) null else urlEncoded(x) }
        assertEquals(4, Fruehindikatoren.weeklyBand(r)!!.jahre)
        val kurz = fridays("2024-01-01", "2026-12-04") { urlEncoded(it) }
        assertNull(Fruehindikatoren.weeklyBand(kurz))
        assertNull(Fruehindikatoren.storageOf(Fruehindikatoren.GAS_US, kurz, nachWoche = true))
        assertNull(Fruehindikatoren.weeklyBand(emptyList()))
    }

    @Test fun seriesDeviationsMatchSignal() {
        val r = fridays("2010-01-01", "2026-12-04") { 400.0 + 10 * (it.jahr - 2010) + it.nummer }
        val a = Eingepreist.deviationsFromAverage(r, nachWoche = true)
        assertNotNull(a.lastOrNull())
        assertEquals(Fruehindikatoren.storageOf(Fruehindikatoren.ROHOEL, r, nachWoche = true)!!.abweichung!!, a.last().second, 1e-9)
        // The first three years do not have three previous years
        assertTrue(a.first().first >= dayOf("2013-01-01"))
        val p = Eingepreist.deviationsFromAverage(r, punkte = true, nachWoche = true)
        assertEquals(30.0, p.last().second, 1e-9)
    }

    @Test fun calendarDayStaysWithoutWeek() {
        // Default behavior (drought, EU gas storage) unchanged
        val r = fridays("2014-01-01", "2026-10-23") { 400.0 }
        val tagBand = Fruehindikatoren.band(r)!!
        val a = Fruehindikatoren.storageOf(Fruehindikatoren.DUERRE, r, punkte = true)!!
        assertEquals(tagBand.schnitt, 400.0, 1e-9)
        assertEquals(0.0, a.abweichung!!, 1e-9)
    }

    @Test fun handComputedWeekMatchesIsoFields() {
        // The app computes the week without IsoFields (the iOS substitute does not know it); the JVM serves as cross-check for every day from 1995 to 2045
        var d = LocalDate.of(1995, 1, 1)
        val ende = LocalDate.of(2045, 12, 31)
        var geprueft = 0
        while (!d.isAfter(ende)) {
            val soll = Fruehindikatoren.Woche(
                d.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR), d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR),
            )
            assertEquals(d.toString(), soll, Fruehindikatoren.weekOf(d.toEpochDay()))
            geprueft++
            d = d.plusDays(1)
        }
        assertTrue(geprueft > 18_000)
        for (j in 1995..2045) {
            val soll = LocalDate.of(j, 12, 28).get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)
            assertEquals("Jahr $j", soll, Fruehindikatoren.weeksInYear(j))
        }
    }
}
