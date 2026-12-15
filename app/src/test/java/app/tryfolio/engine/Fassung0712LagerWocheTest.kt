package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

// 07.12.2026: EIA-Lager gegen den Fuenfjahresschnitt der gleichen Kalenderwoche (ISO-Woche), auch ueber den Jahreswechsel und
// in Jahren mit 53 Wochen.
class Fassung0712LagerWocheTest {

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()
    private fun w(jahr: Int, nr: Int) = Fruehindikatoren.Woche(jahr, nr)

    // Freitagsreihe wie bei der EIA: Wert je Woche aus (Wochenjahr, Nummer)
    private fun freitage(von: String, bis: String, wert: (Fruehindikatoren.Woche) -> Double?): List<Pair<Long, Double>> {
        var d = LocalDate.parse(von).with(DayOfWeek.FRIDAY)
        val ende = LocalDate.parse(bis)
        val aus = ArrayList<Pair<Long, Double>>()
        while (!d.isAfter(ende)) {
            val t = d.toEpochDay()
            wert(Fruehindikatoren.woche(t))?.let { aus += t to it }
            d = d.plusWeeks(1)
        }
        return aus
    }

    private fun kodiert(x: Fruehindikatoren.Woche) = (x.jahr - 2000) * 100.0 + x.nummer

    @Test fun wocheUeberDenJahreswechsel() {
        assertEquals(w(2020, 53), Fruehindikatoren.woche(tag("2021-01-01")))
        assertEquals(w(2025, 1), Fruehindikatoren.woche(tag("2024-12-30")))
        assertEquals(w(2026, 53), Fruehindikatoren.woche(tag("2027-01-01")))
        assertEquals(w(2026, 49), Fruehindikatoren.woche(tag("2026-12-04")))
        assertEquals(w(2024, 52), Fruehindikatoren.woche(tag("2024-12-27")))
        assertEquals(w(2025, 1), Fruehindikatoren.woche(tag("2025-01-03")))
    }

    @Test fun dreiundfuenfzigsteWoche() {
        // Wochenjahre mit 53 Wochen: 2015, 2020, 2026; die anderen haben 52
        assertEquals(53, Fruehindikatoren.wochenImJahr(2015))
        assertEquals(53, Fruehindikatoren.wochenImJahr(2020))
        assertEquals(53, Fruehindikatoren.wochenImJahr(2026))
        for (j in listOf(2016, 2017, 2018, 2019, 2021, 2022, 2023, 2024, 2025)) assertEquals("Jahr $j", 52, Fruehindikatoren.wochenImJahr(j))
        // Woche 53 gegen Jahre ohne Woche 53: deren Woche 52; gegen Jahre mit Woche 53: Woche 53
        assertEquals(w(2025, 52), Fruehindikatoren.vorjahrWoche(w(2026, 53), 1))
        assertEquals(w(2021, 52), Fruehindikatoren.vorjahrWoche(w(2026, 53), 5))
        assertEquals(w(2020, 53), Fruehindikatoren.vorjahrWoche(w(2026, 53), 6))
        assertEquals(w(2025, 52), Fruehindikatoren.vorjahrWoche(w(2026, 52), 1))
        assertEquals(w(2021, 1), Fruehindikatoren.vorjahrWoche(w(2026, 1), 5))
    }

    @Test fun bandAmJahresende_woche53() {
        // 2027-01-01 liegt in Woche 53 von 2026; 2021 bis 2025 haben keine, dort zaehlt Woche 52
        val r = freitage("2014-01-01", "2027-01-01") { kodiert(it) }
        assertEquals(tag("2027-01-01"), r.last().first)
        val b = Fruehindikatoren.bandWoche(r)!!
        assertEquals(5, b.jahre)
        assertEquals(2152.0, b.min, 1e-9)
        assertEquals(2552.0, b.max, 1e-9)
        assertEquals(2352.0, b.schnitt, 1e-9)
        val s = Fruehindikatoren.lager(Fruehindikatoren.ROHOEL, r, nachWoche = true)!!
        assertEquals((2653.0 / 2352.0 - 1) * 100, s.abweichung!!, 1e-9)
        assertEquals(Fruehindikatoren.Lage.DARUEBER, s.lage)
    }

