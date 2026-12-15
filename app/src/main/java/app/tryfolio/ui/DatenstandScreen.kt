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

// Datenstand (Profil, Erweitert): je Gruppe gepflegter Daten der Stand als Datum, die Herkunft (mitgeliefert, selbst geholt)
// und der letzte Pruefzeitpunkt, dazu der Knopf Jetzt pruefen.
@Composable
fun DatenstandScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberScrollState()
    val scope = rememberCoroutineScope()
    val pflege by state.pflege13f.collectAsStateWithLifecycle()
    val investoren by state.investorenFluss.collectAsStateWithLifecycle()
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    var prueft by remember { mutableStateOf(false) }
    var jetzt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        runCatching { state.secOhneNetz() }
        while (true) { delay(60_000); jetzt = System.currentTimeMillis() }
    }
    val zeilen by produceState(emptyList<Datenstand.Zeile>(), pflege, investoren) {
        value = withContext(Dispatchers.Default) { Datenstand.zeilen(Daten.dateien(), state.datenstandSelbst()) }
    }
    val geprueft = state.datenstandGeprueft()
    val ohneKontakt = SecInsider.kennung(einstellungen.secKontakt) == null
    val faellig = remember(jetzt) { Datenstand13f.faelligerStichtag(jetzt) }
    val mitQuartal = investoren.count { !Datenstand13f.veraltet(it.aktuell?.stichtag, faellig) }
    val quartal = "Q" + ((faellig.monthValue - 1) / 3 + 1) + " " + faellig.year

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
        ScreenHeader(DatenstandTexte.t("titel"), null, onBack)
        // Was Stand und Herkunft heissen, steht hinter dem Info-Symbol
        HinweisInfo(DatenstandTexte.t("info"), DatenstandTexte.t("info.kurz"))
        zeilen.forEachIndexed { zi, z ->
            val pruefZeit = geprueft[z.gruppe] ?: 0L
            val hint = DatenstandTexte.t("h." + z.herkunft.name) +
                if (pruefZeit > 0) ", " + DatenstandTexte.t("geprueft", Fmt.relative(pruefZeit, jetzt))
                else if (z.herkunft == Datenstand.Herkunft.MITGELIEFERT) "" else ", " + DatenstandTexte.t("nie")
            MitTrenner(zi > 0) {
                Column {
                    KeyValueRow(DatenstandTexte.t("g." + z.gruppe.schluessel), if (z.stand.isNotEmpty()) DatenstandTexte.t("stand", Fmt.date(tagMillis(z.stand))) else "–", hint = hint)
                    if (z.gruppe == Datenstand.Gruppe.INVESTOREN && investoren.isNotEmpty()) Zusatzzeile(
                        DatenstandTexte.t("inv.deckung", mitQuartal.toString(), investoren.size.toString(), quartal),
                        if (mitQuartal < investoren.size) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if ((z.gruppe == Datenstand.Gruppe.INVESTOREN || z.gruppe == Datenstand.Gruppe.INSIDER) && ohneKontakt) Zusatzzeile(
                        DatenstandTexte.t("kontakt"), MaterialTheme.colorScheme.onSurfaceVariant, onClick = { oeffnen("zugaenge") },
                    )
                }
            }
        }
        // [0.90] Yahoo-Felder, die auch mit Ersatz leer ankamen (Umsatz, EBITDA): eine Zeile, nur wenn es sie gibt
        val luecken = remember(jetzt) { app.tryfolio.engine.YahooLuecken.stand() }
        if (luecken.isNotEmpty()) Zusatzzeile(
            DatenstandTexte.t("yahoo.luecke", luecken.joinToString(", ") { it.first + " (" + it.second + ")" }), LocalSignal.current.warn,
        )
        Column(Modifier.padding(horizontal = 8.dp)) {
            ActionLine(if (prueft || pflege.laeuft) DatenstandTexte.t("prueft") else DatenstandTexte.t("pruefen")) {
                if (prueft) return@ActionLine
                prueft = true
                scope.launch {
                    runCatching { state.datenPflegen(erzwingen = true) }
                    prueft = false
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun Zusatzzeile(text: String, farbe: androidx.compose.ui.graphics.Color, onClick: (() -> Unit)? = null) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = farbe,
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

// JJJJ-MM-TT als Millisekunden (UTC) fuer Fmt.date; 0 bei unlesbarem Datum.
private fun tagMillis(iso: String): Long =
    runCatching { java.time.LocalDate.parse(iso).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)
