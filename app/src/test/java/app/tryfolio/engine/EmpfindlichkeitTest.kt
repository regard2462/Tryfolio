package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Empfindlichkeit.Faktor
import app.tryfolio.engine.Empfindlichkeit.Urteil
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.exp

// Price sensitivity: artificial series of known dependence and the series of three real securities (Yahoo, weeks up to
// 11/2026; reference values computed with numpy by the same rule).
class EmpfindlichkeitTest {
    private val tagMs = 86_400_000L

    // Friday 8.1.2016 = day 16808; per week one Friday as weekly close
    private val ersterFreitag = 16_808L

    private fun seriesOf(renditen: DoubleArray, freitagStunde: Int = 12, start: Double = 100.0): List<Candle> {
        var kurs = start
        val aus = ArrayList<Candle>()
        for (i in 0..renditen.size) {
            if (i > 0) kurs *= exp(renditen[i - 1])
            val freitag = (ersterFreitag + 7L * i) * tagMs + freitagStunde * 3_600_000L
            // Wednesday with a different price: does not count as weekly close
            aus += Candle(freitag - 2 * tagMs, kurs * 1.3, kurs * 1.3, kurs * 1.3, kurs * 1.3)
            aus += Candle(freitag, kurs, kurs, kurs, kurs)
        }
        return aus
    }

    private fun randomValue(n: Int, seed: Long, sigma: Double = 0.02): DoubleArray = Random(seed).let { r -> DoubleArray(n) { r.nextGaussian() * sigma } }

    private val seit = 0L

    @Test(timeout = 20_000)
    fun knownDependencyIsFound() {
        val n = 400
        val m = randomValue(n, 1)
        val rauschen = randomValue(n, 2, 0.01)
        val y = DoubleArray(n) { 1.5 * m[it] + rauschen[it] }
        val e = Empfindlichkeit.calculateIt(seriesOf(y), seriesOf(m), emptyMap(), seit)!!
        val k = e.markt!!
        assertEquals(1.5, k.wert, 0.12)
        assertEquals(Urteil.BELEGT, k.urteil)
        assertEquals(n, e.wochen)
        assertTrue(e.r2 > 0.8)
        assertEquals(e.r2, e.r2Markt, 1e-9)
        assertEquals(Empfindlichkeit.Aussage.LAEUFT_MIT, Empfindlichkeit.statementOf(k))
    }

    @Test(timeout = 20_000)
    fun inverselyMovingFactor() {
        val n = 400
        val m = randomValue(n, 3)
        val oel = randomValue(n, 4)
        val r = randomValue(n, 5, 0.005)
        val y = DoubleArray(n) { 0.8 * m[it] - 0.6 * oel[it] + r[it] }
        val e = Empfindlichkeit.calculateIt(seriesOf(y), seriesOf(m), mapOf(Faktor.OEL to seriesOf(oel), Faktor.GOLD to seriesOf(randomValue(n, 6))), seit)!!
        val k = e.koeffizienten.first { it.faktor == Faktor.OEL }
        assertEquals(-0.6, k.wert, 0.1)
        assertEquals(Urteil.BELEGT, k.urteil)
        assertEquals(Empfindlichkeit.Aussage.LAEUFT_GEGEN, Empfindlichkeit.statementOf(k))
        // Gold has no share: stays outside the model
        assertTrue(Faktor.GOLD in e.ohneBeleg)
        assertTrue(e.r2 > e.r2Markt)
    }

    @Test(timeout = 20_000)
    fun independentSeriesHasNoEvidence() {
        val n = 400
        val e = Empfindlichkeit.calculateIt(
            seriesOf(randomValue(n, 10)), seriesOf(randomValue(n, 11)),
            mapOf(Faktor.OEL to seriesOf(randomValue(n, 12)), Faktor.DOLLAR to seriesOf(randomValue(n, 13))), seit,
        )!!
        assertTrue(e.r2 < 0.1)
        assertTrue(Empfindlichkeit.significantCoefficients(e).isEmpty())
        assertTrue(e.markt!!.urteil != Urteil.BELEGT)
    }

