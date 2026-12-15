package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import app.tryfolio.data.Lang
import app.tryfolio.i18n.AnleihenTexte
import app.tryfolio.i18n.S
import app.tryfolio.ui.KeyValueRow
import app.tryfolio.ui.SectionHeader
import org.junit.Test

/*
 * Tryfolio 0.86: Zeile "Deutschland, Bundesanleihe 10 Jahre (EZB, Monatswert)" der Marktkurven, die statt der Bundesbank-Kurve
 * steht. Erfundener Wert, ohne Netz. Deutsch und Englisch, hell und dunkel, Schrift 1,0 und 2,0.
 */
class BundZeile0112BildTest : BildTestBasis() {

    @Test
    fun bundMonatswertZeile() {
        aufnehmen("BundZeile0112", Varianten.barrierefrei) { v ->
            val deutsch = v.lang == Lang.DE
            Column {
                SectionHeader(S.mkZins)
                KeyValueRow(AnleihenTexte.text(deutsch, "kurveTitel.DEMONAT"), app.tryfolio.ui.Fmt.pct(2.65, 2))
            }
        }
    }
}
