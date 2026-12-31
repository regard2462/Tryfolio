package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import app.tryfolio.market.Zweitnotiz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// first price of the day chart (Ticks.withoutStartOutliers) and share count with several share classes (Aktienzahl, ProfilPlausibel). Invented values.
class Fassung086TickAktienzahlTest {

    private fun seriesOf(vararg kurse: Double) = kurse.mapIndexed { i, v -> Candle(i * 120_000L, v, v, v, v) }

    // ---------------------------------------------------------------- first price

    @Test fun firstFarOffPriceIsDropped() {
        val r = seriesOf(97.0, 100.0, 100.1, 99.9, 100.2, 100.0)
        val sauber = Ticks.withoutStartOutliers(r)
        assertEquals(listOf(100.0, 100.1, 99.9, 100.2, 100.0), sauber.map { it.close })
        // the other prices keep their time
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L).map { it * 120_000L }, sauber.map { it.t })
        // upwards too
        assertEquals(listOf(100.0, 100.1, 99.9, 100.2, 100.0), Ticks.withoutStartOutliers(seriesOf(104.0, 100.0, 100.1, 99.9, 100.2, 100.0)).map { it.close })
    }

    @Test fun openingGapOverSeveralPricesStays() {
        // news: the price moves to the new level over several prices
        val anlauf = seriesOf(100.0, 101.5, 103.0, 104.0, 104.1, 104.0)
        assertSame(anlauf, Ticks.withoutStartOutliers(anlauf))
        // the first price is already at the new level, the course stays there
        val luecke = seriesOf(106.0, 106.3, 106.1, 106.4, 106.2)
        assertSame(luecke, Ticks.withoutStartOutliers(luecke))
        // two prices stay at the new level and the next one too: no single price at the edge with a return
        val stufe = seriesOf(100.0, 102.0, 105.0, 105.2, 105.1)
        assertSame(stufe, Ticks.withoutStartOutliers(stufe))
    }

    @Test fun smallDeviationAndShortSeriesStay() {
        val rauschen = seriesOf(100.0, 100.8, 100.7, 100.9, 100.8)
        assertSame(rauschen, Ticks.withoutStartOutliers(rauschen))
        val kurz = seriesOf(90.0, 100.0, 100.0)
        assertSame(kurz, Ticks.withoutStartOutliers(kurz))
        assertSame(emptyList<Candle>(), Ticks.withoutStartOutliers(emptyList()))
    }

    @Test fun thinSeriesWithWideGapStays() {
        // prices at hourly intervals: a jump in between can be a real movement
        val duenn = listOf(Candle(0L, 97.0, 97.0, 97.0, 97.0), Candle(3_600_000L, 100.0, 100.0, 100.0, 100.0),
            Candle(7_200_000L, 100.1, 100.1, 100.1, 100.1), Candle(10_800_000L, 100.0, 100.0, 100.0, 100.0))
        assertSame(duenn, Ticks.withoutStartOutliers(duenn))
    }

    @Test fun onlyOnePriceIsDropped() {
        // two prices far off: only the first can be checked without predecessor, the second does not confirm the course
        val r = seriesOf(97.0, 97.2, 100.0, 100.1, 100.0)
        assertSame(r, Ticks.withoutStartOutliers(r))
    }

    // ---------------------------------------------------------------- prices of several venues

    private fun minute(m: Int, kurs: Double) = Candle(m * 60_000L, kurs, kurs, kurs, kurs)

    @Test fun preMarketOutlierVenuePriceIsDropped() {
        // main and three venues before the open: B still reports yesterday's price (1.8 % above the others), D a wrong price
        val a = listOf(minute(0, 100.0), minute(4, 99.8), minute(12, 100.1))
        val b = listOf(minute(0, 101.6), minute(6, 100.0))
        val c = listOf(minute(1, 99.9), minute(5, 99.7))
        val d = listOf(minute(4, 98.5), minute(9, 100.0))
        val sauber = Zweitnotiz.dropVenueOutliers(listOf(a, b, c, d))
        assertEquals(listOf(minute(6, 100.0)), sauber[1])
        assertEquals(listOf(minute(9, 100.0)), sauber[3])
        // the other venues stay unchanged (same list)
        assertSame(a, sauber[0])
        assertSame(c, sauber[2])
        // not averaged: the densest venue leads, no price of yesterday at the start
        val vereint = Zweitnotiz.uniteCandles(a, listOf(b, c, d))
        assertEquals(listOf(100.0, 99.8, 100.1), vereint.map { it.close })
    }

    @Test fun realJumpOnAllVenuesStays() {
        // news: all venues trade six percent lower from minute 10
        fun placeFor(versatz: Int) = (0..20 step 2).map { m -> minute(m + versatz, if (m < 10) 100.0 else 94.0) }
        val plaetze = listOf(placeFor(0), placeFor(1), placeFor(0), placeFor(1))
        val sauber = Zweitnotiz.dropVenueOutliers(plaetze)
        for (l in sauber) {
            assertEquals(100.0, l.first().close, 0.0)
            assertEquals(94.0, l.last().close, 0.0)
            // the new level stays complete
            assertEquals(6, l.count { it.close == 94.0 })
        }
    }

    @Test fun fewComparisonPricesKeepEverything() {
        val a = listOf(minute(0, 100.0), minute(4, 100.2))
        val b = listOf(minute(1, 104.0))
        // only two prices of the other venues in the window: no verdict
        assertSame(b, Zweitnotiz.dropVenueOutliers(listOf(a, b))[1])
        // a single venue has nothing to compare with
        assertSame(a, Zweitnotiz.dropVenueOutliers(listOf(a))[0])
    }

    @Test fun singlePriceOverHalfPercentDroppedFromHistory() {
        val r = seriesOf(100.0, 100.1, 100.7, 100.1, 100.0, 99.9)
        assertEquals(listOf(100.0, 100.1, 100.1, 100.0, 99.9), Ticks.despike(r, 0.005, 20 * 60_000L).map { it.close })
        // a movement over several prices stays
        val weg = seriesOf(100.0, 100.1, 100.8, 101.0, 101.1, 101.0)
        assertSame(weg, Ticks.despike(weg, 0.005, 20 * 60_000L))
    }

    private fun seriesMin(start: Int, schritt: Int, anzahl: Int, kurs: Double) =
        (0 until anzahl).map { minute(start + it * schritt, kurs + (it % 3) * 0.02) }

    @Test fun priorPricesStartOnlyAtOnePercentGap() {
        val zone = java.time.ZoneId.of("Europe/Copenhagen")
        val tag = java.time.LocalDate.of(2026, 12, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() / 60_000L
        fun isHomeListing() = app.tryfolio.data.Series(seriesMin((tag + 480).toInt(), 2, 60, 100.0), (tag + 420) * 60_000L, (tag + 960) * 60_000L)
        fun beforeThat(faktor: Double) = app.tryfolio.data.Series(seriesMin((tag + 420).toInt(), 5, 10, 100.0 * faktor), (tag + 420) * 60_000L, (tag + 960) * 60_000L)
        // 2.4 % off: the early prices are dropped, the day begins with the home exchange
        val h = isHomeListing()
        val weit = Zweitnotiz.interpolateBounds(h, beforeThat(0.976), zone)
        assertEquals(h.candles.first().t, weit.candles.first().t)
        // 0.5 % off: the early prices stay
        val nah = Zweitnotiz.interpolateBounds(h, beforeThat(0.995), zone)
        assertEquals((tag + 420) * 60_000L, nah.candles.first().t)
        assertTrue(nah.candles.size > h.candles.size)
    }

    // ---------------------------------------------------------------- share count

    @Test fun totalFromSourceTakesPrecedence() {
        // B shares 3.33 billion, all classes 4.41 billion, market cap divided by price gives the same number
        val z = Aktienzahl.chooseValue(3.33e9, 4.41e9, 1_235e9, 280.0)
        assertEquals(4.41e9, z.aktien, 0.0)
        assertFalse(z.nurGattung)
    }

    @Test fun withoutImplicitCountMarketCapByPriceApplies() {
        val z = Aktienzahl.chooseValue(3.33e9, null, 1_235e9, 280.0)
        assertEquals(1_235e9 / 280.0, z.aktien, 1.0)
        assertFalse(z.nurGattung)
    }

    @Test fun singleShareClassCompanyUnchanged() {
        // market cap divided by price lies within 5 % of the reported number
        val z = Aktienzahl.chooseValue(712e6, 713e6, 22.8e9, 32.0)
        assertEquals(712e6, z.aktien, 0.0)
        assertFalse(z.nurGattung)
        // reported number above the computed one (depositary receipt, treasury shares): stays
        assertEquals(5.0e9, Aktienzahl.chooseValue(5.0e9, null, 100e9, 100.0).aktien, 0.0)
    }

    @Test fun contradictingPathsGiveNoTotalButANote() {
        // implied 4.4 billion, market cap divided by price 5.0 billion: no reliable total, both clearly above the counted 3.3 billion
        val z = Aktienzahl.chooseValue(3.3e9, 4.4e9, 500e9, 100.0)
        assertEquals(3.3e9, z.aktien, 0.0)
        assertTrue(z.nurGattung)
        // contradiction without clear distance to the reported number: no note
        assertFalse(Aktienzahl.chooseValue(4.3e9, 4.4e9, 500e9, 100.0).nurGattung)
    }

    @Test fun moreThanTripleIsAMixUp() {
        val z = Aktienzahl.chooseValue(1e9, 10e9, 1_000e9, 100.0)
        assertEquals(1e9, z.aktien, 0.0)
        assertFalse(z.nurGattung)
    }

    @Test fun totalAppliesWithoutReportedNumber() {
        assertEquals(4.41e9, Aktienzahl.chooseValue(0.0, 4.41e9, null, null).aktien, 0.0)
        assertEquals(0.0, Aktienzahl.chooseValue(0.0, null, null, null).aktien, 0.0)
    }

    @Test fun depositaryReceiptKeepsReportedNumber() {
        // subscription ratio 1 : 0.5 looks like a second share class (total twice as large)
        val z = Aktienzahl.chooseValue(1e9, 2e9, 200e9, 100.0, hinterlegung = true)
        assertEquals(1e9, z.aktien, 0.0)
        assertFalse(z.nurGattung)
        assertTrue(Aktienzahl.isDepositaryReceipt("Muster Holding A/S Sponsored ADR", "", "USD"))
        assertTrue(Aktienzahl.isDepositaryReceipt("Muster Holding A/S", "Denmark", "USD"))
        assertFalse(Aktienzahl.isDepositaryReceipt("Muster Holding A/S", "Denmark", "DKK"))
        assertFalse(Aktienzahl.isDepositaryReceipt("Beispiel Corp", "United States", "USD"))
        assertFalse(Aktienzahl.isDepositaryReceipt("Paradise Inc", "", "USD"))
    }

    @Test fun receiptProfileStaysUnchanged() {
        val p = profileOf(1e9).copy(country = "Denmark", longName = "Muster Holding A/S")
        assertSame(p, ProfilPlausibel.cleaned(p, kurs = 280.0, boersenwert = 560e9, handelsWaehrung = "USD"))
    }

    // ---------------------------------------------------------------- profile

    private fun profileOf(aktien: Double, nurGattung: Boolean = false) = MarketApi.Profile(
        financialCurrency = "DKK", marketCap = 1_235e9, currentPrice = 280.0,
        mehr = MarketApi.MehrKennzahlen(aktien = aktien, aktienNurGattung = nurGattung),
    )

    @Test fun cachedProfileGetsTheTotal() {
        val p = ProfilPlausibel.cleaned(profileOf(3.33e9), kurs = 280.0, boersenwert = 1_235e9, handelsWaehrung = "DKK")
        assertEquals(1_235e9 / 280.0, p.mehr.aktien, 1.0)
        assertFalse(p.mehr.aktienNurGattung)
    }

    @Test fun profileWithoutPriceUnchanged() {
        val p = profileOf(3.33e9)
        assertSame(p, ProfilPlausibel.cleaned(p, handelsWaehrung = "DKK"))
    }

    @Test fun detectedNoteIsKept() {
        val p = profileOf(3.3e9, nurGattung = true)
        val q = ProfilPlausibel.cleaned(p, kurs = 280.0, boersenwert = 1_235e9, handelsWaehrung = "DKK")
        assertEquals(3.3e9, q.mehr.aktien, 0.0)
        assertTrue(q.mehr.aktienNurGattung)
    }
}
