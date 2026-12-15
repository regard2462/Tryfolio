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

// [0.86] Quelle und Art eines Werts aus den SEC-Daten, klein unter dem Erklaertext einer aufgeklappten Zeile: je Eingangsgroesse die
// Bezeichnung mit Art (verwaessert, US-GAAP oder IFRS) und darunter Formular, Periode und Einreichungstag als Zeile mit Link auf die
// Einreichung im EDGAR-Archiv. Zuletzt die Fassung, die gilt (zuerst oder zuletzt berichtet).

// rolle: Schluessel der Bezeichnung (Quelle086Texte q.rolle.*), art: Schluessel der Art (q.art.*) oder null.
internal class QuellEintrag(val rolle: String, val art: String?, val q: FaktQuelle)

@Composable
internal fun FaktQuellenBlock(
    eintraege: List<QuellEintrag>, cik: String, standard: Rechnungslegung.Standard, fassung: XbrlFassung.Regel?,
    modifier: Modifier = Modifier, zusatz: List<String> = emptyList(),
) {
    if (eintraege.isEmpty() && fassung == null && zusatz.isEmpty()) return
    val de = istDeutsch()
    val uri = appLinks()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val datum = { tag: Long -> Fmt.date(tag * 86_400_000L) }
    Column(modifier.fillMaxWidth()) {
        eintraege.distinctBy { it.rolle to it.q.accn to it.q.ende }.forEach { e ->
            Text(
                Quelle086Texte.kopf(de, e.rolle, e.art, standard), style = MaterialTheme.typography.labelSmall, color = grau,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp),
            )
            val adresse = e.q.adresse(cik)
            QuellenZeile(
                Quelle086Texte.einreichung(de, e.q, datum), modifier = Modifier.padding(top = 0.dp),
                onClick = adresse?.let { a -> { uri.openUri(a) } },
            )
        }
        zusatz.forEach { z -> Text(z, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp)) }
        if (fassung != null) Text(
            Quelle086Texte.t(XbrlFassung.textSchluessel(fassung)), style = MaterialTheme.typography.labelSmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 6.dp),
        )
    }
}
