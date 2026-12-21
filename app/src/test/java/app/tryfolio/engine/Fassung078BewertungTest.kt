package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Levermann.Groesse
import app.tryfolio.engine.Levermann.Kriterium
import app.tryfolio.engine.LynchTyp.Typ
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Levermann points, Lynch type, fair P/E and earnings power value without growth.
class Fassung078BewertungTest {

    private fun candleAt(tag: LocalDate, schluss: Double) =
        Candle(tag.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 43_200_000L, schluss, schluss, schluss, schluss, 1000.0)

    private fun pointsOf(e: Levermann.Ergebnis, k: Kriterium): Int? = e.zeilen.first { it.kriterium == k }.punkte

    // ------------------------------------------------------------ Levermann

    private val stark = Levermann.Eingabe(
        ekRendite = 25.0, ebitMarge = 15.0, ekQuote = 30.0, kgv = 10.0, kgvSchnitt = 11.0, note = 4.2, analysten = 20,
        zahlen = 2.0, revision = 6.0, kurs6 = 10.0, kurs12 = 10.0, umkehr = listOf(-1.0, -2.0, -0.5), gewinnwachstum = 10.0,
        boersenwert = 20e9,
    )

    @Test
    fun largeCapWithGoodNumbers() {
        val e = Levermann.computeFrom(stark)
        assertEquals(13, e.moeglich)
        assertEquals(13, e.bewertet)
        // Half year and year both good: momentum gives no point, all others give one
        assertEquals(0, pointsOf(e, Kriterium.MOMENTUM))
        assertEquals(12, e.punkte)
        assertEquals(Groesse.GROSS, e.groesse)
        assertEquals(4, e.kaufAb)
        assertEquals(true, e.kauf)
        assertEquals(Ampel.GRUEN, Levermann.trafficLightOf(e))
    }

    @Test
    fun thresholdsPerCriterion() {
        fun p(e: Levermann.Eingabe, k: Kriterium) = pointsOf(Levermann.computeFrom(e), k)
        assertEquals(0, p(stark.copy(ekRendite = 20.0), Kriterium.EK_RENDITE))
        assertEquals(-1, p(stark.copy(ekRendite = 9.9), Kriterium.EK_RENDITE))
        assertEquals(0, p(stark.copy(ebitMarge = 12.0), Kriterium.EBIT_MARGE))
        assertEquals(-1, p(stark.copy(ebitMarge = 5.0), Kriterium.EBIT_MARGE))
        assertEquals(0, p(stark.copy(ekQuote = 20.0), Kriterium.EK_QUOTE))
        assertEquals(-1, p(stark.copy(ekQuote = 14.0), Kriterium.EK_QUOTE))
        assertEquals(0, p(stark.copy(kgv = 14.0), Kriterium.KGV))
        assertEquals(-1, p(stark.copy(kgv = 16.5), Kriterium.KGV))
        // Loss
        assertEquals(-1, p(stark.copy(kgv = -1.0), Kriterium.KGV))
        assertEquals(-1, p(stark.copy(kgvSchnitt = 30.0), Kriterium.KGV_SCHNITT))
        assertEquals(0, p(stark.copy(zahlen = 0.5), Kriterium.ZAHLEN))
        assertEquals(-1, p(stark.copy(zahlen = -1.5), Kriterium.ZAHLEN))
        assertEquals(0, p(stark.copy(revision = 5.0), Kriterium.REVISIONEN))
        assertEquals(-1, p(stark.copy(revision = -7.0), Kriterium.REVISIONEN))
        assertEquals(-1, p(stark.copy(kurs6 = -6.0), Kriterium.KURS6))
        assertEquals(0, p(stark.copy(kurs12 = 3.0), Kriterium.KURS12))
        assertEquals(-1, p(stark.copy(gewinnwachstum = -5.1), Kriterium.GEWINNWACHSTUM))
    }

    @Test
    fun analystsAsContraryIndicator() {
        // Large cap: buy recommendations cost the point, sell recommendations give it
        assertEquals(-1, Levermann.analystPoints(1.8, 30, Groesse.GROSS))
        assertEquals(0, Levermann.analystPoints(3.0, 30, Groesse.GROSS))
        assertEquals(1, Levermann.analystPoints(4.0, 30, Groesse.GROSS))
        // Small cap with few analysts: no reversal; with many it is as for large caps
        assertEquals(1, Levermann.analystPoints(1.8, 5, Groesse.MITTEL_KLEIN))
        assertEquals(-1, Levermann.analystPoints(4.5, 3, Groesse.MITTEL_KLEIN))
        assertEquals(-1, Levermann.analystPoints(1.8, 6, Groesse.MITTEL_KLEIN))
        // Without analysts, without size or with a rating outside the scale no value
        assertNull(Levermann.analystPoints(2.0, 0, Groesse.GROSS))
        assertNull(Levermann.analystPoints(2.0, 10, null))
        assertNull(Levermann.analystPoints(0.0, 10, Groesse.GROSS))
    }

