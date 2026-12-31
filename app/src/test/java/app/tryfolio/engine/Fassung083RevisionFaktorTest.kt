package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Kursfaktoren.Faktor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

// [0.83] estimate revisions (Revisionen) and price factors. The series of Apple, S&P 500, interest rates, dollar and oil
// come from Yahoo (daily closing prices up to 11/2026), the target values were computed by a separate Python script by the same rule
// (common days, simple day-to-day returns, last 730 days, covariance divided by variance).
class Fassung083RevisionFaktorTest {

    // ------------------------------------------------------------ revisions

    // excerpt of the quoteSummary response (AAPL, 23.11.2026): period 0y
    private val apple = """[{"period":"0y","endDate":"2027-09-30","earningsEstimate":{"numberOfAnalysts":{"raw":40,"fmt":"40"}},
        "epsTrend":{"current":{"raw":9.42944},"7daysAgo":{"raw":9.4177},"30daysAgo":{"raw":9.59083},"60daysAgo":{"raw":9.60132},"90daysAgo":{"raw":9.5528},"epsTrendCurrency":"USD"},
        "epsRevisions":{"upLast7days":{"raw":6},"upLast30days":{"raw":7},"downLast30days":{"raw":23},"downLast7Days":{"raw":21},"downLast90days":{},"epsRevisionsCurrency":"USD"}},
        {"period":"0q","endDate":"2026-12-31"}]"""

    // company without analysts (NATH): all fields empty
    private val leer = """[{"period":"0y","endDate":"2027-04-30","earningsEstimate":{"numberOfAnalysts":{}},
        "epsTrend":{"current":{},"7daysAgo":{},"30daysAgo":{},"60daysAgo":{},"90daysAgo":{},"epsTrendCurrency":null},
        "epsRevisions":{"upLast7days":{},"upLast30days":{},"downLast30days":{},"downLast7Days":{},"downLast90days":{},"epsRevisionsCurrency":null}},
        {"period":"+1y","epsTrend":{"current":{},"90daysAgo":{}},"epsRevisions":{}}]"""

    private fun readFrom(s: String) = Revisionen.readFrom(Json.parseToJsonElement(s) as JsonArray)

    @Test
    fun appleIsParsedWithCapitalDInDownLast7Days() {
        val e = readFrom(apple)
        assertEquals(1, e.size)
        val z = Revisionen.allOf(e).single()
        assertEquals("0y", z.periode)
        assertEquals(2027, z.jahr)
        assertEquals("USD", z.waehrung)
        assertEquals(40, z.analysten)
        assertEquals(Revisionen.Richtung.FALLEND, z.richtung)
        assertEquals((9.42944 - 9.5528) / 9.5528 * 100.0, z.prozent90!!, 1e-9)
        assertEquals(6, z.hoch7); assertEquals(21, z.runter7); assertEquals(7, z.hoch30); assertEquals(23, z.runter30)
        assertEquals(listOf(90, 60, 30, 7, 0), z.verlauf.map { it.first })
    }

    @Test
    fun emptyFieldsYieldNothing() {
        assertTrue(Revisionen.allOf(readFrom(leer)).isEmpty())
        assertTrue(Revisionen.allOf(Revisionen.readFrom(null)).isEmpty())
    }

    @Test
    fun realZeroIsACountNotAGap() {
        val e = Revisionen.Eingabe("0y", hoch30 = 0, runter30 = 0, hoch7 = 2, runter7 = 0)
        val z = Revisionen.evaluate(e)!!
        assertNull(z.richtung)
        assertEquals(0, z.hoch30)
        // only one side of a count does not count
        assertNull(Revisionen.evaluate(Revisionen.Eingabe("0y", hoch30 = 4)))
    }

    @Test
    fun directionWithThresholdAndAbsoluteDenominator() {
        assertEquals(Revisionen.Richtung.STEIGEND, Revisionen.directionOf(10.6, 10.0)!!.first)
        assertEquals(Revisionen.Richtung.UNVERAENDERT, Revisionen.directionOf(10.04, 10.0)!!.first)
        assertEquals(Revisionen.Richtung.FALLEND, Revisionen.directionOf(9.0, 10.0)!!.first)
        // loss shrinks from -2 to -1: plus 50 percent
        val v = Revisionen.directionOf(-1.0, -2.0)!!
        assertEquals(Revisionen.Richtung.STEIGEND, v.first)
        assertEquals(50.0, v.second!!, 1e-9)
        // base zero: only direction, no percent
        val n = Revisionen.directionOf(0.3, 0.0)!!
        assertEquals(Revisionen.Richtung.STEIGEND, n.first)
        assertNull(n.second)
        assertEquals(Revisionen.Richtung.UNVERAENDERT, Revisionen.directionOf(0.0, 0.0)!!.first)
        // almost zero as base: percent above 999 is dropped
        assertNull(Revisionen.directionOf(1.0, 0.0005)!!.second)
        assertNull(Revisionen.directionOf(null, 1.0))
        assertNull(Revisionen.directionOf(1.0, null))
    }

