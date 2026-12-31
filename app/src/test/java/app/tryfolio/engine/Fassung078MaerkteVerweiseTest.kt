package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.MarktLaenderTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Harmonisation between markets, globe and country sheet: one rule for disrupted chokepoints, one threshold of the
// recession probability, one colouring of the recession signs, one relative volume, currency against the home currency.
class Fassung078MaerkteVerweiseTest {
    private val tag = 86_400_000L

    @Test
    fun chokepointDisruptedOnlyWithDropAndEnoughTransits() {
        fun situationOf(n: Double, vn: Double?) = Engpaesse.Lage(n, 0.0, 0.0, vn, null, null)
        assertTrue(Engpaesse.isDisrupted(situationOf(39.0, 50.0)))
        assertFalse(Engpaesse.isDisrupted(situationOf(41.0, 50.0)))
        assertFalse(Engpaesse.isDisrupted(situationOf(60.0, 50.0)))
        assertFalse(Engpaesse.isDisrupted(situationOf(4.0, 9.0)))
        assertFalse(Engpaesse.isDisrupted(situationOf(4.0, null)))
    }

    @Test
    fun recessionProbabilityColorsFromThreshold() {
        assertEquals(0, RezessionNyFed.levelOf(RezessionNyFed.SCHWELLE))
        assertEquals(1, RezessionNyFed.levelOf(RezessionNyFed.SCHWELLE + 0.1))
        assertEquals(1, RezessionNyFed.levelOf(39.9))
        assertEquals(2, RezessionNyFed.levelOf(40.0))
    }

    @Test
    fun recessionSignalsWithoutDataAndSahmColor() {
        assertNull(WeltRezession.yieldCurveDisplay(emptyList(), null))
        assertNull(WeltRezession.sahmDisplay(emptyList(), null))
        assertEquals(Fruehwarnung.Ampel.GRUEN, Fruehwarnung.sahmTrafficLight(0.2))
        assertEquals(Fruehwarnung.Ampel.GELB, Fruehwarnung.sahmTrafficLight(0.3))
        assertEquals(Fruehwarnung.Ampel.ROT, Fruehwarnung.sahmTrafficLight(0.5))
    }

    @Test
    fun relativeVolumeUsesTenDays() {
        assertEquals(2.5, RelativesVolumen.valueFor(5e6, 2e6)!!, 1e-9)
        assertNull(RelativesVolumen.valueFor(5e6, 0.0))
        assertNull(RelativesVolumen.valueFor(0.0, 2e6))
        assertNull(RelativesVolumen.averageFor(List(9) { 10.0 }))
        // only the last ten days with volume count
        assertEquals(20.0, RelativesVolumen.averageFor(List(40) { 100.0 } + List(10) { 20.0 } + 0.0)!!, 1e-9)
        val kerzen = List(40) { Candle(it * tag, 1.0, 1.0, 1.0, 1.0, 100.0) } + List(10) { Candle((40 + it) * tag, 1.0, 1.0, 1.0, 1.0, 20.0) }
        assertEquals(20.0, Alarmarten.normalVolume(kerzen)!!, 1e-9)
        assertNull(Radar.volumeScore(249.0, 100.0))
        assertEquals(0.1, Radar.volumeScore(250.0, 100.0)!!, 1e-9)
    }

    @Test
    fun currencyAgainstHomeCurrency() {
        assertEquals("EUR", LaenderMarkt.comparisonCode("USD", null))
        assertEquals("CHF", LaenderMarkt.comparisonCode("USD", "CHF"))
        assertNull(LaenderMarkt.comparisonCode("CHF", "CHF"))
        assertNull(LaenderMarkt.comparisonCode(null, "CHF"))
        fun seriesOf(a: Double, b: Double) = listOf(Candle(0L, a, a, a, a), Candle(365 * tag, b, b, b, b))
        // Country 1.0 -> 1.2 per euro, home 1.0 -> 0.96 per euro: rate 1.0 -> 1.25 per home currency, the country loses 20 %
        val kreuz = LaenderMarkt.crossRate(seriesOf(1.0, 1.2), seriesOf(1.0, 0.96))
        assertEquals(1.25, kreuz.last().second, 1e-9)
        assertEquals(-20.0, LaenderMarkt.crossRateChange(kreuz)!!, 1e-9)
        // Country is the euro: reciprocal of the home series
        assertEquals(1 / 0.96, LaenderMarkt.crossRate(null, seriesOf(1.0, 0.96)).last().second, 1e-9)
        assertNull(LaenderMarkt.crossRateChange(kreuz.take(1)))
    }

    @Test
    fun linkTextsInBothLanguages() {
        for (k in listOf("vw.eng.keiner", "vw.vix.rang", "vw.rh.kosten", "vw.zu", "vw.zu.jahr", "vw.kurs", "vw.info.kurs", "vw.info.jahr")) {
            for (de in listOf(true, false)) {
                val t = MarktLaenderTexte.text(de, k, listOf("A", "B", "C"))
                assertTrue(k, t.isNotBlank() && t != k && !t.contains("{"))
            }
        }
        assertTrue(MarktLaenderTexte.text(true, "rh.besser", emptyList()).startsWith("Ohne Kosten"))
    }
}