    @Test
    fun momentumAndReversal() {
        assertEquals(1, Levermann.momentumPoints(1, 0))
        assertEquals(1, Levermann.momentumPoints(1, -1))
        assertEquals(0, Levermann.momentumPoints(1, 1))
        assertEquals(-1, Levermann.momentumPoints(-1, 0))
        assertEquals(-1, Levermann.momentumPoints(-1, 1))
        assertEquals(0, Levermann.momentumPoints(0, 1))
        assertNull(Levermann.momentumPoints(null, 1))
        assertEquals(1, Levermann.reversalPoints(listOf(-1.0, -0.1, -3.0), Groesse.GROSS))
        assertEquals(-1, Levermann.reversalPoints(listOf(1.0, 0.1, 3.0), Groesse.GROSS))
        assertEquals(0, Levermann.reversalPoints(listOf(1.0, -0.1, 3.0), Groesse.GROSS))
        assertNull(Levermann.reversalPoints(null, Groesse.GROSS))
        // Mid and small caps: counts as 0, even without monthly values
        assertEquals(0, Levermann.reversalPoints(null, Groesse.MITTEL_KLEIN))
        assertNull(Levermann.reversalPoints(listOf(1.0, 1.0, 1.0), null))
    }

    @Test
    fun smallCapNeedsSevenPoints() {
        val e = Levermann.computeFrom(stark.copy(boersenwert = 800e6, note = 3.0, kurs12 = 0.0, umkehr = null))
        assertEquals(Groesse.MITTEL_KLEIN, e.groesse)
        assertEquals(7, e.kaufAb)
        assertEquals(0, pointsOf(e, Kriterium.UMKEHR))
        assertEquals(1, pointsOf(e, Kriterium.MOMENTUM))
        // 5 from the metrics, earnings, revision, half year, momentum, growth
        assertEquals(10, e.punkte)
        assertEquals(true, e.kauf)
        val schwach = Levermann.computeFrom(stark.copy(boersenwert = 800e6, note = 3.0, kgv = 20.0, kgvSchnitt = 25.0, kurs6 = 0.0, zahlen = 0.0, revision = 0.0))
        assertEquals(3, schwach.punkte)
        assertEquals(false, schwach.kauf)
        assertEquals(Ampel.GELB, Levermann.trafficLightOf(schwach))
    }

    @Test
    fun financialStockWithoutEbitMargin() {
        val e = Levermann.computeFrom(stark.copy(finanzwert = true, ekQuote = 8.0))
        assertEquals(12, e.moeglich)
        assertTrue(e.zeilen.none { it.kriterium == Kriterium.EBIT_MARGE })
        assertEquals(0, pointsOf(e, Kriterium.EK_QUOTE))
        assertEquals(1, pointsOf(Levermann.computeFrom(stark.copy(finanzwert = true, ekQuote = 11.0)), Kriterium.EK_QUOTE))
        assertEquals(-1, pointsOf(Levermann.computeFrom(stark.copy(finanzwert = true, ekQuote = 4.0)), Kriterium.EK_QUOTE))
    }

    @Test
    fun missingDataDoesNotCount() {
        val leer = Levermann.computeFrom(Levermann.Eingabe())
        assertEquals(0, leer.bewertet)
        assertEquals(0, leer.punkte)
        assertNull(leer.kaufAb)
        assertNull(leer.kauf)
        assertNull(Levermann.trafficLightOf(leer))
        val teil = Levermann.computeFrom(Levermann.Eingabe(ekRendite = 5.0, kgv = 30.0, boersenwert = 10e9))
        // Return on equity and P/E; the reversal is missing (large cap without monthly values)
        assertEquals(2, teil.bewertet)
        assertEquals(-2, teil.punkte)
        assertNull(pointsOf(teil, Kriterium.UMKEHR))
        // With eleven missing criteria there is no verdict, not even an unfavourable one: the score stands alone with the note
        assertNull(Levermann.trafficLightOf(teil))
        assertEquals(false, teil.vollstaendig)
    }

