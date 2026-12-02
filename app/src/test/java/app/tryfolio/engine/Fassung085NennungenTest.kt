package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecRueckfall
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Nennung von CoinGecko an den Daten, Herkunftszeile der Analystenwerte Dritter.
class Fassung085NennungenTest {

    private fun hit(symbol: String, boerse: String) = MarketApi.SearchHit(symbol, symbol, "CRYPTOCURRENCY", boerse)

    @Test fun coinGeckoNennungNurBeiCoinGeckoDaten() {
        assertEquals("Powered by CoinGecko", SecRueckfall.COINGECKO_NENNUNG)
        // Treffer aus der Krypto-Suche tragen CoinGecko als Quelle
        val coins = SecRueckfall.coinSuche("""{"coins":[{"id":"bitcoin","name":"Bitcoin","symbol":"btc","market_cap_rank":1}]}""")
        val treffer = SecRueckfall.coinTreffer(coins)
        assertEquals(listOf("BTC-USD"), treffer.map { it.symbol })
        assertTrue(SecRueckfall.ausCoinGecko(treffer))
        assertEquals(setOf("BTC-USD"), SecRueckfall.coinSymbole(treffer))
        // Treffer von Yahoo: keine Nennung
        assertFalse(SecRueckfall.ausCoinGecko(listOf(hit("BTC-USD", "CCC"), hit("ETH-USD", "CCC"))))
        assertFalse(SecRueckfall.ausCoinGecko(emptyList()))
    }

    @Test fun trendlisteMitNennungNurFuerCoinGeckoKuerzel() {
        val coin = setOf("BTC-USD", "SOL-USD")
        assertTrue(SecRueckfall.zeigtCoinGecko(listOf("NVDA", "SOL-USD"), coin))
        assertFalse(SecRueckfall.zeigtCoinGecko(listOf("NVDA", "AAPL"), coin))
        assertFalse(SecRueckfall.zeigtCoinGecko(listOf("BTC-USD"), emptySet()))
    }

    @Test fun herkunftszeileAnalysten() {
        val datum: (Long) -> String = { "28.11.2026" }
        assertEquals("Quelle Yahoo Finance · 23 Analysten · Stand 28.11.2026", AnalystenNennung.zeile(true, 23, false, 1L, datum))
        assertEquals("Source Yahoo Finance · 1 analyst · As of 28.11.2026", AnalystenNennung.zeile(false, 1, false, 1L, datum))
        assertEquals("Quelle Yahoo Finance · 12 Häuser · Stand 28.11.2026", AnalystenNennung.zeile(true, 12, true, 1L, datum))
        assertEquals("Source Yahoo Finance · 1 firm", AnalystenNennung.zeile(false, 1, true, 0L, datum))
        // Was die Quelle nicht liefert, entfaellt
        assertEquals("Quelle Yahoo Finance", AnalystenNennung.zeile(true, 0, false, 0L, datum))
        assertEquals("Quelle Yahoo Finance · Stand 28.11.2026", AnalystenNennung.zeile(true, 0, false, 5L, datum))
    }

    @Test fun aeltereProfileOhneStandLesbar() {
        val p = Json { ignoreUnknownKeys = true }.decodeFromString(MarketApi.Profile.serializer(), """{"analystCount":5,"targetPrice":10.0}""")
        assertEquals(0L, p.analystenStand)
        assertEquals(5, p.analystCount)
    }

    @Test fun eigeneEinstufungHeisstUnterFairUeberbewertet() {
        fun t(de: Boolean, k: String) = app.tryfolio.i18n.BewertungsmodelleTexte.text(de, k, emptyList())
        assertEquals(listOf("Unterbewertet", "Fair bewertet", "Überbewertet"), listOf("KAUFEN", "HALTEN", "VERKAUFEN").map { t(true, "stufe.$it") })
        assertEquals(listOf("Undervalued", "Fairly valued", "Overvalued"), listOf("KAUFEN", "HALTEN", "VERKAUFEN").map { t(false, "stufe.$it") })
        // Die Rechenlogik bleibt: Enum-Namen und Schwellen unveraendert
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, Bewertungsmodelle.stufeFuer(30.0))
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.stufeFuer(0.0))
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, Bewertungsmodelle.stufeFuer(-30.0))
        // Keine Kauf- oder Verkaufswoerter mehr in den Regeltexten der Einstufung
        for (de in listOf(true, false)) for (k in listOf("regel", "herl.grund", "herl.grundNur", "herl.waageSenkt", "herl.waageHebt", "herl.falle")) {
            val x = t(de, k)
            assertFalse("$de $k", Regex("\\b(Kaufen|Verkaufen|Halten|Buy|Sell|Hold)\\b").containsMatchIn(x))
        }
    }
}
