package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import app.tryfolio.i18n.QuellenGruppenTexte as T
import app.tryfolio.ui.AmpelZeichen
import app.tryfolio.ui.ServiceRowView
import app.tryfolio.ui.LocalSignal
import app.tryfolio.ui.WithDivider
import app.tryfolio.ui.SourceRowView
import app.tryfolio.ui.SectionHeader
import org.junit.Test

/*
 * Data sources page (profile): header, groups with rows in all states (responds, resting, approval needed, without key,
 * expanded, without switch) and a service from the access page. The rows are the same building blocks as in the page,
 * without AppState and without time of day.
 */
class DatenquellenBildTest : BildTestBasis() {

    @Composable
    private fun Seite() {
        val signal = LocalSignal.current
        Column {
            androidx.compose.material3.Text(T.t("anzahl", "9", "27"), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            SectionHeader(T.t("gruppe.kurse"))
            WithDivider(false) { SourceRowView("Yahoo Finance", T.t("q.yahoo"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.antwortet", "2 min"), AmpelZeichen.GUT, signal.up, false, true, true, null, {}, {}) }
            WithDivider(true) { SourceRowView("Kraken", T.t("q.kraken"), T.t("freigabe"), "", signal.rand, false, false, true, null, {}, {}) }
            WithDivider(true) { SourceRowView("Tiingo", T.t("q.tiingo"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.keinschluessel"), "", signal.rand, false, false, false, false, {}, {}) }
            WithDivider(true) { SourceRowView("Massive", T.t("q.massive"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.isResting", "14:05"), AmpelZeichen.ACHTUNG, signal.warn, true, true, true, true, {}, {}) }
            SectionHeader(T.t("gruppe.stimmung"))
            WithDivider(false) { SourceRowView("CNN Fear & Greed", T.t("q.cnnfg"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.antwortet", "3 h"), AmpelZeichen.GUT, signal.up, false, true, true, null, {}, {}) }
            WithDivider(true) { ServiceRowView(T.t("d.reddit.name"), T.t("d.reddit.zweck"), T.t("dienst.nein"), false) {} }
            SectionHeader(T.t("gruppe.geraet"))
            WithDivider(false) { SourceRowView("App", T.t("q.lokal"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.nochnicht"), "", signal.rand, false, null, true, null, {}, {}) }
        }
    }

    @Test
    fun dataSourcesPageScene() {
        capture("datenquellen", Varianten.seiten) { Seite() }
    }
}
