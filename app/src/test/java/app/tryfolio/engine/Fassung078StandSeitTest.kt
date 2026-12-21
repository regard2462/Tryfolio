package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// „Hoechster Stand seit …“ and „tiefster Stand seit …“ (highest/lowest level since): last earlier value that was at least as high (low); only
// with a distance of at least one year; a record only for complete series.
class Fassung078StandSeitTest {

    private val tag = 86_400_000L
    private fun ms(d: String) = LocalDate.parse(d).toEpochDay() * tag
    private fun p(d: String, v: Double) = ms(d) to v

    @Test fun hoechsterStandSeit() {
        val r = listOf(p("2020-01-01", 50.0), p("2021-03-10", 80.0), p("2022-06-01", 60.0), p("2023-06-01", 65.0), p("2024-06-01", 70.0), p("2024-06-02", 75.0))
        // 75 was last reached on 10.03.2021 (80)
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.HOCH, ms("2021-03-10")), StandSeit.pruefen(r))
    }

    @Test fun tiefsterStandSeit() {
        val r = listOf(p("2020-01-01", 50.0), p("2021-03-10", 20.0), p("2022-06-01", 60.0), p("2024-06-01", 40.0), p("2024-06-02", 30.0))
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.TIEF, ms("2021-03-10")), StandSeit.pruefen(r))
    }

    @Test fun unterEinemJahrKeineAussage() {
        // The last higher value is only eleven months back
        val r = listOf(p("2020-01-01", 50.0), p("2023-07-10", 80.0), p("2024-06-01", 70.0), p("2024-06-02", 75.0))
        assertNull(StandSeit.pruefen(r))
        // The whole series is shorter than a year
        assertNull(StandSeit.pruefen(listOf(p("2024-01-01", 10.0), p("2024-06-02", 75.0)), vollstaendig = true))
        assertNull(StandSeit.pruefen(listOf(p("2024-06-02", 75.0))))
        assertNull(StandSeit.pruefen(listOf(p("2020-01-01", 1.0), p("2024-06-02", Double.NaN))))
    }

    @Test fun genauEinJahrZaehlt() {
        val r = listOf(p("2020-01-01", 90.0), p("2023-06-03", 80.0), p("2024-06-01", 70.0), p("2024-06-02", 75.0))
        // 2024 is a leap year: from 03.06.2023 to 02.06.2024 is 365 days
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.HOCH, ms("2023-06-03")), StandSeit.pruefen(r))
    }

    @Test fun rekordNurBeiVollstaendigerReihe() {
        val r = listOf(p("2015-01-01", 50.0), p("2021-03-10", 60.0), p("2024-06-01", 70.0), p("2024-06-02", 75.0))
        assertNull(StandSeit.pruefen(r))
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.HOCH, ms("2015-01-01"), rekord = true), StandSeit.pruefen(r, vollstaendig = true))
    }

    @Test fun gleicheWerteDavorZaehlenZumHeutigenStand() {
        // At 75 for three days: the direction follows from the value before (70), the search is before the plateau
        val r = listOf(p("2020-01-01", 50.0), p("2021-03-10", 80.0), p("2024-05-30", 70.0), p("2024-05-31", 75.0), p("2024-06-01", 75.0), p("2024-06-02", 75.0))
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.HOCH, ms("2021-03-10")), StandSeit.pruefen(r))
        // Only equal values: no direction
        assertNull(StandSeit.pruefen(listOf(p("2020-01-01", 5.0), p("2024-06-02", 5.0)), vollstaendig = true))
    }

    @Test fun heutigerWertHinterDerReihe() {
        val r = listOf(p("2020-01-01", 50.0), p("2021-03-10", 20.0), p("2024-06-01", 40.0))
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.TIEF, ms("2021-03-10")), StandSeit.mitWert(r, ms("2024-06-02"), 30.0))
        // 45 is above the previous day: last this high on 01.01.2020 (50)
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.HOCH, ms("2020-01-01")), StandSeit.mitWert(r, ms("2024-06-02"), 45.0))
    }

    @Test fun rangInDerReihe() {
        assertEquals(75, StandSeit.rang(listOf(1L to 1.0, 2L to 2.0, 3L to 9.0, 4L to 3.0)))
        assertEquals(100, StandSeit.rang(listOf(1L to 1.0, 2L to 2.0)))
        assertNull(StandSeit.rang(listOf(1L to 1.0)))
    }

    @Test fun marktphaseOrdnetDenLetztenSchlussEin() {
        // Three years of daily prices: high of 200 after 100 days, then around 150, at the end 180
        val start = LocalDate.parse("2021-01-01").toEpochDay()
        val kurse = (0 until 1100).map { i ->
            (start + i) * tag to when {
                i == 100 -> 200.0
                i == 1099 -> 180.0
                else -> 150.0 + i % 5
            }
        }
        val ph = Marktphase.phase("sp500", kurse)!!
        assertEquals(StandSeit.Ergebnis(StandSeit.Art.HOCH, (start + 100) * tag), ph.standSeit)
    }
}
