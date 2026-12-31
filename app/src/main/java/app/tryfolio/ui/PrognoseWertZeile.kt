package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.i18n.Nachrichten0812Texte
import app.tryfolio.market.Prognose
import app.tryfolio.predictionsForStock

// A row on the security page below the events: there are prediction markets on this security. A tap opens the
// prediction sheet with the list. Without hits or without a response nothing is shown.
@Composable
internal fun PredictionAssetRow(state: AppState, symbol: String, onOpenRoute: (String) -> Unit) {
    var liste by remember(symbol) { mutableStateOf<List<Prognose.Ereignis>?>(null) }
    LaunchedEffect(symbol) { liste = runCatching { state.predictionsForStock(symbol) }.getOrDefault(emptyList()) }
    val l = liste ?: return
    if (l.isEmpty()) return
    NavRow(Nachrichten0812Texte.t("pw.zeile"), Nachrichten0812Texte.t(if (l.size == 1) "pw.zeile.eins" else "pw.zeile.viele", l.size.toString())) {
        onOpenRoute(PmRouten.valueFor(symbol))
    }
}
