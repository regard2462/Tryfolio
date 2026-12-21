package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.data.Lang
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde11Texte

// Terse hint when a page shows nothing or old data because of a disabled source, with a jump to the data sources page.
// quellen: keys of the sources relevant to this spot; disabled are only those that the user or the bundle has turned off.
@Composable
fun QuellenAusHinweis(quellen: List<String>, oeffnen: (String) -> Unit, modifier: Modifier = Modifier) {
    // If the user changes a switch, the spot redraws
    val ausWahl by Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    val deutsch = I18n.lang == Lang.DE
    val alleAus = quellen.filter { !Quellenwahl.erlaubt(it) }
    if (alleAus.isEmpty()) return
    // Every source the user may turn on (not blocked by the bundle) gets the switch right in the hint,
    // whether it only lacks consent or the user has turned it off; blocked ones keep only the sentence
    val mitSchalter = alleAus.mapNotNull { Quellenrang.quelle(it) }.filter { it.schaltbar && Quellenwahl.einschaltbar(it.schluessel) }
    val aus = alleAus.filter { k -> mitSchalter.none { it.schluessel == k } }.map { Quellenrang.name(it, deutsch) }
    Column(modifier.padding(horizontal = 20.dp, vertical = 2.dp)) {
        mitSchalter.forEach { q -> ZustimmungsHinweisZeile(q) }
        if (aus.isNotEmpty()) Text(
            Runde11Texte.t(if (aus.size == 1) "aus.eine" else "aus.mehr", Runde11Texte.liste(aus, deutsch)),
            style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
        )
        Text(
            Runde11Texte.t("aus.link"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.textKlick(0.dp) { oeffnen(DATENQUELLEN) }.padding(vertical = 4.dp),
        )
    }
}
