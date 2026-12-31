package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.i18n.MarktzeichenTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.pow

// Market signs (0.78): four-factor indicator, bottom signs, VIX gap and squeeze.
class Fassung078MarktzeichenTest {

    private val tagMs = 86_400_000L
    private fun dayOf(j: Int, m: Int, d: Int = 1) = LocalDate.of(j, m, d).toEpochDay()

    // ------------------------------------------------------------ Four-factor indicator

    @Test fun monthDayMatchesTheCalendar() {
        assertEquals(0L, Vierer.epochDayOfMonth(1970, 1))
        for (j in listOf(1999, 2000, 2015, 2024, 2026, 2100)) for (m in 1..12) assertEquals("$j-$m", dayOf(j, m), Vierer.epochDayOfMonth(j, m))
        assertEquals(dayOf(2019, 9, 18), Vierer.parseDayNumber("2019-09-18"))
        assertNull(Vierer.parseDayNumber("2019-09"))
        assertNull(Vierer.parseDayNumber("18.09.2019"))
    }

    // Structure like the CSV of the data portal (detail=dataonly): key columns, then TIME_PERIOD and OBS_VALUE
    private val zinsCsv = """
        KEY,FREQ,REF_AREA,CURRENCY,PROVIDER_FM,INSTRUMENT_FM,PROVIDER_FM_ID,DATA_TYPE_FM,TIME_PERIOD,OBS_VALUE
        FM.D.U2.EUR.4F.KR.DFR.LEV,D,U2,EUR,4F,KR,DFR,LEV,2025-06-09,2.25
        FM.D.U2.EUR.4F.KR.DFR.LEV,D,U2,EUR,4F,KR,DFR,LEV,2025-06-10,2.25
        FM.D.U2.EUR.4F.KR.DFR.LEV,D,U2,EUR,4F,KR,DFR,LEV,2025-06-11,2
        FM.D.U2.EUR.4F.KR.DFR.LEV,D,U2,EUR,4F,KR,DFR,LEV,2025-06-12,2
        FM.D.U2.EUR.4F.KR.DFR.LEV,D,U2,EUR,4F,KR,DFR,LEV,2025-06-13,
    """.trimIndent()

    @Test fun rateStepsFromTheCsv() {
        val s = Vierer.parseRates(zinsCsv)
        assertEquals(listOf(dayOf(2025, 6, 9) to 2.25, dayOf(2025, 6, 11) to 2.0), s)
        assertEquals(s, Vierer.parseSteps(Vierer.serializeSteps(s)))
        assertTrue(Vierer.parseRates("").isEmpty())
        assertTrue(Vierer.parseRates("A,B\n1,2").isEmpty())
    }

    @Test fun priceIndexRoundTrip() {
        val monate = listOf(Kaufkraft.Monat("2025-12", 128.5), Kaufkraft.Monat("2026-01", 128.1))
        val i = Vierer.index(monate)
        assertEquals(128.5, i.getValue(2025 * 12 + 11), 1e-9)
        assertEquals(128.1, i.getValue(2026 * 12), 1e-9)
        assertEquals(2, i.size)
    }

    // Dollars per euro, a rate every day, falling steadily: the dollar is always higher than a year earlier
    private fun fallingSide(von: Long, bis: Long) = (von..bis).map { it to 1.30 - (it - von) * 0.0001 }

    @Test fun fourQuestionsWithValueAndDate() {
        val stufen = listOf(dayOf(2024, 1) to 4.0, dayOf(2025, 6, 11) to 2.0)
        val k = 2026 * 12 + 10
        // October 2026 against October 2025 against October 2024: 2 % after 4 %
        val index = mapOf(k - 1 to 106.08, k - 13 to 104.0, k - 25 to 100.0)
        val kurse = fallingSide(dayOf(2025, 1), dayOf(2026, 11, 5))
        val f = Vierer.askModel(2026, 11, stufen, index, kurse)!!
        assertEquals(listOf(Vierer.ZINS, Vierer.INFLATION, Vierer.DOLLAR, Vierer.SAISON), f.map { it.schluessel })
        assertTrue(f.all { it.ja })
        assertEquals(2.0, f[0].wert, 1e-9); assertEquals(4.0, f[0].vergleich, 1e-9); assertEquals(dayOf(2025, 6, 11), f[0].stand)
        assertEquals(2.0, f[1].wert, 1e-6); assertEquals(4.0, f[1].vergleich, 1e-6); assertEquals(dayOf(2026, 10), f[1].stand)
        assertEquals(dayOf(2026, 11), f[2].stand)
        assertTrue(f[2].wert < f[2].vergleich)
        // Increase instead of cut, summer instead of winter
        val g = Vierer.askModel(2026, 7, listOf(dayOf(2024, 1) to 2.0, dayOf(2025, 6, 11) to 2.25), mapOf(k - 5 to 106.08, k - 17 to 104.0, k - 29 to 100.0), kurse)!!
        assertFalse(g[0].ja); assertTrue(g[1].ja); assertTrue(g[2].ja); assertFalse(g[3].ja)
        // If one measure is missing, there is no answer
        assertNull(Vierer.askModel(2026, 11, stufen.take(1), index, kurse))
        assertNull(Vierer.askModel(2026, 11, stufen, emptyMap(), kurse))
        assertNull(Vierer.askModel(2026, 11, stufen, index, emptyList()))
        // A price older than ten days does not count
        assertNull(Vierer.askModel(2026, 11, stufen, index, fallingSide(dayOf(2025, 1), dayOf(2026, 10, 15))))
    }

