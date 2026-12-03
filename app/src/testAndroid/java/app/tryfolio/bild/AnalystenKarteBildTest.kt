package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Quote
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.AnalystenKarte
import app.tryfolio.ui.SeitenWaehrung
import org.junit.Test

/*
 * Karte „Analysten“ unter „Chancen und Risiken“ (AnalystenKarte): Empfehlung fett, darunter normal und grau
 * „Einschaetzungen · Kursziel“ (bricht an der Trennstelle um), darunter der Abstand zum Kursziel. Kein Pfeil rechts oben.
 * Erfundene Zahlen einer Aktie in Dollar; die Seite zeigt Euro (Kursziel umgerechnet) oder Dollar.
 */
class AnalystenKarteBildTest : BildTestBasis() {

    private val quote = Quote(
        symbol = "BSP", name = "Beispiel AG", price = 252.4, nativePrice = 292.78, currency = "EUR", nativeCurrency = "USD",
    )
    private val profil = MarketApi.Profile(recommendation = "strong_buy", analystCount = 59, targetPrice = 394.33)

    @Test
    fun karteInEuro() {
        aufnehmen("analysten_karte_eur") {
            Column { AnalystenKarte(profil, quote, SeitenWaehrung("EUR", mapOf("USD" to 1.16))) {} }
        }
    }

    // Schmale Breite (250 dp, auch bei Schrift 1,3): nichts wird abgeschnitten, Zahl und Einheit bleiben zusammen, Zeile 2 bricht an der
    // Trennstelle um. Die Pruefung der Textdarstellung (Abschneiden, Wortbruch, Waise) darf keinen Befund liefern.
    @Test
    fun karteSchmalInDollar() {
        val befunde = ArrayList<String>()
        aufnehmen("analysten_karte_schmal", breite = 250.dp, befunde = befunde) {
            Column { AnalystenKarte(profil, quote, SeitenWaehrung("USD", emptyMap())) {} }
        }
        org.junit.Assert.assertTrue(befunde.joinToString(" | "), befunde.isEmpty())
    }
}
