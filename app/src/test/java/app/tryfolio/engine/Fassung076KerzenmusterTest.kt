package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Settings
import app.tryfolio.engine.Indikatoren.Deutung
import app.tryfolio.ui.INDIKATOREN
import app.tryfolio.ui.IndikatorReihen
import app.tryfolio.ui.toggleIndicatorSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.76: candlestick patterns in the indicator view, overall direction, golden/death cross.
class Fassung076KerzenmusterTest {

    private val TAG0 = 20_000L

    private fun daysOf(n: Int) = List(n) { TAG0 + it }

    private fun candlesOutOf(schluss: List<Double>, umsatz: Double = 0.0) = schluss.mapIndexed { i, c ->
        Candle((TAG0 + i) * 86_400_000L + 14 * 3_600_000L, c, c + 1, c - 1, c, umsatz)
    }

    // 300 days at 100, then 100 days with +2 per day: the 50-day line rises above the 200-day line on day 300.
    private fun flatThenRising(): List<Double> = List(300) { 100.0 } + List(100) { 100.0 + 2.0 * (it + 1) }

    // ---- Golden/death cross ----

    @Test fun exactlyOneGoldenCrossOnKnownDay() {
        val s = flatThenRising()
        val k = Indikatoren.allCrossings(Indikatoren.sma(s, 50), Indikatoren.sma(s, 200))
        assertEquals(listOf(300 to true), k)
        val d = Indikatoren.crossInterpretation(daysOf(s.size), Indikatoren.sma(s, 50), Indikatoren.sma(s, 200))!!
        assertEquals("kreuz", d.art)
        assertEquals("golden", d.lage)
        assertEquals(1, d.stufe)
        assertEquals(TAG0 + 300, d.kreuzTag)
        assertTrue(d.kreuzAuf)
        // Distance of the lines today: 50 above 200
        assertTrue(d.wert > 0)
        assertEquals(Indikatoren.Tendenz.POSITIV, Indikatoren.tendencyOf(d))
    }

    @Test fun deathCrossAfterGoldenCrossCountsAsLatest() {
        val s = flatThenRising() + List(150) { 300.0 - 3.0 * (it + 1) }
        val k = Indikatoren.allCrossings(Indikatoren.sma(s, 50), Indikatoren.sma(s, 200))
        assertEquals(2, k.size)
        assertEquals(true, k[0].second)
        assertEquals(false, k[1].second)
        val d = Indikatoren.crossInterpretation(daysOf(s.size), Indikatoren.sma(s, 50), Indikatoren.sma(s, 200))!!
        assertEquals("death", d.lage)
        assertEquals(-1, d.stufe)
        assertEquals(TAG0 + k[1].first, d.kreuzTag)
        assertTrue(d.wert < 0)
    }

    @Test fun noSignalWithoutCrossing() {
        // Constant: both lines lie on top of each other, nothing crosses
        val flach = List(400) { 100.0 }
        assertTrue(Indikatoren.allCrossings(Indikatoren.sma(flach, 50), Indikatoren.sma(flach, 200)).isEmpty())
        val d = Indikatoren.crossInterpretation(daysOf(400), Indikatoren.sma(flach, 50), Indikatoren.sma(flach, 200))!!
        assertEquals("keins", d.lage)
        assertEquals(0, d.stufe)
        assertNull(d.kreuzTag)
        // Constantly rising: the 50 line lies above from the first day of the 200 line on, there was no crossing
        val steigend = List(400) { 100.0 + it }
        assertTrue(Indikatoren.allCrossings(Indikatoren.sma(steigend, 50), Indikatoren.sma(steigend, 200)).isEmpty())
        val sig = IndikatorTreffer.signalsOf("kreuz", flach, flach.map { it + 1 }, flach.map { it - 1 }, emptyList())
        assertTrue(sig.all { it == 0 })
    }

