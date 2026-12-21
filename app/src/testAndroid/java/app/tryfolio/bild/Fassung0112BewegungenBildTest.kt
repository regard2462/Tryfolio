package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.BewegungenStand
import app.tryfolio.i18n.BewegungenTexte
import app.tryfolio.i18n.S
import app.tryfolio.ui.AssetRow
import app.tryfolio.ui.MoversAsOfRow
import app.tryfolio.ui.SectionHeader
import org.junit.Test

/*
 * Tryfolio 0.86: header and first rows of the list „Größte Bewegungen“ with the label of the data status (pre-market, last session).
 * Made-up values. German and English, light and dark, font scale 1.0 and 2.0. Visual inspection of the images: wrapping, nothing cut off.
 */
class Fassung0112BewegungenBildTest : BildTestBasis() {

    private fun captionFor(v: Variante, art: BewegungenStand.Art): String {
        val datum = if (v.lang == Lang.DE) "30.11." else "30 Nov"
        return BewegungenTexte.text(v.lang == Lang.DE, BewegungenStand.Stand(art, 1L), datum)
    }

    @Composable
    private fun MoverScene(v: Variante, art: BewegungenStand.Art) {
        Column {
            // Search, markets and the page „Größte Bewegungen“: label as a small line below the heading
            SectionHeader(S.topMovers, chevron = true, unten = 2.dp, onClick = {})
            MoversAsOfRow(captionFor(v, art))
            AssetRow(symbol = "ALFA", name = "Alfa Beispiel Biotechnologie", showAvatar = false, change = -3.09, changeText = "3,09 %", onClick = {})
            AssetRow(symbol = "BETA", name = "Beta Beispiel", showAvatar = false, change = 18.03, changeText = "18,03 %", trenner = true, onClick = {})
        }
    }

    @Test
    fun preMarketMovers() {
        val gefunden = ArrayList<String>()
        capture("bewegungen_stand_vorboerslich", Varianten.barrierefrei, nachher = { v ->
            gefunden += fitsOneLine(listOf(captionFor(v, BewegungenStand.Art.VORBOERSLICH)), "Bewegungen", v)
        }) { v -> MoverScene(v, BewegungenStand.Art.VORBOERSLICH) }
        writeFindings("bewegungen_vorboerslich", gefunden)
    }

    @Test
    fun lastSession() {
        val gefunden = ArrayList<String>()
        capture("bewegungen_stand_letzte_sitzung", Varianten.barrierefrei, nachher = { v ->
            gefunden += fitsOneLine(listOf(captionFor(v, BewegungenStand.Art.LETZTE_SITZUNG)), "Bewegungen", v)
        }) { v -> MoverScene(v, BewegungenStand.Art.LETZTE_SITZUNG) }
        writeFindings("bewegungen_letzte_sitzung", gefunden)
    }
}