    @Test
    fun historyNeedsTwoPoints() {
        val z = Revisionen.evaluate(Revisionen.Eingabe("+1y", heute = 2.0, vor90 = 1.0))!!
        assertEquals(2, z.verlauf.size)
        val nur = Revisionen.evaluate(Revisionen.Eingabe("+1y", heute = 2.0, hoch7 = 1, runter7 = 0))!!
        assertNull(nur.richtung)
        assertTrue(nur.verlauf.isEmpty())
    }

    @Test
    fun orderCurrentYearFirst() {
        val a = Revisionen.Eingabe("+1y", heute = 3.0, vor90 = 2.0)
        val b = Revisionen.Eingabe("0y", heute = 2.0, vor90 = 2.0)
        assertEquals(listOf("0y", "+1y"), Revisionen.allOf(listOf(a, b)).map { it.periode })
    }

    // ------------------------------------------------------------ price factors

    private val tagMs = 86_400_000L

    // day t as candle at noon UTC
    private fun candleAt(tag: Long, c: Double) = Candle(tag * tagMs + 12 * 3_600_000L, c, c, c, c)

    private fun seriesOf(tage: List<Long>, renditen: DoubleArray, start: Double = 100.0): List<Candle> {
        var k = start
        return tage.mapIndexed { i, t -> if (i > 0) k *= 1.0 + renditen[i - 1]; candleAt(t, k) }
    }

    private fun fixtureData(): Pair<Map<String, List<Candle>>, Map<String, Triple<Double, Double, Int>>> {
        val text = javaClass.getResourceAsStream("/kursfaktoren_fixture.json")!!.readBytes().decodeToString()
        val wurzel = Json.parseToJsonElement(text).jsonObject
        val reihen = wurzel.getValue("reihen").jsonObject.mapValues { (_, v) ->
            v.jsonArray.map { p ->
                val c = p.jsonArray[1].jsonPrimitive.content.toDouble()
                Candle(p.jsonArray[0].jsonPrimitive.content.toLong() * 1000L, c, c, c, c)
            }
        }
        val soll = wurzel.getValue("erwartet").jsonObject.mapValues { (_, v) ->
            val o = v.jsonObject
            Triple(o.getValue("beta").jsonPrimitive.content.toDouble(), o.getValue("r2").jsonPrimitive.content.toDouble(), o.getValue("n").jsonPrimitive.content.toInt())
        }
        return reihen to soll
    }

    @Test
    fun appleAgainstSp500MatchesPython() {
        val (r, soll) = fixtureData()
        val b = Kursfaktoren.beta(r.getValue("wert"), r.getValue("index"), Faktor.INDEX)!!
        val s = soll.getValue("index")
        assertEquals(s.first, b.beta, 0.01)
        assertEquals(s.second, b.r2, 0.01)
        assertEquals(s.third, b.renditen)
    }

    @Test
    fun allFourFactorsMatchPython() {
        val (r, soll) = fixtureData()
        val e = Kursfaktoren.calculateIt(
            r.getValue("wert"),
            mapOf(Faktor.INDEX to r.getValue("index"), Faktor.ZINS to r.getValue("zins"), Faktor.DOLLAR to r.getValue("dollar"), Faktor.OEL to r.getValue("oel")),
            "S&P 500",
        )!!
        for ((f, n) in listOf(Faktor.INDEX to "index", Faktor.ZINS to "zins", Faktor.DOLLAR to "dollar", Faktor.OEL to "oel")) {
            val b = e.von(f)!!
            assertEquals(n, soll.getValue(n).first, b.beta, 0.01)
            assertEquals(n, soll.getValue(n).second, b.r2, 0.01)
            assertEquals(n, soll.getValue(n).third, b.renditen)
        }
    }

