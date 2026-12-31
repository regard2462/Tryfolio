package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Quote
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.AnalystCard
import app.tryfolio.ui.SeitenWaehrung
import org.junit.Test

/*
 * Card „Analysten“ under „Chancen und Risiken“ (AnalystCard): recommendation in bold, below it in normal and grey
 * „Einschaetzungen · Kursziel“ (wraps at the separator), below that the distance to the price target. No arrow at the top right.
 * Made-up numbers of a stock in dollars; the page shows euros (price target converted) or dollars.
 */
class AnalystenKarteBildTest : BildTestBasis() {

    private val quote = Quote(
        symbol = "BSP", name = "Beispiel AG", price = 252.4, nativePrice = 292.78, currency = "EUR", nativeCurrency = "USD",
    )
    private val profil = MarketApi.Profile(recommendation = "strong_buy", analystCount = 59, targetPrice = 394.33)

    @Test
    fun cardInEuros() {
        capture("analysten_karte_eur") {
            Column { AnalystCard(profil, quote, SeitenWaehrung("EUR", mapOf("USD" to 1.16))) {} }
        }
    }

    // Narrow width (250 dp, also at font scale 1.3): nothing is cut off, number and unit stay together, line 2 wraps at the
    // separator. The text rendering check (clipping, broken words, orphans) must not report any finding.
    @Test
    fun narrowCardInDollars() {
        val befunde = ArrayList<String>()
        capture("analysten_karte_schmal", breite = 250.dp, befunde = befunde) {
            Column { AnalystCard(profil, quote, SeitenWaehrung("USD", emptyMap())) {} }
        }
        org.junit.Assert.assertTrue(befunde.joinToString(" | "), befunde.isEmpty())
    }
}
