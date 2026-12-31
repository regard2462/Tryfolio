package app.tryfolio.engine

import app.tryfolio.engine.Tendenz.Richtung
import org.junit.Assert.assertEquals
import org.junit.Test

class Fassung593TendenzTest {
    @Test
    fun ratesFromTheOutcomes() {
        val fed = Tendenz.expectationOf("fed", listOf("25 bps decrease" to 0.8, "No change" to 0.2), null)
        assertEquals(Tendenz.Lage(Richtung.BULLISH, Tendenz.AKTIEN), fed)
        assertEquals(Richtung.NEUTRAL, Tendenz.expectationOf("fed", listOf("No change" to 0.9), null).richtung)
        assertEquals(Richtung.BEARISH, Tendenz.expectationOf("ezb", listOf("25 bps increase" to 0.6, "No change" to 0.4), null).richtung)
        assertEquals(Tendenz.AKTIEN_EU, Tendenz.expectationOf("ezb", emptyList(), null).ziel)
        // Without a readable outcome the futures
        assertEquals(Richtung.BULLISH, Tendenz.expectationOf("fed", listOf("???" to 0.9), -2.0).richtung)
        assertEquals(Richtung.BULLISH, Tendenz.expectationOf("fed_jahr", listOf("3 (75 bps)" to 0.4, "2 (50 bps)" to 0.3), null).richtung)
        assertEquals(Richtung.BEARISH, Tendenz.expectationOf("fed_jahr", listOf("0 (0 bps)" to 0.5, "1 (25 bps)" to 0.3), null).richtung)
        // Negations and word parts
        assertEquals(0, Tendenz.rateStep("No cut"))
        assertEquals(0, Tendenz.rateStep("No hike"))
        assertEquals(null, Tendenz.rateStep("Above threshold"))
        assertEquals(-1, Tendenz.rateStep("50+ bps decrease"))
        assertEquals(Richtung.BEARISH, Tendenz.expectationOf("fed_jahr", listOf("No cuts" to 0.6, "1 (25 bps)" to 0.3), -3.0).richtung)
    }

    @Test
    fun recessionInflationOil() {
        assertEquals(Richtung.BEARISH, Tendenz.expectationOf("rezession", listOf("Yes" to 0.6), null).richtung)
        assertEquals(Richtung.BULLISH, Tendenz.expectationOf("rezession", listOf("Yes" to 0.1), null).richtung)
        // Cumulative thresholds: 3 % certain, 4 % at 60 %
        val kumuliert = listOf("≥3%" to 0.99, "≥4%" to 0.6, "≥5%" to 0.2)
        assertEquals(Tendenz.Lage(Richtung.BEARISH, Tendenz.ANLEIHEN), Tendenz.expectationOf("inflation", kumuliert, null))
        assertEquals(Richtung.BULLISH, Tendenz.expectationOf("inflation", listOf("≥3%" to 0.3, "≥4%" to 0.1), null).richtung)
        assertEquals(Richtung.BULLISH, Tendenz.expectationOf("oel", listOf("↑ \$80" to 0.7, "↓ \$60" to 0.2), null).richtung)
        assertEquals(Richtung.BEARISH, Tendenz.expectationOf("oel", listOf("↑ \$80" to 0.1, "↓ \$60" to 0.5), null).richtung)
        assertEquals(Tendenz.Lage(Richtung.NEUTRAL, Tendenz.AKTIEN), Tendenz.expectationOf("wahlen", listOf("Democrats" to 0.6), null))
    }

    @Test
    fun inventoriesAndLights() {
        fun storageOf(k: String, l: Fruehindikatoren.Lage) = Fruehindikatoren.Signal(k, Fruehwarnung.Ampel.GELB, 1.0, 0L, null, lage = l)
        assertEquals(Tendenz.Lage(Richtung.BULLISH, Tendenz.OEL), Tendenz.earlySignalStance(storageOf(Fruehindikatoren.ROHOEL, Fruehindikatoren.Lage.KNAPP)))
        assertEquals(Richtung.BEARISH, Tendenz.earlySignalStance(storageOf(Fruehindikatoren.GAS_EU, Fruehindikatoren.Lage.DARUEBER)).richtung)
        assertEquals(Richtung.BULLISH, Tendenz.earlySignalStance(storageOf(Fruehindikatoren.DUERRE, Fruehindikatoren.Lage.DARUEBER)).richtung)
        val antraege = Fruehindikatoren.Signal(Fruehindikatoren.ERSTANTRAEGE, Fruehwarnung.Ampel.ROT, 1.0, 0L, 25.0)
        assertEquals(Tendenz.Lage(Richtung.BEARISH, Tendenz.AKTIEN), Tendenz.earlySignalStance(antraege))
        assertEquals(Tendenz.Lage(Richtung.BULLISH, Tendenz.CHIPS), Tendenz.fallbackFor(Ersatzquellen.HALBLEITER, Fruehwarnung.Ampel.GRUEN))
        assertEquals(Richtung.NEUTRAL, Tendenz.containerFreightStance(1.0).richtung)
    }
}

class Fassung593KerzenTest {
    @Test
    fun candlesAreBundled() {
        val k = (0 until 10).map { app.tryfolio.data.Candle(it * 60_000L, 10.0 + it, 11.0 + it, 9.0 + it, 10.5 + it, 1.0) }
        val b = app.tryfolio.ui.bundleCandles(k, 4)
        assertEquals(4, b.size)
        assertEquals(app.tryfolio.data.Candle(0L, 10.0, 13.0, 9.0, 12.5, 3.0), b[0])
        assertEquals(19.5, b.last().close, 1e-9)
        assertEquals(k, app.tryfolio.ui.bundleCandles(k, 10))
    }
}