    @Test
    fun priceAgainstSixAndTwelveMonths() {
        val ende = LocalDate.of(2026, 11, 12)
        // 100 for one year, 120 in the last half year, 132 at the end
        val kerzen = (400 downTo 0L).map { ende.minusDays(it) }.filter { it.dayOfWeek.value <= 5 }.map { d ->
            candleAt(d, if (d == ende) 132.0 else if (d.isAfter(ende.minusMonths(7))) 120.0 else 100.0)
        }
        assertEquals(10.0, Levermann.priceReaction(kerzen, 6)!!, 1e-9)
        assertEquals(32.0, Levermann.priceReaction(kerzen, 12)!!, 1e-9)
        // The series does not reach back 24 months
        assertNull(Levermann.priceReaction(kerzen, 24))
        assertNull(Levermann.priceReaction(emptyList(), 6))
    }

    @Test
    fun threeMonthsAgainstIndex() {
        // Month ends July to October, the current month is November
        val tage = listOf(LocalDate.of(2026, 7, 31), LocalDate.of(2026, 8, 31), LocalDate.of(2026, 9, 30), LocalDate.of(2026, 10, 30), LocalDate.of(2026, 11, 12))
        val aktie = tage.zip(listOf(100.0, 101.0, 99.0, 99.0, 105.0)).map { candleAt(it.first, it.second) }
        val index = tage.zip(listOf(1000.0, 1020.0, 1020.0, 1030.2, 1000.0)).map { candleAt(it.first, it.second) }
        val m = Levermann.reversalMonths(aktie, index)!!
        assertEquals(3, m.size)
        assertEquals(1.0 - 2.0, m[0], 1e-9)
        assertEquals((99.0 / 101.0 - 1.0) * 100.0, m[1], 1e-9)
        assertEquals(-1.0, m[2], 1e-9)
        assertEquals(1, Levermann.reversalPoints(m, Groesse.GROSS))
        // If the index lacks a month end, there is no value
        assertNull(Levermann.reversalMonths(aktie, index.drop(1)))
    }

    @Test
    fun earningsReactionAgainstIndex() {
        val tag = LocalDate.of(2026, 10, 29)
        val index = listOf(candleAt(tag.minusDays(1), 1000.0), candleAt(tag, 1010.0), candleAt(tag.plusDays(1), 1005.0))
        // Stock +4 %, index +1 %
        assertEquals(3.0, Levermann.earningsVersusIndex(4.0, tag.toEpochDay(), index, ZoneOffset.UTC)!!, 1e-9)
        // No index price near the day
        assertNull(Levermann.earningsVersusIndex(4.0, tag.plusDays(10).toEpochDay(), index, ZoneOffset.UTC))
        assertNull(Levermann.earningsVersusIndex(4.0, tag.toEpochDay(), emptyList(), ZoneOffset.UTC))
    }

    @Test
    fun estimateRevision() {
        assertEquals(10.0, Levermann.revisionPercent(1.10, 1.00)!!, 1e-9)
        // Loss gets smaller: an improvement relative to the absolute amount
        assertEquals(50.0, Levermann.revisionPercent(-0.10, -0.20)!!, 1e-9)
        assertNull(Levermann.revisionPercent(1.0, 0.0))
        assertNull(Levermann.revisionPercent(null, 1.0))
    }

    // ------------------------------------------------------------ Lynch

    private fun lynch(
        gewinne: List<Double>, umsaetze: List<Double> = emptyList(), dividende: Double = 0.0, kbv: Double = 3.0, zyklisch: Boolean = false,
        verschuldung: Double? = null,
    ) = LynchTyp.computeFrom(LynchTyp.Eingabe(gewinne, umsaetze, dividende, kbv, zyklisch, verschuldung))

