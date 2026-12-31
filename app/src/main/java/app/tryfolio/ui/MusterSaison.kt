package app.tryfolio.ui

import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import app.tryfolio.engine.Kursmuster
import app.tryfolio.i18n.S

// Seasonal pattern of an index: mean return per calendar month and how often the month ended positive, the current month
// highlighted (row in the „Muster der Vergangenheit“ section, ui/MusterVergangenheit.kt)
@Composable
internal fun SeasonRow(x: Kursmuster.Index, monat: Int, auf: Boolean, onClick: () -> Unit) {
    val w = x.monate.getOrNull(monat - 1) ?: return
    val ab = x.monatVon.take(4).toIntOrNull() ?: x.vonJahr
    PatternRow(S.vmSeasonName(S.vmIndex(x.id), S.vmMonth(monat)), Fmt.signedPct(w.mittel, 1), S.vmSeasonSentence(w.positiv, w.anzahl, ab), auf, onClick, quote = w.positiv.toFloat() / w.anzahl.coerceAtLeast(1)) {
        PatternBars(x.monate, monat - 1, name = { S.vmMonth(it + 1).take(1) }) { i ->
            S.vmBarHeader(S.vmMonth(i + 1), Fmt.signedPct(x.monate[i].mittel, 1), x.monate[i].positiv, x.monate[i].anzahl)
        }
        Text(S.vmBasis(x.id, ab, x.monatBis.take(4).toIntOrNull() ?: x.bisJahr), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
