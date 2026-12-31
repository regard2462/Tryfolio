package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.i18n.S
import app.tryfolio.i18n.r2

// Line „Finanzen“ (Financials) of the security page: traffic light and title, below it revenue and earnings of the last fiscal year on
// one line each. Label on the left, on the right the amount and in a fixed column the change versus the previous year as a colored
// triangle with percent (or, on a sign change, in words). A tap opens the financials.
@Composable
internal fun FinancialsRow(
    ampel: Bewertungsblick.Ampel?,
    umsatz: String, umsatzPct: Double?,
    gewinn: String?, gewinnPct: Double?, gewinnWechsel: String?, gewinnWechselRichtung: Double?,
    unter: String?,
    titel: String = S.bkWachstum,
    // Loss in both years: „Verlust 23 % kleiner“ (Loss 23 % smaller) instead of a percentage that looks like earnings growth
    gewinnVerlust: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        TrafficLightDot(trafficLightSymbol(ampel), trafficLightColor(ampel), Modifier.padding(end = 12.dp, top = 2.dp))
        Column(Modifier.weight(1f)) {
            RowTitle(titel)
            // [0.84] Both lines with the same column width for the change, so that amounts and percentages line up.
            // With a loss in both years the column only has the percentage, the sentence („Verlust 124 % größer“, Loss 124 % larger) below (request 29.11.)
            val umsatzText = umsatzPct?.let { Fmt.signedPct(it, 0) }
            val gewinnText = when {
                gewinn == null -> null
                gewinnWechsel != null && gewinnWechselRichtung != null -> r2(if (gewinnWechselRichtung > 0) "wechsel.aus" else "wechsel.in")
                else -> gewinnPct?.let { Fmt.signedPct(it, 0) }
            }
            val gewinnRichtung = if (gewinnWechsel != null && gewinnWechselRichtung != null) gewinnWechselRichtung else gewinnPct
            val messer = androidx.compose.ui.text.rememberTextMeasurer()
            val stil = MaterialTheme.typography.bodyMedium
            val dichte = androidx.compose.ui.platform.LocalDensity.current
            val spalte = with(dichte) {
                listOfNotNull(umsatzText, gewinnText).maxOfOrNull { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width }?.toDp()
            }?.let { it + 22.dp } ?: 0.dp
            FinancialsValue(S.revenue, umsatz, umsatzText, umsatzPct, spalte)
            if (gewinn != null) FinancialsValue(S.bkGewinn, gewinn, gewinnText, gewinnRichtung, spalte)
            val satz = listOfNotNull(gewinnVerlust?.takeIf { v -> unter?.contains(v) != true }, unter?.takeIf { it.isNotBlank() }).joinToString("  ")
            if (satz.isNotBlank()) DotSeparatedText(satz, modifier = Modifier.padding(top = 2.dp), maxZeilen = 3)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.padding(top = 2.dp)) { ChevronRight() }
    }
}

// One line: label on the left, amount, then the change in a column of equal minimum width. A sign change
// is short („Aus Verlust“, From loss) with a triangle in the same column.
@Composable
private fun FinancialsValue(name: String, betrag: String, text: String?, richtung: Double?, spalte: androidx.compose.ui.unit.Dp) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        // The label is measured first and never wraps (long change texts must not squeeze it)
        Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        Spacer(Modifier.weight(1f))
        // Number and unit in separate columns: the numbers are right-aligned with equal digit widths one below
        // the other (decimal point under decimal point), the unit (Mrd. €, Mio. €) on the left in fixed width
        val trenn = betrag.indexOfFirst { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
        val zahl = if (trenn > 0) betrag.substring(0, trenn) else betrag
        val einheit = if (trenn > 0) betrag.substring(trenn + 1) else ""
        Text(
            zahl, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.padding(start = 12.dp).widthIn(min = 76.dp),
        )
        Text(einheit, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp).widthIn(min = 52.dp))
        Box(Modifier.padding(start = 8.dp).width(spalte), contentAlignment = Alignment.CenterEnd) {
            if (text != null && richtung != null) ChangeValue(richtung, text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
