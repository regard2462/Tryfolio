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
import app.tryfolio.prognoseFuerWert

// Eine Zeile auf der Wertpapierseite unter den Ereignissen: Es gibt Prognosemaerkte zu diesem Wert. Ein Tipp oeffnet das
// Prognoseblatt mit der Liste. Ohne Treffer oder ohne Antwort steht nichts da.
@Composable
internal fun PrognoseWertZeile(state: AppState, symbol: String, onOpenRoute: (String) -> Unit) {
    var liste by remember(symbol) { mutableStateOf<List<Prognose.Ereignis>?>(null) }
    LaunchedEffect(symbol) { liste = runCatching { state.prognoseFuerWert(symbol) }.getOrDefault(emptyList()) }
    val l = liste ?: return
    if (l.isEmpty()) return
    NavRow(Nachrichten0812Texte.t("pw.zeile"), Nachrichten0812Texte.t(if (l.size == 1) "pw.zeile.eins" else "pw.zeile.viele", l.size.toString())) {
        onOpenRoute(PmRouten.wert(symbol))
    }
}
