package app.tryfolio.engine

import app.tryfolio.engine.HistorieJst.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Historical assumptions of the calculators: metrics, range and historical sequences from HistorieJst, on fixed examples
// and on an invented table (JstTestdaten). Every statement „in N von M“ (in N of M) is recounted independently here.
class Fassung078HistorieRechnerTest {

    private val datei: HistorieJst.Datei get() = JstTestdaten.datei

    private fun basisOf(von: Int, vararg r: Double) = HistorieRechner.Basis("X", IntArray(r.size) { von + it }, r, 1)
    private fun isSameAs(von: Int, n: Int, r: Double) = HistorieRechner.Basis("X", IntArray(n) { von + it }, DoubleArray(n) { r }, 1)

    @Test fun metricsForConstantReturns() {
        val k = HistorieRechner.metricsFor(isSameAs(1900, 80, 0.05))
        assertEquals(5.0, k.rendite, 1e-9)
        assertEquals(0.0, k.schwankung, 1e-9)
        assertEquals(1900, k.erstes)
        assertEquals(1979, k.letztes)
        assertEquals(80, k.jahre)
    }

    @Test fun metricsGeometric() {
        // +100 % and -50 % cancel each other out
        val k = HistorieRechner.metricsFor(basisOf(2000, 1.0, -0.5))
        assertEquals(0.0, k.rendite, 1e-9)
        assertTrue(k.schwankung > 90)
    }

    @Test fun startsWithoutGap() {
        // 1900..1904, gap, 1907..1909
        val b = HistorieRechner.Basis("X", intArrayOf(1900, 1901, 1902, 1903, 1904, 1907, 1908, 1909), DoubleArray(8) { 0.01 }, 1)
        assertEquals(listOf(0, 1, 2, 5), HistorieRechner.starts(b, 3).toList())
        assertEquals(listOf(0), HistorieRechner.starts(b, 5).toList())
        assertTrue(HistorieRechner.starts(b, 6).isEmpty())
    }

    @Test fun rangeExample() {
        val b = basisOf(2000, 0.10, 0.10, -0.20, -0.20, 0.30, 0.30)
        val band = HistorieRechner.outcomeRange(b, 2)!!
        assertEquals(5, band.faelle)
        assertEquals(2002, band.schlecht.von)
        assertEquals(2003, band.schlecht.bis)
        assertEquals(-20.0, band.schlecht.rendite, 1e-9)
        assertEquals(2004, band.best.von)
        assertEquals(30.0, band.best.rendite, 1e-9)
        assertNull(HistorieRechner.outcomeRange(b, 7))
    }

    @Test fun nominalFromReal() {
        assertEquals(7.1, HistorieRechner.nominalPercent(5.0, 2.0), 1e-9)
        assertEquals(5.0, HistorieRechner.nominalPercent(5.0, 0.0), 1e-9)
    }

    @Test fun buildUpWithoutRateGrowsWithReturn() {
        val a = HistorieRechner.buildUpPhase(isSameAs(1900, 60, 0.05), 1_000.0, 0.0, 10)!!
        assertEquals(51, a.faelle)
        assertEquals(1900, a.ersterStart)
        assertEquals(1950, a.letzterStart)
        val soll = 1_000.0 * 1.05.pow(10)
        assertEquals(soll, a.projektion.p10[10], 1e-6)
        assertEquals(soll, a.projektion.p50[10], 1e-6)
        assertEquals(soll, a.projektion.p90[10], 1e-6)
        assertEquals(1_000.0, a.projektion.invested[10], 1e-9)
    }

    @Test fun buildUpWithRateWithoutReturn() {
        val a = HistorieRechner.buildUpPhase(isSameAs(1900, 60, 0.0), 500.0, 100.0, 5)!!
        assertEquals(500.0 + 60 * 100.0, a.projektion.p50[5], 1e-6)
        assertEquals(500.0 + 60 * 100.0, a.projektion.invested[5], 1e-6)
        // Target 3,000 is reached after 25 months (500 + 25 * 100)
        val z = HistorieRechner.buildUpPhase(isSameAs(1900, 60, 0.0), 500.0, 100.0, 5, target = 3_000.0)!!
        assertEquals(z.faelle, z.erreicht)
        assertEquals(1.0, z.projektion.targetProbability, 1e-9)
        assertEquals(25 / 12.0, z.projektion.targetYears!!, 1e-9)
    }

    @Test fun buildUpRateLosesPurchasingPower() {
        val ohne = HistorieRechner.buildUpPhase(isSameAs(1900, 60, 0.0), 0.0, 100.0, 10)!!
        val mit = HistorieRechner.buildUpPhase(isSameAs(1900, 60, 0.0), 0.0, 100.0, 10, inflationPct = 2.0)!!
        assertEquals(12_000.0, ohne.projektion.p50[10], 1e-6)
        assertTrue(mit.projektion.p50[10] < 11_000.0)
        assertEquals(mit.projektion.invested[10], mit.projektion.p50[10], 1e-6)
    }

