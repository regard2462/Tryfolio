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
import app.tryfolio.quellenAbweichung
import app.tryfolio.i18n.Basis0712Texte
import app.tryfolio.i18n.Quelle086Texte
import app.tryfolio.ui.umbruch.Text

// [0.88] Abweichungsmarke an einer Kennzahl der Finanzen: Weicht der Import mit eigenem Schluessel (FMP, EODHD) deutlich vom Wert der SEC
// ab (engine/QuellenAbweichung.kt), steht unter der Bezeichnung ein kleiner Punkt mit "SEC weicht ab". Ein Tipp auf die Zeile zeigt beide
// Werte mit Quelle: der Import mit Anbieter, die SEC mit Formular, Periode und Einreichung samt Link ins EDGAR-Archiv.

@Composable
internal fun AbweichungMarke(modifier: Modifier = Modifier) {
    val warn = LocalSignal.current.warn
    Row(modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(7.dp)) { drawCircle(warn) }
        Spacer(Modifier.width(5.dp))
        Text(Basis0712Texte.t("abw.marke"), style = MaterialTheme.typography.labelSmall, color = warn)
    }
}

// betrag: Zahl in der Waehrung der Seite (SeitenWaehrung.kompakt); Werte stehen je in einer Zeile mit der Bezeichnung links
@Composable
internal fun AbweichungDetail(a: QuellenAbweichung.Abweichung, cik: String, betrag: (Double) -> String, modifier: Modifier = Modifier) {
    val de = istDeutsch()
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
        QuellenZeile(
            Quelle086Texte.einreichung(de, a.q, datum), modifier = Modifier.padding(top = 2.dp),
            onClick = a.q.adresse(cik)?.let { u -> { uri.openUri(u) } },
        )
        if (a.neugefasst) Text(
            Basis0712Texte.t("abw.neu"), style = MaterialTheme.typography.labelSmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
        )
    }
}

// Ladeweg der Marken; die Bildtests setzen einen Ersatz ohne Netz
internal var abweichungLader: suspend (app.tryfolio.AppState, String) -> app.tryfolio.AbweichungsMarken? = { s, sym -> s.quellenAbweichung(sym) }