    @Test
    fun tooShortSeriesGivesNothing() {
        val tage = (0L until 200L).toList()
        val rnd = Random(1)
        val x = DoubleArray(199) { rnd.nextGaussian() * 0.01 }
        val w = seriesOf(tage, DoubleArray(199) { 0.5 * x[it] })
        assertNull(Kursfaktoren.beta(w, seriesOf(tage, x), Faktor.INDEX))
        // exactly 250 returns are enough, 249 are not
        val t251 = (0L until 251L).toList()
        val x250 = DoubleArray(250) { rnd.nextGaussian() * 0.01 }
        assertNotNull(Kursfaktoren.beta(seriesOf(t251, DoubleArray(250) { x250[it] * 2 + rnd.nextGaussian() * 0.002 }), seriesOf(t251, x250), Faktor.INDEX))
        val t250 = (0L until 250L).toList()
        assertNull(Kursfaktoren.beta(seriesOf(t250, x250.copyOf(249)), seriesOf(t250, x250.copyOf(249)), Faktor.INDEX))
    }

    @Test
    fun constantSeriesYieldsNothing() {
        val tage = (0L until 400L).toList()
        val rnd = Random(2)
        val x = DoubleArray(399) { rnd.nextGaussian() * 0.01 }
        val w = seriesOf(tage, x)
        val konstant = tage.map { candleAt(it, 50.0) }
        assertNull(Kursfaktoren.beta(w, konstant, Faktor.INDEX))
        assertNull(Kursfaktoren.beta(konstant, w, Faktor.INDEX))
        assertNull(Kursfaktoren.beta(w, konstant, Faktor.ZINS))
    }

    @Test
    fun negativeBetaAndKnownSlope() {
        val tage = (0L until 600L).toList()
        val rnd = Random(3)
        val x = DoubleArray(599) { rnd.nextGaussian() * 0.01 }
        val w = seriesOf(tage, DoubleArray(599) { -0.8 * x[it] })
        val b = Kursfaktoren.beta(w, seriesOf(tage, x), Faktor.DOLLAR)!!
        assertEquals(-0.8, b.beta, 1e-9)
        assertEquals(1.0, b.r2, 1e-9)
        assertEquals(Kursfaktoren.Kraft.DEUTLICH, Kursfaktoren.explanatoryStrength(b.r2))
    }

    @Test
    fun missingDaysAreAlignedAndOnlySharedCount() {
        val alle = (0L until 700L).toList()
        val rnd = Random(4)
        val x = DoubleArray(699) { rnd.nextGaussian() * 0.01 }
        val faktor = seriesOf(alle, x)
        val wert = seriesOf(alle, DoubleArray(699) { 1.5 * x[it] })
        // every seventh day is missing for the factor: the stock's return runs over the same span, slope stays close to 1.5
        val luecke = faktor.filterIndexed { i, _ -> i % 7 != 3 }
        val b = Kursfaktoren.beta(wert, luecke, Faktor.INDEX)!!
        assertTrue(b.renditen < 600)
        assertEquals(1.5, b.beta, 0.02)
        // factor without common days
        assertNull(Kursfaktoren.beta(wert, faktor.map { it.copy(t = it.t + 1000 * tagMs) }.take(1), Faktor.INDEX))
    }

    @Test
    fun ratesComputedInPointsAndEffectInPercent() {
        val tage = (0L until 500L).toList()
        val rnd = Random(5)
        val dz = DoubleArray(499) { rnd.nextGaussian() * 0.05 }
        var z = 4.0
        val zins = tage.mapIndexed { i, t -> if (i > 0) z += dz[i - 1]; candleAt(t, z) }
        // stock loses 2 percent per percentage point of rate increase
        val w = seriesOf(tage, DoubleArray(499) { -0.02 * dz[it] })
        val b = Kursfaktoren.beta(w, zins, Faktor.ZINS)!!
        assertEquals(-0.02, b.beta, 1e-9)
        assertEquals(-2.0, Kursfaktoren.effectPercent(b), 1e-7)
    }

    @Test
    fun factorsPerKind() {
        assertEquals(4, Kursfaktoren.factorsFor(true).size)
        assertEquals(listOf(Faktor.INDEX, Faktor.DOLLAR), Kursfaktoren.factorsFor(false))
        assertNull(Kursfaktoren.calculateIt(emptyList(), emptyMap(), "DAX"))
    }
}
