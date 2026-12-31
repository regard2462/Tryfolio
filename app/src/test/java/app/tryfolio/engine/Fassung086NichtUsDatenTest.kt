package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import app.tryfolio.market.Zweitnotiz
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: data of stocks outside the USA (main venue volume, revenue series, ADR ratio, exchange time on the device).
class Fassung086NichtUsDatenTest {

    private fun quote(volume: Double, low: Double = 0.0, high: Double = 0.0, open: Double = 0.0, avg: Double = 0.0, cur: String = "EUR") =
        Quote(symbol = "XYZ.DE", price = 100.0, volume = volume, dayLow = low, dayHigh = high, open = open, avgVolume10 = avg, nativeCurrency = cur)

    @Test fun frankfurtQuoteGetsVolumeFromPrimaryVenue() {
        val fra = quote(2_500.0, low = 98.0, high = 101.0, open = 99.0, avg = 3_000.0)
        val xetra = quote(2_000_000.0, low = 97.0, high = 102.0, open = 98.5, avg = 3_100_000.0)
        val r = Zweitnotiz.withMainVenue(fra, xetra)
        assertEquals(2_000_000.0, r.volume, 0.0)
        assertEquals(3_100_000.0, r.avgVolume10, 0.0)
        // daily range of the Frankfurt listing stays where it is available
        assertEquals(98.0, r.dayLow, 0.0)
        assertEquals(101.0, r.dayHigh, 0.0)
    }

    @Test fun missingDailyValuesComeFromPrimaryVenue() {
        val fra = quote(2_500.0)
        val xetra = quote(2_000_000.0, low = 97.0, high = 102.0, open = 98.5)
        val r = Zweitnotiz.withMainVenue(fra, xetra)
        assertEquals(97.0, r.dayLow, 0.0)
        assertEquals(102.0, r.dayHigh, 0.0)
        assertEquals(98.5, r.open, 0.0)
    }

    @Test fun quoteStaysWithoutPrimaryVenueOrOtherCurrency() {
        val fra = quote(2_500.0)
        assertEquals(2_500.0, Zweitnotiz.withMainVenue(fra, null).volume, 0.0)
        assertEquals(2_500.0, Zweitnotiz.withMainVenue(fra, quote(9_000.0, cur = "USD")).volume, 0.0)
        // without volume at the main venue the Frankfurt one stays
        assertEquals(2_500.0, Zweitnotiz.withMainVenue(fra, quote(0.0)).volume, 0.0)
    }

    private fun yearFor(label: String, umsatz: Double) = MarketApi.FinPeriod(label, 0L, umsatz, 10.0)

    @Test fun revenueJumpIsDetected() {
        val gemischt = MarketApi.Profile(yearly = listOf(yearFor("2023", 37.0), yearFor("2024", 17.0), yearFor("2025", 18.0), yearFor("2026", 50.0)))
        assertTrue(ProfilPlausibel.hasRevenueJump(gemischt))
        val ruhig = MarketApi.Profile(yearly = listOf(yearFor("2023", 37.0), yearFor("2024", 45.0), yearFor("2025", 48.0), yearFor("2026", 50.0)))
        assertFalse(ProfilPlausibel.hasRevenueJump(ruhig))
    }

