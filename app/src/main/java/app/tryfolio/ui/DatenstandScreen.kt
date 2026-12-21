package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Datenstand
import app.tryfolio.engine.Datenstand13f
import app.tryfolio.i18n.DatenstandTexte
import app.tryfolio.market.Daten
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val DATENSTAND = "datenstand"

// Data status (profile, advanced): per group of maintained data the state as a date, the origin (bundled, self-fetched)
// and the last check time, plus the button to check now.
@Composable
fun DataStatusScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberScrollState()
    val scope = rememberCoroutineScope()
    val pflege by state.pflege13f.collectAsStateWithLifecycle()
    val investoren by state.investorenFluss.collectAsStateWithLifecycle()
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    var prueft by remember { mutableStateOf(false) }
    var jetzt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        runCatching { state.secWithoutNetwork() }
        while (true) { delay(60_000); jetzt = System.currentTimeMillis() }
    }
    val zeilen by produceState(emptyList<Datenstand.Zeile>(), pflege, investoren) {
        value = withContext(Dispatchers.Default) { Datenstand.linesFor(Daten.listedFiles(), state.selfFetchedDataDates()) }
    }
    val geprueft = state.dataDatesChecked()
    val ohneKontakt = SecInsider.identifierOf(einstellungen.secKontakt) == null
    val faellig = remember(jetzt) { Datenstand13f.dueReferenceDate(jetzt) }
    val mitQuartal = investoren.count { !Datenstand13f.isOutdated(it.aktuell?.stichtag, faellig) }
    val quartal = "Q" + ((faellig.monthValue - 1) / 3 + 1) + " " + faellig.year

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
        ScreenHeader(DatenstandTexte.t("titel"), null, onBack)
        // What state and origin mean is behind the info icon
        NoteInfo(DatenstandTexte.t("info"), DatenstandTexte.t("info.kurz"))
        zeilen.forEachIndexed { zi, z ->
            val pruefZeit = geprueft[z.gruppe] ?: 0L
            val hint = DatenstandTexte.t("h." + z.herkunft.name) +
                if (pruefZeit > 0) ", " + DatenstandTexte.t("geprueft", Fmt.relative(pruefZeit, jetzt))
                else if (z.herkunft == Datenstand.Herkunft.MITGELIEFERT) "" else ", " + DatenstandTexte.t("nie")
            WithDivider(zi > 0) {
                Column {
                    KeyValueRow(DatenstandTexte.t("g." + z.gruppe.schluessel), if (z.stand.isNotEmpty()) DatenstandTexte.t("stand", Fmt.date(isoDayToMillis(z.stand))) else "–", hint = hint)
                    if (z.gruppe == Datenstand.Gruppe.INVESTOREN && investoren.isNotEmpty()) ExtraLine(
                        DatenstandTexte.t("inv.deckung", mitQuartal.toString(), investoren.size.toString(), quartal),
                        if (mitQuartal < investoren.size) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if ((z.gruppe == Datenstand.Gruppe.INVESTOREN || z.gruppe == Datenstand.Gruppe.INSIDER) && ohneKontakt) ExtraLine(
                        DatenstandTexte.t("kontakt"), MaterialTheme.colorScheme.onSurfaceVariant, onClick = { oeffnen("zugaenge") },
                    )
                }
            }
        }
        // [0.90] Yahoo fields that arrived empty even with a fallback (revenue, EBITDA): one row, only if there are any
        val luecken = remember(jetzt) { app.tryfolio.engine.YahooLuecken.stateOf() }
        if (luecken.isNotEmpty()) ExtraLine(
            DatenstandTexte.t("yahoo.luecke", luecken.joinToString(", ") { it.first + " (" + it.second + ")" }), LocalSignal.current.warn,
        )
        Column(Modifier.padding(horizontal = 8.dp)) {
            ActionLine(if (prueft || pflege.laeuft) DatenstandTexte.t("prueft") else DatenstandTexte.t("pruefen")) {
                if (prueft) return@ActionLine
                prueft = true
                scope.launch {
                    runCatching { state.maintainData(erzwingen = true) }
                    prueft = false
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun ExtraLine(text: String, farbe: androidx.compose.ui.graphics.Color, onClick: (() -> Unit)? = null) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = farbe,
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

// JJJJ-MM-TT (YYYY-MM-DD) as milliseconds (UTC) for Fmt.date; 0 for an unreadable date.
private fun isoDayToMillis(iso: String): Long =
    runCatching { java.time.LocalDate.parse(iso).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)
