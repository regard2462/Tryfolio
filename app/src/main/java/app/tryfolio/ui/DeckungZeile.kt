package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.SegmentQualitaet
import app.tryfolio.i18n.Qualitaet083Texte

// [0.83] Deckung von Dividende und Rueckkaeufen durch den Free Cashflow, eine Zeile im Dividenden-Abschnitt der Finanzen.
// Wert: Quote der Jahre zusammen und Stufe (feste Grenzen, SegmentQualitaet.stufe), darunter der Hinweis "keine Anlageberatung".
// Ein Tipp zeigt die Jahre mit Betraegen und die Erklaerung.
@Composable
internal fun DeckungZeile(d: SegmentQualitaet.Deckung, umr: SeitenWaehrung, ccy: String, schluessel: String) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var offen by rememberSaveable(schluessel, "dk083") { mutableStateOf(false) }
    fun t(key: String, vararg w: String) = Qualitaet083Texte.t(key, *w)
    fun farbe(s: SegmentQualitaet.Stufe) = when (s) {
        SegmentQualitaet.Stufe.GUT -> signal.up
        SegmentQualitaet.Stufe.KNAPP -> signal.warn
        SegmentQualitaet.Stufe.NICHT -> signal.down
    }
    val stufe = t("dk.stufe." + d.stufe.name)
    val wert = d.quote?.let { t("dk.wert", Fmt.pct(it * 100, 0), stufe) } ?: t("dk.fcfNegativ")
    Column {
        KeyValueRow(t("dk.label"), wert, valueColor = farbe(d.stufe), onClick = { offen = !offen }, hint = t("dk.hint"))
        if (offen) {
            Text(
                t("dk.jahre", d.jahre.size.toString(), d.jahre.last().ende.take(4)), style = MaterialTheme.typography.bodySmall, color = grau,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
            d.jahre.reversed().forEach { j ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp)) {
                    Row {
                        Text(j.ende.take(4), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text(
                            j.quote?.let { Fmt.pct(it * 100, 0) } ?: "–", style = MaterialTheme.typography.bodySmall, color = farbe(j.stufe),
                            textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(56.dp),
                        )
                    }
                    val k = { v: Double -> umr.kompakt(v, ccy) }
                    Text(
                        if (j.rueckkauf > 0.0) t("dk.detail", k(j.dividenden), k(j.rueckkauf), k(j.fcf)) else t("dk.detailOhneRueckkauf", k(j.dividenden), k(j.fcf)),
                        style = MaterialTheme.typography.labelSmall, color = grau,
                    )
                }
            }
            Text(t("dk.info"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
    }
}
