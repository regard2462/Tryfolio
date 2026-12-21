package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.SpeicherVerwaltung085
import app.tryfolio.i18n.Ausbau085Texte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.speicherLeeren085
import app.tryfolio.speicherStand085
import kotlinx.coroutines.launch

// Section in Profil -> Erweitert: storage and cache management, Wi-Fi-only option for large fetches
// as well as percent mode (portfolio shares instead of money amounts) and multiple portfolios.
@Composable
internal fun SpeicherUndOptionenAbschnitt(
    state: AppState,
    onDepotsOeffnen: () -> Unit,
) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val verzeichnis by state.store.depotVerzeichnis.collectAsStateWithLifecycle()
    val deutsch = I18n.lang == Lang.DE
    val scope = rememberCoroutineScope()
    var staende by remember { mutableStateOf<List<SpeicherVerwaltung085.Stand>>(emptyList()) }
    // Confirmation before deleting: category (null = all) and the size that is freed
    var frage by remember { mutableStateOf<Pair<SpeicherVerwaltung085.Kategorie?, Long>?>(null) }

    LaunchedEffect(Unit) {
        staende = state.speicherStand085()
    }

    // Multiple portfolios + percent mode
    SectionHeader(Ausbau085Texte.t("depot.titel"))
    val aktivesName = verzeichnis.eintraege.firstOrNull { it.id == verzeichnis.aktiv }?.name
        ?: Ausbau085Texte.t("depot.haupt")
    NavRow(Ausbau085Texte.t("depot.wechseln"), "$aktivesName (${verzeichnis.eintraege.size})") { onDepotsOeffnen() }

    SchalterZeile085(
        titel = Ausbau085Texte.t("prozent.titel"),
        untertitel = Ausbau085Texte.t("prozent.untertitel"),
        an = settings.prozentModus,
    ) { an -> scope.launch { state.settings.update { it.copy(prozentModus = an) } } }

    // Storage and fetches
    SectionHeader(Ausbau085Texte.t("speicher.titel"))
    SchalterZeile085(
        titel = Ausbau085Texte.t("speicher.wlanTitel"),
        untertitel = Ausbau085Texte.t("speicher.wlanUnter"),
        an = settings.nurWlan,
    ) { an -> scope.launch { state.settings.update { it.copy(nurWlan = an) } } }

    val gesamtBytes = staende.sumOf { it.bytes }
    KeyValueRow(Ausbau085Texte.t("speicher.gesamt"), SpeicherVerwaltung085.formatGroesse(gesamtBytes, deutsch))

    for (s in staende) {
        if (s.dateien == 0 && s.bytes == 0L) continue
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(Ausbau085Texte.t("speicher.kat.${s.kategorie.schluessel}"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${SpeicherVerwaltung085.formatGroesse(s.bytes, deutsch)}  ${Ausbau085Texte.t("speicher.dateien", s.dateien)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { frage = s.kategorie to s.bytes }) { Text(Ausbau085Texte.t("speicher.leeren")) }
        }
    }

    // The recording of daily prices stays on "alle leeren" (clear all) and is not counted here
    val ohneSpur = staende.filter { it.kategorie != SpeicherVerwaltung085.Kategorie.AUFZEICHNUNG }.sumOf { it.bytes }
    if (ohneSpur > 0L) {
        Spacer(Modifier.height(4.dp))
        ActionLineWide(Ausbau085Texte.t("speicher.leerenAlle")) { frage = null to ohneSpur }
    }

    frage?.let { (kat, bytes) ->
        val was = if (kat == null) Ausbau085Texte.t("speicher.alle") else Ausbau085Texte.t("speicher.kat.${kat.schluessel}")
        AlertDialog(
            onDismissRequest = { frage = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(Ausbau085Texte.t("speicher.frageTitel")) },
            text = { Text(Ausbau085Texte.t(if (kat == SpeicherVerwaltung085.Kategorie.AUFZEICHNUNG) "speicher.frageTextSpur" else "speicher.frageText", was, SpeicherVerwaltung085.formatGroesse(bytes, deutsch))) },
            confirmButton = {
                TextButton(onClick = {
                    frage = null
                    scope.launch {
                        val frei = state.speicherLeeren085(kat)
                        staende = state.speicherStand085()
                        state.showToast(Ausbau085Texte.t("speicher.geleert", SpeicherVerwaltung085.formatGroesse(frei, deutsch)))
                    }
                }) { Text(Ausbau085Texte.t("speicher.leeren")) }
            },
            dismissButton = { TextButton(onClick = { frage = null }) { Text(S.cancel) } },
        )
    }

    Text(
        Ausbau085Texte.t("speicher.hinweis"),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}

@Composable
private fun SchalterZeile085(
    titel: String,
    untertitel: String,
    an: Boolean,
    onWechsel: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(titel, style = MaterialTheme.typography.bodyMedium)
            Text(untertitel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = an, onCheckedChange = onWechsel, modifier = Modifier.beschreibung(titel))
    }
}
