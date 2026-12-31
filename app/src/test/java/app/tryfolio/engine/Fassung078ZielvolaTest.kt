package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.StrategieLabor.Art
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

// Target volatility rule in the strategy test: position size = target volatility divided by measured volatility, capped.
class Fassung078ZielvolaTest {
    private val tagMs = 86_400_000L
    private val regel = StrategieLabor.REGELN.single { it.art == Art.ZIELVOLA }
    private val ohneKosten = StrategieLabor.Kosten(0.0, 0.0)

    // Candles with open = close of the previous day
    private fun seriesOf(schluss: List<Double>) = schluss.mapIndexed { i, c -> Candle((20_000L + i) * tagMs, if (i == 0) c else schluss[i - 1], c, c, c) }

    private fun calmCandleSeries(n: Int, start: Double = 100.0) = (0 until n).map { start * Math.pow(1.001, it.toDouble()) }

    // Alternating +3 % and -3 %
    private fun turbulent(n: Int, start: Double = 100.0): List<Double> {
        var c = start
        return (0 until n).map { i -> if (i > 0) c *= if (i % 2 == 1) 1.03 else 0.97; c }
    }

    @Test fun ruleInTheList() {
        assertEquals(StrategieLabor.Regel(Art.ZIELVOLA, 15, 100, 20), regel)
        assertEquals(regel, StrategieLabor.REGELN.last())
        assertTrue(regel in StrategieLabor.ZUSATZ)
        assertEquals(Handelsstil.BUY_AND_HOLD, Handelsstil.von(Art.ZIELVOLA))
        assertTrue(StrategieLabor.hasNoSignal(regel) && StrategieLabor.hasNoSignal(StrategieLabor.REGELN.first()))
        assertFalse(StrategieLabor.hasNoSignal(StrategieLabor.REGELN[1]))
        assertFalse(RegelGlocke.isRulePossible(regel))
        assertEquals(regel, Vergleichsrechnung.labRule(Vergleichsrechnung.labRuleKey(regel)))
        assertEquals(0.10, Zielvolatilitaet.BAND, 0.0)
    }

    @Test fun volatilityAndShare() {
        // Two returns +10 % and -10 %: sample standard deviation 0.2 / square root of 2, times square root of 252
        val s = Zielvolatilitaet.fluctuationOf(listOf(100.0, 110.0, 99.0), 2)
        assertNull(s[0])
        assertNull(s[1])
        assertEquals(0.2 / sqrt(2.0) * sqrt(252.0), s[2]!!, 1e-9)
        assertTrue(Zielvolatilitaet.fluctuationOf(listOf(1.0, 2.0, 3.0), 1).all { it == null })
        assertEquals(0.0, Zielvolatilitaet.fluctuationOf(listOf(100.0, 100.0, 100.0, 100.0), 3).last()!!, 0.0)
        assertEquals(0.5, Zielvolatilitaet.shareOf(0.15, 0.30, 1.0), 1e-12)
        assertEquals(1.0, Zielvolatilitaet.shareOf(0.15, 0.10, 1.0), 0.0)
        assertEquals(0.8, Zielvolatilitaet.shareOf(0.15, 0.10, 0.8), 0.0)
        assertEquals(1.0, Zielvolatilitaet.shareOf(0.15, 0.0, 1.0), 0.0)
        assertEquals(0.0, Zielvolatilitaet.shareOf(0.15, null, 1.0), 0.0)
        val a = Zielvolatilitaet.sharesOf(turbulent(60), regel)
        assertEquals(0.0, a[19], 0.0)
        // 3 % a day is about 49 % a year: share about 0.31
        assertEquals(0.15 / (sqrt(20.0 / 19.0 * 0.0009) * sqrt(252.0)), a[59], 0.01)
    }

    @Test fun calmMarketFullyInvested() {
        val k = seriesOf(calmCandleSeries(200))
        val d = StrategieLabor.Daten(k)
        val e = Zielvolatilitaet.simulate(d, regel, 30, k.size, ohneKosten)!!
        // One purchase at the first open, after that like buy and hold
        assertEquals(1, e.trades)
        assertEquals(StrategieLabor.START * k.last().close / k[30].open, e.endwert, 1e-6)
        assertEquals(1.0, e.imMarkt, 1e-9)
        assertNull(e.treffer)
        assertTrue(e.geschaefte.isEmpty())
        assertEquals(k.size - 30, e.verlauf.size)
        val leicht = Zielvolatilitaet.simulate(d, regel, 30, k.size, ohneKosten, leicht = true)!!
        assertEquals(e.endwert, leicht.endwert, 0.0)
        assertEquals(e.sharpe, leicht.sharpe, 1e-12)
        assertTrue(leicht.verlauf.isEmpty() && leicht.renditen.isEmpty())
        assertNull(Zielvolatilitaet.simulate(d, regel, 0, 1, ohneKosten))
        assertNull(Zielvolatilitaet.simulate(d, regel, 0, k.size + 1, ohneKosten))
    }

