package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Presidential cycle: year in the cycle as a fixed rule, annual returns from daily prices, mean and share of positive
// years per cycle year; the bundled evaluation.
class Fassung078KursmusterTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    @Test fun electionYearsEveryFourYears() {
        assertEquals(4, Kursmuster.cycleYear(1928))
        assertEquals(4, Kursmuster.cycleYear(2024))
        assertEquals(1, Kursmuster.cycleYear(2025))
        assertEquals(2, Kursmuster.cycleYear(2026))
        assertEquals(3, Kursmuster.cycleYear(2027))
        assertEquals(4, Kursmuster.cycleYear(2028))
    }

    // Daily series: two trading days per month (10th and last day); the close at month end follows the list jahresEnden
    // (December of the year), evenly in between. Start in the December before the first year.
    private fun seriesOf(erstesJahr: Int, start: Double, jahresEnden: List<Double>, bisMonat: Int = 12): Pair<LongArray, DoubleArray> {
        val tage = ArrayList<Long>()
        val kurs = ArrayList<Double>()
        var vor = start
        tage += LocalDate.of(erstesJahr - 1, 12, 31).toEpochDay(); kurs += start
        jahresEnden.forEachIndexed { j, ende ->
            val letztes = j == jahresEnden.size - 1
            for (m in 1..(if (letztes) bisMonat else 12)) {
                val wert = vor + (ende - vor) * m / 12.0
                val d = LocalDate.of(erstesJahr + j, m, 1)
                tage += d.withDayOfMonth(10).toEpochDay(); kurs += wert * 0.5
                tage += d.withDayOfMonth(d.lengthOfMonth()).toEpochDay(); kurs += wert
            }
            vor = ende
        }
        return tage.toLongArray() to kurs.toDoubleArray()
    }

    @Test fun annualReturnsOnlyFromFullYears() {
        // 2021 +10 %, 2022 -20 %, 2023 +50 %, 2024 running until June
        val (t, k) = seriesOf(2021, 100.0, listOf(110.0, 88.0, 132.0, 150.0), bisMonat = 6)
        val enden = Kursmuster.monthEndValues(t, k)
        // June 2024 is the last month of the series and counts as incomplete
        assertEquals(2024 * 12 + 4, enden.last().first)
        val jahre = Kursmuster.calendarYearReturns(enden)
        assertEquals(listOf(2021, 2022, 2023), jahre.map { it.first })
        assertEquals(10.0, jahre[0].second, 1e-9)
        assertEquals(-20.0, jahre[1].second, 1e-9)
        assertEquals(50.0, jahre[2].second, 1e-9)
    }

    @Test fun meanAndPositiveYearsPerCycleYear() {
        // 2017 to 2024: cycle years 1,2,3,4,1,2,3,4
        val (t, k) = seriesOf(2017, 100.0, listOf(120.0, 108.0, 129.6, 129.6, 142.56, 114.048, 136.8576, 150.54336), bisMonat = 12)
        // One more day in January 2025, so that December 2024 counts as a full month
        val t2 = t + LocalDate.of(2025, 1, 2).toEpochDay()
        val k2 = k + 151.0
        val x = Kursmuster.calculateIt("sp500", t2, k2, mitZyklus = true)
        assertNotNull(x)
        x!!
        assertEquals(2017, x.vonJahr)
        assertEquals(2024, x.bisJahr)
        // Year 1: +20 % and +10 %; year 2: -10 % and -20 %; year 3: +20 % and +20 %; year 4: 0 % and +10 %
        assertEquals(Kursmuster.Wert(15.0, 2, 2), x.zyklus[0])
        assertEquals(Kursmuster.Wert(-15.0, 0, 2), x.zyklus[1])
        assertEquals(Kursmuster.Wert(20.0, 2, 2), x.zyklus[2])
        assertEquals(Kursmuster.Wert(5.0, 1, 2), x.zyklus[3])
        assertEquals("2017-01", x.monatVon)
        assertEquals("2024-12", x.monatBis)
        assertTrue(Kursmuster.calculateIt("dax", t2, k2, mitZyklus = false)!!.zyklus.isEmpty())
        // No full year: no evaluation
        val (kt, kk) = seriesOf(2024, 100.0, listOf(110.0), bisMonat = 6)
        assertNull(Kursmuster.calculateIt("sp500", kt, kk, mitZyklus = true))
    }

    @Test fun bundledFile() {
        val d = Kursmuster.readFrom(asset(Kursmuster.DATEI).readText())
        assertNotNull(d)
        val sp = Kursmuster.index(d, "sp500")!!
        assertEquals(1928, sp.vonJahr)
        assertTrue(sp.bisJahr >= 2025)
        assertEquals(4, sp.zyklus.size)
        // Every full year counts in exactly one cycle year
        assertEquals(sp.bisJahr - sp.vonJahr + 1, sp.zyklus.sumOf { it.anzahl })
        for (z in 1..4) assertEquals((sp.vonJahr..sp.bisJahr).count { Kursmuster.cycleYear(it) == z }, sp.zyklus[z - 1].anzahl)
        assertTrue(sp.zyklus.all { it.positiv in 0..it.anzahl && it.mittel in -30.0..30.0 })
        assertEquals(sp, Kursmuster.index(Kursmuster.readFrom(Kursmuster.writeOut(d!!)), "sp500"))
        assertTrue(Datenbuendel.SCHEMA.containsKey(Kursmuster.DATEI))
        assertTrue(Kursmuster.DATEI in Alter.listedFiles())
        assertNull(Kursmuster.readFrom("{}"))
    }
}
