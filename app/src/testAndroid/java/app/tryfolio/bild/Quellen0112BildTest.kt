package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import app.tryfolio.i18n.QuellenGruppenTexte as T
import app.tryfolio.ui.AmpelZeichen
import app.tryfolio.ui.LocalSignal
import app.tryfolio.ui.WithDivider
import app.tryfolio.ui.SourceRowView
import app.tryfolio.ui.SectionHeader
import org.junit.Test

/*
 * Tryfolio 0.86: new rows of the data sources page (EIA Spot, World Bank Pink Sheet) in the states responds and not yet asked,
 * font scale 1.0 and 1.3, German and English. The same building blocks as in the page, without AppState.
 */
class Quellen0112BildTest : BildTestBasis() {

    @Composable
    private fun Seite() {
        val signal = LocalSignal.current
        Column {
            SectionHeader(T.t("gruppe.kurse"))
            WithDivider(false) { SourceRowView("Yahoo Finance", T.t("q.yahoo"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.antwortet", "2 min"), AmpelZeichen.GUT, signal.up, false, true, true, null, {}, {}) }
            WithDivider(true) { SourceRowView("EIA Spot", T.t("q.eia"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.antwortet", "5 h"), AmpelZeichen.GUT, signal.up, false, true, true, null, {}, {}) }
            WithDivider(true) { SourceRowView(app.tryfolio.market.PinkSheetKurse.NAME, T.t("q.pinksheet"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.nochnicht"), "", signal.rand, false, true, true, null, {}, {}) }
        }
    }

    @Test
    fun newSourceRows() {
        capture("Quellen0112", Varianten.seiten) { Seite() }
    }
}
