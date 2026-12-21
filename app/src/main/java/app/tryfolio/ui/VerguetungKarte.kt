package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Verguetung
import app.tryfolio.market.VerguetungAbruf

// On the page of a US stock (0.77), at the insiders: compensation of the chief executive according to the proxy filing. First the
// number of the last year and what was actually paid out, below it the average of the other executives and
// the history of the last years with the stock's return in the same year. It is only fetched with a contact address under
// Zugaenge (access), once per page and only when there is data (at most four small queries).
@Composable
internal fun CompensationCard(state: AppState, symbol: String, merker: SeitenMerker? = null) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var ergebnis by remembered<Verguetung.Ergebnis?>(merker, "vg/$symbol") { null }
    var geladen by remembered(merker, "vg/$symbol/geladen") { false }
    LaunchedEffect(symbol, settings.secKontakt) {
        if (geladen) return@LaunchedEffect
        val kennung = SecInsider.identifierOf(settings.secKontakt) ?: return@LaunchedEffect
        val cik = runCatching { state.ipoCik(symbol) }.getOrNull() ?: return@LaunchedEffect
        val e = runCatching { VerguetungAbruf.loadFrom(cik, kennung) }.getOrNull()
        if (e != null) ergebnis = e
        geladen = true
    }
    val modell = remember(ergebnis) { ergebnis?.let { compensationListModel(it) } }
    ModelOutput(merker, "vg", modell)
}

internal fun LazyListScope.compensationSection(merker: SeitenMerker) {
    listSection(merker, "vg")
}

private fun dollar(v: Double) = Fmt.textWithSymbol(Fmt.compact(v), "$")

// Short form for the column labels: 74,6 Mio / 1,2 Mrd
private fun shortForm(v: Double): String = when {
    v >= 1e9 -> S.vgBillions(Fmt.num(v / 1e9, 1))
    v >= 1e6 -> S.vgMillions(Fmt.num(v / 1e6, 1))
    else -> S.vgThousands(Fmt.num(v / 1e3, 0))
}

internal fun compensationListModel(e: Verguetung.Ergebnis): ListenModell {
    val j = e.aktuell
    val zeilen = ArrayList<ZeilenDaten>()
    j.ceo?.let { c -> zeilen.add(ZeilenDaten("ceo") { KeyValueRow(S.vgCeo(j.jahr), dollar(c)) }) }
    j.zugeflossen?.let { z -> zeilen.add(ZeilenDaten("zugeflossen") { KeyValueRow(S.vgZugeflossen, dollar(z)) }) }
    j.uebrige?.let { u -> zeilen.add(ZeilenDaten("uebrige") { KeyValueRow(S.vgOthers(j.jahr), dollar(u)) }) }
    val verlauf = e.jahre.filter { it.ceo != null }
    if (verlauf.size >= 2) zeilen.add(ZeilenDaten("verlauf") { CompensationDiagram(verlauf) })
    return ListenModell(titel = S.vgTitel, gross = true, kern = null, zeilen = zeilen, immerOffen = true, info = S.vgInfo)
}

// Columns: compensation per fiscal year, value at the top of the column, below it the year and the stock's return in that
// year with a direction triangle.
@Composable
private fun CompensationDiagram(jahre: List<Verguetung.Jahr>) {
    val hoechste = remember(jahre) { jahre.maxOf { it.ceo ?: 0.0 }.coerceAtLeast(1.0) }
    val hatRendite = remember(jahre) { jahre.any { it.rendite != null } }
    val farbe = MaterialTheme.colorScheme.primary
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        // If all labels fit side by side (measured), they are on every column, otherwise only on the first and last
        val messer = rememberTextMeasurer()
        val dichte = LocalDensity.current
        val klein = MaterialTheme.typography.labelSmall
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spalte = with(dichte) { ((maxWidth - 6.dp * (jahre.size - 1)) / jahre.size).toPx() }
        val alleBeschriftet = jahre.all { messer.measure(shortForm(it.ceo ?: 0.0), klein).size.width <= spalte }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            jahre.forEachIndexed { i, j ->
                val anteil = ((j.ceo ?: 0.0) / hoechste).toFloat().coerceIn(0.02f, 1f)
                Column(Modifier.weight(1f).height(110.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    if (alleBeschriftet || i == 0 || i == jahre.size - 1) {
                        Text(shortForm(j.ceo ?: 0.0), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, modifier = Modifier.wrapContentWidth(unbounded = true))
                    }
                    Spacer(Modifier.height(3.dp))
                    Canvas(Modifier.fillMaxWidth().height(72.dp * anteil)) {
                        drawRoundRect(farbe, topLeft = Offset(size.width * 0.18f, 0f), size = Size(size.width * 0.64f, size.height), cornerRadius = CornerRadius(3.dp.toPx()))
                    }
                }
            }
        }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            jahre.forEach { j ->
                Text(j.jahr.toString(), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        if (hatRendite) {
            Text(S.vgRendite, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                jahre.forEach { j ->
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
                        val r = j.rendite
                        if (r == null) Text("–", style = MaterialTheme.typography.labelSmall, color = grau)
                        else ChangeValue(r, Fmt.signedPct(r, 0), style = MaterialTheme.typography.labelSmall, triangleWidth = 7.dp)
                    }
                }
            }
        }
    }
}