    @Test(timeout = 20_000)
    fun changingSignIsReported() {
        val n = 400
        val m = randomValue(n, 20)
        val r = randomValue(n, 21, 0.004)
        val y = DoubleArray(n) { (if (it < n / 2) 1.0 else -1.0) * m[it] + r[it] }
        val e = Empfindlichkeit.calculateIt(seriesOf(y), seriesOf(m), emptyMap(), seit)!!
        val k = e.markt!!
        assertEquals(Urteil.WECHSELT, k.urteil)
        assertEquals(Empfindlichkeit.Aussage.WECHSELT, Empfindlichkeit.statementOf(k))
        assertTrue(k.haelften.first > 0.8 && k.haelften.second < -0.8)
    }

    @Test(timeout = 20_000)
    fun interestRatesInPointsNotPercent() {
        val n = 400
        val m = randomValue(n, 30)
        val z = randomValue(n, 31, 0.1)
        val r = randomValue(n, 32, 0.004)
        val y = DoubleArray(n) { 0.3 * m[it] + 0.05 * z[it] + r[it] }
        // Interest rate series as a level in percent: the change in points counts, not the log return
        var stand = 4.0
        val zk = ArrayList<Candle>()
        for (i in 0..n) {
            if (i > 0) stand += z[i - 1]
            val f = (ersterFreitag + 7L * i) * tagMs + 12 * 3_600_000L
            zk += Candle(f, stand + 20, stand + 20, stand + 20, stand + 20)
        }
        val e = Empfindlichkeit.calculateIt(seriesOf(y), seriesOf(m), mapOf(Faktor.ZINS10J to zk), seit)!!
        val k = e.koeffizienten.first { it.faktor == Faktor.ZINS10J }
        assertEquals(0.05, k.wert, 0.015)
        assertEquals(Urteil.BELEGT, k.urteil)
    }

    @Test(timeout = 20_000)
    fun differentCloseTimesBelongToSameWeek() {
        // Xetra closes Friday 15:30 UTC, New York 21:00 UTC (with the app's offset already after midnight)
        val n = 300
        val m = randomValue(n, 40)
        val e = Empfindlichkeit.calculateIt(seriesOf(m.copyOf(), freitagStunde = 15), seriesOf(m, freitagStunde = 21), emptyMap(), seit)!!
        assertEquals(1.0, e.markt!!.wert, 1e-6)
        assertEquals(1.0, e.r2, 1e-6)
        assertEquals(n, e.wochen)
    }

    @Test(timeout = 20_000)
    fun tooShortSeriesGivesNothing() {
        val n = 60
        assertNull(Empfindlichkeit.calculateIt(seriesOf(randomValue(n, 1)), seriesOf(randomValue(n, 2)), emptyMap(), seit))
        assertNull(Empfindlichkeit.calculateIt(emptyList(), emptyList(), emptyMap(), seit))
    }

    @Test(timeout = 20_000)
    fun sinceCutsOffPeriod() {
        val n = 300
        val m = randomValue(n, 50)
        val e = Empfindlichkeit.calculateIt(seriesOf(m), seriesOf(m), emptyMap(), (ersterFreitag + 7L * 100) * tagMs)!!
        assertTrue(e.wochen in 195..200)
    }

    // ---- real values ----

    private fun fixtureData(): Map<String, List<Candle>> {
        val text = javaClass.getResourceAsStream("/empfindlichkeit_fixture.json")!!.readBytes().decodeToString()
        return Json.parseToJsonElement(text).jsonObject.mapValues { (_, v) ->
            v.jsonArray.map { p ->
                val c = p.jsonArray[1].jsonPrimitive.content.toDouble()
                Candle(p.jsonArray[0].jsonPrimitive.content.toLong() * tagMs + 12 * 3_600_000L, c, c, c, c)
            }
        }
    }

