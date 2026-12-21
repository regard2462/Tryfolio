package app.tryfolio.engine

import app.tryfolio.engine.StrategieLabor.Art
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.78: trading styles in the strategy test. Every rule belongs to a style, the result is classified by the mean
// holding period, day trading and scalping have no rule.
class Fassung078HandelsstilTest {

    private fun resultOf(vararg tage: Int) = StrategieLabor.Ergebnis(
        endwert = 10_000.0, renditeJahr = 0.0, maxRueckgang = 0.0, trades = tage.size, treffer = null, imMarkt = 0.5,
        verlauf = emptyList(), renditen = emptyList(), sharpe = 0.0, jahre = 5.0,
        geschaefte = tage.mapIndexed { i, t -> StrategieLabor.Geschaeft(i.toLong(), i + 1L, 0.01, t) },
    )

    @Test fun everyKindHasATestableStyle() {
        for (a in Art.entries) assertTrue(a.name, Handelsstil.von(a).testbar)
        assertEquals(Handelsstil.BUY_AND_HOLD, Handelsstil.von(Art.HALTEN))
        for (a in listOf(Art.SMA, Art.KREUZ, Art.MACD, Art.DONCHIAN, Art.MOMENTUM)) assertEquals(a.name, Handelsstil.POSITION, Handelsstil.von(a))
        for (a in listOf(Art.RSI, Art.BOLLINGER, Art.RHYTHMUS, Art.RSI_KURZ, Art.MONATSWECHSEL)) assertEquals(a.name, Handelsstil.SWING, Handelsstil.von(a))
        assertFalse(Handelsstil.DAYTRADING.testbar)
        assertFalse(Handelsstil.SCALPING.testbar)
    }

    @Test fun holdingPeriodBounds() {
        assertNull(Handelsstil.styleByHoldingPeriod(Double.NaN))
        assertNull(Handelsstil.styleByHoldingPeriod(-1.0))
        assertEquals(Handelsstil.DAYTRADING, Handelsstil.styleByHoldingPeriod(0.5))
        assertEquals(Handelsstil.SWING, Handelsstil.styleByHoldingPeriod(1.0))
        assertEquals(Handelsstil.SWING, Handelsstil.styleByHoldingPeriod(30.0))
        assertEquals(Handelsstil.POSITION, Handelsstil.styleByHoldingPeriod(30.5))
        assertEquals(Handelsstil.POSITION, Handelsstil.styleByHoldingPeriod(252.0))
        assertEquals(Handelsstil.BUY_AND_HOLD, Handelsstil.styleByHoldingPeriod(253.0))
        // No result ends up under scalping
        assertTrue((0..2000).none { Handelsstil.styleByHoldingPeriod(it / 4.0) == Handelsstil.SCALPING })
    }

    @Test fun styleFromTheResult() {
        // Mean 4 trading days
        assertEquals(Handelsstil.SWING, Handelsstil.von(Art.SMA, resultOf(3, 4, 5)))
        // Mean 90 trading days: the measured duration counts, not the style of the rule
        assertEquals(Handelsstil.POSITION, Handelsstil.von(Art.RSI, resultOf(60, 120)))
        assertEquals(Handelsstil.BUY_AND_HOLD, Handelsstil.von(Art.KREUZ, resultOf(400, 600)))
        // Without trades the style of the rule applies
        assertEquals(Handelsstil.POSITION, Handelsstil.von(Art.MACD, resultOf()))
        assertEquals(Handelsstil.SWING, Handelsstil.von(Art.BOLLINGER, resultOf()))
        // Buy and hold stays buy and hold, even in a short period
        assertEquals(Handelsstil.BUY_AND_HOLD, Handelsstil.von(Art.HALTEN, resultOf(100)))
    }

    @Test fun groupsKeepTheOrder() {
        val g = Handelsstil.groupsOf(StrategieLabor.REGELN) { it.art }
        assertEquals(listOf(Handelsstil.BUY_AND_HOLD, Handelsstil.POSITION, Handelsstil.SWING), g.map { it.first })
        assertEquals(StrategieLabor.REGELN.size, g.sumOf { it.second.size })
        assertEquals(StrategieLabor.REGELN.toSet(), g.flatMap { it.second }.toSet())
        for ((stil, regeln) in g) {
            assertTrue(regeln.all { Handelsstil.von(it.art) == stil })
            assertEquals(regeln, StrategieLabor.REGELN.filter { it in regeln })
        }
    }

    @Test fun textsInBothLanguages() {
        for (s in listOf(De, En)) {
            val namen = Handelsstil.entries.map { s.st("hs." + it.name) }
            val dauern = Handelsstil.entries.map { s.st("hs.dauer." + it.name) }
            assertTrue(namen.all { it.isNotBlank() } && dauern.all { it.isNotBlank() })
            assertEquals(namen.size, namen.toSet().size)
            assertEquals(dauern.size, dauern.toSet().size)
            assertTrue(s.st("hs.zeile").isNotBlank())
            val e = s.st("hs.erklaerung")
            // One bullet point per style, each with the name of the style
            assertEquals(Handelsstil.entries.size, e.split('\n').count { it.startsWith("• ") })
            for (n in namen) assertTrue(n, e.contains("• $n: "))
            for (t in namen + dauern + e + s.st("hs.zeile")) {
                assertFalse(t, t.contains("—") || t.contains("–") || t.contains("…") || t.contains("?") || t.contains("{"))
            }
            assertFalse(e.contains("bullisch") || e.contains("bärisch") || e.contains("bullish") || e.contains("bearish"))
        }
        assertEquals("Swing Trading  Tage bis Wochen", De.st("hs.gruppe", listOf(De.st("hs.SWING"), De.st("hs.dauer.SWING"))))
        assertEquals("Swing trading  Days to weeks", En.st("hs.gruppe", listOf(En.st("hs.SWING"), En.st("hs.dauer.SWING"))))
        // The explanation states the limits used in the calculation
        assertTrue(De.st("hs.erklaerung").contains("bis " + Handelsstil.SWING_BIS.toInt() + " Handelstage"))
        assertTrue(De.st("hs.erklaerung").contains("bis " + Handelsstil.POSITION_BIS.toInt() + " "))
        assertTrue(En.st("hs.erklaerung").contains("up to " + Handelsstil.SWING_BIS.toInt() + " trading days"))
        assertTrue(En.st("hs.erklaerung").contains("up to " + Handelsstil.POSITION_BIS.toInt() + " "))
    }
}