    @Test fun signalFromNumberOfYes() {
        assertEquals(Vierer.Signal.INVESTIERT, Vierer.signal(4, null))
        assertEquals(Vierer.Signal.INVESTIERT, Vierer.signal(3, Vierer.Signal.NICHT_INVESTIERT))
        assertEquals(Vierer.Signal.NICHT_INVESTIERT, Vierer.signal(1, Vierer.Signal.INVESTIERT))
        assertEquals(Vierer.Signal.NICHT_INVESTIERT, Vierer.signal(0, null))
        assertEquals(Vierer.Signal.INVESTIERT, Vierer.signal(2, Vierer.Signal.INVESTIERT))
        assertEquals(Vierer.Signal.NICHT_INVESTIERT, Vierer.signal(2, Vierer.Signal.NICHT_INVESTIERT))
        assertNull(Vierer.signal(2, null))
    }

    // Inflation rises by one point every year (always No), dollar always Yes, rate raised until June 2024, then cut.
    // So until June 2024 1 Yes in summer and 2 in winter, after that 2 in summer and 3 in winter.
    private fun runOnce(heute: Long): Vierer.Ergebnis? {
        val index = HashMap<Int, Double>()
        var w = 100.0
        for (k in 2020 * 12..2026 * 12 + 11) {
            if (k > 2020 * 12) w *= (1 + (k / 12 - 2019) / 100.0).pow(1.0 / 12)
            index[k] = w
        }
        val stufen = listOf(dayOf(2015, 1) to 0.0, dayOf(2022, 7, 27) to 4.0, dayOf(2024, 6, 12) to 3.75)
        return Vierer.calculateIt(stufen, index, fallingSide(dayOf(2020, 1), dayOf(2026, 12, 31)), heute)
    }

    @Test fun lastSignalHoldsAtTwoToTwo() {
        val sommer = runOnce(dayOf(2026, 8, 15))!!
        assertEquals(2026, sommer.jahr); assertEquals(8, sommer.monat)
        assertEquals(2, sommer.ja)
        assertTrue(sommer.uebernommen)
        assertEquals(Vierer.Signal.INVESTIERT, sommer.signal)
        assertEquals(2024, sommer.seitJahr); assertEquals(11, sommer.seitMonat)
        val winter = runOnce(dayOf(2026, 1, 20))!!
        assertEquals(3, winter.ja)
        assertFalse(winter.uebernommen)
        assertEquals(Vierer.Signal.INVESTIERT, winter.signal)
        assertEquals(2024, winter.seitJahr); assertEquals(11, winter.seitMonat)
        // September 2024: rate and dollar Yes, the earlier „nicht investiert“ (not invested) of August 2022 still applies
        val vorher = runOnce(dayOf(2024, 9, 10))!!
        assertEquals(2, vorher.ja)
        assertEquals(Vierer.Signal.NICHT_INVESTIERT, vorher.signal)
        assertEquals(2022, vorher.seitJahr); assertEquals(8, vorher.seitMonat)
        // Before the first known rate change the answer is missing
        assertNull(runOnce(dayOf(2022, 6, 10)))
    }

    @Test fun withoutEarlierSignalItStaysOpen() {
        // Only the current month can be computed and stands at two to two
        val k = 2026 * 12 + 6
        val e = Vierer.calculateIt(
            listOf(dayOf(2026, 1) to 2.0, dayOf(2026, 6, 20) to 1.75), mapOf(k - 1 to 110.0, k - 13 to 104.0, k - 25 to 100.0),
            fallingSide(dayOf(2025, 6, 20), dayOf(2026, 7, 20)), dayOf(2026, 7, 20),
        )!!
        assertEquals(2, e.ja)
        assertNull(e.signal)
        assertEquals(0, e.seitJahr)
    }

