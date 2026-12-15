package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.YahooStrom0812Texte
import app.tryfolio.market.YahooStrom
import kotlinx.coroutines.launch

// Schalter für den Yahoo-Livestrom (ab Werk aus), steht in den Datenquellen unter den Quellen. Hinweis ganz lesbar in der Zeile.
@Composable
internal fun YahooStromSchalter(state: AppState) {
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    ToggleRow(
        YahooStrom0812Texte.t("ys.titel"), einstellungen.yahooStrom,
        hint = YahooStrom0812Texte.t("ys.hinweis", YahooStrom.MAX_SYMBOLE.toString()),
    ) { an -> scope.launch { state.settings.update { it.copy(yahooStrom = an) } } }
}