    @Test fun tooShortSeriesGivesNoInterpretation() {
        val s = List(150) { 100.0 + it % 7 }
        assertNull(Indikatoren.crossInterpretation(daysOf(s.size), Indikatoren.sma(s, 50), Indikatoren.sma(s, 200)))
        assertTrue(Indikatoren.allCrossings(Indikatoren.sma(s, 50), Indikatoren.sma(s, 200)).isEmpty())
        assertTrue(Indikatoren.interpretIndicators(daysOf(s.size), s).none { it.art == "kreuz" })
    }

    @Test fun hitSignalIsOnCrossingDay() {
        val s = flatThenRising()
        val sig = IndikatorTreffer.signalsOf("kreuz", s, s.map { it + 1 }, s.map { it - 1 }, emptyList())
        assertEquals(1, sig[300])
        assertEquals(1, sig.count { it != 0 })
        // The page's interpretations contain the cross from 200 days on
        assertTrue(Indikatoren.interpretIndicators(daysOf(s.size), s).any { it.art == "kreuz" && it.lage == "golden" })
    }

    // ---- Overall direction ----

    private fun d(art: String, stufe: Int) = Deutung(art, stufe, "x", 0.0)

    @Test fun emptyListHasNoOverallDirection() {
        assertNull(Gesamtrichtung.calculate(emptyList()))
    }

    @Test fun sameDirectionDuplicatesCountAsOneSignal() {
        // Three average signals and one Ichimoku, all rising: two signals, not four
        val r = Gesamtrichtung.calculate(listOf(d("sma50", 1), d("sma200", 1), d("kreuz", 1), d("ichimoku", 1)))!!
        assertEquals(2, r.steigend)
        assertEquals(0, r.fallend)
        assertEquals(0, r.neutral)
        assertEquals(2, r.einheiten.size)
        assertEquals(3, r.einheiten.first { it.schluessel == "durchschnitt" }.mitglieder.size)
        // Five indicators of the same kind weigh no more than one
        val viele = Gesamtrichtung.calculate(listOf(d("sma20", 1), d("sma50", 1), d("sma200", 1), d("ema20", 1), d("ema50", 1), d("sar", -1)))!!
        assertEquals(1, viele.steigend)
        assertEquals(1, viele.fallend)
        assertEquals(Gesamtrichtung.Wort.OFFEN, viele.wort)
    }

    @Test fun opposingAveragesCancelOut() {
        // Rising short term, falling long term: the family has no majority and counts as neutral
        val r = Gesamtrichtung.calculate(listOf(d("sma50", 1), d("sma200", -1)))!!
        assertEquals(0, r.steigend)
        assertEquals(0, r.fallend)
        assertEquals(1, r.neutral)
        // Two of three in the same direction are enough
        val m = Gesamtrichtung.calculate(listOf(d("sma50", 1), d("sma200", 1), d("kreuz", -1)))!!
        assertEquals(1, m.steigend)
    }

    @Test fun wordFromBalance() {
        fun wordFor(vararg l: Deutung) = Gesamtrichtung.calculate(l.toList())!!.wort
        // Different families, one signal each
        assertEquals(Gesamtrichtung.Wort.STEIGEND, wordFor(d("macd", 1), d("sar", 1), d("ichimoku", 1), d("rsi", 0)))
        assertEquals(Gesamtrichtung.Wort.EHER_STEIGEND, wordFor(d("macd", 1), d("sar", 1), d("ichimoku", 0), d("kerzen", 0), d("atr", 0)))
        assertEquals(Gesamtrichtung.Wort.OFFEN, wordFor(d("macd", 1), d("sar", -1), d("ichimoku", 0)))
        assertEquals(Gesamtrichtung.Wort.OFFEN, wordFor(d("atr", 0), d("rsi", 0)))
        assertEquals(Gesamtrichtung.Wort.EHER_FALLEND, wordFor(d("macd", -1), d("sar", -1), d("ichimoku", 0), d("kerzen", 0), d("atr", 0)))
        assertEquals(Gesamtrichtung.Wort.FALLEND, wordFor(d("macd", -1), d("sar", -1), d("ichimoku", -1), d("kerzen", 0)))
    }