    @Test fun buildUpWorstAndBestStart() {
        // 30 quiet years, then a slump in 1930, then quiet again: 5-year sequences containing 1930 end lowest
        val r = DoubleArray(60) { if (it == 30) -0.5 else 0.02 }
        val b = HistorieRechner.Basis("X", IntArray(60) { 1900 + it }, r, 1)
        val a = HistorieRechner.buildUpPhase(b, 1_000.0, 0.0, 5)!!
        assertTrue(a.schlechtStart in 1926..1930)
        assertEquals(1_000.0 * 0.5 * 1.02.pow(4), a.schlechtEnde, 1e-6)
        assertEquals(1_000.0 * 1.02.pow(5), a.bestEnde, 1e-6)
        // 5 of 56 sequences contain 1930
        assertEquals(56, a.faelle)
        val z = HistorieRechner.buildUpPhase(b, 1_000.0, 0.0, 5, target = 1_050.0)!!
        assertEquals(51, z.erreicht)
    }

    @Test fun buildUpTooFewSequences() {
        assertNull(HistorieRechner.buildUpPhase(isSameAs(1900, 25, 0.03), 1_000.0, 0.0, 10))
        assertNotNull(HistorieRechner.buildUpPhase(isSameAs(1900, 29, 0.03), 1_000.0, 0.0, 10))
    }

    @Test fun withdrawalWithoutReturnLastsExactlyThatLong() {
        // 12,000 and 100 a month without return and without inflation: after 120 months nothing is left
        val b = isSameAs(1900, 60, 0.0)
        val knapp = HistorieRechner.withdrawalPhase(b, 12_000.0, 100.0, 9, 0.0, indexed = true)!!
        assertEquals(knapp.faelle, knapp.reicht)
        assertEquals(1.0, knapp.plan.success, 1e-9)
        assertEquals(12_000.0 - 108 * 100.0, knapp.plan.p50[9], 1e-6)
        val leer = HistorieRechner.withdrawalPhase(b, 12_000.0, 100.0, 12, 0.0, indexed = true)!!
        assertEquals(0, leer.reicht)
        assertEquals(119 / 12.0, leer.plan.depletionYears!!, 1e-9)
        assertEquals(119 / 12.0, leer.schlechtLeerNach!!, 1e-9)
        // Highest rate that suffices in 90 % of the sequences: just under 12,000 / 144
        assertEquals(12_000.0 / 144, leer.plan.safeMonthly, 0.5)
    }

    @Test fun unadjustedWithdrawalLosesPurchasingPower() {
        val b = isSameAs(1900, 60, 0.0)
        val fest = HistorieRechner.withdrawalPhase(b, 12_000.0, 100.0, 9, 2.0, indexed = false)!!
        val angepasst = HistorieRechner.withdrawalPhase(b, 12_000.0, 100.0, 9, 2.0, indexed = true)!!
        // Without adjustment less is withdrawn in real terms, more is left over
        assertTrue(fest.plan.p50[9] > angepasst.plan.p50[9])
        assertTrue(angepasst.plan.p50[9] > 12_000.0 - 108 * 100.0)
    }

    @Test fun withdrawalWorstStart() {
        val r = DoubleArray(60) { if (it == 30) -0.6 else 0.03 }
        val b = HistorieRechner.Basis("X", IntArray(60) { 1900 + it }, r, 1)
        val e = HistorieRechner.withdrawalPhase(b, 100_000.0, 500.0, 20, 0.0, indexed = true)!!
        // The slump right in the first year hits hardest
        assertEquals(1930, e.schlechtStart)
        assertTrue(e.reicht < e.faelle)
        assertEquals(e.reicht.toDouble() / e.faelle, e.plan.success, 1e-9)
    }

    // ------------------------------------------------------------ bundled file

    @Test fun worldFromTheFile() {
        val w = HistorieRechner.worldBasis(datei)!!
        assertEquals(1871, w.erstes)
        assertEquals(2020, w.letztes)
        assertEquals(150, w.jahre.size)
        assertEquals(16, w.laender)
        val k = HistorieRechner.metricsFor(w)
        val logs = w.renditen.map { Math.log(1.0 + it) }
        val mittel = logs.average()
        assertEquals((Math.exp(mittel) - 1.0) * 100.0, k.rendite, 1e-9)
        assertEquals(Math.sqrt(logs.sumOf { (it - mittel) * (it - mittel) } / (logs.size - 1)) * 100.0, k.schwankung, 1e-9)
        // Each year is the mean of the countries with a value
        val jahr = 1950
        val werte = datei.laender.values.mapNotNull { it.reihen[Art.AKTIEN]?.getOrNull(jahr - it.von) }
        assertTrue(werte.size >= HistorieRechner.MIN_LAENDER)
        assertEquals(werte.average(), w.renditen[w.jahre.indexOf(jahr)], 1e-12)
    }