    @Test fun bandNachJahreswechsel_woche1() {
        // 2025-01-03 ist Woche 1 von 2025; verglichen werden Woche 1 von 2024 bis 2020 (2020-01-03 gehoert zu Woche 1 von 2020)
        val r = freitage("2014-01-01", "2025-01-03") { kodiert(it) }
        val b = Fruehindikatoren.bandWoche(r)!!
        assertEquals(listOf(2024, 2023, 2022, 2021, 2020).map { (it - 2000) * 100.0 + 1 }.average(), b.schnitt, 1e-9)
        assertEquals(2001.0, b.min, 1e-9)
        assertEquals(2401.0, b.max, 1e-9)
    }

    @Test fun bandMitLueckeUndZuWenigJahren() {
        // Fehlt eine Woche in einem Vorjahr, zaehlt das Jahr nicht; vier Jahre reichen, zwei nicht
        val r = freitage("2014-01-01", "2026-12-04") { x -> if (x.nummer == 49 && x.jahr == 2024) null else kodiert(x) }
        assertEquals(4, Fruehindikatoren.bandWoche(r)!!.jahre)
        val kurz = freitage("2024-01-01", "2026-12-04") { kodiert(it) }
        assertNull(Fruehindikatoren.bandWoche(kurz))
        assertNull(Fruehindikatoren.lager(Fruehindikatoren.GAS_US, kurz, nachWoche = true))
        assertNull(Fruehindikatoren.bandWoche(emptyList()))
    }

    @Test fun abweichungenDerReiheStimmenMitDemSignal() {
        val r = freitage("2010-01-01", "2026-12-04") { 400.0 + 10 * (it.jahr - 2010) + it.nummer }
        val a = Eingepreist.abweichungen(r, nachWoche = true)
        assertNotNull(a.lastOrNull())
        assertEquals(Fruehindikatoren.lager(Fruehindikatoren.ROHOEL, r, nachWoche = true)!!.abweichung!!, a.last().second, 1e-9)
        // Die ersten drei Jahre haben keine drei Vorjahre
        assertTrue(a.first().first >= tag("2013-01-01"))
        val p = Eingepreist.abweichungen(r, punkte = true, nachWoche = true)
        assertEquals(30.0, p.last().second, 1e-9)
    }

    @Test fun ohneWocheBleibtDerKalendertag() {
        // Standardverhalten (Duerre, Gasspeicher der EU) unveraendert
        val r = freitage("2014-01-01", "2026-10-23") { 400.0 }
        val tagBand = Fruehindikatoren.band(r)!!
        val a = Fruehindikatoren.lager(Fruehindikatoren.DUERRE, r, punkte = true)!!
        assertEquals(tagBand.schnitt, 400.0, 1e-9)
        assertEquals(0.0, a.abweichung!!, 1e-9)
    }

    @Test fun handgerechneteWocheStimmtMitIsoFieldsUeberein() {
        // Die App rechnet die Woche ohne IsoFields (iOS-Ersatz kennt es nicht); die JVM dient als Gegenprobe fuer jeden Tag von 1995 bis 2045
        var d = LocalDate.of(1995, 1, 1)
        val ende = LocalDate.of(2045, 12, 31)
        var geprueft = 0
        while (!d.isAfter(ende)) {
            val soll = Fruehindikatoren.Woche(
                d.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR), d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR),
            )
            assertEquals(d.toString(), soll, Fruehindikatoren.woche(d.toEpochDay()))
            geprueft++
            d = d.plusDays(1)
        }
        assertTrue(geprueft > 18_000)
        for (j in 1995..2045) {
            val soll = LocalDate.of(j, 12, 28).get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)
            assertEquals("Jahr $j", soll, Fruehindikatoren.wochenImJahr(j))
        }
    }
}