    @Test fun overboughtAndAtrCountAsNeutral() {
        val r = Gesamtrichtung.calculate(listOf(d("rsi", 2), d("stoch", 2), d("atr", 2)))!!
        assertEquals(0, r.steigend)
        assertEquals(0, r.fallend)
        assertEquals(2, r.neutral)
        assertEquals(Indikatoren.Tendenz.GEMISCHT, r.einheiten.first { it.schluessel == "zone" }.tendenz)
    }

    @Test fun extraIndicatorsFromDailyCandles() {
        val s = List(300) { 100.0 + it }
        val z = Gesamtrichtung.extrasOf(s, s.map { it + 1 }, s.map { it - 1 }, List(300) { 1000.0 })
        val arten = z.map { it.art }.toSet()
        // The squeeze only counts after a breakout (0.78)
        assertEquals(Gesamtrichtung.ZUSATZ.toSet() - "squeeze", arten)
        // Steady rise: averages, momentum, trend strength and money flow point up
        for (a in listOf("sma20", "ema20", "ema50", "roc", "adx", "aroon")) assertEquals(a, 1, z.first { it.art == a }.stufe)
        // Close exactly in the middle of the day's range: the money flow is balanced
        assertEquals(0, z.first { it.art == "cmf" }.stufe)
        // Without volumes the volume indicators are missing
        val ohne = Gesamtrichtung.extrasOf(s, s.map { it + 1 }, s.map { it - 1 }, List(300) { 0.0 }).map { it.art }
        assertTrue("mfi" !in ohne && "cmf" !in ohne)
        // Too short
        assertTrue(Gesamtrichtung.extrasOf(s.take(20), s.take(20), s.take(20), List(20) { 0.0 }).isEmpty())
    }

    @Test fun overallDirectionFromPageSeries() {
        val r = IndikatorReihen.aus(candlesOutOf(List(300) { 100.0 + it }, 1000.0))
        val g = r.gesamt!!
        assertEquals(Gesamtrichtung.Wort.STEIGEND, g.wort)
        assertEquals(0, g.fallend)
        // Averages, bands, zones, volume, momentum, trend strength, Ichimoku, SAR, ATR, candles: one signal each
        val schluessel = g.einheiten.map { it.schluessel }
        assertTrue("durchschnitt" in schluessel && "trendstaerke" in schluessel)
        assertEquals(1, schluessel.count { it == "durchschnitt" })
        // The cross is in the family of averages when there is an interpretation
        assertTrue(r.deutungen.any { it.art == "kreuz" })
    }

    // ---- Candlestick patterns: tapping and jumping to the extended chart ----

    private fun enabledFlags(s: Settings) = listOf(
        s.indSma50, s.indSma200, s.indKreuz, s.indBollinger, s.indRsi, s.indStoch, s.indAtr, s.indObv, s.indIchimoku, s.indSar, s.indKerzen, s.indMacd,
    )

    @Test fun everyIndicatorHasOwnToggle() {
        val aus = Settings()
        val geaendert = HashSet<Int>()
        for (k in INDIKATOREN) {
            val an = toggleIndicatorSetting(aus, k)
            val diff = enabledFlags(an).indices.filter { enabledFlags(an)[it] != enabledFlags(aus)[it] }
            assertEquals("Schluessel $k", 1, diff.size)
            assertTrue("Schluessel $k doppelt belegt", geaendert.add(diff.single()))
            // Tapping twice restores the initial state
            assertEquals(enabledFlags(aus), enabledFlags(toggleIndicatorSetting(an, k)))
        }
        // Candlestick patterns no longer switch the MACD
        val k = toggleIndicatorSetting(aus, "kerzen")
        assertTrue(k.indKerzen)
        assertTrue(!k.indMacd)
        assertEquals(aus, toggleIndicatorSetting(aus, "gibtsnicht"))
    }

