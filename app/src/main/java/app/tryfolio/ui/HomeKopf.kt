package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.S

// Depotwert mit Veraenderung und Zeile darunter, oben auf der Startseite (aus HomeScreen herausgeloest, damit die Bildtests
// den Kopf ohne AppState mit festen Daten zeigen koennen; Aussehen und Verhalten unveraendert).
// wertModifier: etwa der Waehrungswechsel per langem Druck, er haengt am Depotwert.
@Composable
internal fun DepotKopfWert(
    wertText: String,
    aenderung: Double,
    aenderungText: String,
    aenderungFarbig: Boolean,
    tippbar: Boolean,
    untertitel: String,
    wertModifier: Modifier = Modifier,
    // Inhalt über dem Depotwert (etwa der Name des aktiven Depots)
    oben: @Composable () -> Unit = {},
    onWechsel: () -> Unit,
) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp)) {
        oben()
        Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
            SchrumpfText(
                wertText,
                style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.weight(1f, fill = false).then(wertModifier),
            )
            Spacer(Modifier.width(14.dp))
            ChangeValue(
                change = aenderung,
                text = aenderungText,
                colored = aenderungFarbig,
                style = MaterialTheme.typography.titleSmall,
                triangleWidth = 10.dp,
                modifier = Modifier
                    .textKlick(8.dp, enabled = tippbar, role = Role.Button) { onWechsel() }
                    .semantics { contentDescription = S.switchMetric }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
        PunktText(
            untertitel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
