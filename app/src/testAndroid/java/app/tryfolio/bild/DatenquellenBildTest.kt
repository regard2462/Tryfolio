package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import app.tryfolio.i18n.QuellenGruppenTexte as T
import app.tryfolio.ui.AmpelZeichen
import app.tryfolio.ui.DienstZeileAnsicht
import app.tryfolio.ui.LocalSignal
import app.tryfolio.ui.MitTrenner
import app.tryfolio.ui.QuellenZeileAnsicht
import app.tryfolio.ui.SectionHeader
import org.junit.Test

/*
 * Seite Datenquellen (Profil): Kopf, Gruppen mit Zeilen in allen Zustaenden (antwortet, ruht, Freigabe noetig, ohne Schluessel,
 * aufgeklappt, ohne Schalter) und ein Dienst von der Seite Zugaenge. Die Zeilen sind dieselben Bausteine wie in der Seite,
 * ohne AppState und ohne Uhrzeit.
 */
class DatenquellenBildTest : BildTestBasis() {

    @Composable
    private fun Seite() {
        val signal = LocalSignal.current
        Column {
            androidx.compose.material3.Text(T.t("anzahl", "9", "27"), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            SectionHeader(T.t("gruppe.kurse"))
            MitTrenner(false) { QuellenZeileAnsicht("Yahoo Finance", T.t("q.yahoo"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.antwortet", "2 min"), AmpelZeichen.GUT, signal.up, false, true, true, null, {}, {}) }
            MitTrenner(true) { QuellenZeileAnsicht("Kraken", T.t("q.kraken"), T.t("freigabe"), "", signal.rand, false, false, true, null, {}, {}) }
            MitTrenner(true) { QuellenZeileAnsicht("Tiingo", T.t("q.tiingo"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.keinschluessel"), "", signal.rand, false, false, false, false, {}, {}) }
            MitTrenner(true) { QuellenZeileAnsicht("Massive", T.t("q.massive"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.ruht", "14:05"), AmpelZeichen.ACHTUNG, signal.warn, true, true, true, true, {}, {}) }
            SectionHeader(T.t("gruppe.stimmung"))
            MitTrenner(false) { QuellenZeileAnsicht("CNN Fear & Greed", T.t("q.cnnfg"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.antwortet", "3 h"), AmpelZeichen.GUT, signal.up, false, true, true, null, {}, {}) }
            MitTrenner(true) { DienstZeileAnsicht(T.t("d.reddit.name"), T.t("d.reddit.zweck"), T.t("dienst.nein"), false) {} }
            SectionHeader(T.t("gruppe.geraet"))
            MitTrenner(false) { QuellenZeileAnsicht("App", T.t("q.lokal"), app.tryfolio.i18n.QuellenrangTexte.t("zustand.nochnicht"), "", signal.rand, false, null, true, null, {}, {}) }
        }
    }

    @Test
    fun datenquellenSeite() {
        aufnehmen("datenquellen", Varianten.seiten) { Seite() }
    }
}
