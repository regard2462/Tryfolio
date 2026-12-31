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

// Portfolio value with change and line below, at the top of the home page (extracted from HomeScreen so that the image tests
// can show the header without AppState with fixed data; appearance and behavior unchanged).
// wertModifier: for instance the currency switch via long press, it is attached to the portfolio value.
@Composable
internal fun PortfolioHeaderValue(
    wertText: String,
    aenderung: Double,
    aenderungText: String,
    aenderungFarbig: Boolean,
    tippbar: Boolean,
    untertitel: String,
    wertModifier: Modifier = Modifier,
    // Content above the portfolio value (for instance the name of the active portfolio)
    oben: @Composable () -> Unit = {},
    onWechsel: () -> Unit,
) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp)) {
        oben()
        Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
            ShrinkingText(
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
                    .textClick(8.dp, enabled = tippbar, role = Role.Button) { onWechsel() }
                    .semantics { contentDescription = S.switchMetric }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
        DotSeparatedText(
            untertitel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
