package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.Quellenbuendel
import app.tryfolio.i18n.DatenschutzTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Quellen

// Route der Datenschutzseite
const val DATENSCHUTZ = "datenschutz"

private fun t(k: String): String = DatenschutzTexte.text(I18n.lang == Lang.DE, k)

// Datenschutz: Kernaussage oben, vier Abschnitte eingeklappt (auf dem Geraet, Abrufe, mitgelieferte Personendaten,
// Widerspruch und Loeschung). Texte in i18n/DatenschutzTexte.kt, Adressen aus dem Quellen-Buendel.
@Composable
fun DatenschutzScreen(onBack: () -> Unit, oeffnen: (String) -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberScrollState()
    val links = appLinks()
    var offen by remember { mutableStateOf(emptySet<String>()) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
        ScreenHeader(t("titel"), null, onBack)
        Text(t("kern"), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        DatenschutzTexte.ABSCHNITTE.forEach { id ->
            val auf = id in offen
            MitTrenner(true) {
                Column {
                    AufklappZeile(t("$id.t"), t("$id.k"), auf) { offen = if (auf) offen - id else offen + id }
                    if (auf) {
                        t("$id.b").split('|').forEach { absatz ->
                            Text(absatz, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                        }
                        if (id == "abrufe") NavRow(t("abrufe.link")) { oeffnen(DATENQUELLEN) }
                        if (id == "recht") {
                            val issues = Quellen.link("issues", Quellenbuendel.EINGEBAUT.links.getValue("issues"))
                            Text(
                                t("recht.link"), style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                                modifier = Modifier.textKlick(20.dp) { runCatching { links.openUri(issues) } }.padding(horizontal = 20.dp, vertical = 10.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}
