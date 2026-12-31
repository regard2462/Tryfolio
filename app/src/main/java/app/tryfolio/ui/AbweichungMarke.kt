package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.QuellenAbweichung
import app.tryfolio.sourceDeviation
import app.tryfolio.i18n.Basis0712Texte
import app.tryfolio.i18n.Quelle086Texte
import app.tryfolio.ui.umbruch.Text

// [0.88] Deviation mark on a metric of the financials: if the import with own key (FMP, EODHD) deviates clearly from the SEC value
// (engine/QuellenAbweichung.kt), a small dot with "SEC weicht ab" appears under the label. A tap on the row shows both
// values with source: the import with provider, the SEC with form, period and filing including a link into the EDGAR archive.

@Composable
internal fun DeviationBadge(modifier: Modifier = Modifier) {
    val warn = LocalSignal.current.warn
    Row(modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(7.dp)) { drawCircle(warn) }
        Spacer(Modifier.width(5.dp))
        Text(Basis0712Texte.t("abw.marke"), style = MaterialTheme.typography.labelSmall, color = warn)
    }
}

// betrag: number in the page's currency (SeitenWaehrung.kompakt); values are each on one line with the label on the left
@Composable
internal fun DeviationDetail(a: QuellenAbweichung.Abweichung, cik: String, betrag: (Double) -> String, modifier: Modifier = Modifier) {
    val de = isGermanUi()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val uri = appLinks()
    val datum = { tag: Long -> Fmt.date(tag * 86_400_000L) }
    Column(modifier.fillMaxWidth()) {
        KeyValueRow(Basis0712Texte.t("abw.eigen"), betrag(a.eigen), hint = a.anbieter)
        KeyValueRow(Basis0712Texte.t("abw.sec"), betrag(a.sec))
        Text(
            Basis0712Texte.t("abw.diff", Fmt.signedPct(a.prozent, 1)), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        SourceLine(
            Quelle086Texte.filingSourceText(de, a.q, datum), modifier = Modifier.padding(top = 2.dp),
            onClick = a.q.addressFrom(cik)?.let { u -> { uri.openUri(u) } },
        )
        if (a.neugefasst) Text(
            Basis0712Texte.t("abw.neu"), style = MaterialTheme.typography.labelSmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
        )
    }
}

// Loading path of the marks; the screenshot tests set a substitute without network
internal var abweichungLader: suspend (app.tryfolio.AppState, String) -> app.tryfolio.AbweichungsMarken? = { s, sym -> s.sourceDeviation(sym) }