    // ------------------------------------------------------------ Bottom signs

    @Test fun bottomThresholds() {
        assertEquals(Boden.Lage.ERFUELLT, Boden.priceEarningsOrNull(9.9)!!.lage)
        assertEquals(Boden.Lage.NAHE, Boden.priceEarningsOrNull(13.0)!!.lage)
        assertEquals(Boden.Lage.FERN, Boden.priceEarningsOrNull(22.0)!!.lage)
        assertNull(Boden.priceEarningsOrNull(null)); assertNull(Boden.priceEarningsOrNull(0.0)); assertNull(Boden.priceEarningsOrNull(Double.NaN))
        assertEquals(Boden.Lage.ERFUELLT, Boden.premiumOf(5.0)!!.lage)
        assertEquals(Boden.Lage.NAHE, Boden.premiumOf(3.5)!!.lage)
        assertEquals(Boden.Lage.FERN, Boden.premiumOf(-0.5)!!.lage)
        assertEquals(Boden.Lage.ERFUELLT, Boden.fluctuationOf(31.0)!!.lage)
        assertEquals(Boden.Lage.NAHE, Boden.fluctuationOf(22.0)!!.lage)
        assertEquals(Boden.Lage.FERN, Boden.fluctuationOf(14.0)!!.lage)
        assertEquals(Boden.Lage.ERFUELLT, Boden.declineOf(-31.0, null)!!.lage)
        assertEquals(Boden.Lage.ERFUELLT, Boden.declineOf(-10.0, -34.0)!!.lage)
        assertEquals(Boden.Lage.NAHE, Boden.declineOf(-21.0, -5.0)!!.lage)
        assertEquals(Boden.Lage.NAHE, Boden.declineOf(-5.0, -25.0)!!.lage)
        assertEquals(Boden.Lage.FERN, Boden.declineOf(5.0, 20.0)!!.lage)
        assertEquals(-34.0, Boden.declineOf(-10.0, -34.0)!!.zusatz!!, 1e-9)
        assertNull(Boden.declineOf(null, -40.0))
    }

    @Test fun bottomChangeAndOverallPicture() {
        // Three years of daily prices: first flat at 100, in the last year down to 65
        val kurse = (0..1095).map { i -> i * tagMs to if (i <= 730) 100.0 else 100.0 - (i - 730) * 35.0 / 365 }
        assertEquals(-35.0, Boden.changeBetween(kurse, 365)!!, 1e-6)
        assertEquals(-35.0, Boden.changeBetween(kurse, 730)!!, 1e-6)
        // Series too short for two years
        assertNull(Boden.changeBetween(kurse.takeLast(400), 730))
        assertNull(Boden.changeBetween(emptyList(), 365))
        val alle = Boden.signsOf(9.0, 6.0, kurse, 35.0)
        assertEquals(Boden.ALLE, alle.map { it.schluessel })
        assertTrue(alle.all { it.lage == Boden.Lage.ERFUELLT })
        assertEquals(Boden.Stufe.VIELE, Boden.overallOf(alle))
        val ruhig = Boden.signsOf(24.0, 0.5, (0..800).map { it * tagMs to 100.0 + it }, 14.0)
        assertEquals(Boden.Stufe.KEINE, Boden.overallOf(ruhig))
        assertEquals(Boden.Stufe.EINZELNE, Boden.overallOf(Boden.signsOf(24.0, 0.5, kurse, 14.0)))
        assertEquals(Boden.Stufe.EINZELNE, Boden.overallOf(listOfNotNull(Boden.priceEarningsOrNull(13.0), Boden.premiumOf(3.5), Boden.fluctuationOf(12.0))))
        assertEquals(Boden.Stufe.KEINE, Boden.overallOf(listOfNotNull(Boden.priceEarningsOrNull(13.0), Boden.premiumOf(1.0), Boden.fluctuationOf(12.0))))
        // Without P/E two signs are missing, two are not enough for an overall picture
        val wenig = Boden.signsOf(null, null, kurse, 35.0)
        assertEquals(listOf(Boden.RUECKGANG, Boden.SCHWANKUNG), wenig.map { it.schluessel })
        assertNull(Boden.overallOf(wenig))
    }

    // ------------------------------------------------------------ VIX gap

    private fun seriesOf(werte: List<Double>) = werte.mapIndexed { i, w -> i * tagMs to w }

