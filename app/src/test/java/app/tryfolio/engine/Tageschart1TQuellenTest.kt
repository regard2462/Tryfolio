package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.market.Zweitnotiz
import app.tryfolio.ui.dayAxis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

// 1T chart (30.11.2026): never mix sources alternately if their level differs or one is much denser; slivers at the edge
// (single price, two pre-market prices after a long pause) stay out. Series from real fetches (Novo Nordisk, 30.11.2026).
class Tageschart1TQuellenTest {

    private val min = 60_000L
    private val h = 3_600_000L
    private val tag0 = 1_795_996_800_000L // 30.11.2026 0:00 UTC
    private val zone = ZoneId.of("Europe/Berlin")
    private fun c(t: Long, v: Double) = Candle(t, v, v, v, v)

    private val NOV_F_EUR = listOf(
        420 to 37.47999954223633, 506 to 37.349998474121094, 510 to 37.349998474121094, 512 to 37.33000183105469, 544 to 37.45000076293945, 588 to 37.54999923706055,
        590 to 37.505001068115234, 630 to 37.505001068115234, 638 to 37.494998931884766, 644 to 37.45500183105469, 646 to 37.540000915527344, 656 to 37.43000030517578,
        666 to 37.42499923706055, 684 to 37.5, 704 to 37.52000045776367, 710 to 37.53499984741211, 713 to 37.54499816894531,
    )

    private val NOVO_B_DKK = listOf(
        480 to 279.6000061035156, 482 to 280.20001220703125, 484 to 280.20001220703125, 486 to 280.6499938964844, 488 to 280.6000061035156, 490 to 280.20001220703125,
        492 to 280.20001220703125, 494 to 280.0, 496 to 279.8999938964844, 498 to 279.8500061035156, 500 to 279.70001220703125, 502 to 279.75,
        504 to 279.6000061035156, 506 to 279.3999938964844, 508 to 279.3500061035156, 510 to 279.20001220703125, 512 to 279.3999938964844, 514 to 279.29998779296875,
        516 to 279.3999938964844, 518 to 279.25, 520 to 278.95001220703125, 522 to 279.04998779296875, 524 to 279.29998779296875, 526 to 279.6499938964844,
        528 to 279.6499938964844, 530 to 279.75, 532 to 279.8999938964844, 534 to 279.79998779296875, 536 to 279.75, 538 to 279.6000061035156,
        540 to 280.5, 542 to 280.29998779296875, 544 to 279.95001220703125, 546 to 280.20001220703125, 548 to 280.20001220703125, 550 to 280.25,
        552 to 280.20001220703125, 554 to 280.3500061035156, 556 to 280.54998779296875, 558 to 280.6000061035156, 560 to 280.3999938964844, 562 to 280.54998779296875,
        564 to 280.54998779296875, 566 to 280.79998779296875, 568 to 280.6499938964844, 570 to 280.79998779296875, 572 to 280.70001220703125, 574 to 280.70001220703125,
        576 to 280.54998779296875, 578 to 280.6000061035156, 580 to 280.5, 582 to 280.29998779296875, 584 to 280.25, 586 to 280.29998779296875,
        588 to 280.6000061035156, 590 to 280.6499938964844, 592 to 280.6000061035156, 594 to 280.25, 596 to 280.20001220703125, 598 to 280.04998779296875,
        600 to 279.6000061035156, 602 to 279.70001220703125, 604 to 280.0, 606 to 280.04998779296875, 608 to 280.1499938964844, 610 to 280.20001220703125,
        612 to 280.3999938964844, 614 to 280.25, 616 to 280.3500061035156, 618 to 280.3500061035156, 620 to 280.3999938964844, 622 to 280.3999938964844,
        624 to 280.54998779296875, 626 to 280.6000061035156, 628 to 280.54998779296875, 630 to 280.6499938964844, 632 to 280.5, 634 to 280.5,
        636 to 280.54998779296875, 638 to 280.6000061035156, 640 to 280.54998779296875, 642 to 280.3999938964844, 644 to 280.3500061035156, 646 to 280.25,
        648 to 280.29998779296875, 650 to 280.3999938964844, 652 to 280.3500061035156, 654 to 279.95001220703125, 656 to 280.04998779296875, 658 to 280.0,
        660 to 279.8999938964844, 662 to 280.1499938964844, 664 to 279.95001220703125, 666 to 280.20001220703125, 668 to 280.20001220703125, 670 to 280.25,
        672 to 280.25, 674 to 280.3500061035156, 676 to 280.54998779296875, 678 to 280.6499938964844, 680 to 280.54998779296875, 682 to 280.6000061035156,
        684 to 280.3999938964844, 686 to 280.29998779296875, 688 to 280.20001220703125, 690 to 279.8999938964844, 692 to 280.1000061035156, 694 to 280.20001220703125,
        696 to 280.20001220703125, 698 to 280.29998779296875, 700 to 280.25, 702 to 280.1499938964844, 704 to 280.1499938964844, 706 to 280.1499938964844,
        708 to 280.29998779296875, 710 to 280.29998779296875, 712 to 280.29998779296875, 714 to 280.3500061035156, 716 to 280.45001220703125, 718 to 280.3500061035156,
        720 to 280.75, 722 to 280.6000061035156, 724 to 280.8999938964844, 726 to 280.75, 728 to 280.70001220703125, 730 to 280.6000061035156,
        731 to 280.6499938964844,
    )