    @Test fun turbulentMarketSmallPosition() {
        val k = seriesOf(turbulent(400))
        val d = StrategieLabor.Daten(k)
        val e = Zielvolatilitaet.simulate(d, regel, 30, k.size, ohneKosten)!!
        val halten = StrategieLabor.simulate(d, StrategieLabor.targetOf(d, StrategieLabor.REGELN.first()), 30, k.size, ohneKosten)!!
        assertTrue(e.imMarkt > 0.2 && e.imMarkt < 0.45)
        assertTrue(e.maxRueckgang < halten.maxRueckgang)
        // The band keeps the number of orders small
        assertTrue(e.trades in 1..5)
        // Without a band it adjusts almost every day
        val ohneBand = Zielvolatilitaet.simulate(d, regel, 30, k.size, ohneKosten, band = 0.0)!!
        assertTrue(ohneBand.trades > 100)
    }

    @Test fun switchFromCalmToTurbulent() {
        val a = calmCandleSeries(120)
        val k = seriesOf(a + turbulent(120, a.last()).drop(1))
        val d = StrategieLabor.Daten(k)
        val e = Zielvolatilitaet.simulate(d, regel, 30, k.size, ohneKosten)!!
        // Fully invested at first, reduced after the turnaround
        assertTrue(e.trades >= 2)
        assertTrue(e.imMarkt > 0.45 && e.imMarkt < 0.95)
        val mit = Zielvolatilitaet.simulate(d, regel, 30, k.size, StrategieLabor.Kosten(20.0))!!
        assertTrue(mit.endwert < e.endwert)
    }

    @Test fun inTheStrategyTest() {
        val a = calmCandleSeries(300)
        val k = seriesOf(a + turbulent(300, a.last()).drop(1))
        val kosten = StrategieLabor.Kosten(20.0)
        val berichte = StrategieLabor.verify(k, 30, kosten)
        assertEquals(StrategieLabor.REGELN.size, berichte.size)
        val b = berichte.single { it.regel == regel }
        val d = StrategieLabor.Daten(k)
        assertEquals(Zielvolatilitaet.simulate(d, regel, 30, k.size, kosten)!!.endwert, b.gesamt.endwert, 0.0)
        // A selected exit does not change the rule
        val mitStopp = StrategieLabor.verify(k, 30, kosten, listOf(regel), StrategieLabor.Ausstieg(StrategieLabor.AusstiegArt.STOPP, 5)).single()
        assertEquals(b.gesamt.endwert, mitStopp.gesamt.endwert, 0.0)
        assertEquals(Handelsstil.BUY_AND_HOLD, Handelsstil.von(Art.ZIELVOLA, b.gesamt))
        assertNull(StrategieLabor.metricsFor(b.gesamt.geschaefte))
        // The same calculation in the comparison of the paths
        val verlauf = Vergleichsrechnung.labSeries(k, regel, kosten)!!
        assertEquals(Zielvolatilitaet.simulate(d, regel, 0, k.size, kosten)!!.endwert, verlauf.last().second, 0.0)
        val halten = berichte.first().gesamt
        assertTrue(b.gesamt.endwert != halten.endwert)
    }

    @Test fun textsOf() {
        for (s in listOf(De, En)) {
            val name = s.slRule("ZIELVOLA", regel.a, regel.b, regel.n)
            val kurz = s.slRuleShort("ZIELVOLA", regel.a, regel.b, regel.n)
            val info = s.slRuleInfo("ZIELVOLA")
            assertTrue(name.contains("15") && kurz.contains("15") && name != "ZIELVOLA" && kurz != "ZIELVOLA")
            // The explanation states the values used in the calculation
            assertTrue(info.contains("15") && info.contains("20") && info.contains("100") && info.contains("10 "))
            assertTrue(info.contains("Moreira"))
            for (t in listOf(name, kurz, info)) assertFalse(t, t.contains('—') || t.contains('–') || t.contains('?') || t.contains('…'))
        }
    }
}