    @Test fun vixDistanceAsPullbackSignal() {
        val vixHoch = seriesOf(List(29) { 15.0 } + 20.0)
        // Index rises for 298 days and gives way on the last two: above the 200-day line, below the 5-day average
        val ruecksetzer = seriesOf(List(298) { 100.0 + it } + listOf(394.0, 390.0))
        val z = Fruehwarnung.vixGapSignal(vixHoch, ruecksetzer)!!
        assertEquals(Fruehwarnung.VIX_ABSTAND, z.schluessel)
        assertEquals(Ampel.GELB, z.ampel)
        assertEquals((20.0 / ((11 * 15.0 + 20.0) / 12) - 1) * 100, z.wert, 1e-9)
        assertEquals(z.wert, z.verlauf.last().second, 1e-9)
        assertEquals(30 - 11, z.verlauf.size)
        // Index keeps rising: no short-term decline
        assertEquals(Ampel.GRUEN, Fruehwarnung.vixGapSignal(vixHoch, seriesOf(List(300) { 100.0 + it }))!!.ampel)
        // Index below the 200-day line: no uptrend
        assertEquals(Ampel.GRUEN, Fruehwarnung.vixGapSignal(vixHoch, seriesOf(List(300) { 500.0 - it }))!!.ampel)
        // VIX only 5 % above its average
        val vixRuhig = seriesOf(List(29) { 15.0 } + 15.8)
        val ruhig = Fruehwarnung.vixGapSignal(vixRuhig, ruecksetzer)!!
        assertEquals(Ampel.GRUEN, ruhig.ampel)
        assertTrue(ruhig.wert > 0 && ruhig.wert < 10)
        // Series too short
        assertNull(Fruehwarnung.vixGapSignal(vixHoch.take(11), ruecksetzer))
        assertNull(Fruehwarnung.vixGapSignal(vixHoch, ruecksetzer.take(199)))
        assertTrue(Fruehwarnung.VIX_ABSTAND in Fruehwarnung.ALLE)
        // Does not count towards the overall sentiment
        assertNull(Gesamtstimmung.moodFromSignal(z))
    }

    // ------------------------------------------------------------ Squeeze

    // 60 quiet candles (close oscillates around 100, daily range 2), then eight candles of schritt each.
    private fun breakoutTrade(schritt: Double): Triple<List<Double>, List<Double>, List<Double>> {
        val ruhig = List(60) { 100.0 + if (it % 2 == 0) 0.05 else -0.05 }
        val lauf = List(8) { 100.0 + (it + 1) * schritt }
        val c = ruhig + lauf
        return Triple(c.map { it + 1 }, c.map { it - 1 }, c)
    }

    @Test fun squeezeTightnessAndBreakout() {
        val (h, l, c) = breakoutTrade(3.0)
        val r = Squeeze.calculateIt(h, l, c)
        assertEquals(c.size, r.eng.size); assertEquals(c.size, r.momentum.size)
        assertNull(r.eng[5])
        // Quiet phase: bands inside the channel
        assertTrue((25..59).all { r.eng[it] == true })
        val ruhe = Squeeze.patternReading(Squeeze.calculateIt(h.take(60), l.take(60), c.take(60)))!!
        assertEquals("eng", ruhe.lage); assertEquals(0, ruhe.stufe)
        assertTrue(ruhe.wert >= 20)
        // Breakout upwards: a signal shortly after the start, direction up
        val s = Squeeze.signalsOf(r)
        assertEquals(1, s.size)
        assertTrue(s[0].index in 60..63)
        assertTrue(s[0].auf)
        val d = Squeeze.patternReading(r)!!
        assertEquals(Squeeze.ART, d.art); assertEquals(1, d.stufe); assertEquals("auf", d.lage)
        assertEquals((c.size - 1 - s[0].index).toDouble(), d.wert, 1e-9)
        assertEquals(Indikatoren.Tendenz.POSITIV, Indikatoren.tendencyOf(d))
        // Dots on the zero line only in the tight phase
        val p = Squeeze.pointsOf(r)
        assertEquals(0.0, p[40]!!, 0.0); assertNull(p[c.size - 1])
    }

    @Test fun squeezeBreakoutDownward() {
        val (h, l, c) = breakoutTrade(-3.0)
        val r = Squeeze.calculateIt(h, l, c)
        val s = Squeeze.signalsOf(r)
        assertEquals(1, s.size)
        assertFalse(s[0].auf)
        val d = Squeeze.patternReading(r)!!
        assertEquals(-1, d.stufe); assertEquals("ab", d.lage)
    }