    private fun seriesOf(daten: List<Pair<Int, Double>>, teiler: Double = 1.0) =
        daten.map { (m, v) -> c(tag0 + m * min, v / teiler) }

    // ---------------------------------------------------------------- real series

    @Test
    fun novoFrankfurtMainSeriesDenseCopenhagenLeads() {
        val frankfurt = Series(seriesOf(NOV_F_EUR), tag0 + 7 * h, tag0 + 21 * h)
        val kopenhagen = Series(seriesOf(NOVO_B_DKK, 7.4732), tag0 + 8 * h, tag0 + 16 * h)
        val gemischt = Zweitnotiz.interpolateBounds(frankfurt, kopenhagen, zone).candles
        // Copenhagen (two minutes apart) leads, there is no switching with the few Frankfurt prices in the middle of the day
        val kopenhagenZeiten = kopenhagen.candles.map { it.t }.toSet()
        val mitten = gemischt.filter { it.t >= kopenhagen.candles.first().t && it.t <= kopenhagen.candles.last().t }
        assertTrue(mitten.all { it.t in kopenhagenZeiten })
        assertEquals(kopenhagen.candles.size, mitten.size)
        // The single Frankfurt price from 8:00 (one hour before Copenhagen) stands before it, as a sliver it drops out of the display
        assertEquals(tag0 + 7 * h, gemischt.first().t)
        val anzeige = Ticks.withoutFragments(gemischt)
        assertEquals(kopenhagen.candles.first().t, anzeige.first().t)
        assertEquals(kopenhagen.candles.size, anzeige.size)
        // The axis starts at the first price shown and not one hour before
        val achse = dayAxis(Range.D1, tag0 + 7 * h, tag0 + 21 * h, anzeige, 0L)!!
        assertEquals(kopenhagen.candles.first().t, achse.first)
    }

    @Test
    fun novoCopenhagenAsMainSeriesStays() {
        val kopenhagen = Series(seriesOf(NOVO_B_DKK, 7.4732), tag0 + 8 * h, tag0 + 16 * h)
        val frankfurt = Series(seriesOf(NOV_F_EUR), tag0 + 7 * h, tag0 + 21 * h)
        val gemischt = Zweitnotiz.interpolateBounds(kopenhagen, frankfurt, zone).candles
        val kopenhagenZeiten = kopenhagen.candles.map { it.t }.toSet()
        assertEquals(kopenhagen.candles.size, gemischt.count { it.t in kopenhagenZeiten })
        // Only the Frankfurt price before the open is added
        assertEquals(1, gemischt.size - kopenhagen.candles.size)
        assertEquals(kopenhagen.candles.size, Ticks.withoutFragments(gemischt).size)
    }

