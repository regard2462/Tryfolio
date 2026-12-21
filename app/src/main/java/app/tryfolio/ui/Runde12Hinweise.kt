package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.engine.Runde12
import app.tryfolio.i18n.Runde12Texte
import app.tryfolio.i18n.Runde15Texte
import app.tryfolio.i18n.S
import kotlinx.coroutines.delay

// Components for displays without prices: clock for the trading rule, reason for a block, hint with a jump to the data sources,
// loading deadline instead of an endless loading indicator.

// The page's clock for the trading rule: a price of this session ages, even if nothing redraws.
@Composable
fun rememberHandelJetzt(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) { delay(5_000L); value = System.currentTimeMillis() }
}

// Reason why trading is not possible: no network, Yahoo turned off or simply no current price.
// stand: the date of a cached price; it is already below the price and does not appear here again.
@Composable
@Suppress("UNUSED_PARAMETER")
fun handelSperreText(stand: String?, ohneVerbindung: Boolean): String {
    val ausWahl by Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    val grund = Runde12.grund(ohneVerbindung, Quellenwahl.hauptquelleAus())
    val basis = Runde12Texte.t(
        when (grund) { Runde12.Grund.NETZ -> "han.netz"; Runde12.Grund.QUELLE_AUS -> "han.aus"; Runde12.Grund.UNBEKANNT -> "han.ohne" },
        Runde12Texte.quelleName(Quellenrang.Q.YAHOO),
    )
    return basis
}

// Loading indicator with a deadline: true if laedt has lasted longer than the deadline. Then the reason is shown.
@Composable
fun rememberLadeFrist(laedt: Boolean, schluessel: Any? = null): Boolean {
    var abgelaufen by remember(schluessel) { mutableStateOf(false) }
    LaunchedEffect(laedt, schluessel) {
        if (laedt) { delay(Runde12.LADEFRIST_MS); abgelaufen = true } else abgelaufen = false
    }
    return abgelaufen && laedt
}

// Empty list of prices: states the reason (network, disabled main source or pause of the source), with a jump to the data sources
// if Yahoo is disabled and with "Erneut versuchen" (try again) if the place can do that.
@Composable
fun KeineKurseHinweis(state: AppState, oeffnen: (String) -> Unit, standardText: String, modifier: Modifier = Modifier, erneut: (() -> Unit)? = null) {
    val ausWahl by Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    val grund = Runde12.grund(state.market.ohneVerbindung(), Quellenwahl.hauptquelleAus())
    Column(modifier) {
        when (grund) {
            Runde12.Grund.NETZ -> Text(Runde12Texte.t("leer.netz"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Runde12.Grund.QUELLE_AUS -> QuellenAusHinweis(listOf(Quellenrang.Q.YAHOO), oeffnen)
            Runde12.Grund.UNBEKANNT -> Text(if (quelleKurzPausiert()) app.tryfolio.i18n.MarktDaten0812Texte.t("fe.pausiert") else standardText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (erneut != null) Text(
            S.erneutVersuchen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.textKlick(0.dp) { erneut() }.padding(vertical = 6.dp),
        )
    }
}

// Metrics of a security are missing (no profile loaded): after the loading deadline it says why, instead of dashes without a word.
@Composable
fun KennzahlenFehlenHinweis(state: AppState, geladen: Boolean, schluessel: Any?, oeffnen: (String) -> Unit) {
    val frist = rememberLadeFrist(!geladen, schluessel)
    if (!frist) return
    KeineKurseHinweis(state, oeffnen, Runde12Texte.t("kz.fehlen"), Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
}

// Metrics from fallback sources because the main source is disabled: one sentence and the way to the data sources.
@Composable
fun KennzahlenLueckeHinweis(oeffnen: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 0.dp)) {
        Text(
            Runde15Texte.t("kz.luecke"), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        QuellenAusHinweis(listOf(Quellenrang.Q.YAHOO), oeffnen)
    }
}