    @Test fun rangeWorld() {
        val w = HistorieRechner.worldBasis(datei)!!
        // Worst and best period per length, recalculated individually
        for ((n, faelle) in listOf(30 to 121, 20 to 131)) {
            val b = HistorieRechner.outcomeRange(w, n)!!
            assertEquals(faelle, b.faelle)
            val je = (0..w.jahre.size - n).map { i -> i to ((i until i + n).fold(1.0) { v, k -> v * (1.0 + w.renditen[k]) }.pow(1.0 / n) - 1.0) * 100.0 }
            val schlecht = je.minBy { it.second }
            val best = je.maxBy { it.second }
            assertEquals(w.jahre[schlecht.first], b.schlecht.von)
            assertEquals(w.jahre[schlecht.first] + n - 1, b.schlecht.bis)
            assertEquals(schlecht.second, b.schlecht.rendite, 1e-9)
            assertEquals(w.jahre[best.first], b.best.von)
            assertEquals(best.second, b.best.rendite, 1e-9)
        }
    }

    @Test fun countriesFromTheFile() {
        // 16 countries with stock returns; Canada and Ireland have none
        val mit = datei.laender.keys.filter { HistorieRechner.countryOf(datei, it) != null }
        assertEquals(16, mit.size)
        assertEquals(mit.toSet(), HistorieRechner.A3.values.toSet())
        assertNull(HistorieRechner.countryOf(datei, "CAN"))
        // Germany: gap 1922 to 1924, sequences do not run across it
        val de = HistorieRechner.countryOf(datei, "DEU")!!
        assertEquals(147, de.jahre.size)
        assertTrue(1923 !in de.jahre)
        val s = HistorieRechner.starts(de, 30)
        assertEquals(89, s.size)
        assertTrue(s.none { de.jahre[it] <= 1921 && de.jahre[it] + 29 >= 1922 })
        val usa = HistorieRechner.metricsFor(HistorieRechner.countryOf(datei, "USA")!!)
        val erwartet = (1871..2020).fold(1.0) { v, j -> v * ((1.0 + JstTestdaten.stocksOf("USA", j)) / 1.02) }.pow(1.0 / 150.0) - 1.0
        assertEquals(erwartet * 100.0, usa.rendite, 0.01)
    }

    @Test fun buildUpWorldRecounted() {
        val w = HistorieRechner.worldBasis(datei)!!
        // Recalculated independently: final value per start year as the product of the annual returns; the target is in the middle
        val enden = (0..w.jahre.size - 20).map { i -> (i until i + 20).fold(10_000.0) { v, k -> v * (1.0 + w.renditen[k]) } }
        val ziel = enden.sorted().let { (it[enden.size / 2] + it[enden.size / 2 + 1]) / 2.0 }
        val a = HistorieRechner.buildUpPhase(w, 10_000.0, 0.0, 20, target = ziel)!!
        assertEquals(131, a.faelle)
        assertEquals(1871, a.ersterStart)
        assertEquals(2001, a.letzterStart)
        assertEquals(enden.count { it >= ziel }, a.erreicht)
        assertEquals(enden.min(), a.schlechtEnde, 1e-3)
        assertEquals(enden.max(), a.bestEnde, 1e-3)
        assertEquals(w.jahre[enden.indexOf(enden.min())], a.schlechtStart)
        assertEquals(w.jahre[enden.indexOf(enden.max())], a.bestStart)
        assertTrue(a.erreicht in 1 until a.faelle)
    }

    @Test fun withdrawalWorldRecounted() {
        val w = HistorieRechner.worldBasis(datei)!!
        // 4 % a year of 300,000, 30 years, withdrawal keeps its purchasing power
        val e = HistorieRechner.withdrawalPhase(w, 300_000.0, 1_000.0, 30, 2.0, indexed = true)!!
        assertEquals(121, e.faelle)
        // Recounted in a real-terms calculation without inflation (the adjustment offsets it annually; within the year
        // the purchasing power of the withdrawal falls slightly, so it suffices there at least as often)
        var reicht = 0
        for (i in 0..w.jahre.size - 30) {
            var v = 300_000.0
            var lebt = true
            for (k in 0 until 30) {
                val g = (1.0 + w.renditen[i + k]).pow(1.0 / 12.0)
                for (m in 0 until 12) { v -= 1_000.0; if (v <= 0) { lebt = false; break }; v *= g }
                if (!lebt) break
            }
            if (lebt) reicht++
        }
        val real = HistorieRechner.withdrawalPhase(w, 300_000.0, 1_000.0, 30, 0.0, indexed = true)!!
        assertEquals(reicht, real.reicht)
        assertTrue(e.reicht >= real.reicht)
        assertTrue(real.reicht in 1..real.faelle)
        assertEquals(real.reicht.toDouble() / real.faelle, real.plan.success, 1e-9)
    }
}
