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

// Knapper Hinweis, wenn eine Seite wegen einer abgeschalteten Quelle nichts oder Altes zeigt, mit Sprung zur Seite Datenquellen.
// quellen: Schluessel der Quellen, die diese Stelle betreffen; abgeschaltet sind davon nur die, die der Nutzer oder das Buendel ausgeschaltet hat.
@Composable
fun QuellenAusHinweis(quellen: List<String>, oeffnen: (String) -> Unit, modifier: Modifier = Modifier) {
    // Aendert der Nutzer einen Schalter, zeichnet die Stelle neu
    val ausWahl by Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    val deutsch = I18n.lang == Lang.DE
    val alleAus = quellen.filter { !Quellenwahl.erlaubt(it) }
    if (alleAus.isEmpty()) return
    // Jede Quelle, die der Nutzer einschalten darf (nicht vom Buendel gesperrt), bekommt den Schalter gleich im Hinweis,
    // ob ihr nur die Zustimmung fehlt oder der Nutzer sie abgeschaltet hat; gesperrte behalten nur den Satz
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