    @Test
    fun sixTypes() {
        // Loss in the last year and profit after a loss take precedence over industry and book value
        assertEquals(Typ.TURNAROUND, lynch(listOf(10.0, 12.0, -3.0), zyklisch = true)!!.typ)
        assertEquals(LynchTyp.Grund.VERLUST_VORJAHR, lynch(listOf(10.0, -4.0, 2.0), kbv = 0.5)!!.grund)
        assertEquals(Typ.ZYKLIKER, lynch(listOf(10.0, 30.0, 12.0), kbv = 0.8, zyklisch = true)!!.typ)
        assertEquals(Typ.SUBSTANZ, lynch(listOf(10.0, 10.5, 11.0), kbv = 0.8)!!.typ)
        // 100 to 175 in three years: a good 20 % per year
        assertEquals(Typ.SCHNELL, lynch(listOf(100.0, 120.0, 144.0, 175.0), listOf(1000.0, 1150.0, 1320.0, 1520.0))!!.typ)
        // Earnings grow fast, revenue hardly
        assertEquals(Typ.STETIG, lynch(listOf(100.0, 120.0, 144.0, 175.0), listOf(1000.0, 1020.0, 1040.0, 1061.0))!!.typ)
        assertEquals(Typ.STETIG, lynch(listOf(100.0, 112.0, 125.0, 140.0))!!.typ)
        // 7 % growth: with a dividend slow, without one steady
        assertEquals(Typ.LANGSAM, lynch(listOf(100.0, 107.0, 114.5), dividende = 3.5)!!.typ)
        assertEquals(Typ.STETIG, lynch(listOf(100.0, 107.0, 114.5), dividende = 0.5)!!.typ)
        assertEquals(Typ.LANGSAM, lynch(listOf(100.0, 102.0, 104.0))!!.typ)
        assertEquals(Typ.LANGSAM, lynch(listOf(100.0, 90.0, 80.0))!!.typ)
    }

    @Test
    fun revenueCountsWithoutEarningsSeries() {
        val e = lynch(listOf(-5.0, 2.0, 8.0), listOf(100.0, 130.0, 169.0))!!
        assertEquals(Typ.SCHNELL, e.typ)
        assertEquals(LynchTyp.Grund.UMSATZWACHSTUM, e.grund)
        assertEquals(30.0, e.umsatzwachstum!!, 1e-9)
        // Neither growth nor any other trait: no type
        assertNull(lynch(listOf(5.0)))
        assertNull(lynch(emptyList()))
    }

    @Test
    fun checklistForFastGrowers() {
        val solide = lynch(listOf(100.0, 125.0, 156.25), verschuldung = 40.0)!!
        assertEquals(Typ.SCHNELL, solide.typ)
        assertEquals(true, solide.pruefliste!!.schuldenOk)
        assertFalse(solide.pruefliste!!.wachstumZuHoch)
        val heiss = lynch(listOf(100.0, 160.0, 256.0), verschuldung = 120.0)!!
        assertEquals(false, heiss.pruefliste!!.schuldenOk)
        assertTrue(heiss.pruefliste!!.wachstumZuHoch)
        // Limit: exactly 80 % still passes, without a value the check stays open
        assertEquals(true, lynch(listOf(100.0, 125.0, 156.25), verschuldung = 80.0)!!.pruefliste!!.schuldenOk)
        assertNull(lynch(listOf(100.0, 125.0, 156.25))!!.pruefliste!!.schuldenOk)
        // Other types have no checklist
        assertNull(lynch(listOf(100.0, 112.0, 125.0), verschuldung = 200.0)!!.pruefliste)
    }

    // ------------------------------------------------------------ Fair P/E

    @Test
    fun stabilityAndMarketPositionInLevels() {
        assertEquals(2.0, FairesKgv.earningsStability(listOf(100.0, 105.0, 110.0, 108.0))!!.first, 1e-9)
        // Steady growth is not penalised as instability
        assertEquals(2.0, FairesKgv.earningsStability(listOf(100.0, 125.0, 156.25, 195.3125, 244.140625))!!.first, 1e-9)
        // Real fluctuations or declines lower the grade
        assertEquals(1.5, FairesKgv.earningsStability(listOf(100.0, 125.0, 75.0))!!.first, 1e-9)
        assertEquals(1.0, FairesKgv.earningsStability(listOf(100.0, 150.0, 50.0))!!.first, 1e-9)
        assertEquals(0.5, FairesKgv.earningsStability(listOf(100.0, 10.0, 300.0))!!.first, 1e-9)
        // One loss year: smallest markup, no fluctuation
        assertEquals(0.5 to null, FairesKgv.earningsStability(listOf(100.0, -20.0, 110.0)))
        assertNull(FairesKgv.earningsStability(listOf(100.0, 110.0)))
        assertEquals(listOf(0.0, 0.0, 0.75, 1.5, 2.25, 2.25, 3.0), listOf(-2.0, 3.0, 5.0, 7.0, 7.1, 12.0, 12.1).map { FairesKgv.marketScoreFromMargin(it) })
        assertEquals(1.5, FairesKgv.marketScoreFromPoints(50.0), 1e-9)
        assertEquals(3.0, FairesKgv.marketScoreFromPoints(140.0), 1e-9)
        assertEquals(listOf(0.7, 1.0, 1.25, 1.4), listOf(3.0, 12.0, 15.0, 30.0).map { FairesKgv.factorOf(it) })
    }

