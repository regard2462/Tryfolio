package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.i18n.Sec0712Texte
import app.tryfolio.market.Volltextwecker
import app.tryfolio.ui.umbruch.Text

// Eingabe fuer den Volltext-Wecker in der Glocke eines US-Werts (market/Volltextwecker.kt): Ein Stichwort wird zu einem Alarm,
// den die Liste der Glocke wie jede andere Art als Schalter zeigt (dort auch das Ausschalten). anzahl: Stichwoerter, die der Wert schon hat.
@Composable
internal fun VolltextEingabe(state: AppState, symbol: String, name: String, anzahl: Int) {
    var eingabe by remember { mutableStateOf("") }
    val art = Volltextwecker.art(eingabe)
    Zwischenkopf(Sec0712Texte.t("ft.kopf"))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = eingabe,
            onValueChange = { eingabe = it.take(Volltextwecker.MAX_LAENGE) },
            label = { Text(Sec0712Texte.t("ft.label")) },
            singleLine = true,
            shape = RoundedCornerShape(Radius.field),
            modifier = Modifier.fillMaxWidth(),
        )
        FloatingPill(
            label = Sec0712Texte.t("ft.neu"), plus = true, filled = false, enabled = art != null && anzahl < Volltextwecker.MAX_JE_WERT,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (art != null) {
                state.wertArtenSetzen(symbol, name, listOf(art), true)
                eingabe = ""
            }
        }
        Text(Sec0712Texte.t("ft.hinweis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