    @Test fun revenueFromAnnualStatementsReplacesMixedChart() {
        val p = MarketApi.Profile(
            financialCurrency = "JPY",
            yearly = listOf(yearFor("2023", 37.0), yearFor("2024", 17.0), yearFor("2025", 18.0), yearFor("2026", 50.0)),
        )
        val jahre = listOf(
            Qualitaet.Jahr("2023-03-31", "JPY", umsatz = 37.0), Qualitaet.Jahr("2024-03-31", "JPY", umsatz = 45.0),
            Qualitaet.Jahr("2025-03-31", "JPY", umsatz = 48.0), Qualitaet.Jahr("2026-03-31", "JPY", umsatz = 50.5),
        )
        val r = ProfilPlausibel.reconcileFiscalYears(p, jahre)
        assertEquals(listOf(37.0, 45.0, 48.0, 50.0), r.yearly.map { it.revenue })
        assertFalse(ProfilPlausibel.hasRevenueJump(r))
        // earnings stay, foreign currency and missing years change nothing
        assertEquals(10.0, r.yearly[1].earnings, 0.0)
        assertEquals(p, ProfilPlausibel.reconcileFiscalYears(p, null))
        assertEquals(p, ProfilPlausibel.reconcileFiscalYears(p, jahre.map { it.copy(waehrung = "USD") }))
        // a small deviation up to one fifth stays with the values of the source
        val nah = ProfilPlausibel.reconcileFiscalYears(p, listOf(Qualitaet.Jahr("2023-03-31", "JPY", umsatz = 38.5)))
        assertEquals(37.0, nah.yearly[0].revenue, 0.0)
    }

    @Test fun adrRatioIsRounded() {
        assertEquals(10.0, AdrVerhaeltnis.sharesPerAdr(213.4, 21.34)!!, 0.0)
        assertEquals(0.5, AdrVerhaeltnis.sharesPerAdr(25.2, 50.0)!!, 0.0)
        assertNull(AdrVerhaeltnis.sharesPerAdr(21.5, 21.34))
        assertNull(AdrVerhaeltnis.sharesPerAdr(37.0, 21.34))
        assertNull(AdrVerhaeltnis.sharesPerAdr(0.0, 21.34))
        assertNull(AdrVerhaeltnis.sharesPerAdr(100.0, Double.NaN))
    }

    @Test fun xetraOpensInDeviceTime() {
        // Wednesday 18.11.2026, 22:00 UTC: Xetra closed, opens Thursday 9:00 in Berlin
        val abend = Instant.parse("2026-11-18T22:00:00Z")
        val h = Runde8bLogik.homeStatusLs("SIE.DE", abend)
        assertNotNull(h)
        assertFalse(h!!.offen)
        assertEquals(9, h.uhr.hour)
        // device in New York: the same moment, 3:00 on the same day
        val ny = h.inDeviceZone(abend, ZoneId.of("America/New_York"))
        assertEquals(3, ny.uhr.hour)
        assertEquals(java.time.DayOfWeek.THURSDAY, ny.wochentag)
        assertFalse(ny.heute)
        // Tokyo opens at 9:00 local time, in Berlin 1:00 (winter time)
        val tokio = Runde8bLogik.homeStatusLs("7203.T", Instant.parse("2026-11-18T16:00:00Z"))!!.inDeviceZone(Instant.parse("2026-11-18T16:00:00Z"), ZoneId.of("Europe/Berlin"))
        assertEquals(1, tokio.uhr.hour)
        // US stocks keep the times of the portfolio
        assertNull(Runde8bLogik.homeStatusLs("AAPL", abend))
    }

    @Test fun finnhubReportDaysOnlyWithMatchingHomeTicker() {
        val antwort = """{"earningsCalendar":[{"symbol":"ABC.DE","date":"2026-11-12","hour":"bmo","quarter":4,"year":2026},""" +
            """{"symbol":"XYZ","date":"2026-11-05","hour":"amc"},{"symbol":"ABC.DE","date":"2026-08-06","hour":"bmo"}]}"""
        val tage = app.tryfolio.market.Quartalszahlen.parseFinnhubDays(antwort, "ABC.DE")!!
        assertEquals(listOf(java.time.LocalDate.parse("2026-08-06").toEpochDay(), java.time.LocalDate.parse("2026-11-12").toEpochDay()), tage)
        assertEquals(emptyList<Long>(), app.tryfolio.market.Quartalszahlen.parseFinnhubDays(antwort, "QRS.T"))
        // error message instead of calendar: not readable
        assertNull(app.tryfolio.market.Quartalszahlen.parseFinnhubDays("""{"error":"You don't have access to this resource."}""", "ABC.DE"))
    }
}
