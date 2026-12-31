package app.tryfolio.engine

import app.tryfolio.engine.Stimmungsbarometer.Stufe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Sentiment barometer: own fear-greed index, responses in the format of CNN, alternative.me and Tradestie, invented values.
class StimmungsbarometerTest {

    @Test
    fun levelsOf() {
        assertEquals(Stufe.EXTREME_ANGST, Stimmungsbarometer.levelOf(10.0))
        assertEquals(Stufe.ANGST, Stimmungsbarometer.levelOf(28.0))
        assertEquals(Stufe.NEUTRAL, Stimmungsbarometer.levelOf(50.0))
        assertEquals(Stufe.GIER, Stimmungsbarometer.levelOf(63.0))
        assertEquals(Stufe.EXTREME_GIER, Stimmungsbarometer.levelOf(90.0))
        assertEquals(Stufe.EXTREME_ANGST, Stimmungsbarometer.levelOf("extreme fear"))
        assertEquals(Stufe.GIER, Stimmungsbarometer.levelOf("Greed"))
        assertNull(Stimmungsbarometer.levelOf("unbekannt"))
    }

    @Test
    fun cnn() {
        val text = """{"fear_and_greed": {"score": 28.0571428571429, "rating": "fear", "timestamp": "2026-10-21T07:20:01+00:00",
            "previous_close": 27.2, "previous_1_week": 26.65, "previous_1_month": 34.17, "previous_1_year": 28.54},
            "fear_and_greed_historical": {"timestamp": 1792567201000.0, "score": 28.05, "rating": "fear", "data": [
              {"x": 1790899200000.0, "y": 39.97, "rating": "fear"}, {"x": 1790812800000.0, "y": 28.97, "rating": "fear"}]},
            "market_momentum_sp500": {"timestamp": 1792529145000.0, "score": 33.8, "rating": "fear", "data": []},
            "market_volatility_vix": {"score": 80.0, "rating": "extreme greed", "data": []}}"""
        val b = Stimmungsbarometer.parseCnn(text)!!
        assertEquals(28.057, b.wert, 0.001)
        assertEquals(Stufe.ANGST, b.stufe)
        assertEquals(27.2, b.vortag!!, 1e-9)
        assertEquals(28.54, b.jahr!!, 1e-9)
        assertEquals(listOf(1790812800000L, 1790899200000L), b.verlauf.map { it.first })
        assertEquals(listOf("market_momentum_sp500", "market_volatility_vix"), b.teile.map { it.schluessel })
        assertEquals(Stufe.EXTREME_GIER, b.teile[1].stufe)
        assertEquals(java.time.Instant.parse("2026-10-21T07:20:01Z").toEpochMilli(), b.stand)
        // A response without data is not an index
        assertNull(Stimmungsbarometer.parseCnn("Kein Index."))
    }

    @Test
    fun fearGreed() {
        val tag = 86_400_000L
        // 300 trading days of rising prices: momentum and breadth at greed, VIX most recently at its lowest
        val gspc = (0 until 300).map { it * tag to 100.0 + it }
        val ruhig = (0 until 300).map { it * tag to 30.0 - it * 0.05 }
        val momentum = Stimmungsbarometer.rankSeries(Stimmungsbarometer.distanceToAverageSeries(gspc), gier = true)
        assertEquals(Stimmungsbarometer.distanceToAverageSeries(gspc).size - 99, momentum.size)
        val vix = Stimmungsbarometer.rankSeries(ruhig, gier = false)
        assertEquals(100.0, vix.last().second, 1e-9)
        // Lead: a rises 1 % per day more than b
        val a = (0 until 40).map { it * tag to 100.0 * Math.pow(1.01, it.toDouble()) }
        val b = (0 until 40).map { it * tag to 100.0 }
        assertEquals((Math.pow(1.01, 20.0) - 1) * 100, Stimmungsbarometer.leadSeries(a, b).last().second, 1e-9)
        // Weekly values carry up to ten days
        val stress = listOf(296 * tag to 0.0, 290 * tag to 50.0).sortedBy { it.first }
        val x = Stimmungsbarometer.fearGreed(mapOf("momentum" to momentum, "vix" to vix, "stress" to stress))!!
        assertEquals((momentum.last().second + 100.0 + 0.0) / 3, x.wert, 1e-9)
        assertEquals(listOf("momentum", "vix", "stress"), x.teile.map { it.schluessel })
        assertEquals(299 * tag, x.stand)
        // With only two parts there is no index
        assertNull(Stimmungsbarometer.fearGreed(mapOf("momentum" to momentum, "vix" to vix)))
        assertTrue(Stimmungsbarometer.rankSeries(ruhig.take(50), gier = false).isEmpty())
    }

    @Test
    fun cryptoOf() {
        val tage = (0 until 31).joinToString(",") { i -> """{"value": "${60 - i}", "value_classification": "Greed", "timestamp": "${1792540800 - i * 86400}"}""" }
        val b = Stimmungsbarometer.parseCryptoMood("""{"name": "Fear and Greed Index", "data": [$tage], "metadata": {"error": null}}""")!!
        assertEquals(60.0, b.wert, 1e-9)
        assertEquals(Stufe.GIER, b.stufe)
        assertEquals(59.0, b.vortag!!, 1e-9)
        assertEquals(53.0, b.woche!!, 1e-9)
        assertEquals(30.0, b.monat!!, 1e-9)
        assertEquals(1792540800000L, b.stand)
        assertTrue(b.verlauf.first().first < b.verlauf.last().first)
        assertNull(Stimmungsbarometer.parseCryptoMood("""{"data": []}"""))
    }

    @Test
    fun wallstreetbets() {
        val w = Stimmungsbarometer.parseWsb(
            """[{"ticker": "AI", "sentiment": "Bullish", "sentiment_score": 0.05, "no_of_comments": 150},
                {"ticker": "XYZ", "sentiment": "Bearish", "sentiment_score": -0.13, "no_of_comments": 50},
                {"ticker": "ABC", "sentiment": "Bullish", "sentiment_score": 0.3, "no_of_comments": 0}]""",
        )
        assertEquals(3, w.size)
        val r = Stimmungsbarometer.wsbBarometer(w, 1L)!!
        assertEquals(75.0, r.barometer.wert, 1e-9)
        assertEquals("AI", r.werte.first().ticker)
        assertNull(Stimmungsbarometer.wsbBarometer(emptyList(), 1L))
        assertTrue(Stimmungsbarometer.parseWsb("""{"error": "Invalid date format"}""").isEmpty())
    }

    @Test
    fun growthContributions() {
        assertNull(Stimmungsbarometer.postsBarometer(RedditAuswertung.Stimmung(2, 1, 10), 1L))
        val b = Stimmungsbarometer.postsBarometer(RedditAuswertung.Stimmung(6, 2, 10), 1L)!!
        assertEquals(75.0, b.wert, 1e-9)
    }
}
