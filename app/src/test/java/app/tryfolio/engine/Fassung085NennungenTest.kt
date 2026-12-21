package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecRueckfall
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// attribution of CoinGecko on the data, origin line of third-party analyst values.
class Fassung085NennungenTest {

    private fun hit(symbol: String, boerse: String) = MarketApi.SearchHit(symbol, symbol, "CRYPTOCURRENCY", boerse)

    @Test fun coinGeckoMentionOnlyWithCoinGeckoData() {
        assertEquals("Powered by CoinGecko", SecRueckfall.COINGECKO_NENNUNG)
        // hits from the crypto search carry CoinGecko as source
        val coins = SecRueckfall.parseCoinSearch("""{"coins":[{"id":"bitcoin","name":"Bitcoin","symbol":"btc","market_cap_rank":1}]}""")
        val treffer = SecRueckfall.coinSearchHits(coins)
        assertEquals(listOf("BTC-USD"), treffer.map { it.symbol })
        assertTrue(SecRueckfall.isFromCoinGecko(treffer))
        assertEquals(setOf("BTC-USD"), SecRueckfall.coinSymbols(treffer))
        // hits from Yahoo: no attribution
        assertFalse(SecRueckfall.isFromCoinGecko(listOf(hit("BTC-USD", "CCC"), hit("ETH-USD", "CCC"))))
        assertFalse(SecRueckfall.isFromCoinGecko(emptyList()))
    }

    @Test fun trendListWithMentionOnlyForCoinGeckoTickers() {
        val coin = setOf("BTC-USD", "SOL-USD")
        assertTrue(SecRueckfall.showsCoinGecko(listOf("NVDA", "SOL-USD"), coin))
        assertFalse(SecRueckfall.showsCoinGecko(listOf("NVDA", "AAPL"), coin))
        assertFalse(SecRueckfall.showsCoinGecko(listOf("BTC-USD"), emptySet()))
    }

    @Test fun originLineAnalysts() {
        val datum: (Long) -> String = { "28.11.2026" }
        assertEquals("Quelle Yahoo Finance  23 Analysten  Stand 28.11.2026", AnalystenNennung.zeile(true, 23, false, 1L, datum))
        assertEquals("Source Yahoo Finance  1 analyst  As of 28.11.2026", AnalystenNennung.zeile(false, 1, false, 1L, datum))
        assertEquals("Quelle Yahoo Finance  12 Häuser  Stand 28.11.2026", AnalystenNennung.zeile(true, 12, true, 1L, datum))
        assertEquals("Source Yahoo Finance  1 firm", AnalystenNennung.zeile(false, 1, true, 0L, datum))
        // whatever the source does not deliver is dropped
        assertEquals("Quelle Yahoo Finance", AnalystenNennung.zeile(true, 0, false, 0L, datum))
        assertEquals("Quelle Yahoo Finance  Stand 28.11.2026", AnalystenNennung.zeile(true, 0, false, 5L, datum))
    }

    @Test fun olderProfilesWithoutDateReadable() {
        val p = Json { ignoreUnknownKeys = true }.decodeFromString(MarketApi.Profile.serializer(), """{"analystCount":5,"targetPrice":10.0}""")
        assertEquals(0L, p.analystenStand)
        assertEquals(5, p.analystCount)
    }

    @Test fun ownRatingSaysUndervaluedFairOvervalued() {
        fun t(de: Boolean, k: String) = app.tryfolio.i18n.BewertungsmodelleTexte.text(de, k, emptyList())
        assertEquals(listOf("Unterbewertet", "Fair bewertet", "Überbewertet"), listOf("KAUFEN", "HALTEN", "VERKAUFEN").map { t(true, "stufe.$it") })
        assertEquals(listOf("Undervalued", "Fairly valued", "Overvalued"), listOf("KAUFEN", "HALTEN", "VERKAUFEN").map { t(false, "stufe.$it") })
        // the calculation logic stays: enum names and thresholds unchanged
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, Bewertungsmodelle.ratingFor(30.0))
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingFor(0.0))
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, Bewertungsmodelle.ratingFor(-30.0))
        // no more buy or sell words in the rule texts of the rating
        for (de in listOf(true, false)) for (k in listOf("regel", "herl.grund", "herl.grundNur", "herl.waageSenkt", "herl.waageHebt", "herl.falle")) {
            val x = t(de, k)
            assertFalse("$de $k", Regex("\\b(Kaufen|Verkaufen|Halten|Buy|Sell|Hold)\\b").containsMatchIn(x))
        }
    }
}
