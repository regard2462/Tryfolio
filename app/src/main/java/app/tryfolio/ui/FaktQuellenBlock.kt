package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.FaktQuelle
import app.tryfolio.engine.Rechnungslegung
import app.tryfolio.engine.XbrlFassung
import app.tryfolio.i18n.Quelle086Texte

// [0.86] Source and kind of a value from the SEC data, small below the explanatory text of an expanded line: for each input the
// label with kind (diluted, US-GAAP or IFRS) and below it form, period and filing date as a line with a link to the
// filing in the EDGAR archive. Last the version that applies (first or last reported).

// rolle: key of the label (Quelle086Texte q.rolle.*), art: key of the kind (q.art.*) or null.
internal class QuellEintrag(val rolle: String, val art: String?, val q: FaktQuelle)

@Composable
internal fun FactSourcesBlock(
    eintraege: List<QuellEintrag>, cik: String, standard: Rechnungslegung.Standard, fassung: XbrlFassung.Regel?,
    modifier: Modifier = Modifier, zusatz: List<String> = emptyList(),
) {
    if (eintraege.isEmpty() && fassung == null && zusatz.isEmpty()) return
    val de = isGermanUi()
    val uri = appLinks()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val datum = { tag: Long -> Fmt.date(tag * 86_400_000L) }
    Column(modifier.fillMaxWidth()) {
        eintraege.distinctBy { it.rolle to it.q.accn to it.q.ende }.forEach { e ->
            Text(
                Quelle086Texte.headerOf(de, e.rolle, e.art, standard), style = MaterialTheme.typography.labelSmall, color = grau,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp),
            )
            val adresse = e.q.addressFrom(cik)
            SourceLine(
                Quelle086Texte.filingSourceText(de, e.q, datum), modifier = Modifier.padding(top = 0.dp),
                onClick = adresse?.let { a -> { uri.openUri(a) } },
            )
        }
        zusatz.forEach { z -> Text(z, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp)) }
        if (fassung != null) Text(
            Quelle086Texte.t(XbrlFassung.ruleTextKey(fassung)), style = MaterialTheme.typography.labelSmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 6.dp),
        )
    }
}
