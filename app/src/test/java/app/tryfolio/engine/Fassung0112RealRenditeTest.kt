package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Gesamtrendite real: Inflationsbereinigung mit Verbraucherpreisen, groesster Rueckgang und rollierende 10-Jahres-Rendite.
// Alle Werte erfunden.
class Fassung0112RealRenditeTest {
    private val tag = PortfolioBacktest.TAG
    private fun ms(j: Int, m: Int, d: Int) = PortfolioBacktest.tagVon(j, m, d) * tag
    private fun k(t: Long, v: Double) = Candle(t, v, v, v, v)

    // Monatsmitte in ms, wie Kaufkraft.Index sie fuer einen Monatswert annimmt
    private fun mitte(j: Int, m: Int) = ms(j, m, 1) + PortfolioBacktest.monatsLaenge(j, m) * tag / 2

    // Monatsindex ab 2010-01, jeden Monat mit dem festen Satz proz pro Jahr
    private fun preise(proz: Double, monate: Int): Kaufkraft.Index {
        val f = (1.0 + proz / 100.0).pow(1.0 / 12.0)
        var w = 100.0
        val l = (0 until monate).map { i -> Kaufkraft.Monat("%04d-%02d".format(2010 + i / 12, i % 12 + 1), w).also { w *= f } }
        return Kaufkraft.Index(l)
    }

    // Wochenpunkte ab 2010-01-01 mit festem Satz proz pro Jahr
    private fun reihe(proz: Double, wochen: Int): List<Candle> {
        val f = (1.0 + proz / 100.0).pow(7.0 / 365.25)
        var w = 100.0
        val start = ms(2010, 1, 1)
        return (0 until wochen).map { i -> k(start + i * 7 * tag, w).also { w *= f } }
    }

    @Test fun realeReiheTeiltDurchDiePreisentwicklung() {
        val nominal = listOf(k(mitte(2012, 1), 100.0), k(mitte(2013, 1), 150.0), k(mitte(2014, 1), 200.0))
        val cpi = Kaufkraft.Index(
            listOf(Kaufkraft.Monat("2012-01", 100.0), Kaufkraft.Monat("2013-01", 110.0), Kaufkraft.Monat("2014-01", 125.0)),
        )
        val r = Gesamtrendite.real(nominal, cpi)!!
        assertEquals(100.0, r[0].close, 1e-9)
        assertEquals(150.0 / 1.10, r[1].close, 1e-9)
        assertEquals(160.0, r[2].close, 1e-9)
        // Hoch, Tief und Eroeffnung fallen mit dem Schluss zusammen
        assertEquals(r[2].close, r[2].high, 0.0)
    }

    @Test fun vorDemPreisindexFaelltWegUndZuWenigIstNull() {
        val cpi = Kaufkraft.Index(listOf(Kaufkraft.Monat("2013-01", 100.0), Kaufkraft.Monat("2014-01", 104.0)))
        val nominal = listOf(k(ms(2012, 6, 1), 100.0), k(ms(2013, 6, 1), 120.0), k(ms(2014, 6, 1), 130.0))
        assertEquals(2, Gesamtrendite.real(nominal, cpi)!!.size)
        assertNull(Gesamtrendite.real(nominal.take(1), cpi))
        assertNull(Gesamtrendite.real(listOf(k(ms(2011, 1, 1), 1.0), k(ms(2011, 2, 1), 2.0)), cpi))
    }

    @Test fun rollierendeZehnJahresRenditeUndRueckgang() {
        // 15 Jahre mit 5 % pro Jahr, gegen Ende ein Einbruch um 40 % und Erholung
        val r = reihe(5.0, 800).toMutableList()
        for (i in 700 until 730) r[i] = k(r[i].t, r[i].close * 0.6)
        val n = Gesamtrendite.kennwerte(r)
        assertNotNull(n.maxRueckgang)
        assertTrue("Rueckgang ${n.maxRueckgang}", n.maxRueckgang!! < -39.0 && n.maxRueckgang!! > -41.0)
        assertNotNull(n.rendite10Median)
        assertTrue(n.rendite10Schlecht!! <= n.rendite10Median!!)
        // Fenster, die den Einbruch am Ende der 10 Jahre treffen, liegen unter 5 %
        assertTrue(n.rendite10Schlecht!! < 4.9)
    }

    @Test fun glatteReiheGibtGenauDieRenditeUndRealDieKaufkraftRendite() {
        val r = reihe(5.0, 800)
        val nominal = Gesamtrendite.kennwerte(r)
        assertEquals(5.0, nominal.rendite10Median!!, 0.05)
        assertEquals(0.0, nominal.maxRueckgang!!, 1e-9)
        val cpi = preise(2.0, 200)
        val real = Gesamtrendite.kennwerte(r, true, "USD", cpi, null)!!
        assertEquals((1.05 / 1.02 - 1.0) * 100.0, real.rendite10Median!!, 0.1)
    }

    @Test fun zuKurzeHistorieGibtKeineRollierendeRendite() {
        val n = Gesamtrendite.kennwerte(reihe(5.0, 560))
        assertNull(n.rendite10Median)
        assertNull(n.rendite10Schlecht)
        assertNotNull(n.maxRueckgang)
    }

    @Test fun preisindexNachWaehrung() {
        val us = preise(3.0, 36)
        val eu = preise(2.0, 36)
        assertSame(us, Gesamtrendite.preisindex("USD", us, eu))
        assertSame(eu, Gesamtrendite.preisindex(" eur", us, eu))
        assertNull(Gesamtrendite.preisindex("GBp", us, eu))
        assertNull(Gesamtrendite.preisindex(null, us, eu))
        assertNull(Gesamtrendite.preisindex("USD", null, eu))
        // Real ohne Preisindex zur Waehrung ist null, nominal bleibt
        assertNull(Gesamtrendite.kennwerte(reihe(5.0, 800), true, "GBp", us, eu))
        assertNotNull(Gesamtrendite.kennwerte(reihe(5.0, 800), false, "GBp", us, eu))
    }

    @Test fun fredZeilenMitLueckenWerdenGelesen() {
        val csv = "observation_date,CPIAUCSL\n2024-01-01,310.5\n2024-02-01,.\n2024-03-01,312.25\n"
        val m = Kaufkraft.fredLesen(csv)
        assertEquals(listOf("2024-01", "2024-03"), m.map { it.m })
        assertEquals(312.25, m[1].w, 0.0)
        assertTrue(Kaufkraft.FRED_USA.contains("id=CPIAUCSL"))
        assertEquals("U.S. Bureau of Labor Statistics", FredRegeln.eigentuemer("CPIAUCSL"))
    }
}
