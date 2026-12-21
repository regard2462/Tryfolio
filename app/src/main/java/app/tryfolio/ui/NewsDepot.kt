package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.AnalystenStufen
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import kotlinx.coroutines.delay

// New upgrades and downgrades of the last seven days for securities in the portfolio, at the top of the news page's „Depot“ (portfolio) tab.
// Ratings as in the „Stufen“ (ratings) tool (same cache); without matches nothing appears.
@Composable
internal fun PortfolioTiers(state: AppState, symbole: List<String>, onOpen: (String) -> Unit) {
    var eintraege by remember(symbole) { mutableStateOf<List<AnalystenStufen.Eintrag>>(emptyList()) }
    LaunchedEffect(symbole) {
        eintraege = emptyList()
        for (s in symbole) {
            val jetzt = System.currentTimeMillis()
            val urteile = StufenUrteile.karte[s]?.takeIf { jetzt - it.first < StufenUrteile.FRIST_MS }?.second ?: run {
                delay(300)
                runCatching { state.market.analystSituation(s) }.getOrNull()?.urteile?.also { StufenUrteile.karte[s] = System.currentTimeMillis() to it }
            }
            if (urteile != null) eintraege = AnalystenStufen.putInOrder(eintraege + AnalystenStufen.newEntries(s, urteile, System.currentTimeMillis()))
        }
    }
    if (eintraege.isEmpty()) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    fun note(g: String) = Analystenbilanz.levelOf(g)?.let { S.anLevel(it) } ?: g.ifBlank { "–" }
    // More than three ratings: collapsed to one row with the number of upgrades and downgrades
    val hoch = eintraege.count { it.richtung > 0 }
    val ab = eintraege.count { it.richtung < 0 }
    val kern = KernZeile(listOf(KernTeil(hoch.toString(), if (hoch > 0) 1.0 else 0.0), KernTeil(ab.toString(), if (ab > 0) -1.0 else 0.0)))
    var alle by remember { mutableStateOf(false) }
    KeySection(S.newsDepotStufen, kern, null, "depot-stufen", gross = false, lohnt = eintraege.size > 3) {
        (if (alle) eintraege else eintraege.take(15)).forEachIndexed { i, e ->
            if (i > 0) SeparatorLine()
            val farbe = if (e.richtung > 0) signal.up else signal.down
            Column(Modifier.fillMaxWidth().clickable { onOpen(e.symbol) }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChangeValue(e.richtung.toDouble(), Symbols.find(e.symbol)?.name ?: e.symbol, Modifier.weight(1f), nullAusText = false)
                    Text(
                        when (e.aktion) { "up" -> S.anHochgestuft; "down" -> S.anAbgestuft; else -> S.stErst },
                        style = MaterialTheme.typography.labelSmall, color = farbe, maxLines = 1, softWrap = false,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.haus, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
                    Text(Fmt.date(e.zeit), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 12.dp))
                }
                val stufen = if (e.von.isBlank() || e.aktion == "init") note(e.nach) else S.st("an.wechsel", listOf(note(e.von), note(e.nach)))
                Text(stufen, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (eintraege.size > 15) ListArrow(alle, label = if (alle) S.less else "${S.more} (${eintraege.size - 15})") { alle = !alle }
        DotSeparatedText(
            app.tryfolio.engine.AnalystenNennung.zeile(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, 0, false, 0L) { Fmt.date(it) },
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        DisclosureRow(0L)
        SeparatorLine()
    }
}