    // ---------------------------------------------------------------- invented series

    // Dense home series 9:00 to 17:00 with a lunch break (12:00 to 14:00), second series on a German venue at intervals of 10 minutes
    private fun isHomeListing() = Series((0..90).map { c(tag0 + 9 * h + it * 2 * min, 100.0 + (it % 4) * 0.1) } +
        (0..90).map { c(tag0 + 14 * h + it * 2 * min, 100.2 + (it % 4) * 0.1) }, tag0 + 8 * h, tag0 + 21 * h)

    private fun secondListing(faktor: Double) = Series((0..78).map { c(tag0 + 8 * h + it * 10 * min, (100.0 + (it % 3) * 0.1) * faktor) }, tag0 + 7 * h, tag0 + 21 * h)

    @Test
    fun levelOnePercentBelowIsFilled() {
        val hs = isHomeListing()
        val m = Zweitnotiz.interpolateBounds(hs, secondListing(1.005), zone).candles
        // The lunch gap (12:02 to 14:00) is filled with prices of the second series, there is no section over 45 minutes
        assertTrue(m.size > hs.candles.size)
        assertTrue(m.zipWithNext().all { (a, b) -> b.t - a.t <= Ticks.LUECKE_MS })
    }

    @Test
    fun levelOverOnePercentIsNotEqual() {
        val hs = isHomeListing()
        // 1.5 % and 5 % difference at simultaneous prices: the second series stays out entirely, no switching between two levels
        assertSame(hs, Zweitnotiz.interpolateBounds(hs, secondListing(1.015), zone))
        assertSame(hs, Zweitnotiz.interpolateBounds(hs, secondListing(1.05), zone))
        assertSame(hs, Zweitnotiz.interpolateBounds(hs, secondListing(0.95), zone))
    }

    @Test
    fun levelIsMeasuredOnSimultaneousPrices() {
        val hs = isHomeListing()
        val (r1, n1) = Zweitnotiz.priceLevelRatio(hs.candles, secondListing(1.0).candles)
        assertTrue(n1 > 20)
        assertEquals(1.0, r1, 0.003)
        val (r5, _) = Zweitnotiz.priceLevelRatio(hs.candles, secondListing(1.05).candles)
        assertEquals(1.05, r5, 0.003)
        // Without simultaneous prices (second series only in the gap) there is no measure
        val nurLuecke = (0..5).map { c(tag0 + 12 * h + 20 * min + it * 10 * min, 100.0) }
        assertEquals(0, Zweitnotiz.priceLevelRatio(hs.candles, nurLuecke).second)
    }

    @Test
    fun gap_withoutSimultaneousPricesForeignLevelStaysOpen() {
        // Second series only in the lunch break, 5 % above the neighbour: the edge of the gap does not fit, nothing is filled
        val hs = isHomeListing()
        val nurLuecke = Series((0..9).map { c(tag0 + 12 * h + 10 * min + it * 10 * min, 105.0) }, tag0 + 7 * h, tag0 + 21 * h)
        assertSame(hs, Zweitnotiz.interpolateBounds(hs, nurLuecke, zone))
        val passend = Series((0..9).map { c(tag0 + 12 * h + 10 * min + it * 10 * min, 100.3) }, tag0 + 7 * h, tag0 + 21 * h)
        assertEquals(hs.candles.size + 10, Zweitnotiz.interpolateBounds(hs, passend, zone).candles.size)
    }