    @Test fun squeezeWithoutTightPhaseAndTooShort() {
        // Steady rise: bands wider than the channel, no signal, interpretation open
        val c = List(300) { 100.0 + it }
        val r = Squeeze.calculateIt(c.map { it + 1 }, c.map { it - 1 }, c)
        assertTrue(Squeeze.signalsOf(r).isEmpty())
        val d = Squeeze.patternReading(r)!!
        assertEquals("offen", d.lage); assertEquals(0, d.stufe)
        assertNull(Squeeze.patternReading(Squeeze.calculateIt(c.take(25).map { it + 1 }, c.take(25).map { it - 1 }, c.take(25))))
        assertNull(Squeeze.patternReading(Squeeze.calculateIt(emptyList(), emptyList(), emptyList())))
        // An exit further back than the window no longer gives a direction
        val (h, l, k) = breakoutTrade(3.0)
        val lang = k + List(12) { k.last() + (it + 1) * 3.0 }
        val spaet = Squeeze.patternReading(Squeeze.calculateIt(h + lang.takeLast(12).map { it + 1 }, l + lang.takeLast(12).map { it - 1 }, lang))!!
        assertEquals(0, spaet.stufe); assertEquals("offen", spaet.lage)
    }

    @Test fun squeezeInChartAndInOverallDirection() {
        val i = ChartIndikatoren.Indikator.von("squeeze")!!
        assertEquals(ChartIndikatoren.Ort.UNTEN, i.ort)
        for (n in listOf(0, 1, 5, 30, 300)) {
            val k = List(n) { j -> val c = 100.0 + j % 7; Candle(j * tagMs, c, c + 1, c - 1, c, 1000.0) }
            val e = ChartIndikatoren.calculateIt(i, k) { it / tagMs }
            assertEquals(2, e.linien.size)
            e.linien.forEach { assertEquals(n, it.werte.size) }
            assertEquals(ChartIndikatoren.Art.BALKEN, e.linien[0].art)
            assertEquals(ChartIndikatoren.Art.PUNKTE, e.linien[1].art)
        }
        // Overall direction: the squeeze counts as a signal of its own only after an exit
        val s = List(300) { 100.0 + it }
        val z = Gesamtrichtung.extrasOf(s, s.map { it + 1 }, s.map { it - 1 }, List(300) { 1000.0 })
        assertEquals(Gesamtrichtung.ZUSATZ.toSet() - "squeeze", z.map { it.art }.toSet())
        assertTrue("squeeze" in Gesamtrichtung.ZUSATZ)
        assertEquals("squeeze", Gesamtrichtung.indicatorFamily("squeeze"))
        val (h, l, c) = breakoutTrade(3.0)
        val mit = Gesamtrichtung.extrasOf(c, h, l, List(c.size) { 0.0 }).first { it.art == "squeeze" }
        assertEquals(1, mit.stufe)
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsGermanAndEnglish() {
        val schluessel = listOf(
            "v.kopf", "v.signal.0", "v.signal.1", "v.signal.x", "v.wert", "v.satz.seit", "v.satz.gleich", "v.satz.offen", "v.ja", "v.nein", "v.regel",
            "b.titel", "b.info", "b.satz", "b.zwei", "fw.name", "fw.lage.0", "fw.lage.1", "fw.erklaerung", "sq.name", "sq.info",
        ) + listOf(Vierer.ZINS, Vierer.INFLATION, Vierer.DOLLAR, Vierer.SAISON).map { "v.f.$it" } +
            listOf(Vierer.ZINS, Vierer.INFLATION, Vierer.DOLLAR).map { "v.h.$it" } +
            Boden.Stufe.entries.map { "b.stufe.${it.ordinal}" } + Boden.Lage.entries.map { "b.l.${it.ordinal}" } +
            Boden.ALLE.flatMap { k -> listOf("b.n.$k", "b.e.$k") + Boden.Lage.entries.map { "b.$k.${it.ordinal}" } }
        for (k in schluessel) for (de in listOf(true, false)) {
            val t = MarktzeichenTexte.text(de, k, listOf("A", "B", "C"))
            assertTrue("$k fehlt ($de)", t.isNotBlank())
            assertFalse("$k: Platzhalter offen", Regex("""\{\d}""").containsMatchIn(t))
            assertFalse("$k: Gedankenstrich", t.contains('–') || t.contains('—'))
            assertFalse("$k: Auslassung", t.contains('…') || t.contains("..."))
        }
        assertEquals("Vierer-Indikator (DAX): investiert", MarktzeichenTexte.text(true, "v.kopf", listOf(MarktzeichenTexte.text(true, "v.signal.0", emptyList()))))
        assertEquals("", MarktzeichenTexte.text(true, "gibt.es.nicht", emptyList()))
    }
}
