package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.S

// Versions of a position's name for a metric row, longest first: catalog name (display name), without fund
// and legal form suffixes, finally the ticker.
private val ZUSATZ_ENDE = Regex("\\s+(Accumulation|Distribution|Accumulating|Distributing|\\(?(Acc|Dist)\\)?)$", RegexOption.IGNORE_CASE)

fun positionCandidates(symbol: String, name: String): List<String> {
    val namen = nameAbbreviations(abbreviatedName(symbol, name)).flatMap { n -> listOf(n, n.replace(ZUSATZ_ENDE, "").trim()) }
        .filter { it.isNotBlank() }.distinct().sortedByDescending { it.length }
    return (namen + symbol.substringBefore('.').substringBefore('-').removePrefix("^")).filter { it.isNotBlank() }.distinct()
}

// Metric row with a name as value (rule: largest position, biggest loser ...): label on the left, on the right
// short name and number, always on ONE line. The longest version of the name that fits beside the label is used.
@Composable
fun NamesValueRow(label: String, namen: List<String>, wert: String, wertFarbe: Color? = null, onClick: (() -> Unit)? = null) {
    val stil = MaterialTheme.typography.bodyMedium
    val messer = rememberTextMeasurer()
    val abstand = with(LocalDensity.current) { 12.dp.roundToPx() }
    BoxWithConstraints(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        val breite = constraints.maxWidth
        val rechts = remember(label, namen, wert, breite, stil) {
            fun w(t: String) = messer.measure(t, stil, maxLines = 1, softWrap = false).size.width
            val frei = breite - w(label) - abstand
            val name = namen.firstOrNull { w("$it  $wert") <= frei } ?: namen.lastOrNull().orEmpty()
            if (name.isEmpty()) wert else "$name  $wert"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            val text = androidx.compose.ui.text.buildAnnotatedString {
                val zahlStart = rechts.length - wert.length
                append(rechts.substring(0, zahlStart))
                withStyle(androidx.compose.ui.text.SpanStyle(color = wertFarbe ?: MaterialTheme.colorScheme.onSurface)) { append(wert) }
            }
            Text(text, style = stil, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        }
    }
}

// Metric row with a small info icon after the label; a tap shows the explanation. Value on one line on the right.
@Composable
fun InfoValueRow(label: String, wert: String, titel: String, info: String, wertFarbe: Color? = null, steckbrief: String? = null) {
    var offen by rememberSheetOpen("ZeilenBausteine:offen#1")
    val stil = MaterialTheme.typography.bodyMedium
    // If label and value do not fit side by side, the value goes below: the label only wraps at word boundaries, the value stays on one line
    WrappingRow(Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 10.dp), minAbstand = 12.dp) {
        Text(KlammerUmbruch.rowsForDisplay(label), style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(wert, style = stil, color = wertFarbe ?: MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
    }
    if (offen) MarketInfoSheet(titel, info, steckbrief, steckbriefName = true) { offen = false }
}
