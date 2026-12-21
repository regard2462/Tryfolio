package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.umbruch.Text

// A news item in a list (headlines, breakthroughs new and recent, current news), built like the entries of the
// live blog: headline in normal text colour, below it the age or date first and stronger (leading detail like the time
// in the live blog), after it the source muted. The age never wraps, the source wraps if needed.
@Composable
internal fun MeldungsZeile(
    titel: String, quelle: String, alter: String, onKlick: () -> Unit,
    innen: PaddingValues = PaddingValues(vertical = 8.dp), ueber: Dp = 20.dp,
) {
    Column(Modifier.fillMaxWidth().zeilenKlick(ueber, onClick = onKlick).padding(innen)) {
        Text(titel, style = MaterialTheme.typography.bodyMedium.schlagzeile())
        if (alter.isNotBlank() || quelle.isNotBlank()) {
            Row(Modifier.padding(top = 2.dp)) {
                if (alter.isNotBlank()) {
                    Text(alter, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f), softWrap = false)
                    if (quelle.isNotBlank()) Spacer(Modifier.width(8.dp))
                }
                if (quelle.isNotBlank()) Text(quelle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
            }
        }
    }
}
