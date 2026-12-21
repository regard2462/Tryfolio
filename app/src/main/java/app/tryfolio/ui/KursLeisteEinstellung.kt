package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Settings
import app.tryfolio.engine.KursLeiste
import app.tryfolio.engine.KursLeisteHaken
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Funktionen0812Texte
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.Plattform
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// Prices in the notification bar (0.88, Android only): a switch (off by default) and the choice of up to three securities from portfolio and
// watchlist. On desktop and iOS the row is not there (KursLeisteHaken.verfuegbar). The notification permission
// is requested on switching on; if it is missing, a row leads to the system settings.
@Composable
internal fun PriceBarSection(state: AppState, settings: Settings, scope: CoroutineScope) {
    if (!KursLeisteHaken.verfuegbar) return
    val titel = Funktionen0812Texte.t("kurs.titel")
    var offen by rememberSaveable { mutableStateOf(false) }
    var abgelehnt by remember { mutableStateOf(false) }
    val konto by state.account.collectAsStateWithLifecycle()
    val auswahl = remember(settings.kursLeisteWerte) { KursLeiste.readFrom(settings.kursLeisteWerte) }
    // Candidates: securities in the portfolio, then the watchlist; name as in the list
    val kandidaten = remember(konto.positions, konto.watchlist) {
        val depot = konto.positions.filter { !it.isDerivative && it.qty > 0 }.map { it.symbol to it.name }
        val merk = konto.watchlist.map { it to (Symbols.find(it)?.name ?: it) }
        (depot + merk).distinctBy { it.first }
    }
    fun enablePriceBar() {
        val werte = if (auswahl.isEmpty()) KursLeiste.writeOut(kandidaten.map { it.first }.take(KursLeiste.MAX)) else settings.kursLeisteWerte
        scope.launch { state.settings.update { it.copy(kursLeisteAn = true, kursLeisteWerte = werte) } }
        offen = true
    }
    val an = settings.kursLeisteAn
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = if (offen) S.less else S.more) { offen = !offen },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpandArrow(offen)
            Spacer(Modifier.width(10.dp))
            Text(titel, style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = an,
            modifier = Modifier.tradeDescription(titel),
            onCheckedChange = { v ->
                when {
                    !v -> { abgelehnt = false; scope.launch { state.settings.update { it.copy(kursLeisteAn = false) } } }
                    KursLeisteHaken.erlaubt() -> { abgelehnt = false; enablePriceBar() }
                    else -> KursLeisteHaken.anfragen { ok -> if (ok) { abgelehnt = false; enablePriceBar() } else abgelehnt = true }
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
    if (!offen) return
    val gesperrt = abgelehnt || (an && !KursLeisteHaken.erlaubt())
    Column(Modifier.fillMaxWidth()) {
        ExpandableText(Funktionen0812Texte.t("kurs.hinweis"), Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        if (gesperrt) {
            Text(
                Funktionen0812Texte.t("kurs.erlaubnis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            NavRow(Funktionen0812Texte.t("kurs.einstellungen")) { Plattform.openAppSettings() }
        }
        if (an) {
            PriceBarTimeUi(state)
            Text(
                Funktionen0812Texte.t("kurs.wahl"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            if (kandidaten.isEmpty()) Text(
                Funktionen0812Texte.t("kurs.leer"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            ) else ChipFlow {
                kandidaten.forEach { (symbol, name) ->
                    Chip(abbreviatedName(symbol, name), active = symbol in auswahl) {
                        val neu = KursLeiste.writeOut(KursLeiste.toggleIt(auswahl, symbol))
                        scope.launch { state.settings.update { it.copy(kursLeisteWerte = neu) } }
                    }
                }
            }
        }
    }
}
