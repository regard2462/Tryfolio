package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.PraemieNachSeite
import app.tryfolio.i18n.Praemie081Texte as T
import app.tryfolio.i18n.Widerspruch081Texte

// „Prämie nach Seite“ (premium by side) section in the options card: bought calls against bought puts as bars with amounts (that is
// the statement with direction). Sold calls and puts are shown separately and in a neutral color, side unclear likewise. There is
// no net value across all four items.
@Composable
internal fun PremiumSideBlock(kontrakte: List<Optionsanalyse.Kontrakt>) {
    val e = remember(kontrakte) { PraemieNachSeite.calculate(kontrakte) }
    if (e.gesamt <= 0) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(T.t("titel"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        if (e.stand > 0) Text(T.t("stand", Fmt.dayMonth(e.stand)), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
    }
    if (!e.genug) {
        Text(Widerspruch081Texte.t("o.zuWenig"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        return
    }
    // Main row: bought calls against bought puts
    val calls = e.anteilCalls
    if (calls == null) {
        Text(T.t("keine.kaeufe"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    } else {
        val c = calls.toFloat().coerceIn(0f, 1f)
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                // Both columns equally wide, the label wraps (before, the right one covered the left one)
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(T.t("calls.gekauft"), style = MaterialTheme.typography.labelMedium, color = signal.up, maxLines = 1, softWrap = false)
                    Text(Fmt.compactDollar(e.callsGekauft), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
                Column(Modifier.weight(1f).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                    Text(T.t("puts.gekauft"), style = MaterialTheme.typography.labelMedium, color = signal.down, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, softWrap = false)
                    Text(Fmt.compactDollar(e.putsGekauft), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
            Row(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))) {
                if (c > 0f) Box(Modifier.weight(c).fillMaxHeight().background(signal.up))
                if (c < 1f) Box(Modifier.weight(1f - c).fillMaxHeight().background(signal.down))
            }
        }
    }
    // Sold side and unclear side: without direction, without a direction color
    val verkauft = e.callsVerkauft > 0 || e.putsVerkauft > 0
    if (e.callsVerkauft > 0) KeyValueRow(T.t("calls.verkauft"), Fmt.compactDollar(e.callsVerkauft))
    if (e.putsVerkauft > 0) KeyValueRow(T.t("puts.verkauft"), Fmt.compactDollar(e.putsVerkauft))
    if (verkauft) Text(T.t("verkauf.hinweis"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
    if (e.unklar > 0) {
        KeyValueRow(T.t("unklar"), Fmt.compactDollar(e.unklar))
        e.anteilEinordenbar?.let { Text(T.t("anteil", Fmt.pct(it * 100, 0)), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp)) }
    }
    Text(T.t("schaetzung") + " " + T.t(if (app.tryfolio.engine.Quellenwahl.isMainSourceOff()) "quelleNasdaq" else "quelle"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
}
