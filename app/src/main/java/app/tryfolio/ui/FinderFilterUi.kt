package app.tryfolio.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.FINDER_SCREENER_UNIVERSUM
import app.tryfolio.FinderAlarm
import app.tryfolio.FinderFilterDaten
import app.tryfolio.FinderFilterListe
import app.tryfolio.GespeicherterFilter
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.finderAlarmePruefen
import app.tryfolio.finderFilterAlarmAn
import app.tryfolio.finderFilterAlarmUmschalten
import app.tryfolio.finderFilterLesen
import app.tryfolio.finderFilterLoeschen
import app.tryfolio.finderFilterSpeichern
import app.tryfolio.finderFilterUmbenennen
import app.tryfolio.i18n.FinderFilter0912Texte
import app.tryfolio.i18n.Runde8cTexte
import app.tryfolio.i18n.S
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.launch

private fun t(key: String, vararg w: String) = FinderFilter0912Texte.t(key, *w)


// Eigene Filter im Aktienfinder (0.88): gespeicherte Filter als Pillen, "Filter speichern" fuer die aktuelle Auswahl. Ist ein
// gespeicherter Filter gewaehlt (die Auswahl stimmt mit ihm ueberein), stehen darunter Alarm, Umbenennen und Loeschen.
// aktuell: die Auswahl als Daten; onAnwenden uebernimmt einen gespeicherten Filter in die Oberflaeche (auch den Markt).
@Composable
internal fun FinderMeineFilter(
    state: AppState, universum: String, aktuell: FinderFilterDaten, daten: List<Aktienfinder.Daten>, onAnwenden: (GespeicherterFilter) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var liste by remember { mutableStateOf<List<GespeicherterFilter>>(emptyList()) }
    var geladen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { liste = state.finderFilterLesen().filter { it.filter != null }; geladen = true }
    // Zuletzt gewaehlter Filter: sein Name steht im Dialog "Filter speichern" vor, damit eine Aenderung ihn ersetzen kann
    var zuletzt by remember { mutableStateOf<String?>(null) }
    val aktiv = liste.firstOrNull { it.filter == aktuell && it.universum == universum }
    var speichern by remember { mutableStateOf(false) }
    var umbenennen by remember { mutableStateOf(false) }
    var loeschen by remember { mutableStateOf(false) }
    var alarmAn by remember { mutableStateOf(false) }
    var alarmStand by remember { mutableIntStateOf(0) }
    LaunchedEffect(aktiv?.id, aktiv?.name, alarmStand) { alarmAn = aktiv?.let { state.finderFilterAlarmAn(it) } ?: false }
    if (!geladen) return

    val roll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().randVerlauf(roll).horizontalScrollMaus(roll).padding(horizontal = 20.dp).padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        liste.forEach { g -> FilterPill(g.name, active = g.id == aktiv?.id) { zuletzt = g.name; onAnwenden(g) } }
        if (aktiv == null) FilterPill(t("speichern")) { speichern = true }
    }
    if (aktiv != null) {
        val roll2 = rememberScrollState()
        Row(
            Modifier.fillMaxWidth().randVerlauf(roll2).horizontalScrollMaus(roll2).padding(horizontal = 20.dp).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterPill(S.afAlarm, active = alarmAn) {
                scope.launch {
                    alarmAn = state.finderFilterAlarmUmschalten(aktiv)
                    // Den heutigen Stand gleich merken, damit nur spaeter neue Treffer gemeldet werden
                    if (alarmAn) state.finderAlarmePruefen(aktiv.universum, daten, mitAbruf = false)
                }
            }
            FilterPill(t("umbenennen")) { umbenennen = true }
            FilterPill(t("loeschen")) { loeschen = true }
        }
        if (alarmAn) Text(
            Runde8cTexte.t("af.alarmAn"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp),
        )
    }
    if (speichern) FilterNameDialog(
        t("speichern"), zuletzt ?: FinderFilterListe.vorschlag(liste, t("vorsilbe")), onDismiss = { speichern = false },
    ) { name ->
        speichern = false
        scope.launch {
            val g = state.finderFilterSpeichern(name, universum, aktuell)
            if (g != null) { zuletzt = g.name; liste = state.finderFilterLesen().filter { it.filter != null } }
        }
    }
    if (umbenennen && aktiv != null) FilterNameDialog(t("umbenennen.titel"), aktiv.name, onDismiss = { umbenennen = false }) { name ->
        umbenennen = false
        scope.launch {
            state.finderFilterUmbenennen(aktiv.id, name)
            liste = state.finderFilterLesen().filter { it.filter != null }
            alarmStand++
        }
    }
    if (loeschen && aktiv != null) AlertDialog(
        onDismissRequest = { loeschen = false },
        title = { Text(t("loeschen.titel")) },
        text = { Text(t("loeschen.text", aktiv.name)) },
        confirmButton = {
            TextButton(onClick = {
                loeschen = false
                scope.launch { liste = state.finderFilterLoeschen(aktiv.id).filter { it.filter != null } }
            }) { Text(S.delete) }
        },
        dismissButton = { TextButton(onClick = { loeschen = false }) { Text(S.cancel) } },
    )
}

// Namensabfrage fuer Speichern und Umbenennen
@Composable
internal fun FilterNameDialog(titel: String, start: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titel) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(FinderFilterListe.MAX_NAME) }, singleLine = true,
                label = { Text(t("name")) },
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onOk(name) }) { Text(S.save) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

// Name und Zeile unter dem Namen eines Finder-Alarms in der Liste der Mitteilungen. Alarme auf Vorlagen heissen wie die Vorlage,
// Alarme auf gespeicherte Filter wie der Filter; der Screener steht mit seinem Markt da.
internal fun finderAlarmName(a: FinderAlarm): String = a.name ?: S.afVorlage(a.vorlage)

internal fun finderAlarmZeile(a: FinderAlarm): String =
    if (a.screener != null) t("screener") + PUNKT + (a.screener["markt"]?.let { FinderFilter0912Texte.text(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, "markt.$it") } ?: "")
    else universumName(a.universum) + PUNKT + S.afTitel

// Ein Alarm gehoert in die Liste, wenn die Vorlage noch existiert oder er einen eigenen Filter traegt
internal fun finderAlarmAnzeigen(a: FinderAlarm): Boolean =
    a.filter != null || (a.screener != null && a.universum == FINDER_SCREENER_UNIVERSUM) || app.tryfolio.engine.FinderVorlagen.vorlage(a.vorlage) != null
