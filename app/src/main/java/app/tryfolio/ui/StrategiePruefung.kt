package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.engine.StrategieLabor
import app.tryfolio.engine.Ueberanpassung
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// Strategy test 0.78: probability of overfitting, test of the best of many variants and minimum run length.

private class Schluessel(val k: List<Candle>, val ab: Int, val kosten: StrategieLabor.Kosten, val familie: StrategieLabor.Familie) {
    fun isSameAs(o: Schluessel) = k === o.k && ab == o.ab && kosten == o.kosten && familie == o.familie
}

// Most recently computed checks, so that swiping between families does not recompute. Used only in the UI thread.
private val pruefSpeicher = ArrayList<Pair<Schluessel, Ueberanpassung.Pruefung?>>()

private fun storedValue(s: Schluessel): Pair<Schluessel, Ueberanpassung.Pruefung?>? = pruefSpeicher.firstOrNull { it.first.isSameAs(s) }

private fun rememberIt(s: Schluessel, p: Ueberanpassung.Pruefung?) {
    pruefSpeicher.removeAll { it.first.isSameAs(s) }
    pruefSpeicher.add(0, s to p)
    while (pruefSpeicher.size > 8) pruefSpeicher.removeAt(pruefSpeicher.size - 1)
}

// Core line overfitting and sentence on the test of the best variant, each with an explanation on tap. Computation only happens
// once the random test's page has its result.
@Composable
internal fun OverfittingRows(k: List<Candle>, ab: Int, kosten: StrategieLabor.Kosten, familie: StrategieLabor.Familie) {
    val signal = LocalSignal.current
    val ergebnis by produceState<Pair<Boolean, Ueberanpassung.Pruefung?>>(false to null, k, ab, kosten, familie) {
        val s = Schluessel(k, ab, kosten, familie)
        val alt = storedValue(s)
        if (alt != null) { value = true to alt.second; return@produceState }
        value = false to null
        // Wait briefly: quick swiping does not start a computation
        delay(300)
        val p = withContext(Dispatchers.Default) { Ueberanpassung.verify(k, ab, kosten, familie) { ensureActive() } }
        rememberIt(s, p)
        value = true to p
    }
    val (fertig, p) = ergebnis
    if (!fertig || p == null) return
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    p.pbo?.let { b ->
        val stufe = Ueberanpassung.levelOf(b.wahrscheinlichkeit)
        KeyValueRow(
            S.st("pbo.zeile"), Fmt.pct(b.wahrscheinlichkeit * 100, 0),
            valueColor = when (stufe) {
                Ueberanpassung.Stufe.GERING -> signal.up
                Ueberanpassung.Stufe.HOCH -> signal.down
                Ueberanpassung.Stufe.ERHEBLICH -> null
            },
            onClick = { info = S.st("pbo.zeile") to S.st("pbo.text", listOf(b.bloecke.toString(), Fmt.num(b.kombinationen.toDouble(), 0))) },
            hint = S.st("pbo." + stufe.name),
        )
    }
    p.spa?.let { s ->
        val wert = if (s.p < 0.01) "< " + Fmt.num(0.01, 2) else "= " + Fmt.num(s.p, 2)
        val vorn = s.p < Ueberanpassung.SPA_GRENZE
        Text(
            S.st(if (vorn) "spa.ja" else "spa.nein", listOf(Fmt.num(s.varianten.toDouble(), 0), wert)),
            style = MaterialTheme.typography.bodyMedium,
            color = if (vorn) signal.up else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
                .clickable { info = S.st("spa.titel") to S.st("spa.text", listOf(Fmt.num(s.ziehungen.toDouble(), 0), Ueberanpassung.SPA_BLOCK.toString())) }
                .padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
}

// Sentence on the minimum run length of a rule; a tap explains it.
@Composable
internal fun MinimumDurationRow(e: StrategieLabor.Ergebnis) {
    val signal = LocalSignal.current
    val l = remember(e) { Ueberanpassung.durationOf(e) } ?: return
    var info by rememberSheetOpen("StrategiePruefung:info#1")
    val vorhanden = Fmt.num(l.vorhandenJahre, 1)
    val noetig = l.noetigJahre
    val satz = when {
        noetig == null -> S.st("mt.keine", listOf(vorhanden))
        noetig > 100 -> S.st("mt.viel", listOf(vorhanden))
        else -> S.st("mt.satz", listOf(Fmt.num(noetig, 1), vorhanden))
    }
    Text(
        satz, style = MaterialTheme.typography.bodyMedium,
        color = if (noetig != null && noetig <= l.vorhandenJahre) signal.up else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp, vertical = 8.dp),
    )
    if (info) MarketInfoSheet(S.st("mt.titel"), S.st("mt.text", listOf(Fmt.num(l.sharpeJahr, 2)))) { info = false }
}

// Papers behind the checks of the strategy test, at the end of the sheet.
@Composable
internal fun StrategySources() {
    SourcesAppendix(
        listOf(
            QuelleLink("Bailey, Borwein, López de Prado, Zhu (2017): The Probability of Backtest Overfitting", "https://papers.ssrn.com/sol3/papers.cfm?abstract_id=2326253"),
            QuelleLink("Bailey, López de Prado (2012): The Sharpe Ratio Efficient Frontier", "https://papers.ssrn.com/sol3/papers.cfm?abstract_id=1821643"),
            QuelleLink("Bailey, López de Prado (2014): The Deflated Sharpe Ratio", "https://papers.ssrn.com/sol3/papers.cfm?abstract_id=2460551"),
            QuelleLink("Hansen (2005): A Test for Superior Predictive Ability", "https://doi.org/10.1198/073500105000000063"),
            QuelleLink("Politis, Romano (1994): The Stationary Bootstrap", "https://doi.org/10.1080/01621459.1994.10476870"),
        ),
        Modifier.padding(top = 16.dp),
    )
}