    @Test
    fun denserSeriesLeads() {
        // Main series with ten prices over the day, filler series at two-minute intervals: the dense series counts alone in the middle of the day
        val duenn = Series((0..9).map { c(tag0 + 8 * h + it * 50 * min, 100.0) }, tag0 + 7 * h, tag0 + 21 * h)
        val dicht = Series((0..120).map { c(tag0 + 9 * h + it * 2 * min, 100.0) }, tag0 + 8 * h, tag0 + 16 * h)
        assertTrue(Zweitnotiz.isDenser(dicht.candles, duenn.candles))
        assertTrue(!Zweitnotiz.isDenser(duenn.candles, dicht.candles))
        val m = Zweitnotiz.interpolateBounds(duenn, dicht, zone).candles
        val dichtZeiten = dicht.candles.map { it.t }.toSet()
        val mitten = m.filter { it.t >= dicht.candles.first().t && it.t <= dicht.candles.last().t }
        assertTrue(mitten.all { it.t in dichtZeiten })
    }

    @Test
    fun singleFirstPriceAndPreMarketAfterPauseAreSlivers() {
        val haupt = (0..60).map { c(tag0 + 14 * h + 30 * min + it * 2 * min, 30.0 + (it % 5) * 0.05) }
        // single price, one hour before the rest
        val einer = listOf(c(tag0 + 12 * h, 29.8)) + haupt
        assertEquals(haupt, Ticks.withoutFragments(einer))
        // two pre-market prices and 108 minutes pause (COPJ, 27.11.2026)
        val zwei = listOf(c(tag0 + 12 * h + 14 * min, 28.1), c(tag0 + 12 * h + 42 * min, 28.3)) + haupt
        assertEquals(haupt, Ticks.withoutFragments(zwei))
        // single price in the middle of the day between two dense sections
        val mitte = haupt.take(30) + c(haupt[29].t + 2 * h, 30.4) + haupt.drop(30).map { it.copy(t = it.t + 4 * h) }
        assertEquals(mitte.size - 1, Ticks.withoutFragments(mitte).size)
    }

    @Test
    fun sliversStayWhereNothingBetterExists() {
        val haupt = (0..40).map { c(tag0 + it * 2 * min, 30.0) }
        // the last section stays, even as a single straggler (current price)
        val nachzuegler = haupt + c(haupt.last().t + 2 * h, 30.5)
        assertSame(nachzuegler, Ticks.withoutFragments(nachzuegler))
        // one dense section and a section of four prices: nothing is dropped
        val vier = (0..3).map { c(tag0 - 5 * h + it * 2 * min, 29.0) } + haupt
        assertSame(vier, Ticks.withoutFragments(vier))
        // a section of comparable size stays
        val gleich = (0..2).map { c(tag0 - 5 * h + it * 2 * min, 29.0) } + (0..4).map { c(tag0 + it * 2 * min, 30.0) }
        assertSame(gleich, Ticks.withoutFragments(gleich))
        // two small sections, no larger one next to them: nothing is dropped
        val zweiAbschnitte = listOf(c(0L, 1.0), c(2 * min, 1.0), c(5 * h, 1.0))
        assertSame(zweiAbschnitte, Ticks.withoutFragments(zweiAbschnitte))
        assertEquals(emptyList<Candle>(), Ticks.withoutFragments(emptyList()))
    }

    @Test
    fun axisStartsAtMainSectionAfterRemovingSliver() {
        val haupt = (0..60).map { c(tag0 + 14 * h + 30 * min + it * 2 * min, 30.0) }
        val zwei = listOf(c(tag0 + 12 * h + 14 * min, 28.1), c(tag0 + 12 * h + 42 * min, 28.3)) + haupt
        val vorher = dayAxis(Range.D1, tag0 + 9 * h, tag0 + 25 * h, zwei, 0L)!!
        val nachher = dayAxis(Range.D1, tag0 + 9 * h, tag0 + 25 * h, Ticks.withoutFragments(zwei), 0L)!!
        assertEquals(zwei.first().t, vorher.first)
        assertEquals(haupt.first().t, nachher.first)
    }
}