    private fun isMeasured(name: String): Empfindlichkeit.Ergebnis {
        val f = fixtureData()
        val weitere = mapOf(
            Faktor.HALBLEITER to f.getValue("sox"), Faktor.OEL to f.getValue("oel"), Faktor.DOLLAR to f.getValue("dollar"),
            Faktor.ZINS10J to f.getValue("zins"), Faktor.KUPFER to f.getValue("kupfer"), Faktor.GOLD to f.getValue("gold"),
            Faktor.CHINA to f.getValue("china"),
        )
        return Empfindlichkeit.calculateIt(f.getValue(name), f.getValue("markt"), weitere, 0L)!!
    }

    private fun k(e: Empfindlichkeit.Ergebnis, f: Faktor) = e.koeffizienten.first { it.faktor == f }

    @Test(timeout = 30_000)
    fun nvidiaMovesWithSemiconductorIndex() {
        val e = isMeasured("nvda")
        assertEquals(553, e.wochen)
        assertEquals(0.591091, e.r2, 1e-4)
        assertEquals(0.415533, e.r2Markt, 1e-4)
        assertEquals(0.548102, e.r2Haelften.first, 1e-4)
        assertEquals(0.638770, e.r2Haelften.second, 1e-4)
        assertEquals(listOf(Faktor.MARKT, Faktor.HALBLEITER), e.koeffizienten.map { it.faktor })
        val sox = k(e, Faktor.HALBLEITER)
        assertEquals(0.995516, sox.wert, 1e-4)
        assertEquals(15.3666, sox.t, 1e-2)
        assertEquals(Urteil.BELEGT, sox.urteil)
        // The market changes sign between the halves
        val markt = k(e, Faktor.MARKT)
        assertEquals(0.288084, markt.wert, 1e-4)
        assertEquals(-0.065780, markt.haelften.first, 1e-4)
        assertEquals(0.589486, markt.haelften.second, 1e-4)
        assertEquals(Urteil.WECHSELT, markt.urteil)
        assertTrue(Faktor.DOLLAR in e.ohneBeleg && Faktor.OEL in e.ohneBeleg && Faktor.ZINS10J in e.ohneBeleg)
    }

    @Test(timeout = 30_000)
    fun volkswagenMovesWithMarket() {
        val e = isMeasured("vow")
        assertEquals(0.263572, e.r2, 1e-4)
        assertEquals(0.218643, e.r2Markt, 1e-4)
        val markt = k(e, Faktor.MARKT)
        assertEquals(0.774944, markt.wert, 1e-4)
        assertEquals(Urteil.BELEGT, markt.urteil)
        assertEquals(0.932320, markt.haelften.first, 1e-4)
        assertEquals(0.539255, markt.haelften.second, 1e-4)
        // Dollar: conspicuous overall, but not in the first half (t -1.5): no proven relationship
        val dollar = k(e, Faktor.DOLLAR)
        assertEquals(-0.688763, dollar.wert, 1e-4)
        assertEquals(Urteil.NICHT_BELEGT, dollar.urteil)
        // China: not proven in the first half
        assertEquals(Urteil.NICHT_BELEGT, k(e, Faktor.CHINA).urteil)
        // Oil does not enter the model at all
        assertTrue(Faktor.OEL in e.ohneBeleg)
    }

    @Test(timeout = 30_000)
    fun alphaminMovesWithGold() {
        val e = isMeasured("afm")
        assertEquals(0.089349, e.r2, 1e-4)
        assertEquals(0.038900, e.r2Markt, 1e-4)
        val gold = k(e, Faktor.GOLD)
        assertEquals(0.799509, gold.wert, 1e-4)
        assertEquals(Urteil.BELEGT, gold.urteil)
        assertNotNull(Empfindlichkeit.significantCoefficients(e).firstOrNull { it.faktor == Faktor.GOLD })
        // Market: clear only in the second half
        assertEquals(Urteil.NICHT_BELEGT, k(e, Faktor.MARKT).urteil)
        // Coefficient of determination small: the display must not hide it
        assertTrue(e.r2 < 0.1)
    }
}
