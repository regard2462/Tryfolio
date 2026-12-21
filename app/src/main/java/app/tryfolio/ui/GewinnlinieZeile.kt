package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.Gewinnlinie
import app.tryfolio.engine.Historie078
import app.tryfolio.i18n.ChartZusatzTexte
import app.tryfolio.market.Historie078Abruf
import app.tryfolio.market.SecInsider
import app.tryfolio.ui.umbruch.Text

// Earnings line in the price chart (computation in engine/Gewinnlinie.kt): data from the app's fundamentals, the same
// reference dates as for the valuation against own history.

// EPS per reference date in the currency of the candles and median of the own P/E. Without data the reason is in the result.
internal suspend fun loadEarningsLineData(state: AppState, symbol: String, kontakt: String): Gewinnlinie.Daten {
    val quote = state.quotes.value[symbol] ?: return Gewinnlinie.emptyOne(Gewinnlinie.Grund.KEINE_DATEN)
    val profil = runCatching { state.profileFor(symbol) }.getOrNull()
    val handel = quote.nativeCurrency
    val bericht = profil?.financialCurrency.orEmpty()
    val faktor = Historie078.currencyFactor(handel, bericht)
    val euroJeEinheit = ExchangeRates.rate(handel, state.market.fxKurse.value)?.let { 1.0 / it }
    val quellen = ArrayList<List<Historie078.Basis>>()
    Historie078Abruf.basesFromYahoo(symbol)?.let { quellen += it }
    // US companies in dollars: the SEC series reach further back
    val kennung = SecInsider.identifierOf(kontakt)
    if (kennung != null && handel == "USD" && (bericht.isBlank() || bericht == "USD") && !symbol.contains('.')) {
        val splits = runCatching { state.market.splits(symbol) }.getOrNull().orEmpty()
        Historie078Abruf.secSeries(symbol, kennung, splits)?.let { quellen += it.basen }
    }
    val basen = quellen.maxByOrNull { q -> q.count { it.eps != null } }.orEmpty()
    val kurse = runCatching { state.totalReturnHistory(symbol) }.getOrDefault(emptyList())
    return Gewinnlinie.daten(basen, kurse, faktor, euroJeEinheit)
}

// Line below the indicators in the price chart: switch, with the line on the choice of P/E. Without data greyed out with reason.
@Composable
internal fun EarningsLineRow(modus: Gewinnlinie.Modus?, daten: Gewinnlinie.Daten?, onWahl: (Gewinnlinie.Modus?) -> Unit) {
    val ok = daten != null && daten.verfuegbar
    val unter = when {
        daten == null -> ChartZusatzTexte.t("gl.laedt")
        daten.verfuegbar -> ChartZusatzTexte.t("gl.info")
        else -> ChartZusatzTexte.t(
            when (daten.grund) {
                Gewinnlinie.Grund.VERLUST -> "gl.grund.verlust"
                Gewinnlinie.Grund.WAEHRUNG -> "gl.grund.waehrung"
                else -> "gl.grund.keine"
            },
        )
    }
    val name = ChartZusatzTexte.t("gl.name")
    val an = ok && modus != null
    val umschalten = { onWahl(if (an) null else Gewinnlinie.Modus.FEST) }
    Column(Modifier.fillMaxWidth().alpha(if (ok) 1f else 0.5f)) {
        Row(
            Modifier.fillMaxWidth().then(if (ok) Modifier.clickable { umschalten() } else Modifier).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = an, onCheckedChange = { umschalten() }, enabled = ok, modifier = Modifier.tradeDescription(name))
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(name, style = MaterialTheme.typography.bodyMedium)
                Text(unter, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (an && daten != null) {
            ChipFlow(Modifier.padding(start = 40.dp), vertical = 2.dp) {
                Chip(ChartZusatzTexte.t("gl.fest", Fmt.num(Gewinnlinie.KGV_FEST, 0)), modus == Gewinnlinie.Modus.FEST) { onWahl(Gewinnlinie.Modus.FEST) }
                val median = daten.medianKgv
                if (median != null) Chip(ChartZusatzTexte.t("gl.median") + " " + Fmt.num(median, 1), modus == Gewinnlinie.Modus.MEDIAN) { onWahl(Gewinnlinie.Modus.MEDIAN) }
            }
            if (daten.medianKgv == null) Text(
                ChartZusatzTexte.t("gl.keinMedian"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 52.dp, end = 12.dp, bottom = 4.dp),
            )
        }
    }
}