    @Test
    fun fairPeFromThreeParts() {
        val gewinne = listOf(100.0, 105.0, 110.0, 108.0)
        // Without market power the return on sales counts: (8 + 2 + 2.25) × 1.4
        val ausMarge = FairesKgv.computeFrom(gewinne, null, 9.0, 18.0)!!
        assertEquals(17.15, ausMarge.fair, 1e-9)
        assertFalse(ausMarge.ausMarktmacht)
        // With market power 80 out of 100: (8 + 2 + 2.4) × 1.0
        val ausMacht = FairesKgv.computeFrom(gewinne, 80.0, 9.0, 12.0)!!
        assertEquals(12.4, ausMacht.fair, 1e-9)
        assertTrue(ausMacht.ausMarktmacht)
        // If return, market position or the earnings series is missing, there is no result
        assertNull(FairesKgv.computeFrom(gewinne, 80.0, 9.0, null))
        assertNull(FairesKgv.computeFrom(gewinne, null, null, 12.0))
        assertNull(FairesKgv.computeFrom(listOf(100.0), 80.0, 9.0, 12.0))
        assertEquals(25.0, FairesKgv.gapOf(15.5, 12.4)!!, 1e-9)
        assertNull(FairesKgv.gapOf(null, 12.4))
        assertEquals(listOf(Ampel.GRUEN, Ampel.GELB, Ampel.ROT, null), listOf(-10.0, 25.0, 26.0, null).map { FairesKgv.trafficLightOf(it) })
    }

    // ------------------------------------------------------------ Earnings power value

    private fun yearFor(ende: String, ebit: Double?, steuer: Double? = 0.25, umsatz: Double? = 1000.0) =
        Qualitaet.Jahr(ende = ende, umsatz = umsatz, ebit = ebit, steuersatz = steuer, bilanzsumme = 2000.0, verbindlichkeiten = 1400.0)

    @Test
    fun earningsValuePerShare() {
        val jahre = listOf(yearFor("2023-12-31", 100.0), yearFor("2024-12-31", 120.0), yearFor("2025-12-31", 80.0))
        // Margin 10 % × revenue 1,000 × 0.75 = 75; divided by 8 % = 937.5; plus cash 100, minus debt 37.5 = 1,000; 100 shares
        val e = Ertragswert.computeFrom(jahre, 100.0, 37.5, 100.0)!!
        assertEquals(75.0, e.gewinn, 1e-9)
        assertEquals(10.0, e.marge, 1e-9)
        assertEquals(10.0, e.jeAktie, 1e-9)
        assertEquals(3, e.jahre)
        // Without reported debt none counts
        assertEquals(10.375, Ertragswert.computeFrom(jahre, 100.0, null, 100.0)!!.jeAktie, 1e-9)
        assertEquals(6.0, Ertragswert.bookValuePerShare(jahre, 100.0)!!, 1e-9)
        assertEquals(20.0, Ertragswert.gapOf(12.0, 10.0)!!, 1e-9)
        assertNull(Ertragswert.gapOf(12.0, -1.0))
        assertEquals(listOf(Ampel.GRUEN, Ampel.GELB, Ampel.ROT), listOf(Ertragswert.trafficLightOf(9.0, 10.0), Ertragswert.trafficLightOf(12.0, 10.0), Ertragswert.trafficLightOf(12.0, -1.0)))
    }

    @Test
    fun earningsValueNeedsAllData() {
        val jahre = listOf(yearFor("2023-12-31", 100.0), yearFor("2024-12-31", 120.0), yearFor("2025-12-31", 80.0))
        assertNull(Ertragswert.computeFrom(jahre, null, 0.0, 100.0))
        assertNull(Ertragswert.computeFrom(jahre, 100.0, 0.0, null))
        assertNull(Ertragswert.computeFrom(jahre.take(2), 100.0, 0.0, 100.0))
        // No year states a tax rate
        assertNull(Ertragswert.computeFrom(jahre.map { it.copy(steuersatz = null) }, 100.0, 0.0, 100.0))
        // Only the last five years count
        val lang = (2018..2025).map { yearFor("$it-12-31", if (it < 2021) 500.0 else 100.0) }
        assertEquals(5, Ertragswert.computeFrom(lang, 0.0, null, 100.0)!!.jahre)
        assertEquals(10.0, Ertragswert.computeFrom(lang, 0.0, null, 100.0)!!.marge, 1e-9)
        // Losses give a negative value, the display does not call it positive
        assertTrue(Ertragswert.computeFrom(jahre.map { it.copy(ebit = -50.0) }, 10.0, null, 100.0)!!.jeAktie < 0)
    }
}