    // 30 calm days, six days of decline, then a hammer
    private fun hammerSeries(): List<Candle> {
        val l = ArrayList<DoubleArray>()
        repeat(30) { l += if (it % 2 == 0) doubleArrayOf(100.0, 101.5, 98.5, 101.0) else doubleArrayOf(101.0, 101.5, 98.5, 100.0) }
        var p = 100.0
        repeat(6) { val q = p - 1; l += doubleArrayOf(p, p + 0.3, q - 0.3, q); p = q }
        l += doubleArrayOf(94.0, 94.5, 91.0, 94.5)
        return l.mapIndexed { i, k -> Candle((TAG0 + i) * 86_400_000L + 14 * 3_600_000L, k[0], k[1], k[2], k[3], 0.0) }
    }

    @Test fun candlePatternHasOwnInterpretationAndMark() {
        val r = IndikatorReihen.aus(hammerSeries())
        val dk = r.deutungen.first { it.art == "kerzen" }
        assertEquals("hammer", dk.lage)
        assertEquals(1, dk.stufe)
        val m = r.kerzenMarke!!
        assertEquals("hammer", m.muster)
        assertEquals(1, m.richtung)
        // A hammer is a single candle: first and last day coincide, it is the last trading day
        assertEquals(TAG0 + 36, m.vonTag)
        assertEquals(TAG0 + 36, m.bisTag)
        assertEquals(TAG0 + 36, dk.kreuzTag)
    }

    @Test fun multiDayPatternMarksAllDays() {
        assertEquals(3, Kerzenmuster.patternLength("morgenstern"))
        assertEquals(2, Kerzenmuster.patternLength("verschlingen_ab"))
        assertEquals(1, Kerzenmuster.patternLength("doji"))
        // Bullish engulfing at the end of the series: two days
        val l = hammerSeries().dropLast(1)
        val ende = Candle((TAG0 + 36) * 86_400_000L + 14 * 3_600_000L, 93.8, 95.7, 93.6, 95.5, 0.0)
        val reihe = l + ende
        val r = IndikatorReihen.aus(reihe)
        val m = r.kerzenMarke!!
        assertEquals("verschlingen_auf", m.muster)
        assertEquals(TAG0 + 35, m.vonTag)
        assertEquals(TAG0 + 36, m.bisTag)
    }

    @Test fun noPatternNoMark() {
        // Calm days with small bodies, no pattern at the end
        val r = IndikatorReihen.aus(hammerSeries().take(30))
        assertNull(r.kerzenMarke)
        assertEquals("keins", r.deutungen.first { it.art == "kerzen" }.lage)
    }

    @Test fun jumpRouteAndBack() {
        val m = Kerzenmuster.Marke("morgenstern", 1, 20_100, 20_102)
        val route = ChartSprung.patternRoute("BRK-B", m)
        val (kuerzel, muster) = ChartSprung.readFrom(route)
        assertEquals("BRK-B", kuerzel)
        assertEquals("morgenstern", muster!!.name)
        assertEquals(20_100L, muster.vonTag)
        assertEquals(20_102L, muster.bisTag)
        // The period is long enough for daily candles and includes the pattern
        val (von, bis) = ChartSprung.periodFor(muster)
        assertTrue(bis - von > 100)
        assertTrue(von < muster.vonTag && bis > muster.bisTag)
    }

    @Test fun jumpWithBadParametersOnlyOpensChart() {
        assertEquals("AAPL" to null, ChartSprung.readFrom("chart/AAPL").let { it.first to it.second?.name })
        assertNull(ChartSprung.readFrom("chart/AAPL?muster=quatsch&von=1&bis=2").second)
        assertNull(ChartSprung.readFrom("chart/AAPL?muster=hammer&von=x&bis=2").second)
        assertNull(ChartSprung.readFrom("chart/AAPL?muster=hammer&von=5&bis=2").second)
        assertEquals("AAPL", ChartSprung.readFrom("chart/AAPL?muster=quatsch").first)
        assertNotNull(ChartSprung.readFrom("AAPL?muster=hammer&von=1&bis=2").second)
    }
}
